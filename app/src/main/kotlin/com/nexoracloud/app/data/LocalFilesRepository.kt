package com.nexoracloud.app.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalStorageStats(
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
)

data class LocalDeviceFile(
    val id: Long,
    val uri: Uri,
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val bucket: String,
    val relativePath: String,
    val category: String,
)

object LocalFilesRepository {
    val Categories = listOf(
        "Semua",
        "Pictures",
        "DCIM",
        "Downloads",
        "Movies",
        "Music",
        "Documents",
        "Screenshots",
    )

    fun deviceStats(): LocalStorageStats {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes
        val free = stat.availableBytes
        return LocalStorageStats(totalBytes = total, freeBytes = free, usedBytes = (total - free).coerceAtLeast(0L))
    }

    suspend fun loadFiles(ctx: Context): List<LocalDeviceFile> = withContext(Dispatchers.IO) {
        val out = ArrayList<LocalDeviceFile>()
        val relCol = if (Build.VERSION.SDK_INT >= 29) MediaStore.Files.FileColumns.RELATIVE_PATH else MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            relCol,
        )
        runCatching {
            ctx.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                "${MediaStore.Files.FileColumns.SIZE} > 0",
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC",
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val iMime = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                val iSize = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val iDate = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val iType = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val iBucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val iRel = c.getColumnIndex(relCol)
                while (c.moveToNext() && out.size < 1200) {
                    val id = c.getLong(iId)
                    val name = c.getString(iName) ?: "file_$id"
                    val mime = c.getString(iMime)?.takeIf { it.isNotBlank() } ?: mimeFromName(name)
                    val type = c.getInt(iType)
                    val base = when (type) {
                        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                        else -> MediaStore.Files.getContentUri("external")
                    }
                    val bucket = c.getString(iBucket).orEmpty()
                    val rel = if (iRel >= 0) c.getString(iRel).orEmpty() else bucket
                    val cat = classify(rel, bucket, mime)
                    out += LocalDeviceFile(
                        id = id,
                        uri = ContentUris.withAppendedId(base, id),
                        name = name,
                        mime = mime,
                        sizeBytes = c.getLong(iSize),
                        dateMs = c.getLong(iDate) * 1000L,
                        bucket = bucket.ifEmpty { cat },
                        relativePath = rel,
                        category = cat,
                    )
                }
            }
        }
        out
    }

    private fun classify(rel: String, bucket: String, mime: String): String {
        val path = "$rel/$bucket".lowercase()
        return when {
            "screenshot" in path -> "Screenshots"
            "dcim" in path || "camera" in path -> "DCIM"
            "download" in path -> "Downloads"
            "picture" in path || mime.startsWith("image/") -> "Pictures"
            "movie" in path || mime.startsWith("video/") -> "Movies"
            "music" in path || mime.startsWith("audio/") -> "Music"
            "document" in path || mime.startsWith("text/") || mime == "application/pdf" -> "Documents"
            else -> "Documents"
        }
    }
}
