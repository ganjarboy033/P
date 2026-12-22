package com.nexoracloud.app.transfer

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.RemoteFile
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.data.store.ActivityLog
import com.nexoracloud.app.data.tdlib.CloudFile
import com.nexoracloud.app.data.tdlib.TdRepository
import com.nexoracloud.app.util.DebugCategory
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.copyToDownloads
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException

enum class TransferStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELED }

data class Transfer(
    val id: String,
    val name: String,
    val upload: Boolean,
    val done: Long = 0L,
    val total: Long = 0L,
    val status: TransferStatus = TransferStatus.QUEUED,
    val error: String? = null,
    val savedUri: String? = null,
    val mime: String = "",
    val target: String = "telegram",
    val speedBps: Long = 0L,
    val retryCount: Int = 0,
    val modeLabel: String = "",
    val segmentFracs: List<Float> = emptyList(),
) {
    val active: Boolean
        get() = status == TransferStatus.QUEUED || status == TransferStatus.RUNNING || status == TransferStatus.PAUSED
    val runningOrQueued: Boolean
        get() = status == TransferStatus.QUEUED || status == TransferStatus.RUNNING
    val fraction: Float
        get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** target: "telegram" | "gdrive" | "github" | "webdav" | "ftp" | "s3" | "dropbox" */
data class UploadRequest(
    val uri: Uri,
    val name: String,
    val folder: String,
    val chatId: Long,
    val size: Long,
    val target: String = "telegram",
    val mime: String = "",
)

private fun joinPath(vararg parts: String) = parts.map { it.trim('/') }.filter { it.isNotEmpty() }.joinToString("/")

private data class PersistedTask(
    val id: String,
    val kind: String, // upload | td_dl | cloud_dl | xcloud | remote_dl
    val title: String,
    val upload: Boolean,
    val total: Long,
    val mime: String,
    val target: String,
    val status: TransferStatus,
    val payload: JSONObject,
)

/**
 * Antrean transfer lintas-cloud anti-kill dengan persistensi disk, pengukuran kecepatan real-time,
 * kontrol Jeda / Lanjutkan / Batal, serta fallback WorkManager saat disapu dari Recent Apps.
 */
class TransferManager(context: Context, private val td: TdRepository, private val log: ActivityLog) {
    private val ctx = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(3)
    private val smallBatchGate = Semaphore(8)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val specs = ConcurrentHashMap<String, PersistedTask>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val canceledIds = ConcurrentHashMap.newKeySet<String>()
    private val counter = AtomicLong(0)

    private val queueFile = File(ctx.filesDir, "transfer_queue.json")
    private val stageDir = File(ctx.filesDir, "transfer_stage").apply { mkdirs() }

    private val _transfers = MutableStateFlow<List<Transfer>>(emptyList())
    val transfers: StateFlow<List<Transfer>> = _transfers.asStateFlow()

    private val _changeTick = MutableStateFlow(0)
    val changeTick: StateFlow<Int> = _changeTick.asStateFlow()

    init {
        restorePersistedQueue()
    }

    private fun patch(id: String, f: (Transfer) -> Transfer) {
        _transfers.update { list -> list.map { if (it.id == id) f(it) else it } }
    }

    private fun newId(prefix: String) = "${prefix}_${System.currentTimeMillis()}_${counter.incrementAndGet()}"

    private fun throttled(id: String): (Long, Long) -> Unit {
        var lastMs = System.currentTimeMillis()
        var lastBytes = 0L
        var smoothedBps = 0L
        return { done, total ->
            val now = System.currentTimeMillis()
            val dt = now - lastMs
            if (dt >= 250L || (total > 0L && done >= total)) {
                val delta = (done - lastBytes).coerceAtLeast(0L)
                if (dt > 0L && delta > 0L) {
                    val inst = (delta * 1000L) / dt
                    smoothedBps = if (smoothedBps == 0L) inst else ((smoothedBps * 2 + inst) / 3)
                }
                lastMs = now
                lastBytes = done
                patch(id) { it.copy(done = done, total = total, speedBps = if (total > 0L && done >= total) 0L else smoothedBps) }
            }
        }
    }

    private fun targetLabel(t: String) = when (t) {
        "gdrive" -> "Google Drive"
        "github" -> "GitHub"
        "webdav" -> "WebDAV"
        "ftp" -> "FTP / SFTP"
        "s3" -> "S3 / R2"
        "dropbox" -> "Dropbox"
        else -> "Telegram"
    }

    private fun targetFromSource(source: GallerySource): String = when (source) {
        GallerySource.GOOGLE_DRIVE -> "gdrive"
        GallerySource.GITHUB -> "github"
        GallerySource.TELEGRAM -> "telegram"
        GallerySource.WEBDAV -> "webdav"
        GallerySource.FTP_SFTP -> "ftp"
        GallerySource.S3 -> "s3"
        GallerySource.DROPBOX -> "dropbox"
        GallerySource.LOCAL -> "local"
    }

    /** Memastikan URI file unggahan tetap bisa dibaca meski aplikasi disapu dari Recent Apps. */
    private fun prepareDurableSourceUri(id: String, uri: Uri, name: String): Pair<Uri, String?> {
        if (uri.scheme == "file") return uri to null
        val authority = uri.authority.orEmpty()
        if (authority == "media" || authority.startsWith("com.android.providers.media")) {
            return uri to null
        }
        val persisted = runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        }.getOrDefault(false)
        if (persisted) return uri to null
        if (!FeatureSwitches.bgTransferAntiKill) return uri to null

        val safeName = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val staged = File(stageDir, "${id}_$safeName")
        val copied = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                staged.outputStream().use { output -> input.copyTo(output) }
            } != null
        }.getOrDefault(false)
        return if (copied && staged.isFile) {
            Uri.fromFile(staged) to staged.absolutePath
        } else {
            staged.delete()
            uri to null
        }
    }

    private fun cleanupStagedFile(task: PersistedTask?) {
        val path = task?.payload?.optString("stagedPath").orEmpty()
        if (path.isNotBlank()) runCatching { File(path).delete() }
    }

    @Synchronized
    fun flushQueueToDisk() {
        if (!FeatureSwitches.bgTransferAntiKill) {
            if (queueFile.exists()) queueFile.delete()
            return
        }
        runCatching {
            val arr = JSONArray()
            val statusById = _transfers.value.associateBy { it.id }
            specs.values.forEach { spec ->
                val tr = statusById[spec.id] ?: return@forEach
                if (!tr.active) return@forEach
                val persistedStatus = if (tr.status == TransferStatus.RUNNING) TransferStatus.QUEUED else tr.status
                arr.put(
                    JSONObject()
                        .put("id", spec.id)
                        .put("kind", spec.kind)
                        .put("title", spec.title)
                        .put("upload", spec.upload)
                        .put("total", spec.total)
                        .put("mime", spec.mime)
                        .put("target", spec.target)
                        .put("status", persistedStatus.name)
                        .put("payload", spec.payload),
                )
            }
            if (arr.length() == 0) queueFile.delete()
            else queueFile.writeText(arr.toString())
        }
    }

    private fun restorePersistedQueue() {
        if (!FeatureSwitches.bgTransferAntiKill || !queueFile.isFile) return
        val restored = runCatching {
            val arr = JSONArray(queueFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val status = runCatching { TransferStatus.valueOf(o.optString("status", "QUEUED")) }
                        .getOrDefault(TransferStatus.QUEUED)
                    val task = PersistedTask(
                        id = o.getString("id"),
                        kind = o.getString("kind"),
                        title = o.optString("title", "Transfer"),
                        upload = o.optBoolean("upload", true),
                        total = o.optLong("total", 0L),
                        mime = o.optString("mime"),
                        target = o.optString("target", "telegram"),
                        status = if (status == TransferStatus.PAUSED) TransferStatus.PAUSED else TransferStatus.QUEUED,
                        payload = o.optJSONObject("payload") ?: JSONObject(),
                    )
                    add(task)
                }
            }
        }.getOrDefault(emptyList())

        if (restored.isEmpty()) return
        val rows = restored.map { t ->
            specs[t.id] = t
            Transfer(
                id = t.id,
                name = t.title,
                upload = t.upload,
                done = 0L,
                total = t.total,
                status = t.status,
                mime = t.mime,
                target = t.target,
            )
        }
        _transfers.value = rows
        restored.filter { it.status == TransferStatus.QUEUED }.forEach { launchTask(it) }
        if (rows.any { it.active }) {
            DebugLogger.log(DebugCategory.TRANSFER, "INFO", "Memulihkan ${rows.size} antrean transfer dari disk")
            ensureService()
        }
    }

    /** Dipanggil oleh TransferWorker setelah task swipe atau process death. */
    fun ensureEngineActive() {
        if (specs.isEmpty()) restorePersistedQueue()
        _transfers.value
            .filter { it.status == TransferStatus.QUEUED && !jobs.containsKey(it.id) }
            .forEach { tr -> specs[tr.id]?.let { launchTask(it) } }
        if (hasActiveOrPaused()) ensureService()
    }

    fun hasPendingOrRunning(): Boolean = _transfers.value.any { it.runningOrQueued }
    fun hasActiveOrPaused(): Boolean = _transfers.value.any { it.active }

    /** Unggah langsung (dipakai antrean & worker auto-backup). */
    suspend fun uploadNow(r: UploadRequest, progress: (Long, Long) -> Unit = { _, _ -> }) = doUpload(r, progress)

    private suspend fun doUpload(r: UploadRequest, progress: (Long, Long) -> Unit) {
        val s = SettingsStore(ctx)
        val mime = r.mime.ifEmpty { mimeFromName(r.name) }
        when (r.target) {
            "gdrive" -> GoogleAuthManager.withFreshDriveToken(s) { tok ->
                DriveApi.upload(
                    ctx,
                    tok,
                    r.uri,
                    r.name,
                    mime,
                    joinPath(s.str("gdrive_folder", "Nexora"), r.folder),
                    r.size,
                    progress,
                )
            }
            "github" -> {
                GitHubApi.putFile(
                    ctx,
                    s.str("gh_repo"),
                    s.str("gh_branch", "main"),
                    s.str("gh_token"),
                    joinPath(s.str("gh_folder", "Nexora"), r.folder, r.name),
                    r.uri,
                    "Unggah ${r.name} via Nexora",
                    s.str("gh_api"),
                )
                progress(r.size.coerceAtLeast(1), r.size.coerceAtLeast(1))
            }
            "webdav" -> {
                WebDavApi.upload(
                    ctx,
                    s.str("webdav_url"),
                    s.str("webdav_user"),
                    s.str("webdav_pass"),
                    r.uri,
                    r.name,
                    joinPath(s.str("webdav_folder", "/NexoraCloud"), r.folder),
                    mime,
                    r.size,
                    progress,
                )
            }
            "ftp" -> {
                NexoraNetBridge.upload(
                    ctx,
                    FtpConfig.fromSettings(s),
                    r.uri,
                    r.name,
                    r.folder,
                    r.size,
                    progress,
                )
            }
            "s3" -> {
                S3Api.upload(
                    ctx,
                    S3Config.fromSettings(s),
                    r.uri,
                    r.name,
                    joinPath(s.str("s3_prefix", "NexoraCloud"), r.folder),
                    mime,
                    r.size,
                    progress,
                )
            }
            "dropbox" -> DropboxAuthManager.withFreshToken(s) { tok ->
                DropboxApi.upload(
                    ctx,
                    tok,
                    r.uri,
                    r.name,
                    joinPath(s.str("dropbox_folder", "/NexoraCloud"), r.folder),
                    r.size,
                    progress,
                )
            }
            else -> td.uploadFile(r.chatId, r.uri, r.name, r.folder, progress)
        }
    }

    private fun launchTask(task: PersistedTask) {
        val id = task.id
        pausedIds.remove(id)
        canceledIds.remove(id)
        specs[id] = task
        jobs[id]?.cancel()
        val s = SettingsStore(ctx)
        val turboCfg = TurboConfig.fromSettings(s)
        val isSmallDownload = !task.upload && task.total in 1 until turboCfg.minSizeBytes && turboCfg.fastSmallBatch
        val chosenGate = if (isSmallDownload) smallBatchGate else gate
        jobs[id] = scope.launch {
            chosenGate.withPermit {
                if (id in pausedIds) {
                    patch(id) { it.copy(status = TransferStatus.PAUSED, speedBps = 0L) }
                    flushQueueToDisk()
                    return@withPermit
                }
                if (id in canceledIds) {
                    patch(id) { it.copy(status = TransferStatus.CANCELED, speedBps = 0L) }
                    cleanupStagedFile(task)
                    flushQueueToDisk()
                    return@withPermit
                }
                patch(id) { it.copy(status = TransferStatus.RUNNING, error = null) }
                try {
                    executePersistedTask(task)
                    cleanupStagedFile(task)
                    flushQueueToDisk()
                } catch (e: CancellationException) {
                    if (id in pausedIds) {
                        patch(id) { it.copy(status = TransferStatus.PAUSED, speedBps = 0L) }
                        flushQueueToDisk()
                    } else {
                        patch(id) { it.copy(status = TransferStatus.CANCELED, speedBps = 0L) }
                        cleanupStagedFile(task)
                        flushQueueToDisk()
                    }
                    throw e
                } catch (e: Exception) {
                    patch(id) { it.copy(status = TransferStatus.FAILED, speedBps = 0L, error = e.message ?: "Transfer gagal") }
                    log.warn("${task.title} gagal: ${e.message}")
                    DebugLogger.log(DebugCategory.TRANSFER, "ERROR", "Transfer gagal: ${task.title}", e.message.orEmpty())
                    flushQueueToDisk()
                }
            }
        }.also { job ->
            job.invokeOnCompletion { jobs.remove(id) }
        }
    }

    private suspend fun executePersistedTask(task: PersistedTask) {
        val id = task.id
        val p = task.payload
        val prog = throttled(id)
        val s = SettingsStore(ctx)

        when (task.kind) {
            "upload" -> {
                val req = UploadRequest(
                    uri = Uri.parse(p.getString("uri")),
                    name = p.getString("name"),
                    folder = p.optString("folder"),
                    chatId = p.optLong("chatId"),
                    size = p.optLong("size"),
                    target = task.target,
                    mime = task.mime,
                )
                doUpload(req, prog)
                patch(id) { it.copy(status = TransferStatus.DONE, done = it.total.coerceAtLeast(it.done), speedBps = 0L) }
                log.ok("Unggah ${req.name} → ${targetLabel(req.target)} selesai")
                DebugLogger.log(DebugCategory.TRANSFER, "OK", "Unggah selesai: ${req.name} → ${targetLabel(req.target)}")
                _changeTick.update { it + 1 }
            }

            "td_dl" -> {
                val fileId = p.getInt("fileId")
                val name = p.getString("name")
                val treeOverride = p.optString("overrideTreeUri").ifBlank { null }
                val res = td.downloadFile(fileId, name, task.mime, true, treeOverride, prog)
                patch(id) { it.copy(status = TransferStatus.DONE, done = res.sizeBytes, total = res.sizeBytes, speedBps = 0L, savedUri = res.downloadsUri.ifEmpty { null }) }
                log.ok("Unduh $name selesai")
            }

            "cloud_dl" -> {
                val source = GallerySource.valueOf(p.getString("source"))
                val treeOverride = p.optString("overrideTreeUri").ifBlank { null }
                val item = CloudMediaItem(
                    source = source,
                    id = p.getString("itemId"),
                    name = p.getString("name"),
                    folder = p.optString("folder"),
                    mime = task.mime,
                    sizeBytes = p.optLong("sizeBytes"),
                    dateMs = p.optLong("dateMs"),
                    isVideo = p.optBoolean("isVideo"),
                    isVault = p.optBoolean("isVault"),
                    sha = p.optString("sha"),
                    messageId = p.optLong("messageId"),
                    fileId = p.optInt("fileId"),
                    chatId = p.optLong("chatId"),
                    localPath = p.optString("localPath"),
                )
                val file = CloudGalleryStore.downloadToPreviewFile(
                    ctx = ctx,
                    settings = s,
                    item = item,
                    onProgress = prog,
                    onTelemetry = { tel ->
                        patch(id) { it.copy(modeLabel = tel.modeLabel, segmentFracs = tel.segments) }
                    },
                )
                val savedUri = withContext(Dispatchers.IO) { copyToDownloads(ctx, file, item.name, item.mime, treeOverride) }
                patch(id) { it.copy(status = TransferStatus.DONE, done = file.length(), total = file.length(), speedBps = 0L, savedUri = savedUri, segmentFracs = emptyList()) }
                log.ok("Unduh ${item.name} dari ${source.displayName} selesai")
                DebugLogger.log(DebugCategory.TRANSFER, "OK", "Unduh cloud selesai: ${item.name} (${source.displayName})")
            }

            "xcloud" -> {
                val source = GallerySource.valueOf(p.getString("source"))
                val item = CloudMediaItem(
                    source = source,
                    id = p.getString("itemId"),
                    name = p.getString("name"),
                    folder = p.optString("folder"),
                    mime = task.mime,
                    sizeBytes = p.optLong("sizeBytes"),
                    dateMs = p.optLong("dateMs"),
                    isVideo = p.optBoolean("isVideo"),
                    isVault = p.optBoolean("isVault"),
                    sha = p.optString("sha"),
                    messageId = p.optLong("messageId"),
                    fileId = p.optInt("fileId"),
                    chatId = p.optLong("chatId"),
                    localPath = p.optString("localPath"),
                )
                val targetProvider = p.getString("targetProvider")
                val targetChatId = p.optLong("targetChatId")
                val targetFolder = p.optString("targetFolder")
                val move = p.optBoolean("move")
                val verb = if (move) "Pindah" else "Salin"
                var stagedTemp: File? = null
                try {
                    val srcFile = CloudGalleryStore.downloadToPreviewFile(ctx, s, item)
                    val staged = File(ctx.cacheDir, "xcloud_stage").also { it.mkdirs() }
                        .let { File(it, "${System.nanoTime()}_${item.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")}") }
                    stagedTemp = staged
                    withContext(Dispatchers.IO) { srcFile.copyTo(staged, overwrite = true) }

                    val req = UploadRequest(
                        uri = Uri.fromFile(staged),
                        name = item.name,
                        folder = targetFolder.ifBlank { item.folder.ifBlank { "Nexora" } },
                        chatId = targetChatId,
                        size = staged.length().coerceAtLeast(item.sizeBytes),
                        target = targetProvider,
                        mime = item.mime,
                    )
                    doUpload(req, prog)
                    if (move) {
                        CloudGalleryStore.deleteItem(ctx, s, item)
                    }
                    patch(id) { it.copy(status = TransferStatus.DONE, done = req.size, total = req.size, speedBps = 0L) }
                    log.ok("$verb ${item.name} → ${targetLabel(targetProvider)} selesai")
                    DebugLogger.log(DebugCategory.TRANSFER, "OK", "$verb lintas-cloud: ${item.name} → ${targetLabel(targetProvider)}")
                    _changeTick.update { it + 1 }
                } finally {
                    stagedTemp?.delete()
                }
            }

            "remote_dl" -> {
                val source = p.getString("source")
                val remoteId = p.getString("remoteId")
                val name = p.getString("name")
                val treeOverride = p.optString("overrideTreeUri").ifBlank { null }
                val tmp = File(ctx.cacheDir, "remote_dl").also { it.mkdirs() }.let { File(it, "${System.nanoTime()}_$name") }
                try {
                    val telCb: (TurboTelemetry) -> Unit = { tel ->
                        patch(id) { it.copy(modeLabel = tel.modeLabel, segmentFracs = tel.segments) }
                    }
                    val turboCfg = TurboConfig.fromSettings(s)
                    when (source) {
                        "gdrive" -> GoogleAuthManager.withFreshDriveToken(s) { tok ->
                            DriveApi.download(tok, remoteId, task.mime, tmp, prog, ctx, task.total, telCb)
                        }
                        "webdav" -> WebDavApi.download(s.str("webdav_url"), s.str("webdav_user"), s.str("webdav_pass"), remoteId, tmp, prog, ctx, task.total, telCb)
                        "ftp" -> NexoraNetBridge.download(FtpConfig.fromSettings(s), remoteId, tmp, prog, turboCfg.bufferBytes, telCb)
                        "s3" -> S3Api.download(S3Config.fromSettings(s), remoteId, tmp, prog, ctx, task.total, telCb)
                        "dropbox" -> DropboxAuthManager.withFreshToken(s) { tok ->
                            DropboxApi.download(tok, remoteId, tmp, prog, ctx, task.total, telCb)
                        }
                        else -> GitHubApi.download(s.str("gh_repo"), s.str("gh_branch", "main"), s.str("gh_token"), remoteId, tmp, s.str("gh_api"), prog, ctx, task.total, telCb)
                    }
                    val uri = withContext(Dispatchers.IO) { copyToDownloads(ctx, tmp, name, task.mime, treeOverride) }
                    patch(id) { it.copy(status = TransferStatus.DONE, done = tmp.length(), total = tmp.length(), speedBps = 0L, savedUri = uri) }
                    log.ok("Unduh $name dari ${targetLabel(source)} selesai")
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    fun enqueueUploads(requests: List<UploadRequest>) {
        if (requests.isEmpty()) return
        requests.forEach { r ->
            val id = newId("up")
            val (durableUri, stagedPath) = prepareDurableSourceUri(id, r.uri, r.name)
            val payload = JSONObject()
                .put("uri", durableUri.toString())
                .put("stagedPath", stagedPath.orEmpty())
                .put("name", r.name)
                .put("folder", r.folder)
                .put("chatId", r.chatId)
                .put("size", r.size)
            val task = PersistedTask(
                id = id,
                kind = "upload",
                title = r.name,
                upload = true,
                total = r.size,
                mime = r.mime,
                target = r.target,
                status = TransferStatus.QUEUED,
                payload = payload,
            )
            _transfers.update { it + Transfer(id, r.name, true, 0L, r.size, TransferStatus.QUEUED, mime = r.mime, target = r.target) }
            launchTask(task)
        }
        flushQueueToDisk()
        ensureService()
    }

    fun enqueueDownload(file: CloudFile, overrideTreeUri: String? = null) {
        val id = newId("dl")
        val payload = JSONObject()
            .put("fileId", file.fileId)
            .put("name", file.name)
            .put("overrideTreeUri", overrideTreeUri.orEmpty())
        val task = PersistedTask(id, "td_dl", file.name, false, file.sizeBytes, file.mime, "telegram", TransferStatus.QUEUED, payload)
        _transfers.update { it + Transfer(id, file.name, false, 0L, file.sizeBytes, TransferStatus.QUEUED, mime = file.mime) }
        launchTask(task)
        flushQueueToDisk()
        ensureService()
    }

    /** Unduh massal dari semua Cloud ke folder pilihan (Download/Nexora Cloud atau SD Card / USB OTG). */
    fun enqueueCloudDownloads(items: List<CloudMediaItem>, settings: SettingsStore, overrideTreeUri: String? = null) {
        if (items.isEmpty()) return
        items.forEach { item ->
            val id = newId("dl")
            val target = targetFromSource(item.source)
            val payload = JSONObject()
                .put("source", item.source.name)
                .put("itemId", item.id)
                .put("name", item.name)
                .put("folder", item.folder)
                .put("sizeBytes", item.sizeBytes)
                .put("dateMs", item.dateMs)
                .put("isVideo", item.isVideo)
                .put("isVault", item.isVault)
                .put("sha", item.sha)
                .put("messageId", item.messageId)
                .put("fileId", item.fileId)
                .put("chatId", item.chatId)
                .put("localPath", item.localPath)
                .put("overrideTreeUri", overrideTreeUri.orEmpty())
            val task = PersistedTask(id, "cloud_dl", item.name, false, item.sizeBytes, item.mime, target, TransferStatus.QUEUED, payload)
            _transfers.update { it + Transfer(id, item.name, false, 0L, item.sizeBytes, TransferStatus.QUEUED, mime = item.mime, target = target) }
            launchTask(task)
        }
        flushQueueToDisk()
        ensureService()
    }

    fun enqueueCrossCloudTransfer(
        items: List<CloudMediaItem>,
        targetProvider: String,
        targetChatId: Long,
        targetFolder: String,
        move: Boolean,
        settings: SettingsStore,
    ) {
        if (items.isEmpty()) return
        items.forEach { item ->
            val id = newId(if (move) "mv" else "cp")
            val verb = if (move) "Pindah" else "Salin"
            val title = "$verb ${item.name} → ${targetLabel(targetProvider)}"
            val payload = JSONObject()
                .put("source", item.source.name)
                .put("itemId", item.id)
                .put("name", item.name)
                .put("folder", item.folder)
                .put("sizeBytes", item.sizeBytes)
                .put("dateMs", item.dateMs)
                .put("isVideo", item.isVideo)
                .put("isVault", item.isVault)
                .put("sha", item.sha)
                .put("messageId", item.messageId)
                .put("fileId", item.fileId)
                .put("chatId", item.chatId)
                .put("localPath", item.localPath)
                .put("targetProvider", targetProvider)
                .put("targetChatId", targetChatId)
                .put("targetFolder", targetFolder)
                .put("move", move)
            val total = item.sizeBytes.coerceAtLeast(1L)
            val task = PersistedTask(id, "xcloud", title, true, total, item.mime, targetProvider, TransferStatus.QUEUED, payload)
            _transfers.update {
                it + Transfer(
                    id = id,
                    name = title,
                    upload = true,
                    done = 0L,
                    total = total,
                    status = TransferStatus.QUEUED,
                    mime = item.mime,
                    target = targetProvider,
                )
            }
            launchTask(task)
        }
        flushQueueToDisk()
        ensureService()
    }

    /** Unduh dari Google Drive / GitHub / WebDAV / FTP / S3 / Dropbox ke folder pilihan. */
    fun enqueueRemoteDownload(f: RemoteFile, overrideTreeUri: String? = null) {
        val id = newId("dl")
        val payload = JSONObject()
            .put("source", f.source)
            .put("remoteId", f.id)
            .put("name", f.name)
            .put("overrideTreeUri", overrideTreeUri.orEmpty())
        val task = PersistedTask(id, "remote_dl", f.name, false, f.sizeBytes, f.mime, f.source, TransferStatus.QUEUED, payload)
        _transfers.update { it + Transfer(id, f.name, false, 0L, f.sizeBytes, TransferStatus.QUEUED, mime = f.mime, target = f.source) }
        launchTask(task)
        flushQueueToDisk()
        ensureService()
    }

    fun pause(id: String) {
        pausedIds.add(id)
        jobs[id]?.cancel()
        patch(id) { if (it.runningOrQueued) it.copy(status = TransferStatus.PAUSED, speedBps = 0L) else it }
        flushQueueToDisk()
    }

    fun resume(id: String) {
        val spec = specs[id] ?: return
        val updatedSpec = spec.copy(status = TransferStatus.QUEUED)
        patch(id) { it.copy(status = TransferStatus.QUEUED, error = null, retryCount = it.retryCount + 1) }
        launchTask(updatedSpec)
        flushQueueToDisk()
        ensureService()
    }

    fun pauseAll() {
        _transfers.value.filter { it.runningOrQueued }.forEach { pause(it.id) }
    }

    fun resumeAll() {
        _transfers.value.filter { it.status == TransferStatus.PAUSED || it.status == TransferStatus.FAILED }.forEach { resume(it.id) }
    }

    fun cancel(id: String) {
        canceledIds.add(id)
        pausedIds.remove(id)
        jobs[id]?.cancel()
        patch(id) { if (it.active) it.copy(status = TransferStatus.CANCELED, speedBps = 0L) else it }
        cleanupStagedFile(specs.remove(id))
        flushQueueToDisk()
    }

    fun cancelAll() {
        _transfers.value.filter { it.active }.forEach { cancel(it.id) }
    }

    fun retry(id: String) {
        val spec = specs[id] ?: return
        patch(id) { it.copy(status = TransferStatus.QUEUED, error = null, done = 0L, speedBps = 0L, retryCount = it.retryCount + 1) }
        launchTask(spec.copy(status = TransferStatus.QUEUED))
        flushQueueToDisk()
        ensureService()
    }

    fun clearFinished() {
        val finishedIds = _transfers.value.filter { !it.active }.map { it.id }.toSet()
        finishedIds.forEach { cleanupStagedFile(specs.remove(it)) }
        _transfers.update { list -> list.filter { it.active } }
        flushQueueToDisk()
    }

    fun notifyCloudChanged() = _changeTick.update { it + 1 }

    fun scheduleRecoveryWorker() {
        if (!FeatureSwitches.bgTransferAntiKill || !hasPendingOrRunning()) return
        flushQueueToDisk()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<TransferWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "nexora_transfer_recovery",
            ExistingWorkPolicy.REPLACE,
            req,
        )
        DebugLogger.log(DebugCategory.TRANSFER, "INFO", "TransferWorker anti-kill dijadwalkan untuk pemulihan antrean")
    }

    private fun ensureService() {
        if (FeatureSwitches.bgTransferAntiKill) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, TransferService::class.java)) }
        }
    }
}
