package com.nexoracloud.app.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

data class StorageVolumeInfo(
    val id: String,
    val description: String,
    val isPrimary: Boolean,
    val isRemovable: Boolean,
    val isUsb: Boolean,
    val state: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
    val directoryPath: String?,
)

data class DisguisedArchiveAlert(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val savedUri: String,
    val detectedLabel: String,
    val isSplitPart: Boolean,
    val sizeBytes: Long,
)

data class PendingDownloadLocationRequest(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val itemCount: Int,
    val onConfirmTreeUri: (String?) -> Unit,
)

data class PickedSafFile(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mime: String,
)

fun readSafFileMeta(ctx: Context, uri: Uri): PickedSafFile? {
    val cr = ctx.contentResolver
    var name = ""
    var size = 0L
    runCatching {
        cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val iName = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                val iSize = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (iName >= 0) name = c.getString(iName).orEmpty()
                if (iSize >= 0) size = c.getLong(iSize)
            }
        }
    }
    if (name.isBlank()) {
        name = DocumentFile.fromSingleUri(ctx, uri)?.name
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "berkas_${System.currentTimeMillis()}"
    }
    if (size <= 0L) {
        size = DocumentFile.fromSingleUri(ctx, uri)?.length() ?: 0L
    }
    val mime = cr.getType(uri)?.takeIf { it.isNotBlank() } ?: mimeFromName(name)
    return PickedSafFile(uri = uri, name = name, sizeBytes = size, mime = mime)
}

object DisguisedArchiveGuard {
    private val _pending = MutableStateFlow<DisguisedArchiveAlert?>(null)
    val pending = _pending.asStateFlow()

    fun dismiss() {
        _pending.value = null
    }

    suspend fun inspectSavedDownload(
        src: File,
        fileName: String,
        mimeType: String,
        savedUri: String,
    ) {
        val safeName = fileName.ifEmpty { src.name }
        val magic = MagicBytesInspector.inspectLocalFile(src, safeName, mimeType)
        if (MagicBytesInspector.isDisguisedOrWrappedArchive(safeName, magic)) {
            val isSplit = Regex("\\.\\d{3}(?:\\.mp4|\\.mkv|\\.dat)?$", RegexOption.IGNORE_CASE).containsMatchIn(safeName)
            _pending.value = DisguisedArchiveAlert(
                fileName = safeName,
                savedUri = savedUri,
                detectedLabel = magic.detectedLabel.ifBlank { "Arsip ZIP/Terpecah dalam media samaran" },
                isSplitPart = isSplit,
                sizeBytes = src.length().coerceAtLeast(0L),
            )
        }
    }

    fun notifyDisguisedIfApplicableSync(
        fileName: String,
        savedUri: String,
        sizeBytes: Long,
        magicLabel: String = "",
        magicStatus: MagicStatus = MagicStatus.VERIFIED_DOCUMENT,
    ) {
        val fakeMagic = com.nexoracloud.app.data.MagicResult(magicStatus, magicLabel)
        if (MagicBytesInspector.isDisguisedOrWrappedArchive(fileName, fakeMagic)) {
            val isSplit = Regex("\\.\\d{3}(?:\\.mp4|\\.mkv|\\.dat)?$", RegexOption.IGNORE_CASE).containsMatchIn(fileName)
            _pending.value = DisguisedArchiveAlert(
                fileName = fileName,
                savedUri = savedUri,
                detectedLabel = magicLabel.ifBlank { "Arsip tersamar (.zip.mp4 / split)" },
                isSplitPart = isSplit,
                sizeBytes = sizeBytes,
            )
        }
    }
}

object DownloadLocationBus {
    private val _pending = MutableStateFlow<PendingDownloadLocationRequest?>(null)
    val pending = _pending.asStateFlow()

    fun dismiss() {
        _pending.value = null
    }

    fun dispatchOrAsk(
        settings: SettingsStore,
        title: String,
        itemCount: Int,
        onConfirmTreeUri: (String?) -> Unit,
    ) {
        if (!settings.askDownloadLocation) {
            onConfirmTreeUri(settings.downloadTreeUri.takeIf { it.isNotBlank() })
            return
        }
        _pending.value = PendingDownloadLocationRequest(
            title = title,
            itemCount = itemCount,
            onConfirmTreeUri = onConfirmTreeUri,
        )
    }
}

object DownloadStorageManager {

    fun persistTreePermission(ctx: Context, uri: Uri): String {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, flags) }
        return describeTreeUri(ctx, uri)
    }

    fun describeTreeUri(ctx: Context, uri: Uri): String {
        val doc = DocumentFile.fromTreeUri(ctx, uri)
        val docName = doc?.name?.takeIf { it.isNotBlank() }
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val volTag = when {
            docId.startsWith("primary:", ignoreCase = true) -> "Internal"
            docId.contains(':') -> {
                val uuid = docId.substringBefore(':')
                val matchedVol = detectStorageVolumes(ctx).firstOrNull { v ->
                    v.id.equals(uuid, ignoreCase = true) ||
                        (v.directoryPath?.contains(uuid, ignoreCase = true) == true)
                }
                when {
                    matchedVol?.isUsb == true -> "USB OTG"
                    matchedVol?.isRemovable == true -> "SD Card"
                    else -> "Eksternal ($uuid)"
                }
            }
            else -> "Folder Kustom"
        }
        val rel = docId.substringAfter(':', "").trim('/')
        return when {
            docName != null && rel.isNotEmpty() -> "$volTag/$rel"
            docName != null -> "$volTag • $docName"
            rel.isNotEmpty() -> "$volTag/$rel"
            else -> volTag
        }
    }

    fun detectStorageVolumes(ctx: Context): List<StorageVolumeInfo> {
        val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
        return sm.storageVolumes.mapIndexed { idx, vol ->
            val desc = runCatching { vol.getDescription(ctx) }.getOrNull().orEmpty().ifBlank {
                if (vol.isPrimary) "Penyimpanan Internal" else "Penyimpanan Eksternal ${idx + 1}"
            }
            val path = extractVolumeDirectoryPath(vol)
            val lowerDesc = desc.lowercase()
            val isUsb = vol.isRemovable && ("usb" in lowerDesc || "otg" in lowerDesc || "flash" in lowerDesc || "disk" in lowerDesc)
            var total = 0L
            var free = 0L
            if (!path.isNullOrBlank()) {
                runCatching {
                    val sf = StatFs(path)
                    total = sf.totalBytes
                    free = sf.availableBytes
                }
            } else if (vol.isPrimary) {
                runCatching {
                    val sf = StatFs(Environment.getExternalStorageDirectory().absolutePath)
                    total = sf.totalBytes
                    free = sf.availableBytes
                }
            }
            val id = runCatching { vol.uuid ?: if (vol.isPrimary) "primary" else "vol_$idx" }.getOrDefault("vol_$idx")
            StorageVolumeInfo(
                id = id,
                description = desc,
                isPrimary = vol.isPrimary,
                isRemovable = vol.isRemovable,
                isUsb = isUsb,
                state = vol.state,
                totalBytes = total,
                freeBytes = free,
                usedBytes = (total - free).coerceAtLeast(0L),
                directoryPath = path,
            )
        }
    }

    private fun extractVolumeDirectoryPath(vol: StorageVolume): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return runCatching { vol.directory?.absolutePath }.getOrNull()
        }
        return runCatching {
            val m = StorageVolume::class.java.getMethod("getPathFile")
            (m.invoke(vol) as? File)?.absolutePath
        }.getOrNull()
    }

    fun currentLocationLabel(settings: SettingsStore): String =
        if (settings.downloadTreeUri.isNotBlank()) {
            settings.downloadTreeLabel.ifBlank { "Folder Kustom (SAF)" }
        } else {
            "Download/Nexora Cloud (Default)"
        }

    fun hasCustomTree(ctx: Context, treeUri: String?): Boolean {
        if (treeUri.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull() ?: return false
        val doc = DocumentFile.fromTreeUri(ctx, uri) ?: return false
        return doc.exists() && doc.canWrite()
    }

    /**
     * Menyimpan berkas [src] ke tujuan unduhan:
     * 1) SAF Tree URI (`overrideTreeUri` atau `SettingsStore.downloadTreeUri`) jika valid (Internal / SD Card / USB OTG),
     * 2) Fallback ke MediaStore `Download/Nexora Cloud` (Android 10+) atau direktori Downloads publik.
     */
    fun saveToDestination(
        ctx: Context,
        src: File,
        fileName: String,
        mimeType: String,
        subDirs: String = "",
        overrideTreeUri: String? = null,
    ): String {
        val safeName = fileName.ifBlank { src.name }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val mime = mimeType.ifBlank { mimeFromName(safeName) }.ifBlank { "application/octet-stream" }
        val chosenTree = overrideTreeUri?.takeIf { it.isNotBlank() }
            ?: SettingsStore(ctx).downloadTreeUri.takeIf { it.isNotBlank() }

        if (!chosenTree.isNullOrBlank()) {
            val uri = runCatching { Uri.parse(chosenTree) }.getOrNull()
            val rootDoc = uri?.let { DocumentFile.fromTreeUri(ctx, it) }
            if (rootDoc != null && rootDoc.exists() && rootDoc.canWrite()) {
                var targetDir: DocumentFile = rootDoc
                subDirs.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }.forEach { seg ->
                    val existing = targetDir.findFile(seg)
                    targetDir = if (existing != null && existing.isDirectory) {
                        existing
                    } else {
                        targetDir.createDirectory(seg)
                            ?: throw IOException("Gagal membuat folder $seg di penyimpanan pilihan")
                    }
                }
                val finalName = resolveUniqueDocName(targetDir, safeName)
                val outDoc = targetDir.createFile(mime, finalName)
                    ?: throw IOException("Gagal menulis berkas $finalName ke folder SD/OTG pilihan")
                src.inputStream().use { input ->
                    (ctx.contentResolver.openOutputStream(outDoc.uri)
                        ?: throw IOException("Gagal membuka stream tujuan SAF")).use { out ->
                        input.copyTo(out)
                    }
                }
                return outDoc.uri.toString()
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = buildString {
                append(Environment.DIRECTORY_DOWNLOADS).append("/Nexora Cloud")
                val cleanSub = subDirs.trim('/')
                if (cleanSub.isNotEmpty()) append('/').append(cleanSub)
            }
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            }
            val cr = ctx.contentResolver
            val out = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: throw IOException("Gagal membuat berkas di Downloads.")
            src.inputStream().use { input ->
                (cr.openOutputStream(out) ?: throw IOException("Gagal membuka output Downloads.")).use { output ->
                    input.copyTo(output)
                }
            }
            return out.toString()
        }

        @Suppress("DEPRECATION")
        val baseDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Nexora Cloud")
        val targetDir = if (subDirs.isNotBlank()) File(baseDir, subDirs.trim('/')) else baseDir
        targetDir.mkdirs()
        val dst = File(targetDir, safeName)
        src.inputStream().use { input -> FileOutputStream(dst).use { output -> input.copyTo(output) } }
        return Uri.fromFile(dst).toString()
    }

    private fun resolveUniqueDocName(dir: DocumentFile, rawName: String): String {
        if (dir.findFile(rawName) == null) return rawName
        val dot = rawName.lastIndexOf('.')
        val stem = if (dot > 0) rawName.substring(0, dot) else rawName
        val ext = if (dot > 0) rawName.substring(dot) else ""
        var counter = 1
        while (counter < 100) {
            val candidate = "$stem ($counter)$ext"
            if (dir.findFile(candidate) == null) return candidate
            counter++
        }
        return "${stem}_${System.currentTimeMillis()}$ext"
    }
}
