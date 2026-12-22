package com.nexoracloud.app.data.index

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.location.Geocoder
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.hasMediaAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt

data class SmartIndexProgress(
    val running: Boolean = false,
    val paused: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val currentLabel: String = "",
)

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { res -> if (cont.isActive) cont.resume(res) }
    addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
    addOnCanceledListener { if (cont.isActive) cont.cancel() }
}

object SmartGalleryIndexer {
    private const val WORK_NAME = "nexora_smart_gallery_ai_indexer"
    private val _progress = MutableStateFlow(SmartIndexProgress())
    val progress: StateFlow<SmartIndexProgress> = _progress.asStateFlow()

    fun schedule(ctx: Context, settings: SettingsStore, immediate: Boolean = false) {
        if (!settings.featureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING)) {
            WorkManager.getInstance(ctx).cancelUniqueWork(WORK_NAME)
            _progress.value = _progress.value.copy(running = false, paused = true, currentLabel = "Dijeda")
            return
        }
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(!immediate)
            .build()
        val req = OneTimeWorkRequestBuilder<SmartGalleryWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            WORK_NAME,
            if (immediate) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            req,
        )
    }

    suspend fun runPass(ctx: Context, maxItemsPerRun: Int = 90) = withContext(Dispatchers.IO) {
        val db = Graph.indexDb
        if (!FeatureSwitches.smartGalleryAiIndexing) {
            _progress.value = _progress.value.copy(running = false, paused = true)
            return@withContext
        }

        // 1. Reverse-geocode file Telegram dengan koordinat -latlng[...]- yang belum punya kota
        val pendingGeo = runCatching { db.getItemsWithCoordinatesPendingGeocode(limit = 40) }.getOrDefault(emptyList())
        pendingGeo.forEach { rec ->
            if (!FeatureSwitches.smartGalleryAiIndexing) return@withContext
            val lat = rec.lat
            val lng = rec.lng
            if (lat != null && lng != null) {
                val (city, district) = reverseGeocode(ctx, lat, lng)
                if (city.isNotBlank() || district.isNotBlank()) {
                    db.updateAiEnrichment(rec.itemKey, emptyList(), city, district, lat, lng)
                }
            }
        }

        // 2. Kumpulkan foto lokal & cloud cache yang belum di-indeks AI
        val localItems = if (hasMediaAccess(ctx)) runCatching { MediaRepository.load(ctx) }.getOrDefault(emptyList()) else emptyList()
        if (localItems.isNotEmpty()) {
            runCatching { db.upsertLocalItems(localItems) }
        }
        val unindexedLocal = localItems.filter { !it.isVideo && !db.isAiIndexed(NexoraIndexDb.localItemKey(it.id)) }
            .take(maxItemsPerRun)

        val cachedCloudCandidates = buildList {
            GallerySource.entries.filter { it != GallerySource.LOCAL }.forEach { src ->
                CloudGalleryStore.stateOf(src).items.forEach { ci ->
                    if (!ci.isVideo && !ci.isAudio && !ci.isDocument) {
                        val file = CloudGalleryStore.offlineCacheFile(ctx, ci).takeIf { it.isFile && it.length() > 0L }
                            ?: ci.localPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile && it.length() > 0L }
                        if (file != null && !db.isAiIndexed(NexoraIndexDb.cloudItemKey(src, ci.id))) {
                            add(ci to file)
                        }
                    }
                }
            }
        }.take(maxItemsPerRun / 2)

        val totalTodo = unindexedLocal.size + cachedCloudCandidates.size
        if (totalTodo == 0) {
            _progress.value = SmartIndexProgress(running = false, paused = false, processed = 0, total = 0, currentLabel = "Semua foto sudah terindeks")
            return@withContext
        }

        val labeler = ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(0.65f).build(),
        )
        val faceDetector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .build(),
        )
        val faceDir = File(ctx.filesDir, "smart_faces").apply { mkdirs() }
        val clusters = db.getFaceClusters().toMutableList()
        var done = 0

        try {
            for (m in unindexedLocal) {
                if (!FeatureSwitches.smartGalleryAiIndexing) {
                    _progress.value = SmartIndexProgress(running = false, paused = true, processed = done, total = totalTodo, currentLabel = "Dijeda")
                    return@withContext
                }
                val itemKey = NexoraIndexDb.localItemKey(m.id)
                _progress.value = SmartIndexProgress(running = true, paused = false, processed = done, total = totalTodo, currentLabel = m.name)
                runCatching {
                    val gps = readLocalExifLatLng(ctx, m.uri)
                    val (city, district) = if (gps != null) reverseGeocode(ctx, gps.first, gps.second) else ("" to "")
                    val bmp = decodeScaledLocalBitmap(ctx, m, 640)
                    if (bmp != null) {
                        try {
                            analyzeBitmap(bmp, itemKey, gps, city, district, labeler, faceDetector, faceDir, clusters)
                        } finally {
                            if (!bmp.isRecycled) bmp.recycle()
                        }
                    } else {
                        if (city.isNotBlank()) db.updateAiEnrichment(itemKey, emptyList(), city, district, gps?.first, gps?.second)
                        else db.markAiIndexed(itemKey)
                    }
                }.onFailure {
                    db.markAiIndexed(itemKey)
                }
                done++
            }

            for ((ci, file) in cachedCloudCandidates) {
                if (!FeatureSwitches.smartGalleryAiIndexing) {
                    _progress.value = SmartIndexProgress(running = false, paused = true, processed = done, total = totalTodo, currentLabel = "Dijeda")
                    return@withContext
                }
                val itemKey = NexoraIndexDb.cloudItemKey(ci.source, ci.id)
                _progress.value = SmartIndexProgress(running = true, paused = false, processed = done, total = totalTodo, currentLabel = ci.name)
                runCatching {
                    val lat = ci.lat
                    val lng = ci.lng
                    val (city, district) = if (lat != null && lng != null) reverseGeocode(ctx, lat, lng) else ("" to "")
                    val bmp = decodeScaledFileBitmap(file, 640)
                    if (bmp != null) {
                        try {
                            analyzeBitmap(bmp, itemKey, lat?.let { l1 -> lng?.let { l2 -> l1 to l2 } }, city, district, labeler, faceDetector, faceDir, clusters)
                        } finally {
                            if (!bmp.isRecycled) bmp.recycle()
                        }
                    } else {
                        db.markAiIndexed(itemKey)
                    }
                }.onFailure {
                    db.markAiIndexed(itemKey)
                }
                done++
            }
        } finally {
            runCatching { labeler.close() }
            runCatching { faceDetector.close() }
        }

        _progress.value = SmartIndexProgress(running = false, paused = false, processed = done, total = totalTodo, currentLabel = "Selesai ($done foto)")
    }

    private suspend fun analyzeBitmap(
        bmp: Bitmap,
        itemKey: String,
        gps: Pair<Double, Double>?,
        city: String,
        district: String,
        labeler: com.google.mlkit.vision.label.ImageLabeler,
        faceDetector: com.google.mlkit.vision.face.FaceDetector,
        faceDir: File,
        clusters: MutableList<FaceClusterRecord>,
    ) {
        val db = Graph.indexDb
        val input = InputImage.fromBitmap(bmp, 0)
        val labels = runCatching { labeler.process(input).awaitTask() }.getOrDefault(emptyList())
        val translatedTags = labels
            .filter { it.confidence >= 0.65f }
            .take(8)
            .map { lbl ->
                val (enKey, terms, _) = BilingualLabelDictionary.translate(lbl.text)
                Triple(enKey, terms, lbl.confidence)
            }
        db.updateAiEnrichment(itemKey, translatedTags, city, district, gps?.first, gps?.second)

        val faces = runCatching { faceDetector.process(input).awaitTask() }.getOrDefault(emptyList())
        faces.take(6).forEachIndexed { idx, face ->
            if (face.boundingBox.width() < 24 || face.boundingBox.height() < 24) return@forEachIndexed
            val vec = extractFaceSignature(bmp, face)
            val matched = findBestCluster(clusters, vec)
            val clusterId = matched?.clusterId ?: "face_${UUID.randomUUID().toString().take(8)}"
            val defaultName = matched?.displayName ?: "Orang #${clusters.size + 1}"
            val avatarFile = File(faceDir, "$clusterId.jpg")
            if (!avatarFile.isFile) {
                saveCroppedFaceAvatar(bmp, face.boundingBox, avatarFile)
            }
            val bounds = "${face.boundingBox.left},${face.boundingBox.top},${face.boundingBox.right},${face.boundingBox.bottom}"
            db.upsertFaceDetection(
                itemKey = itemKey,
                clusterId = clusterId,
                defaultName = defaultName,
                avatarPath = avatarFile.absolutePath,
                featureVec = vec,
                boundsJson = bounds,
            )
            if (matched == null) {
                clusters += FaceClusterRecord(
                    clusterId = clusterId,
                    displayName = defaultName,
                    avatarPath = avatarFile.absolutePath,
                    featureVec = vec,
                    sampleCount = 1,
                    itemKeys = listOf(itemKey),
                )
            }
            if (idx >= 5) return@forEachIndexed
        }
    }

    private fun findBestCluster(clusters: List<FaceClusterRecord>, vec: FloatArray): FaceClusterRecord? {
        var best: FaceClusterRecord? = null
        var bestSim = 0.87f
        for (c in clusters) {
            if (c.featureVec.size != vec.size) continue
            val sim = cosineSimilarity(c.featureVec, vec)
            if (sim >= bestSim) {
                bestSim = sim
                best = c
            }
        }
        return best
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na * nb)
        return if (denom > 1e-6f) dot / denom else 0f
    }

    /** Vektor fitur ringan berbasis proporsi landmark wajah ML Kit + gradien luminans 3x3 patch wajah. */
    private fun extractFaceSignature(bmp: Bitmap, face: Face): FloatArray {
        val box = face.boundingBox
        val bw = box.width().toFloat().coerceAtLeast(1f)
        val bh = box.height().toFloat().coerceAtLeast(1f)
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position

        val vec = FloatArray(14)
        vec[0] = (bw / bh).coerceIn(0.4f, 1.8f)
        vec[1] = if (leftEye != null && rightEye != null) (rightEye.x - leftEye.x) / bw else 0.35f
        vec[2] = if (leftEye != null && nose != null) (nose.y - leftEye.y) / bh else 0.25f
        vec[3] = if (mouthLeft != null && mouthRight != null) (mouthRight.x - mouthLeft.x) / bw else 0.36f
        vec[4] = if (nose != null && mouthLeft != null) (mouthLeft.y - nose.y) / bh else 0.2f

        val grid = ThumbnailUtils.extractThumbnail(
            cropSafe(bmp, box),
            3,
            3,
            ThumbnailUtils.OPTIONS_RECYCLE_INPUT,
        )
        if (grid != null) {
            var idx = 5
            for (y in 0 until 3) {
                for (x in 0 until 3) {
                    val p = grid.getPixel(x, y)
                    val lum = (((p shr 16) and 0xFF) * 0.299f + ((p shr 8) and 0xFF) * 0.587f + (p and 0xFF) * 0.114f) / 255f
                    vec[idx++] = lum
                }
            }
            if (!grid.isRecycled) grid.recycle()
        }
        val norm = sqrt(vec.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f)
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    private fun cropSafe(bmp: Bitmap, box: Rect): Bitmap {
        val l = box.left.coerceIn(0, (bmp.width - 1).coerceAtLeast(0))
        val t = box.top.coerceIn(0, (bmp.height - 1).coerceAtLeast(0))
        val r = box.right.coerceIn(l + 1, bmp.width)
        val b = box.bottom.coerceIn(t + 1, bmp.height)
        return Bitmap.createBitmap(bmp, l, t, (r - l).coerceAtLeast(1), (b - t).coerceAtLeast(1))
    }

    private fun saveCroppedFaceAvatar(bmp: Bitmap, box: Rect, dest: File) {
        runCatching {
            val padX = (box.width() * 0.2f).toInt()
            val padY = (box.height() * 0.2f).toInt()
            val expanded = Rect(box.left - padX, box.top - padY, box.right + padX, box.bottom + padY)
            val cropped = cropSafe(bmp, expanded)
            val scaled = Bitmap.createScaledBitmap(cropped, 160, 160, true)
            if (scaled !== cropped && !cropped.isRecycled) cropped.recycle()
            FileOutputStream(dest).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 86, out) }
            if (!scaled.isRecycled) scaled.recycle()
        }
    }

    private fun decodeScaledLocalBitmap(ctx: Context, item: MediaItem, maxPx: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { ctx.contentResolver.loadThumbnail(item.uri, Size(maxPx, maxPx), null) }.getOrNull()
        } else null
            ?: ctx.contentResolver.openInputStream(item.uri)?.use { stream ->
                val raw = stream.readBytes()
                decodeScaledByteArray(raw, maxPx)
            }
    }.getOrNull()

    private fun decodeScaledFileBitmap(file: File, maxPx: Int): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var s = 1
        while (opts.outWidth / (s * 2) >= maxPx || opts.outHeight / (s * 2) >= maxPx) s *= 2
        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()

    private fun decodeScaledByteArray(bytes: ByteArray, maxPx: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        var s = 1
        while (opts.outWidth / (s * 2) >= maxPx || opts.outHeight / (s * 2) >= maxPx) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun readLocalExifLatLng(ctx: Context, uri: Uri): Pair<Double, Double>? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            exif.latLong?.let { it[0] to it[1] }
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun reverseGeocode(ctx: Context, lat: Double, lng: Double): Pair<String, String> = runCatching {
        if (!Geocoder.isPresent()) return@runCatching "" to ""
        val geo = Geocoder(ctx, Locale("id", "ID"))
        val list = geo.getFromLocation(lat, lng, 1)
        val addr = list?.firstOrNull() ?: return@runCatching "" to ""
        val city = (addr.locality ?: addr.subAdminArea ?: addr.adminArea).orEmpty()
        val dist = (addr.subLocality ?: "").orEmpty()
        city to dist
    }.getOrDefault("" to "")
}
