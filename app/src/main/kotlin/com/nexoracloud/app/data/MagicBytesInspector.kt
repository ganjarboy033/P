package com.nexoracloud.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class MagicStatus {
    PENDING,
    VERIFIED_MEDIA,
    VERIFIED_DOCUMENT,
    DISGUISED_FILE,
    UNVERIFIED,
}

data class MagicResult(
    val status: MagicStatus,
    val detectedLabel: String = "",
)

object MagicBytesInspector {
    private val mediaExt = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif", "bmp",
        "mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v",
        "mp3", "ogg", "opus", "flac", "wav", "m4a", "aac",
    )
    private val archiveInnerExt = setOf("zip", "rar", "7z", "tar", "gz")
    private val executableInnerExt = setOf("apk", "exe", "msi", "bat", "sh", "bin", "iso")

    fun isArchiveNameOrLabel(fileName: String, magic: MagicResult? = null): Boolean {
        val lbl = magic?.detectedLabel?.uppercase().orEmpty()
        if ("ZIP" in lbl || "RAR" in lbl || "7Z" in lbl || "GZIP" in lbl || "ARSIP" in lbl) return true
        val lower = fileName.lowercase()
        val parts = lower.split('.').filter { it.isNotEmpty() }
        if (parts.any { it in archiveInnerExt }) return true
        if (Regex("\\.\\d{3}(?:\\.mp4|\\.mkv|\\.dat)?$").containsMatchIn(lower)) return true
        return false
    }

    fun quickFilenameCheck(fileName: String): MagicResult? {
        val lower = fileName.lowercase()
        val parts = lower.split('.').filter { it.isNotEmpty() }
        if (parts.size >= 3) {
            val outer = parts.last()
            val inner = parts[parts.size - 2]
            if (outer in mediaExt && inner in executableInnerExt) {
                return MagicResult(
                    status = MagicStatus.DISGUISED_FILE,
                    detectedLabel = "Samaran .$inner.$outer",
                )
            }
            val anyArchiveInner = parts.dropLast(1).any { it in archiveInnerExt }
            if (outer in mediaExt && anyArchiveInner) {
                val archName = parts.dropLast(1).lastOrNull { it in archiveInnerExt }?.uppercase() ?: "ARSIP"
                return MagicResult(
                    status = MagicStatus.VERIFIED_DOCUMENT,
                    detectedLabel = "Arsip $archName (dalam .$outer)",
                )
            }
        }
        return null
    }

    fun inspectBytes(bytes: ByteArray, fileName: String, declaredMime: String): MagicResult {
        if (bytes.size < 4) return quickFilenameCheck(fileName) ?: MagicResult(MagicStatus.UNVERIFIED)

        fun u(i: Int) = bytes[i].toInt() and 0xFF
        val ascii4 = if (bytes.size >= 8) String(bytes, 4, 4, Charsets.US_ASCII) else ""
        val ascii0 = String(bytes, 0, minOf(4, bytes.size), Charsets.US_ASCII)
        val ext = fileName.substringAfterLast('.', "").lowercase()

        // Pair<Label, Kind>: Kind = 1 (Media), Kind = 2 (Archive/Document), Kind = 3 (Executable/Script)
        val realFormat: Pair<String, Int>? = when {
            u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF -> "JPEG" to 1
            bytes.size >= 8 && u(0) == 0x89 && u(1) == 0x50 && u(2) == 0x4E && u(3) == 0x47 -> "PNG" to 1
            ascii0 == "GIF8" -> "GIF" to 1
            bytes.size >= 12 && ascii0 == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "WEBP" to 1
            bytes.size >= 12 && ascii0 == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "AVI " -> "AVI" to 1
            bytes.size >= 12 && ascii0 == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE" -> "WAV" to 1
            u(0) == 0x42 && u(1) == 0x4D -> "BMP" to 1
            bytes.size >= 12 && (ascii4 == "ftyp" || ascii4 == "moov" || ascii4 == "mdat" || ascii4 == "wide" || ascii4 == "free") -> {
                val brand = String(bytes, 8, 4, Charsets.US_ASCII).trim()
                val label = when {
                    brand.startsWith("heic") || brand.startsWith("heix") || brand.startsWith("mif1") -> "HEIC"
                    brand.startsWith("avif") -> "AVIF"
                    brand.startsWith("qt") -> "MOV"
                    brand.startsWith("M4A") -> "M4A"
                    else -> "MP4"
                }
                label to 1
            }
            u(0) == 0x1A && u(1) == 0x45 && u(2) == 0xDF && u(3) == 0xA3 -> "MKV/WebM" to 1
            u(0) == 0x46 && u(1) == 0x4C && u(2) == 0x56 -> "FLV" to 1
            ascii0.startsWith("ID3") || (u(0) == 0xFF && (u(1) and 0xE0) == 0xE0) -> "MP3" to 1
            ascii0 == "OggS" -> "OGG/Opus" to 1
            ascii0 == "fLaC" -> "FLAC" to 1
            u(0) == 0x50 && u(1) == 0x4B && (u(2) == 0x03 || u(2) == 0x05) -> {
                when (ext) {
                    "apk" -> "APK" to 3
                    "docx" -> "DOCX" to 2
                    "xlsx" -> "XLSX" to 2
                    "pptx" -> "PPTX" to 2
                    else -> "Arsip ZIP" to 2
                }
            }
            ascii0 == "Rar!" -> "Arsip RAR" to 2
            bytes.size >= 6 && u(0) == 0x37 && u(1) == 0x7A && u(2) == 0xBC && u(3) == 0xAF -> "Arsip 7Z" to 2
            u(0) == 0x1F && u(1) == 0x8B -> "Arsip GZIP" to 2
            u(0) == 0x4D && u(1) == 0x5A -> "EXE/PE" to 3
            u(0) == 0x7F && u(1) == 0x45 && u(2) == 0x4C && u(3) == 0x46 -> "ELF" to 3
            ascii0 == "%PDF" -> "PDF" to 2
            else -> null
        }

        if (realFormat != null) {
            val (label, kind) = realFormat
            val claimsMedia = ext in mediaExt ||
                declaredMime.startsWith("image/") ||
                declaredMime.startsWith("video/") ||
                declaredMime.startsWith("audio/")
            return when {
                kind == 1 -> quickFilenameCheck(fileName) ?: MagicResult(MagicStatus.VERIFIED_MEDIA, label)
                kind == 3 && claimsMedia -> MagicResult(MagicStatus.DISGUISED_FILE, "$label dalam .$ext")
                kind == 2 && claimsMedia -> MagicResult(MagicStatus.VERIFIED_DOCUMENT, "$label (dalam .$ext)")
                else -> MagicResult(MagicStatus.VERIFIED_DOCUMENT, label)
            }
        }

        return quickFilenameCheck(fileName) ?: MagicResult(MagicStatus.UNVERIFIED)
    }

    private val localCache = android.util.LruCache<String, MagicResult>(1500)

    fun getCachedLocal(id: Long, size: Long): MagicResult? = localCache.get("$id:$size")

    suspend fun inspectLocalUri(ctx: Context, uri: Uri, fileName: String, declaredMime: String): MagicResult =
        withContext(Dispatchers.IO) {
            quickFilenameCheck(fileName)?.let { return@withContext it }
            val buf = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    val arr = ByteArray(32)
                    val n = input.read(arr)
                    if (n > 0) arr.copyOf(n) else ByteArray(0)
                }
            }.getOrNull() ?: return@withContext MagicResult(MagicStatus.UNVERIFIED)
            inspectBytes(buf, fileName, declaredMime)
        }

    suspend fun inspectLocalFile(file: File, fileName: String, declaredMime: String): MagicResult =
        withContext(Dispatchers.IO) {
            if (!file.isFile) return@withContext quickFilenameCheck(fileName) ?: MagicResult(MagicStatus.UNVERIFIED)
            val buf = runCatching {
                file.inputStream().use { input ->
                    val arr = ByteArray(64)
                    val n = input.read(arr)
                    if (n > 0) arr.copyOf(n) else ByteArray(0)
                }
            }.getOrNull() ?: ByteArray(0)
            val bytesResult = inspectBytes(buf, fileName, declaredMime)
            if (bytesResult.status != MagicStatus.UNVERIFIED) return@withContext bytesResult
            quickFilenameCheck(fileName) ?: bytesResult
        }

    fun isDisguisedOrWrappedArchive(fileName: String, magic: MagicResult): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val claimsMedia = ext in mediaExt
        if (!claimsMedia && !isArchiveNameOrLabel(fileName, magic)) return false
        val isArchive = isArchiveNameOrLabel(fileName, magic)
        val multiExtArchive = Regex("\\.(?:zip|rar|7z|tar|gz)(?:\\.\\d{3})?\\.(?:mp4|mkv|avi|mov|jpg|jpeg|png|webp|dat)$", RegexOption.IGNORE_CASE)
            .containsMatchIn(fileName)
        return (claimsMedia && isArchive) || multiExtArchive || (claimsMedia && magic.status == MagicStatus.DISGUISED_FILE)
    }

    suspend fun inspectLocalCached(ctx: Context, id: Long, size: Long, uri: Uri, fileName: String, declaredMime: String): MagicResult {
        val key = "$id:$size"
        localCache.get(key)?.let { return it }
        val res = inspectLocalUri(ctx, uri, fileName, declaredMime)
        localCache.put(key, res)
        return res
    }
}
