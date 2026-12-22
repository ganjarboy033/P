package com.nexoracloud.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.FilterQuality
import androidx.exifinterface.media.ExifInterface
import com.nexoracloud.app.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PhotoQualityMode(
    val id: String,
    val label: String,
    val shortLabel: String,
    val maxLongEdgePx: Int,
    val hint: String,
) {
    SAVER(
        id = "saver",
        label = "Hemat RAM & Kuota",
        shortLabel = "Hemat",
        maxLongEdgePx = 1280,
        hint = "Batas 1280px, sangat ringan untuk RAM kecil & hemat kuota cloud",
    ),
    STANDARD(
        id = "standard",
        label = "Mode Standar",
        shortLabel = "Standar",
        maxLongEdgePx = 2048,
        hint = "Batas 2048px, seimbang antara kecepatan buka & ketajaman layar",
    ),
    SHARP(
        id = "sharp",
        label = "Mode Jernih (HD)",
        shortLabel = "Jernih",
        maxLongEdgePx = 4096,
        hint = "Hingga 4096px (4K), tajam maksimal saat di-zoom & aman anti-OOM",
    ),
    ORIGINAL(
        id = "original",
        label = "Original (Asli)",
        shortLabel = "Asli",
        maxLongEdgePx = 0,
        hint = "Decode penuh sesuai berkas asli (dibatasi aman GPU/memori perangkat)",
    ),
    ;

    companion object {
        fun fromId(id: String?): PhotoQualityMode =
            entries.firstOrNull { it.id == id } ?: SHARP
    }
}

data class DecodedPhoto(
    val bitmap: Bitmap,
    val decodedWidth: Int,
    val decodedHeight: Int,
    val origWidth: Int,
    val origHeight: Int,
    val mode: PhotoQualityMode,
    val isFallbackThumb: Boolean = false,
) {
    val label: String
        get() = if (isFallbackThumb) "Thumb ${origWidth}×${origHeight}" else "${origWidth}×${origHeight} • ${mode.shortLabel}"
}

object ImageQualityManager {
    private const val SAFE_ORIGINAL_CAP_PX = 6144
    private const val MAX_PIXEL_BUDGET = 24_000_000L // ~96 MB ARGB_8888 max aman untuk Canvas/Compose
    private const val SCREENSHOT_MIN_SHORT_EDGE = 1080

    private val fullCache = object : LruCache<String, DecodedPhoto>(
        ((Runtime.getRuntime().maxMemory() / 1024L) / 5L).toInt().coerceAtLeast(16 * 1024),
    ) {
        override fun sizeOf(key: String, value: DecodedPhoto): Int =
            (value.bitmap.byteCount / 1024).coerceAtLeast(1)
    }

    fun clearCache() = fullCache.evictAll()

    fun getCached(key: String): DecodedPhoto? = fullCache.get(key)

    fun currentMode(settings: SettingsStore?): PhotoQualityMode =
        PhotoQualityMode.fromId(settings?.str(SettingsStore.KEY_PHOTO_QUALITY_MODE, PhotoQualityMode.SHARP.id))

    fun exifAutoRotate(settings: SettingsStore?): Boolean =
        settings?.bool(SettingsStore.KEY_PHOTO_EXIF_AUTO_ROTATE, true) ?: true

    fun highFilterQuality(settings: SettingsStore?): Boolean =
        settings?.bool(SettingsStore.KEY_PHOTO_HIGH_FILTER_QUALITY, true) ?: true

    fun filterQuality(settings: SettingsStore?): FilterQuality =
        if (highFilterQuality(settings)) FilterQuality.High else FilterQuality.Medium

    fun crispGridThumbs(settings: SettingsStore?): Boolean =
        settings?.bool(SettingsStore.KEY_PHOTO_CRISP_GRID_THUMBS, false) ?: false

    fun zoomUpgradeFull(settings: SettingsStore?): Boolean =
        settings?.bool(SettingsStore.KEY_PHOTO_ZOOM_UPGRADE_FULL, true) ?: true

    fun cloudFullAuto(settings: SettingsStore?): Boolean =
        settings?.bool(SettingsStore.KEY_PHOTO_CLOUD_FULL_AUTO, true) ?: true

    fun showResBadge(settings: SettingsStore?): Boolean =
        settings?.bool(SettingsStore.KEY_PHOTO_SHOW_RES_BADGE, true) ?: true

    /** Hitung ukuran target proporsional tanpa merusak tangkapan layar/foto panjang (fix bug ||). */
    private fun computeTargetSize(origW: Int, origH: Int, mode: PhotoQualityMode): Pair<Int, Int> {
        if (origW <= 0 || origH <= 0) return origW to origH
        val maxEdge = if (mode == PhotoQualityMode.ORIGINAL) SAFE_ORIGINAL_CAP_PX else mode.maxLongEdgePx
        val longEdge = max(origW, origH)
        val shortEdge = min(origW, origH)

        var targetW = origW
        var targetH = origH

        // Untuk tangkapan layar memanjang / panorama (rasio ekstrem), jangan hancurkan sisi pendek < 1080px
        val isExtremeAspect = shortEdge > 0 && longEdge.toFloat() / shortEdge.toFloat() >= 2.6f
        val effectiveCap = if (isExtremeAspect && mode != PhotoQualityMode.SAVER) {
            max(maxEdge, min(SAFE_ORIGINAL_CAP_PX, (SCREENSHOT_MIN_SHORT_EDGE * longEdge.toFloat() / shortEdge.toFloat()).roundToInt()))
        } else {
            maxEdge
        }

        if (longEdge > effectiveCap) {
            val ratio = effectiveCap.toFloat() / longEdge.toFloat()
            targetW = (origW * ratio).roundToInt().coerceAtLeast(1)
            targetH = (origH * ratio).roundToInt().coerceAtLeast(1)
        }

        // Batas keamanan piksel total agar tidak crash OOM pada foto 108MP+
        val totalPx = targetW.toLong() * targetH.toLong()
        if (totalPx > MAX_PIXEL_BUDGET) {
            val scale = kotlin.math.sqrt(MAX_PIXEL_BUDGET.toDouble() / totalPx.toDouble())
            targetW = (targetW * scale).toInt().coerceAtLeast(1)
            targetH = (targetH * scale).toInt().coerceAtLeast(1)
        }
        return targetW to targetH
    }

    private fun computeSampleSize(origW: Int, origH: Int, targetW: Int, targetH: Int): Int {
        var sample = 1
        while (origW / (sample * 2) >= targetW && origH / (sample * 2) >= targetH) {
            sample *= 2
        }
        return sample
    }

    private fun applyExifRotation(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return src
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            if (rotated != src) src.recycle()
            rotated
        }.getOrDefault(src)
    }

    suspend fun decodeUriSharp(
        ctx: Context,
        uri: Uri,
        mode: PhotoQualityMode,
        autoRotate: Boolean = true,
        cacheKey: String? = null,
    ): DecodedPhoto? = withContext(Dispatchers.IO) {
        val fullKey = cacheKey?.let { "$it:${mode.id}:rot=$autoRotate" }
        if (fullKey != null) {
            fullCache.get(fullKey)?.let { return@withContext it }
        }
        val decoded = runCatching {
            if (Build.VERSION.SDK_INT >= 28) {
                var origW = 0
                var origH = 0
                val source = ImageDecoder.createSource(ctx.contentResolver, uri)
                val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    // ALLOCATOR_SOFTWARE agar selalu aman di Compose ImageBitmap & FilterQuality.High + zoom
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    origW = info.size.width
                    origH = info.size.height
                    val (tw, th) = computeTargetSize(origW, origH, mode)
                    if (tw > 0 && th > 0 && (tw < origW || th < origH)) {
                        decoder.setTargetSize(tw, th)
                    }
                }
                DecodedPhoto(
                    bitmap = bmp,
                    decodedWidth = bmp.width,
                    decodedHeight = bmp.height,
                    origWidth = origW.takeIf { it > 0 } ?: bmp.width,
                    origHeight = origH.takeIf { it > 0 } ?: bmp.height,
                    mode = mode,
                )
            } else {
                decodeStreamFallback(
                    openStream = { ctx.contentResolver.openInputStream(uri) },
                    mode = mode,
                    autoRotate = autoRotate,
                )
            }
        }.getOrNull() ?: runCatching {
            // Fallback kedua bila format/header unik ditolak ImageDecoder
            decodeStreamFallback(
                openStream = { ctx.contentResolver.openInputStream(uri) },
                mode = mode,
                autoRotate = autoRotate,
            )
        }.getOrNull()

        if (decoded != null && fullKey != null) {
            fullCache.put(fullKey, decoded)
        }
        decoded
    }

    suspend fun decodeFileSharp(
        file: File,
        mode: PhotoQualityMode,
        autoRotate: Boolean = true,
        cacheKey: String? = null,
    ): DecodedPhoto? = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() <= 0L) return@withContext null
        val fullKey = cacheKey?.let { "$it:${file.length()}:${mode.id}:rot=$autoRotate" }
        if (fullKey != null) {
            fullCache.get(fullKey)?.let { return@withContext it }
        }
        val decoded = runCatching {
            if (Build.VERSION.SDK_INT >= 28) {
                var origW = 0
                var origH = 0
                val source = ImageDecoder.createSource(file)
                val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    origW = info.size.width
                    origH = info.size.height
                    val (tw, th) = computeTargetSize(origW, origH, mode)
                    if (tw > 0 && th > 0 && (tw < origW || th < origH)) {
                        decoder.setTargetSize(tw, th)
                    }
                }
                DecodedPhoto(
                    bitmap = bmp,
                    decodedWidth = bmp.width,
                    decodedHeight = bmp.height,
                    origWidth = origW.takeIf { it > 0 } ?: bmp.width,
                    origHeight = origH.takeIf { it > 0 } ?: bmp.height,
                    mode = mode,
                )
            } else {
                decodeFileFallback(file, mode, autoRotate)
            }
        }.getOrNull() ?: runCatching {
            decodeFileFallback(file, mode, autoRotate)
        }.getOrNull()

        if (decoded != null && fullKey != null) {
            fullCache.put(fullKey, decoded)
        }
        decoded
    }

    fun decodeBytesWithExif(
        bytes: ByteArray,
        maxEdgePx: Int,
        autoRotate: Boolean = true,
    ): Bitmap? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val ow = bounds.outWidth
            val oh = bounds.outHeight
            if (ow <= 0 || oh <= 0) return@runCatching null
            var sample = 1
            while (ow / (sample * 2) >= maxEdgePx && oh / (sample * 2) >= maxEdgePx) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            ) ?: return@runCatching null
            if (!autoRotate) return@runCatching bmp
            val orient = runCatching {
                ExifInterface(bytes.inputStream()).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            applyExifRotation(bmp, orient)
        }.getOrNull()
    }

    private fun decodeFileFallback(file: File, mode: PhotoQualityMode, autoRotate: Boolean): DecodedPhoto? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val ow = bounds.outWidth
        val oh = bounds.outHeight
        if (ow <= 0 || oh <= 0) return null
        val (tw, th) = computeTargetSize(ow, oh, mode)
        val sample = computeSampleSize(ow, oh, tw, th)
        val raw = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: return null
        val bmp = if (autoRotate) {
            val orient = runCatching {
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            applyExifRotation(raw, orient)
        } else raw
        return DecodedPhoto(bmp, bmp.width, bmp.height, ow, oh, mode)
    }

    private fun decodeStreamFallback(
        openStream: () -> InputStream?,
        mode: PhotoQualityMode,
        autoRotate: Boolean,
    ): DecodedPhoto? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        val ow = bounds.outWidth
        val oh = bounds.outHeight
        if (ow <= 0 || oh <= 0) return null
        val (tw, th) = computeTargetSize(ow, oh, mode)
        val sample = computeSampleSize(ow, oh, tw, th)
        val raw = openStream()?.use {
            BitmapFactory.decodeStream(
                it,
                null,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        } ?: return null
        val bmp = if (autoRotate) {
            val orient = openStream()?.use {
                runCatching {
                    ExifInterface(it).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
            applyExifRotation(raw, orient)
        } else raw
        return DecodedPhoto(bmp, bmp.width, bmp.height, ow, oh, mode)
    }

    /** Decode thumbnail tajam dari Uri saat loadThumbnail Android terlalu kecil. */
    fun decodeUriThumbFallback(ctx: Context, uri: Uri, px: Int, autoRotate: Boolean = true): Bitmap? {
        return runCatching {
            val targetPx = px.coerceIn(180, 1080)
            if (Build.VERSION.SDK_INT >= 28) {
                val src = ImageDecoder.createSource(ctx.contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val ow = info.size.width
                    val oh = info.size.height
                    val longEdge = max(ow, oh)
                    if (longEdge > targetPx && ow > 0 && oh > 0) {
                        val r = targetPx.toFloat() / longEdge.toFloat()
                        decoder.setTargetSize((ow * r).roundToInt().coerceAtLeast(1), (oh * r).roundToInt().coerceAtLeast(1))
                    }
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val ow = bounds.outWidth
                val oh = bounds.outHeight
                if (ow <= 0 || oh <= 0) return@runCatching null
                var sample = 1
                while (ow / (sample * 2) >= targetPx && oh / (sample * 2) >= targetPx) sample *= 2
                val raw = ctx.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    })
                } ?: return@runCatching null
                if (!autoRotate) raw
                else {
                    val orient = ctx.contentResolver.openInputStream(uri)?.use {
                        runCatching {
                            ExifInterface(it).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL,
                            )
                        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                    } ?: ExifInterface.ORIENTATION_NORMAL
                    applyExifRotation(raw, orient)
                }
            }
        }.getOrNull()
    }
}
