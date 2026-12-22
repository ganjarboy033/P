package com.nexoracloud.app.util

fun humanSize(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> "%d KB".format(b shr 10)
    else -> "$b B"
}

fun mimeFromName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "gif" -> "image/gif"; "webp" -> "image/webp"; "heic" -> "image/heic"
    "mp4" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "mov" -> "video/quicktime"; "3gp" -> "video/3gpp"
    "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "wav" -> "audio/wav"; "ogg", "opus" -> "audio/ogg"; "flac" -> "audio/flac"
    "pdf" -> "application/pdf"; "zip" -> "application/zip"; "txt", "md", "log" -> "text/plain"; "json" -> "application/json"
    "html", "htm" -> "text/html"; "xml" -> "text/xml"; "csv" -> "text/csv"; "apk" -> "application/vnd.android.package-archive"
    "kt", "java", "js", "ts", "py", "c", "cpp", "h", "css", "sh", "yml", "yaml", "toml", "gradle" -> "text/plain"
    else -> "application/octet-stream"
}

/** Kategori untuk analitik penyimpanan (memperhatikan magic bytes arsip). */
fun categoryOf(
    mime: String,
    name: String,
    magic: com.nexoracloud.app.data.MagicResult? = null,
): String {
    if (com.nexoracloud.app.data.MagicBytesInspector.isArchiveNameOrLabel(name, magic)) {
        return "Arsip"
    }
    if (magic?.status == com.nexoracloud.app.data.MagicStatus.VERIFIED_DOCUMENT) {
        return "Dokumen"
    }
    val m = mime.ifEmpty { mimeFromName(name) }
    return when {
        m.startsWith("image/") -> "Foto"
        m.startsWith("video/") -> "Video"
        m.startsWith("audio/") -> "Audio"
        m == "application/pdf" || m.startsWith("text/") || m.contains("document") || m.contains("sheet") || m.contains("presentation") -> "Dokumen"
        m.contains("zip") || m.contains("rar") || m.contains("7z") || m.contains("tar") -> "Arsip"
        else -> "Lainnya"
    }
}
