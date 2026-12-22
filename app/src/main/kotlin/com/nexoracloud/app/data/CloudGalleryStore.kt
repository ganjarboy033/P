package com.nexoracloud.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.runtime.mutableStateMapOf
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

object CloudGalleryStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val states = mutableStateMapOf<GallerySource, CloudSourceData>()
    private val probeJobs = HashMap<GallerySource, Job>()
    private val magicCache = LruCache<String, MagicResult>(1500)
    private val durationCache = LruCache<String, Long>(1000)
    private val thumbCache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 10).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun stateOf(source: GallerySource): CloudSourceData = states[source] ?: CloudSourceData()

    fun getCachedThumb(item: CloudMediaItem, px: Int): Bitmap? = thumbCache.get("${item.source.name}:${item.id}:$px")

    private fun offlineDir(ctx: Context): File = File(ctx.filesDir, "cloud_offline_cache").also { it.mkdirs() }

    fun offlineCacheFile(ctx: Context, item: CloudMediaItem): File {
        val safeKey = "${item.source.name}_${item.id}_${item.name}".replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(140)
        return File(offlineDir(ctx), safeKey)
    }

    fun isCachedOffline(ctx: Context, item: CloudMediaItem): Boolean {
        if (item.source == GallerySource.TELEGRAM && item.localPath.isNotEmpty() && File(item.localPath).isFile) return true
        return offlineCacheFile(ctx, item).let { it.isFile && it.length() > 0L }
    }

    fun clearSource(source: GallerySource) {
        probeJobs[source]?.cancel()
        states.remove(source)
    }

    fun trimMemoryCaches() {
        thumbCache.evictAll()
        magicCache.evictAll()
        durationCache.evictAll()
    }

    private fun isVaultPathOrName(folder: String, name: String): Boolean {
        val f = folder.lowercase()
        val n = name.lowercase()
        return "vault" in f || "/aman" in f || f == "aman" || ".nexora-vault" in f ||
            n.endsWith(".nxv") || n.endsWith(".enc") || n.endsWith(".vault")
    }

    private data class KindFlags(val isVideo: Boolean, val isAudio: Boolean, val isDocument: Boolean)

    private fun classifyKind(name: String, mime: String, magic: MagicResult): KindFlags {
        val m = mime.ifEmpty { mimeFromName(name) }.lowercase()
        val ext = name.substringAfterLast('.', "").lowercase()
        val disguised = magic.status == MagicStatus.DISGUISED_FILE
        val videoExt = m.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v")
        val audioExt = m.startsWith("audio/") || ext in setOf("mp3", "wav", "ogg", "opus", "flac", "m4a", "aac")
        val imageExt = m.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "avif", "bmp")
        val isVideo = videoExt && !disguised
        val isAudio = audioExt && !disguised
        val isDocument = disguised || magic.status == MagicStatus.VERIFIED_DOCUMENT || (!isVideo && !isAudio && !imageExt)
        return KindFlags(isVideo = isVideo, isAudio = isAudio, isDocument = isDocument)
    }

    fun load(source: GallerySource, settings: SettingsStore, force: Boolean = false) {
        if (source == GallerySource.LOCAL) return
        val existing = states[source]
        if (!force && existing != null && (existing.loading || (existing.connected && existing.items.isNotEmpty()))) return

        probeJobs[source]?.cancel()
        probeJobs[source] = scope.launch {
            states[source] = (existing ?: CloudSourceData()).copy(loading = true, error = null)
            try {
                val result = when (source) {
                    GallerySource.GOOGLE_DRIVE -> fetchDrive(settings)
                    GallerySource.GITHUB -> fetchGitHub(settings)
                    GallerySource.TELEGRAM -> fetchTelegram(settings)
                    GallerySource.WEBDAV -> fetchWebDav(settings)
                    GallerySource.FTP_SFTP -> fetchFtpSftp(settings)
                    GallerySource.S3 -> fetchS3(settings)
                    GallerySource.DROPBOX -> fetchDropbox(settings)
                    GallerySource.LOCAL -> CloudSourceData(connected = true)
                }
                states[source] = result
                if (result.connected && result.items.isNotEmpty()) {
                    runCatching { Graph.indexDb.upsertCloudItems(source, result.items) }
                    verifyMagicBytesAsync(source, settings, result.items)
                }
            } catch (e: Exception) {
                states[source] = CloudSourceData(
                    loading = false,
                    connected = false,
                    error = e.message ?: "Gagal memuat ${source.displayName}",
                )
            }
        }
    }

    private suspend fun fetchDrive(settings: SettingsStore): CloudSourceData {
        if (settings.str("gdrive_token").isBlank()) {
            return CloudSourceData(loading = false, connected = false, statusText = "Token Google Drive belum diisi")
        }
        val (account, raw) = com.nexoracloud.app.data.cloud.GoogleAuthManager.withFreshDriveToken(settings) { token ->
            DriveApi.testToken(token) to DriveApi.listFiles(token)
        }
        val ctx = Graph.appContext
        val items = raw.sortedByDescending { it.dateMs }
            .map { f ->
                val cacheKey = "GOOGLE_DRIVE:${f.id}:${f.sizeBytes}"
                val quick = magicCache.get(cacheKey) ?: MagicBytesInspector.quickFilenameCheck(f.name) ?: MagicResult(MagicStatus.PENDING)
                val kind = classifyKind(f.name, f.mime, quick)
                val base = CloudMediaItem(
                    source = GallerySource.GOOGLE_DRIVE,
                    id = f.id,
                    name = f.name,
                    folder = f.folder.ifEmpty { "Root" },
                    mime = f.mime,
                    sizeBytes = f.sizeBytes,
                    dateMs = f.dateMs,
                    isVideo = kind.isVideo,
                    isVault = isVaultPathOrName(f.folder, f.name),
                    thumbUrl = f.extra,
                    durationMs = f.durationMs.takeIf { it > 0L } ?: (durationCache.get(cacheKey) ?: 0L),
                    width = f.width,
                    height = f.height,
                    magic = quick,
                    isAudio = kind.isAudio,
                    isDocument = kind.isDocument,
                )
                base.copy(cachedOffline = isCachedOffline(ctx, base))
            }
        return CloudSourceData(
            loading = false,
            connected = true,
            statusText = account,
            items = items,
            albumNames = items.map { it.folder }.distinct().sorted(),
        )
    }

    private suspend fun fetchGitHub(settings: SettingsStore): CloudSourceData {
        val token = settings.str("gh_token")
        val repo = settings.str("gh_repo")
        val branch = settings.str("gh_branch", "main").ifEmpty { "main" }
        if (token.isBlank() || !repo.contains('/')) {
            return CloudSourceData(loading = false, connected = false, statusText = "PAT atau repositori GitHub belum diatur")
        }
        val user = GitHubApi.verifyUser(token)
        val raw = GitHubApi.listFiles(repo, branch, token)
        val ctx = Graph.appContext
        val items = raw.mapIndexed { idx, f ->
            val cacheKey = "GITHUB:${f.id}:${f.extra}"
            val quick = magicCache.get(cacheKey) ?: MagicBytesInspector.quickFilenameCheck(f.name) ?: MagicResult(MagicStatus.PENDING)
            val kind = classifyKind(f.name, f.mime, quick)
            val base = CloudMediaItem(
                source = GallerySource.GITHUB,
                id = f.id,
                name = f.name,
                folder = f.folder.ifEmpty { repo.substringAfter('/') },
                mime = f.mime,
                sizeBytes = f.sizeBytes,
                dateMs = if (f.dateMs > 0L) f.dateMs else System.currentTimeMillis() - idx * 1000L,
                isVideo = kind.isVideo,
                isVault = isVaultPathOrName(f.folder, f.name),
                sha = f.extra,
                durationMs = durationCache.get(cacheKey) ?: 0L,
                magic = quick,
                isAudio = kind.isAudio,
                isDocument = kind.isDocument,
            )
            base.copy(cachedOffline = isCachedOffline(ctx, base))
        }
        return CloudSourceData(
            loading = false,
            connected = true,
            statusText = "$user • $repo ($branch)",
            items = items,
            albumNames = items.map { it.folder }.distinct().sorted(),
        )
    }

    private suspend fun fetchTelegram(settings: SettingsStore): CloudSourceData {
        val auth = Graph.td.auth.value
        if (!auth.ready) {
            return CloudSourceData(loading = false, connected = false, statusText = "Belum masuk akun Telegram")
        }
        val chats = runCatching { Graph.td.getChats(150, writableOnly = false) }.getOrDefault(emptyList())
        val titleById = chats.associate { it.chatId to it.title }
        val readIds = settings.readChatIds.ifEmpty { setOf(settings.cloudChatId) }

        val mergedRaw = coroutineScope {
            readIds.map { cid ->
                async {
                    val hidden = Graph.trash.hiddenIds(cid)
                    val title = titleById[cid] ?: if (cid == settings.cloudChatId) settings.cloudChatTitle else "Channel $cid"
                    runCatching { Graph.td.getChatHistory(cid, 400) }
                        .getOrDefault(emptyList())
                        .filter { it.messageId !in hidden }
                        .map { title to it }
                }
            }.awaitAll().flatten()
        }

        val ctx = Graph.appContext
        val seenKeys = HashSet<String>(mergedRaw.size)
        val items = mergedRaw
            .sortedByDescending { it.second.dateMs }
            .mapNotNull { (chatTitle, f) ->
                val uniqueId = "${f.chatId}:${f.messageId}"
                if (!seenKeys.add(uniqueId)) return@mapNotNull null
                val cacheKey = "TELEGRAM:${f.chatId}:${f.messageId}:${f.fileId}"
                val quick = magicCache.get(cacheKey) ?: MagicBytesInspector.quickFilenameCheck(f.name) ?: MagicResult(MagicStatus.PENDING)
                val kind = classifyKind(f.name, f.mime, quick)
                val base = CloudMediaItem(
                    source = GallerySource.TELEGRAM,
                    id = uniqueId,
                    name = f.name,
                    folder = f.folder.ifEmpty { chatTitle },
                    mime = f.mime,
                    sizeBytes = f.sizeBytes,
                    dateMs = f.dateMs,
                    isVideo = kind.isVideo,
                    isVault = isVaultPathOrName(f.folder, f.name),
                    sha = f.sha256,
                    messageId = f.messageId,
                    fileId = f.fileId,
                    chatId = f.chatId,
                    localPath = f.localPath,
                    thumbFileId = f.thumbFileId,
                    thumbLocalPath = f.thumbLocalPath,
                    durationMs = (f.durationSec * 1000L).takeIf { it > 0L } ?: (durationCache.get(cacheKey) ?: 0L),
                    width = f.width,
                    height = f.height,
                    magic = quick,
                    originChatTitle = chatTitle,
                    isAudio = kind.isAudio,
                    isDocument = kind.isDocument,
                    labels = f.labels,
                    lat = f.lat,
                    lng = f.lng,
                    caption = f.caption,
                )
                base.copy(cachedOffline = isCachedOffline(ctx, base))
            }
        val folders = (items.map { it.folder } + readIds.mapNotNull { titleById[it] }).distinct().filter { it.isNotBlank() }
        val statusSummary = if (readIds.size > 1) {
            "${auth.accountSummary()} • ${readIds.size} channel"
        } else {
            auth.displayName.ifEmpty { settings.cloudChatTitle }
        }
        return CloudSourceData(
            loading = false,
            connected = true,
            statusText = statusSummary,
            items = items,
            albumNames = folders,
        )
    }

    private suspend fun fetchWebDav(settings: SettingsStore): CloudSourceData {
        val url = settings.str("webdav_url")
        val user = settings.str("webdav_user")
        val pass = settings.str("webdav_pass")
        val folder = settings.str("webdav_folder", "/NexoraCloud")
        if (url.isBlank() || user.isBlank() || pass.isBlank()) {
            return CloudSourceData(loading = false, connected = false, statusText = "Akun WebDAV belum dikonfigurasi")
        }
        val raw = WebDavApi.listFiles(url, user, pass, folder)
        val ctx = Graph.appContext
        val items = raw.sortedByDescending { it.dateMs }.map { f ->
            val cacheKey = "WEBDAV:${f.id}:${f.sizeBytes}"
            val quick = magicCache.get(cacheKey) ?: MagicBytesInspector.quickFilenameCheck(f.name) ?: MagicResult(MagicStatus.PENDING)
            val kind = classifyKind(f.name, f.mime, quick)
            val base = CloudMediaItem(
                source = GallerySource.WEBDAV,
                id = f.id,
                name = f.name,
                folder = f.folder.ifEmpty { "NexoraCloud" },
                mime = f.mime,
                sizeBytes = f.sizeBytes,
                dateMs = f.dateMs,
                isVideo = kind.isVideo,
                isVault = isVaultPathOrName(f.folder, f.name),
                thumbUrl = f.extra,
                durationMs = durationCache.get(cacheKey) ?: 0L,
                magic = quick,
                isAudio = kind.isAudio,
                isDocument = kind.isDocument,
            )
            base.copy(cachedOffline = isCachedOffline(ctx, base))
        }
        return CloudSourceData(
            loading = false,
            connected = true,
            statusText = "$user • ${folder.ifBlank { "/" }}",
            items = items,
            albumNames = items.map { it.folder }.distinct().sorted(),
        )
    }

    private suspend fun fetchFtpSftp(settings: SettingsStore): CloudSourceData {
        val cfg = FtpConfig.fromSettings(settings)
        if (!cfg.isConfigured) {
            return CloudSourceData(loading = false, connected = false, statusText = "Server FTP/SFTP belum diatur")
        }
        val raw = NexoraNetBridge.listFiles(cfg)
        val ctx = Graph.appContext
        val items = raw.sortedByDescending { it.dateMs }.map { f ->
            val cacheKey = "FTP_SFTP:${f.id}:${f.sizeBytes}"
            val quick = magicCache.get(cacheKey) ?: MagicBytesInspector.quickFilenameCheck(f.name) ?: MagicResult(MagicStatus.PENDING)
            val kind = classifyKind(f.name, f.mime, quick)
            val base = CloudMediaItem(
                source = GallerySource.FTP_SFTP,
                id = f.id,
                name = f.name,
                folder = f.folder.ifEmpty { cfg.rootDir },
                mime = f.mime,
                sizeBytes = f.sizeBytes,
                dateMs = f.dateMs,
                isVideo = kind.isVideo,
                isVault = isVaultPathOrName(f.folder, f.name),
                durationMs = durationCache.get(cacheKey) ?: 0L,
                magic = quick,
                isAudio = kind.isAudio,
                isDocument = kind.isDocument,
            )
            base.copy(cachedOffline = isCachedOffline(ctx, base))
        }
        return CloudSourceData(
            loading = false,
            connected = true,
            statusText = "${cfg.protocol} • ${cfg.host}:${cfg.port}",
            items = items,
            albumNames = items.map { it.folder }.distinct().sorted(),
        )
    }

    private suspend fun fetchS3(settings: SettingsStore): CloudSourceData {
        val cfg = S3Config.fromSettings(settings)
        if (!cfg.isConfigured) {
            return CloudSourceData(loading = false, connected = false, statusText = "Bucket S3 / R2 belum diatur")
        }
        val raw = S3Api.listFiles(cfg)
        val ctx = Graph.appContext
        val items = raw.sortedByDescending { it.dateMs }.map { f ->
            val cacheKey = "S3:${f.id}:${f.sizeBytes}"
            val quick = magicCache.get(cacheKey) ?: MagicBytesInspector.quickFilenameCheck(f.name) ?: MagicResult(MagicStatus.PENDING)
            val kind = classifyKind(f.name, f.mime, quick)
            val base = CloudMediaItem(
                source = GallerySource.S3,
                id = f.id,
                name = f.name,
                folder = f.folder.ifEmpty { cfg.bucket },
                mime = f.mime,
                sizeBytes = f.sizeBytes,
                dateMs = f.dateMs,
                isVideo = kind.isVideo,
                isVault = isVaultPathOrName(f.folder, f.name),
                thumbUrl = f.extra,
                durationMs = durationCache.get(cacheKey) ?: 0L,
                magic = quick,
                isAudio = kind.isAudio,
                isDocument = kind.isDocument,
            )
            base.copy(cachedOffline = isCachedOffline(ctx, base))
        }
        return CloudSourceData(
            loading = false,
            connected = true,
            statusText = "${cfg.preset.uppercase()} • ${cfg.bucket}",
            items = items,
            albumNames = items.map { it.folder }.distinct().sorted(),
        )
    }

    private suspend fun fetchDropbox(settings: SettingsStore): CloudSourceData {
        if (settings.str("dropbox_token").isBlank() && settings.str("dropbox_refresh_token").isBlank()) {
            return CloudSourceData(loading = false, connected = false, statusText = "Akun Dropbox belum terhubung")
        }
        val (acct, raw) = DropboxAuthManager.withFreshToken(settings) { tok ->
            DropboxApi.testToken(tok) to DropboxApi.listFiles(tok, settings.str("dropbox_folder", "/NexoraCloud"))
        }
        val ctx = Graph.appContext
        val items = raw.sortedByDescending { it.dateMs }.map { f ->
            val cacheKey = "DROPBOX:${f.id}:${f.extra}"
            val quick = magicCache.get(cacheKey) ?: MagicBytesInspector.quickFilenameCheck(f.name) ?: MagicResult(MagicStatus.PENDING)
            val kind = classifyKind(f.name, f.mime, quick)
            val base = CloudMediaItem(
                source = GallerySource.DROPBOX,
                id = f.id,
                name = f.name,
                folder = f.folder.ifEmpty { "NexoraCloud" },
                mime = f.mime,
                sizeBytes = f.sizeBytes,
                dateMs = f.dateMs,
                isVideo = kind.isVideo,
                isVault = isVaultPathOrName(f.folder, f.name),
                sha = f.extra,
                durationMs = durationCache.get(cacheKey) ?: 0L,
                magic = quick,
                isAudio = kind.isAudio,
                isDocument = kind.isDocument,
            )
            base.copy(cachedOffline = isCachedOffline(ctx, base))
        }
        return CloudSourceData(
            loading = false,
            connected = true,
            statusText = acct,
            items = items,
            albumNames = items.map { it.folder }.distinct().sorted(),
        )
    }

    private suspend fun verifyMagicBytesAsync(source: GallerySource, settings: SettingsStore, items: List<CloudMediaItem>) {
        val sem = Semaphore(4)
        val toProbe = items.filter { it.magic.status == MagicStatus.PENDING }.take(80)
        if (toProbe.isEmpty()) return

        val updates = HashMap<String, MagicResult>()
        coroutineScope {
            toProbe.map { item ->
                async {
                    sem.withPermit {
                        val res = probeSingle(source, settings, item)
                        val cacheKey = cacheKeyOf(item)
                        magicCache.put(cacheKey, res)
                        synchronized(updates) { updates[item.id] = res }
                    }
                }
            }.awaitAll()
        }

        val current = states[source] ?: return
        val updatedItems = current.items.map { item ->
            updates[item.id]?.let { res ->
                val kind = classifyKind(item.name, item.mime, res)
                item.copy(
                    magic = res,
                    isVideo = kind.isVideo,
                    isAudio = kind.isAudio,
                    isDocument = kind.isDocument,
                )
            } ?: item
        }
        states[source] = current.copy(items = updatedItems)
        runCatching { Graph.indexDb.upsertCloudItems(source, updatedItems) }
    }

    private fun cacheKeyOf(item: CloudMediaItem): String = when (item.source) {
        GallerySource.GOOGLE_DRIVE -> "GOOGLE_DRIVE:${item.id}:${item.sizeBytes}"
        GallerySource.GITHUB -> "GITHUB:${item.id}:${item.sha}"
        GallerySource.TELEGRAM -> "TELEGRAM:${item.chatId}:${item.messageId}:${item.fileId}"
        GallerySource.WEBDAV -> "WEBDAV:${item.id}:${item.sizeBytes}"
        GallerySource.FTP_SFTP -> "FTP_SFTP:${item.id}:${item.sizeBytes}"
        GallerySource.S3 -> "S3:${item.id}:${item.sizeBytes}"
        GallerySource.DROPBOX -> "DROPBOX:${item.id}:${item.sha}"
        GallerySource.LOCAL -> item.id
    }

    private suspend fun probeSingle(source: GallerySource, settings: SettingsStore, item: CloudMediaItem): MagicResult {
        MagicBytesInspector.quickFilenameCheck(item.name)?.let { return it }
        val head = when (source) {
            GallerySource.GOOGLE_DRIVE -> DriveApi.fetchHeaderBytes(settings.str("gdrive_token"), item.id)
            GallerySource.GITHUB -> GitHubApi.fetchHeaderBytes(
                settings.str("gh_repo"),
                settings.str("gh_branch", "main").ifEmpty { "main" },
                settings.str("gh_token"),
                item.id,
            )
            GallerySource.TELEGRAM -> Graph.td.readHeaderBytes(item.fileId, item.localPath, 32)
            GallerySource.WEBDAV -> WebDavApi.fetchHeaderBytes(
                settings.str("webdav_url"),
                settings.str("webdav_user"),
                settings.str("webdav_pass"),
                item.id,
            )
            GallerySource.FTP_SFTP -> NexoraNetBridge.fetchHeaderBytes(FtpConfig.fromSettings(settings), item.id)
            GallerySource.S3 -> S3Api.fetchHeaderBytes(S3Config.fromSettings(settings), item.id)
            GallerySource.DROPBOX -> runCatching {
                DropboxAuthManager.withFreshToken(settings) { tok -> DropboxApi.fetchHeaderBytes(tok, item.id) }
            }.getOrNull()
            GallerySource.LOCAL -> null
        }
        return if (head != null) {
            MagicBytesInspector.inspectBytes(head, item.name, item.mime)
        } else {
            MagicResult(MagicStatus.UNVERIFIED)
        }
    }

    private fun updateItemDuration(item: CloudMediaItem, durationMs: Long) {
        if (durationMs <= 0L || item.durationMs == durationMs) return
        durationCache.put(cacheKeyOf(item), durationMs)
        val current = states[item.source] ?: return
        states[item.source] = current.copy(
            items = current.items.map { if (it.id == item.id && it.durationMs <= 0L) it.copy(durationMs = durationMs) else it },
        )
    }

    private fun updateItemOfflineState(item: CloudMediaItem, cached: Boolean, localPath: String = item.localPath) {
        val current = states[item.source] ?: return
        states[item.source] = current.copy(
            items = current.items.map {
                if (it.id == item.id) it.copy(cachedOffline = cached, localPath = localPath) else it
            },
        )
    }

    private fun extractVideoThumbAndDurationFromFile(file: File, px: Int): Pair<Bitmap?, Long> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frame = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: r.getFrameAtTime(0L)
            scaleBitmap(frame, px) to dur
        } catch (_: Exception) {
            null to 0L
        } finally {
            runCatching { r.release() }
        }
    }

    private fun extractVideoThumbAndDurationFromUrl(url: String, headers: Map<String, String>, px: Int): Pair<Bitmap?, Long> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(url, headers)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frame = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: r.getFrameAtTime(0L)
            scaleBitmap(frame, px) to dur
        } catch (_: Exception) {
            null to 0L
        } finally {
            runCatching { r.release() }
        }
    }

    private fun scaleBitmap(src: Bitmap?, px: Int): Bitmap? {
        if (src == null) return null
        val maxDim = maxOf(src.width, src.height)
        if (maxDim <= px || px <= 0) return src
        val ratio = px.toFloat() / maxDim.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true).also {
            if (it != src) src.recycle()
        }
    }

    suspend fun loadThumb(ctx: Context, settings: SettingsStore, item: CloudMediaItem, px: Int): Bitmap? {
        val key = "${item.source.name}:${item.id}:$px"
        thumbCache.get(key)?.let { return it }
        if (item.magic.status == MagicStatus.DISGUISED_FILE || item.isDocument || item.isAudio) return null

        val cachedFile = offlineCacheFile(ctx, item).takeIf { it.isFile && it.length() > 0L }
            ?: item.localPath.takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.isFile && it.length() > 0L }

        if (item.isVideo && cachedFile != null) {
            val (frame, dur) = withContext(Dispatchers.IO) { extractVideoThumbAndDurationFromFile(cachedFile, px) }
            if (dur > 0L && item.durationMs <= 0L) withContext(Dispatchers.Main) { updateItemDuration(item, dur) }
            if (frame != null) {
                thumbCache.put(key, frame)
                return frame
            }
        }

        val bytes: ByteArray? = withContext(Dispatchers.IO) {
            when (item.source) {
                GallerySource.GOOGLE_DRIVE -> {
                    val token = settings.str("gdrive_token")
                    if (item.isVideo) {
                        DriveApi.fetchThumbnailBytes(token, item.id, item.thumbUrl)
                    } else {
                        DriveApi.fetchThumbnailBytes(token, item.id, item.thumbUrl)
                    }
                }
                GallerySource.GITHUB -> if (!item.isVideo && !item.isDocument && !item.isAudio && item.sizeBytes <= 4 * 1024 * 1024) {
                    GitHubApi.fetchRawBytes(
                        settings.str("gh_repo"),
                        settings.str("gh_branch", "main").ifEmpty { "main" },
                        settings.str("gh_token"),
                        item.id,
                    )
                } else null
                GallerySource.TELEGRAM -> {
                    if (item.thumbLocalPath.isNotEmpty() && File(item.thumbLocalPath).isFile) {
                        runCatching { File(item.thumbLocalPath).readBytes() }.getOrNull()
                    } else if (item.thumbFileId > 0) {
                        runCatching {
                            val res = Graph.td.downloadFile(item.thumbFileId, "thumb_${item.thumbFileId}.jpg", "image/jpeg", false) { _, _ -> }
                            File(res.localPath).readBytes()
                        }.getOrNull()
                    } else if (!item.isVideo && !item.isDocument && !item.isAudio && item.localPath.isNotEmpty() && File(item.localPath).isFile) {
                        runCatching { File(item.localPath).readBytes() }.getOrNull()
                    } else if (!item.isVideo && !item.isDocument && !item.isAudio && item.fileId > 0 && item.sizeBytes in 1L..(4 * 1024 * 1024L)) {
                        runCatching {
                            val res = Graph.td.downloadFile(item.fileId, item.name, item.mime, false) { _, _ -> }
                            File(res.localPath).readBytes()
                        }.getOrNull()
                    } else null
                }
                GallerySource.WEBDAV -> if (!item.isVideo && !item.isDocument && !item.isAudio && item.sizeBytes <= 4 * 1024 * 1024) {
                    WebDavApi.fetchBytes(
                        settings.str("webdav_url"),
                        settings.str("webdav_user"),
                        settings.str("webdav_pass"),
                        item.id,
                    )
                } else null
                GallerySource.FTP_SFTP -> if (!item.isVideo && !item.isDocument && !item.isAudio && item.sizeBytes <= 3 * 1024 * 1024) {
                    NexoraNetBridge.fetchBytes(FtpConfig.fromSettings(settings), item.id)
                } else null
                GallerySource.S3 -> if (!item.isVideo && !item.isDocument && !item.isAudio && item.sizeBytes <= 4 * 1024 * 1024) {
                    S3Api.fetchBytes(S3Config.fromSettings(settings), item.id)
                } else null
                GallerySource.DROPBOX -> if (!item.isVideo && !item.isDocument && !item.isAudio) {
                    runCatching {
                        DropboxAuthManager.withFreshToken(settings) { tok -> DropboxApi.fetchThumbnailBytes(tok, item.id) }
                    }.getOrNull()
                } else null
                GallerySource.LOCAL -> null
            }
        }

        var bmp: Bitmap? = if (bytes != null && bytes.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                com.nexoracloud.app.util.ImageQualityManager.decodeBytesWithExif(
                    bytes = bytes,
                    maxEdgePx = px,
                    autoRotate = com.nexoracloud.app.util.ImageQualityManager.exifAutoRotate(settings),
                )
            }
        } else null

        if (bmp == null && item.isVideo) {
            val stream: Pair<String, Map<String, String>>? = when (item.source) {
                GallerySource.GOOGLE_DRIVE -> DriveApi.mediaStreamInfo(settings.str("gdrive_token"), item.id)
                GallerySource.GITHUB -> GitHubApi.mediaStreamInfo(
                    settings.str("gh_repo"),
                    settings.str("gh_branch", "main").ifEmpty { "main" },
                    settings.str("gh_token"),
                    item.id,
                )
                GallerySource.WEBDAV -> WebDavApi.mediaStreamInfo(
                    settings.str("webdav_url"),
                    settings.str("webdav_user"),
                    settings.str("webdav_pass"),
                    item.id,
                )
                GallerySource.S3 -> S3Api.mediaStreamInfo(S3Config.fromSettings(settings), item.id)
                GallerySource.DROPBOX -> runCatching {
                    DropboxAuthManager.withFreshToken(settings) { tok -> DropboxApi.getTemporaryLink(tok, item.id) to emptyMap<String, String>() }
                }.getOrNull()
                else -> null
            }
            if (stream != null) {
                val (frame, dur) = withContext(Dispatchers.IO) {
                    extractVideoThumbAndDurationFromUrl(stream.first, stream.second, px)
                }
                if (dur > 0L && item.durationMs <= 0L) withContext(Dispatchers.Main) { updateItemDuration(item, dur) }
                bmp = frame
            }
        }

        if (bmp != null) thumbCache.put(key, bmp)
        return bmp
    }

    suspend fun cacheOffline(ctx: Context, settings: SettingsStore, item: CloudMediaItem): File = withContext(Dispatchers.IO) {
        val dest = offlineCacheFile(ctx, item)
        if (!dest.isFile || dest.length() == 0L) {
            val tmp = File(dest.parentFile, "${dest.name}.tmp")
            try {
                val turboBuf = settings.int(SettingsStore.KEY_TURBO_BUFFER_KB, 256).coerceIn(64, 512) * 1024
                when (item.source) {
                    GallerySource.GOOGLE_DRIVE -> com.nexoracloud.app.data.cloud.GoogleAuthManager.withFreshDriveToken(settings) { tok ->
                        DriveApi.download(
                            token = tok,
                            fileId = item.id,
                            mime = item.mime,
                            dest = tmp,
                            onProgress = { _, _ -> },
                            ctx = ctx,
                            knownSize = item.sizeBytes,
                        )
                    }
                    GallerySource.GITHUB -> GitHubApi.download(
                        repo = settings.str("gh_repo"),
                        branch = settings.str("gh_branch", "main").ifEmpty { "main" },
                        token = settings.str("gh_token"),
                        path = item.id,
                        dest = tmp,
                        onProgress = { _, _ -> },
                        ctx = ctx,
                        knownSize = item.sizeBytes,
                    )
                    GallerySource.TELEGRAM -> {
                        val srcPath = if (item.localPath.isNotEmpty() && File(item.localPath).isFile) {
                            item.localPath
                        } else {
                            Graph.td.downloadFile(item.fileId, item.name, item.mime, false) { _, _ -> }.localPath
                        }
                        File(srcPath).copyTo(tmp, overwrite = true)
                    }
                    GallerySource.WEBDAV -> WebDavApi.download(
                        baseUrl = settings.str("webdav_url"),
                        user = settings.str("webdav_user"),
                        pass = settings.str("webdav_pass"),
                        relPath = item.id,
                        dest = tmp,
                        onProgress = { _, _ -> },
                        ctx = ctx,
                        knownSize = item.sizeBytes,
                    )
                    GallerySource.FTP_SFTP -> NexoraNetBridge.download(
                        cfg = FtpConfig.fromSettings(settings),
                        remotePath = item.id,
                        dest = tmp,
                        onProgress = { _, _ -> },
                        bufferBytes = turboBuf,
                    )
                    GallerySource.S3 -> S3Api.download(
                        cfg = S3Config.fromSettings(settings),
                        key = item.id,
                        dest = tmp,
                        onProgress = { _, _ -> },
                        ctx = ctx,
                        knownSize = item.sizeBytes,
                    )
                    GallerySource.DROPBOX -> DropboxAuthManager.withFreshToken(settings) { tok ->
                        DropboxApi.download(
                            token = tok,
                            path = item.id,
                            dest = tmp,
                            onProgress = { _, _ -> },
                            ctx = ctx,
                            knownSize = item.sizeBytes,
                        )
                    }
                    GallerySource.LOCAL -> Unit
                }
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
            } finally {
                tmp.delete()
            }
        }
        withContext(Dispatchers.Main) {
            updateItemOfflineState(item, cached = true, localPath = dest.absolutePath)
        }
        dest
    }

    suspend fun removeOfflineCache(ctx: Context, item: CloudMediaItem) = withContext(Dispatchers.IO) {
        offlineCacheFile(ctx, item).delete()
        withContext(Dispatchers.Main) {
            updateItemOfflineState(item, cached = false)
        }
    }

    suspend fun downloadToPreviewFile(
        ctx: Context,
        settings: SettingsStore,
        item: CloudMediaItem,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onTelemetry: ((com.nexoracloud.app.transfer.TurboTelemetry) -> Unit)? = null,
    ): File = withContext(Dispatchers.IO) {
        val offline = offlineCacheFile(ctx, item)
        if (offline.isFile && offline.length() > 0L) return@withContext offline
        if (item.source == GallerySource.TELEGRAM && item.localPath.isNotEmpty() && File(item.localPath).isFile) {
            return@withContext File(item.localPath)
        }
        val safeName = item.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val dest = File(ctx.cacheDir, "cloud_prev_${item.source.name}_${safeName}")
        if (dest.isFile && dest.length() > 0L) return@withContext dest
        val turboCfg = com.nexoracloud.app.transfer.TurboConfig.fromSettings(settings)
        when (item.source) {
            GallerySource.GOOGLE_DRIVE -> {
                com.nexoracloud.app.data.cloud.GoogleAuthManager.withFreshDriveToken(settings) { tok ->
                    DriveApi.download(tok, item.id, item.mime, dest, onProgress, ctx, item.sizeBytes, onTelemetry)
                }
                dest
            }
            GallerySource.GITHUB -> {
                GitHubApi.download(
                    settings.str("gh_repo"),
                    settings.str("gh_branch", "main").ifEmpty { "main" },
                    settings.str("gh_token"),
                    item.id,
                    dest,
                    onProgress = onProgress,
                    ctx = ctx,
                    knownSize = item.sizeBytes,
                    onTelemetry = onTelemetry,
                )
                dest
            }
            GallerySource.TELEGRAM -> {
                onTelemetry?.invoke(com.nexoracloud.app.transfer.TurboTelemetry("TDLib Batch", 1))
                File(Graph.td.downloadFile(item.fileId, item.name, item.mime, false, onProgress).localPath)
            }
            GallerySource.WEBDAV -> {
                WebDavApi.download(
                    settings.str("webdav_url"),
                    settings.str("webdav_user"),
                    settings.str("webdav_pass"),
                    item.id,
                    dest,
                    onProgress,
                    ctx,
                    item.sizeBytes,
                    onTelemetry,
                )
                dest
            }
            GallerySource.FTP_SFTP -> {
                NexoraNetBridge.download(
                    FtpConfig.fromSettings(settings),
                    item.id,
                    dest,
                    onProgress,
                    bufferBytes = turboCfg.bufferBytes,
                    onTelemetry = onTelemetry,
                )
                dest
            }
            GallerySource.S3 -> {
                S3Api.download(S3Config.fromSettings(settings), item.id, dest, onProgress, ctx, item.sizeBytes, onTelemetry)
                dest
            }
            GallerySource.DROPBOX -> {
                DropboxAuthManager.withFreshToken(settings) { tok ->
                    DropboxApi.download(tok, item.id, dest, onProgress, ctx, item.sizeBytes, onTelemetry)
                }
                dest
            }
            GallerySource.LOCAL -> dest
        }
    }

    suspend fun deleteItem(ctx: Context, settings: SettingsStore, item: CloudMediaItem) = withContext(Dispatchers.IO) {
        when (item.source) {
            GallerySource.GOOGLE_DRIVE -> com.nexoracloud.app.data.cloud.GoogleAuthManager.withFreshDriveToken(settings) { tok ->
                DriveApi.delete(tok, item.id)
            }
            GallerySource.GITHUB -> GitHubApi.delete(
                settings.str("gh_repo"),
                settings.str("gh_branch", "main").ifEmpty { "main" },
                settings.str("gh_token"),
                item.id,
                item.sha,
            )
            GallerySource.TELEGRAM -> Graph.td.deleteMessages(item.chatId, listOf(item.messageId))
            GallerySource.WEBDAV -> WebDavApi.delete(
                settings.str("webdav_url"),
                settings.str("webdav_user"),
                settings.str("webdav_pass"),
                item.id,
            )
            GallerySource.FTP_SFTP -> NexoraNetBridge.delete(FtpConfig.fromSettings(settings), item.id)
            GallerySource.S3 -> S3Api.delete(S3Config.fromSettings(settings), item.id)
            GallerySource.DROPBOX -> DropboxAuthManager.withFreshToken(settings) { tok ->
                DropboxApi.delete(tok, item.id)
            }
            GallerySource.LOCAL -> Unit
        }
        offlineCacheFile(ctx, item).delete()
        runCatching { Graph.indexDb.removeItems(listOf(com.nexoracloud.app.data.index.NexoraIndexDb.cloudItemKey(item.source, item.id))) }
        withContext(Dispatchers.Main) {
            val current = states[item.source] ?: return@withContext
            val next = current.items.filterNot { it.id == item.id }
            states[item.source] = current.copy(
                items = next,
                albumNames = next.map { it.folder }.distinct().sorted(),
            )
        }
    }

    /**
     * Pencarian server Telegram lintas seluruh channel terpilih via TDLib searchChatMessages,
     * sekaligus mengindeks hasil ke SQLite agar pencarian lanjutan tetap cepat.
     */
    suspend fun searchTelegramServer(settings: SettingsStore, query: String): List<CloudMediaItem> {
        val q = query.trim()
        val auth = Graph.td.auth.value
        if (q.isEmpty() || !auth.ready) return emptyList()
        val chats = runCatching { Graph.td.getChats(150, writableOnly = false) }.getOrDefault(emptyList())
        val titleById = chats.associate { it.chatId to it.title }
        val readIds = settings.readChatIds.ifEmpty { setOf(settings.cloudChatId) }
        val raw = Graph.td.searchAllChannels(
            chatIds = readIds,
            query = q,
            titleById = titleById,
            defaultChatTitle = settings.cloudChatTitle,
            perChannelLimit = 60,
        )
        val ctx = Graph.appContext
        val seen = HashSet<String>()
        val mapped = raw.mapNotNull { (chatTitle, f) ->
            val uniqueId = "${f.chatId}:${f.messageId}"
            if (!seen.add(uniqueId)) return@mapNotNull null
            val cacheKey = "TELEGRAM:${f.chatId}:${f.messageId}:${f.fileId}"
            val quick = magicCache.get(cacheKey) ?: MagicBytesInspector.quickFilenameCheck(f.name) ?: MagicResult(MagicStatus.PENDING)
            val kind = classifyKind(f.name, f.mime, quick)
            val base = CloudMediaItem(
                source = GallerySource.TELEGRAM,
                id = uniqueId,
                name = f.name,
                folder = f.folder.ifEmpty { chatTitle },
                mime = f.mime,
                sizeBytes = f.sizeBytes,
                dateMs = f.dateMs,
                isVideo = kind.isVideo,
                isVault = isVaultPathOrName(f.folder, f.name),
                sha = f.sha256,
                messageId = f.messageId,
                fileId = f.fileId,
                chatId = f.chatId,
                localPath = f.localPath,
                thumbFileId = f.thumbFileId,
                thumbLocalPath = f.thumbLocalPath,
                durationMs = (f.durationSec * 1000L).takeIf { it > 0L } ?: (durationCache.get(cacheKey) ?: 0L),
                width = f.width,
                height = f.height,
                magic = quick,
                originChatTitle = chatTitle,
                isAudio = kind.isAudio,
                isDocument = kind.isDocument,
                labels = f.labels,
                lat = f.lat,
                lng = f.lng,
                caption = f.caption,
            )
            base.copy(cachedOffline = isCachedOffline(ctx, base))
        }
        if (mapped.isNotEmpty()) {
            runCatching { Graph.indexDb.upsertCloudItems(GallerySource.TELEGRAM, mapped) }
        }
        return mapped
    }
}
