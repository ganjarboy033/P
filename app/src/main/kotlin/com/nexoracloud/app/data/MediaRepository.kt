package com.nexoracloud.app.data

import android.Manifest
import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val mime: String,
    val dateMs: Long,
    val size: Long,
    val isVideo: Boolean,
    val bucket: String,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
)

fun mediaPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

fun hasMediaAccess(ctx: Context): Boolean {
    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 33 ->
            (granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO)) ||
                (Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

object MediaRepository {
    /** Membaca foto & video perangkat dari MediaStore (urut terbaru). */
    suspend fun load(ctx: Context): List<MediaItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<MediaItem>()
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.VideoColumns.DURATION,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
        )
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)"
        val args = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
        )
        runCatching {
            ctx.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection, selection, args,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC",
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val iMime = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                val iDate = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val iSize = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val iType = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val iBucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val iDur = c.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
                val iWidth = c.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                val iHeight = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val video = c.getInt(iType) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                    val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    out += MediaItem(
                        id = id,
                        uri = ContentUris.withAppendedId(base, id),
                        name = c.getString(iName) ?: "media_$id",
                        mime = c.getString(iMime) ?: "",
                        dateMs = c.getLong(iDate) * 1000L,
                        size = c.getLong(iSize),
                        isVideo = video,
                        bucket = c.getString(iBucket) ?: "Lainnya",
                        durationMs = if (video && iDur >= 0) c.getLong(iDur).coerceAtLeast(0L) else 0L,
                        width = if (iWidth >= 0) c.getInt(iWidth).coerceAtLeast(0) else 0,
                        height = if (iHeight >= 0) c.getInt(iHeight).coerceAtLeast(0) else 0,
                    )
                }
            }
        }
        out
    }
}

class NexoraViewModel(app: Application) : AndroidViewModel(app) {
    var media by mutableStateOf<List<MediaItem>>(emptyList()); private set
    var loading by mutableStateOf(false); private set

    fun refresh() {
        viewModelScope.launch {
            loading = true
            val loaded = MediaRepository.load(getApplication())
            media = loaded
            loading = false
            withContext(Dispatchers.IO) {
                val magicMap = loaded.mapNotNull { m ->
                    MagicBytesInspector.getCachedLocal(m.id, m.size)?.let { m.id to it }
                }.toMap()
                runCatching { com.nexoracloud.app.Graph.indexDb.upsertLocalItems(loaded, magicMap) }
            }
        }
    }

    fun removeLocalIds(ids: Set<Long>) {
        if (ids.isEmpty()) return
        media = media.filterNot { it.id in ids }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                com.nexoracloud.app.Graph.indexDb.removeItems(
                    ids.map { com.nexoracloud.app.data.index.NexoraIndexDb.localItemKey(it) },
                )
            }
        }
    }
}

object ThumbCache {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun get(key: String): Bitmap? = cache.get(key)
    fun clear() = cache.evictAll()

    @Suppress("DEPRECATION")
    suspend fun load(ctx: Context, item: MediaItem, px: Int): Bitmap? {
        val key = "${item.id}:$px"
        cache.get(key)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            val settings = runCatching { SettingsStore(ctx.applicationContext) }.getOrNull()
            val crisp = com.nexoracloud.app.util.ImageQualityManager.crispGridThumbs(settings)
            val autoRotate = com.nexoracloud.app.util.ImageQualityManager.exifAutoRotate(settings)
            val thumb = runCatching {
                if (Build.VERSION.SDK_INT >= 29) {
                    ctx.contentResolver.loadThumbnail(item.uri, Size(px, px), null)
                } else if (item.isVideo) {
                    MediaStore.Video.Thumbnails.getThumbnail(ctx.contentResolver, item.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
                } else {
                    MediaStore.Images.Thumbnails.getThumbnail(ctx.contentResolver, item.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
                }
            }.getOrNull()
            val tooSmall = !item.isVideo && thumb != null &&
                kotlin.math.max(thumb.width, thumb.height) < (px * 0.65f).toInt() &&
                (item.width <= 0 || kotlin.math.max(item.width, item.height) >= px)
            if (!item.isVideo && (thumb == null || (crisp && tooSmall))) {
                com.nexoracloud.app.util.ImageQualityManager.decodeUriThumbFallback(ctx, item.uri, px, autoRotate) ?: thumb
            } else {
                thumb
            }
        }
        if (bmp != null) cache.put(key, bmp)
        return bmp
    }
}
