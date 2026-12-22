package com.nexoracloud.app.transfer

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DebugCategory
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class TurboConfig(
    val enabled: Boolean = true,
    val connections: Int = 6,
    val bufferKb: Int = 256,
    val minSizeKb: Int = 2048,
    val fastSmallBatch: Boolean = true,
    val singlePassProbe: Boolean = true,
    val workStealing: Boolean = true,
    val resumeNxpart: Boolean = true,
    val autoFallback429: Boolean = true,
    val verifyIntegrity: Boolean = true,
    val preflightStatfs: Boolean = true,
    val wifiOnly: Boolean = false,
) {
    val bufferBytes: Int get() = bufferKb.coerceIn(64, 512) * 1024
    val minSizeBytes: Long get() = minSizeKb.coerceIn(256, 16384) * 1024L

    companion object {
        fun fromSettings(s: SettingsStore): TurboConfig = TurboConfig(
            enabled = s.bool(SettingsStore.KEY_TURBO_ENABLED, true),
            connections = s.int(SettingsStore.KEY_TURBO_CONNECTIONS, 6).coerceIn(2, 8),
            bufferKb = s.int(SettingsStore.KEY_TURBO_BUFFER_KB, 256).let { if (it in listOf(64, 128, 256, 512)) it else 256 },
            minSizeKb = s.int(SettingsStore.KEY_TURBO_MIN_SIZE_KB, 2048).let {
                if (it in listOf(512, 1024, 2048, 5120, 10240, 14336)) it else 2048
            },
            fastSmallBatch = s.bool(SettingsStore.KEY_TURBO_FAST_SMALL_BATCH, true),
            singlePassProbe = s.bool(SettingsStore.KEY_TURBO_SINGLE_PASS_PROBE, true),
            workStealing = s.bool(SettingsStore.KEY_TURBO_WORK_STEALING, true),
            resumeNxpart = s.bool(SettingsStore.KEY_TURBO_RESUME_NXPART, true),
            autoFallback429 = s.bool(SettingsStore.KEY_TURBO_AUTO_FALLBACK_429, true),
            verifyIntegrity = s.bool(SettingsStore.KEY_TURBO_VERIFY_INTEGRITY, true),
            preflightStatfs = s.bool(SettingsStore.KEY_TURBO_PREFLIGHT_STATFS, true),
            wifiOnly = s.bool(SettingsStore.KEY_TURBO_WIFI_ONLY, false),
        )
    }
}

data class TurboTelemetry(
    val modeLabel: String,
    val activePaths: Int,
    val segments: List<Float> = emptyList(),
)

/**
 * Mesin Unduhan Dual-Lane Zero-RAM Buffer untuk seluruh cloud HTTP/HTTPS:
 * - Lane 1 (File Kecil < ambang batas): Fast Batch Lane lewat HTTP/2 Keep-Alive Pool hangat tanpa extra HEAD.
 * - Lane 2 (File Sedang–Besar >= ambang batas): Single-Pass Range Probe + Multi-Koneksi Paralel
 *   RandomAccessFile + Dynamic Work-Stealing (ala IDM) + Resume .nxpart + Auto-Fallback anti-429 + Verifikasi ETag/Ukuran.
 */
object TurboDownloadEngine {
    private const val MIN_STEAL_BYTES = 512L * 1024L
    private val emptyBody: RequestBody = ByteArray(0).toRequestBody(null)

    private val sharedDispatcher = Dispatcher().apply {
        maxRequests = 40
        maxRequestsPerHost = 12
    }

    /** Klien HTTP/2 Keep-Alive bersama untuk memangkas TLS handshake pada banyak file kecil. */
    val sharedClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(sharedDispatcher)
        .connectionPool(ConnectionPool(20, 5, TimeUnit.MINUTES))
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun isWifiConnected(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun effectiveConnections(ctx: Context, cfg: TurboConfig): Int {
        if (!cfg.enabled) return 1
        if (cfg.wifiOnly && !isWifiConnected(ctx)) return 2
        return cfg.connections.coerceIn(2, 8)
    }

    fun effectiveSmallBatchConcurrency(ctx: Context, cfg: TurboConfig): Int {
        if (!cfg.fastSmallBatch) return 2
        if (cfg.wifiOnly && !isWifiConnected(ctx)) return 2
        return cfg.connections.coerceIn(2, 8)
    }

    fun currentConfig(ctx: Context?): TurboConfig {
        return if (ctx != null) TurboConfig.fromSettings(SettingsStore(ctx)) else TurboConfig()
    }

    private fun checkFreeSpace(dest: File, expectedBytes: Long) {
        if (expectedBytes <= 0L) return
        val dir = dest.parentFile ?: return
        dir.mkdirs()
        runCatching {
            val sf = StatFs(dir.absolutePath)
            val avail = sf.availableBytes
            val needed = expectedBytes + (4L * 1024L * 1024L)
            if (avail < needed) {
                throw IOException("Ruang penyimpanan tidak cukup (tersisa ${avail / (1024 * 1024)} MB, butuh ${needed / (1024 * 1024)} MB)")
            }
        }
    }

    private fun buildRequest(
        url: String,
        headers: Map<String, String>,
        method: String,
        rangeHeader: String? = null,
    ): Request {
        val rb = Request.Builder().url(url)
        headers.forEach { (k, v) -> rb.header(k, v) }
        if (!rangeHeader.isNullOrBlank()) rb.header("Range", rangeHeader)
        return when (method.uppercase()) {
            "POST" -> rb.post(emptyBody).build()
            else -> rb.get().build()
        }
    }

    private fun parseTotalFromContentRange(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val slash = header.lastIndexOf('/')
        if (slash < 0) return -1L
        return header.substring(slash + 1).trim().toLongOrNull() ?: -1L
    }

    private class Seg(val start: Long, @Volatile var end: Long, @Volatile var written: Long = 0L) {
        val total: Long get() = (end - start + 1L).coerceAtLeast(1L)
        val remaining: Long get() = (end - (start + written) + 1L).coerceAtLeast(0L)
        val done: Boolean get() = (start + written) > end
        val fraction: Float get() = (written.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    private fun nxpartFileFor(dest: File): File = File(dest.parentFile, "${dest.name}.nxpart")

    private fun saveNxpart(file: File, url: String, etag: String, total: Long, segs: List<Seg>) {
        runCatching {
            val arr = JSONArray()
            segs.forEach { s ->
                arr.put(JSONObject().put("s", s.start).put("e", s.end).put("w", s.written))
            }
            val meta = JSONObject()
                .put("url", url)
                .put("etag", etag)
                .put("total", total)
                .put("segs", arr)
            file.writeText(meta.toString())
        }
    }

    private fun loadNxpart(file: File, url: String, total: Long, etag: String): MutableList<Seg>? {
        if (!file.isFile) return null
        return runCatching {
            val meta = JSONObject(file.readText())
            if (meta.optString("url") != url || meta.optLong("total", -1L) != total) return null
            val savedEtag = meta.optString("etag")
            if (etag.isNotBlank() && savedEtag.isNotBlank() && etag != savedEtag) return null
            val arr = meta.getJSONArray("segs")
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Seg(o.getLong("s"), o.getLong("e"), o.optLong("w", 0L))
            }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    suspend fun downloadToFile(
        url: String,
        headers: Map<String, String>,
        dest: File,
        ctx: Context? = null,
        method: String = "GET",
        knownSize: Long = -1L,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onTelemetry: ((TurboTelemetry) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        val cfg = currentConfig(ctx)
        val bufSize = cfg.bufferBytes
        dest.parentFile?.mkdirs()

        if (cfg.preflightStatfs && knownSize > 0L) {
            checkFreeSpace(dest, knownSize)
        }

        val maxConns = if (ctx != null) effectiveConnections(ctx, cfg) else cfg.connections.coerceIn(2, 8)
        val useParallel = cfg.enabled && maxConns > 1 && (knownSize <= 0L || knownSize >= cfg.minSizeBytes)

        // Lane 1: Berkas kecil (< ambang batas) langsung stream hangat HTTP/2 tanpa extra probe!
        if (!useParallel) {
            val label = if (cfg.enabled && knownSize in 1 until cfg.minSizeBytes) "Batch Cepat" else "Stream 1x"
            onTelemetry?.invoke(TurboTelemetry(label, 1))
            streamSingle(url, headers, method, dest, bufSize, knownSize, onProgress)
            return@withContext
        }

        // Lane 2: Single-Pass Range Probe langsung ke chunk awal (zero extra HEAD round-trip)
        val probeEnd = if (knownSize > 0L) {
            (knownSize / maxConns).coerceAtLeast(cfg.bufferBytes.toLong()).coerceAtMost(knownSize - 1L)
        } else {
            (cfg.minSizeBytes / 2L).coerceAtLeast(256L * 1024L) - 1L
        }

        val probeReq = buildRequest(url, headers, method, if (cfg.singlePassProbe) "bytes=0-$probeEnd" else "bytes=0-0")
        val nxFile = nxpartFileFor(dest)
        var fellBackSingle = false
        var totalSize = -1L
        var etag = ""
        var probeBytesWritten = 0L

        val probeResp = sharedClient.newCall(probeReq).execute()
        probeResp.use { resp ->
            val code = resp.code
            if (code == 429 || code == 403 || code == 503 || code == 416) {
                if (!cfg.autoFallback429) throw IOException("Unduhan ditolak server (HTTP $code)")
                fellBackSingle = true
            } else if (code == 200) {
                // Server tidak mendukung HTTP Range: lanjutkan stream langsung dari response yang sudah terbuka!
                val body = resp.body ?: throw IOException("Respons unduhan kosong")
                val len = body.contentLength().takeIf { it > 0L } ?: knownSize
                if (cfg.preflightStatfs && len > 0L) checkFreeSpace(dest, len)
                onTelemetry?.invoke(TurboTelemetry("Stream 1x", 1))
                body.byteStream().use { inp ->
                    FileOutputStream(dest).use { out ->
                        val buf = ByteArray(bufSize)
                        var done = 0L
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(done, len)
                        }
                    }
                }
                nxFile.delete()
                return@withContext
            } else if (code != 206) {
                throw IOException("Unduhan gagal (HTTP $code)")
            } else {
                etag = resp.header("ETag").orEmpty()
                totalSize = parseTotalFromContentRange(resp.header("Content-Range"))
                if (totalSize < cfg.minSizeBytes) {
                    // File ternyata lebih kecil dari ambang paralel: stream ulang satu jalur dengan rapi
                    fellBackSingle = true
                } else {
                    if (cfg.preflightStatfs) checkFreeSpace(dest, totalSize)
                    val existing = if (cfg.resumeNxpart) loadNxpart(nxFile, url, totalSize, etag) else null
                    if (existing == null) {
                        RandomAccessFile(dest, "rw").use { raf ->
                            raf.setLength(totalSize)
                            val body = resp.body ?: throw IOException("Respons probe kosong")
                            body.byteStream().use { inp ->
                                val buf = ByteArray(bufSize)
                                var pos = 0L
                                while (true) {
                                    val n = inp.read(buf)
                                    if (n <= 0) break
                                    raf.write(buf, 0, n)
                                    pos += n
                                    probeBytesWritten = pos
                                    onProgress(pos, totalSize)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (fellBackSingle || totalSize <= 0L) {
            onTelemetry?.invoke(TurboTelemetry("Stream 1x", 1))
            streamSingle(url, headers, method, dest, bufSize, knownSize, onProgress)
            nxFile.delete()
            return@withContext
        }

        val lock = Any()
        val segments: MutableList<Seg> = (if (cfg.resumeNxpart && dest.length() == totalSize) {
            loadNxpart(nxFile, url, totalSize, etag)
        } else null) ?: run {
            val list = mutableListOf<Seg>()
            if (probeBytesWritten > 0L) {
                list.add(Seg(0L, probeBytesWritten - 1L, probeBytesWritten))
            }
            val start = probeBytesWritten.coerceAtLeast(0L)
            val remain = totalSize - start
            if (remain > 0L) {
                val parts = maxConns.coerceAtMost(((remain + MIN_STEAL_BYTES - 1) / MIN_STEAL_BYTES).toInt().coerceAtLeast(1))
                val chunk = remain / parts
                var cur = start
                for (i in 0 until parts) {
                    val end = if (i == parts - 1) totalSize - 1L else cur + chunk - 1L
                    list.add(Seg(cur, end, 0L))
                    cur = end + 1L
                }
            }
            list
        }

        val totalDone = AtomicLong(segments.sumOf { it.written })
        val activeWorkers = AtomicInteger(0)
        val shouldFallback = AtomicBoolean(false)
        val lastSaveMs = AtomicLong(System.currentTimeMillis())

        fun emitTelemetry() {
            val active = activeWorkers.get().coerceAtLeast(1)
            val segFracs = synchronized(lock) { segments.map { it.fraction } }
            onTelemetry?.invoke(TurboTelemetry("Turbo ${active}x", active, segFracs))
        }

        val claimed = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Seg, Boolean>())
        fun claimSegment(): Seg? = synchronized(lock) {
            val direct = segments.firstOrNull { !it.done && it !in claimed }
            if (direct != null) {
                claimed.add(direct)
                return direct
            }
            if (!cfg.workStealing) return null
            val candidate = segments.filter { !it.done && it.remaining > MIN_STEAL_BYTES * 2 }
                .maxByOrNull { it.remaining } ?: return null
            val cursor = candidate.start + candidate.written
            val splitStart = cursor + (candidate.remaining / 2L)
            val oldEnd = candidate.end
            candidate.end = splitStart - 1L
            val stolen = Seg(splitStart, oldEnd, 0L)
            segments.add(stolen)
            claimed.add(stolen)
            stolen
        }

        // Tandai segmen probe yang sudah selesai
        synchronized(lock) { segments.filter { it.done }.forEach { claimed.add(it) } }
        emitTelemetry()

        try {
            coroutineScope {
                val workerCount = maxConns.coerceIn(1, 8)
                (0 until workerCount).map {
                    async(Dispatchers.IO) {
                        while (!shouldFallback.get()) {
                            val seg = claimSegment() ?: break
                            activeWorkers.incrementAndGet()
                            emitTelemetry()
                            try {
                                var attempts = 0
                                while (!seg.done && !shouldFallback.get()) {
                                    val rangeStart = seg.start + seg.written
                                    val rangeEnd = seg.end
                                    if (rangeStart > rangeEnd) break
                                    val req = buildRequest(url, headers, method, "bytes=$rangeStart-$rangeEnd")
                                    try {
                                        sharedClient.newCall(req).execute().use { resp ->
                                            if (resp.code == 429 || resp.code == 503 || resp.code == 403) {
                                                if (cfg.autoFallback429) {
                                                    shouldFallback.set(true)
                                                    return@async
                                                }
                                                throw IOException("Server menolak Range (HTTP ${resp.code})")
                                            }
                                            if (resp.code != 206) {
                                                throw IOException("Range gagal (HTTP ${resp.code})")
                                            }
                                            if (cfg.verifyIntegrity && etag.isNotBlank()) {
                                                val respEtag = resp.header("ETag").orEmpty()
                                                if (respEtag.isNotBlank() && respEtag != etag) {
                                                    throw IOException("ETag berkas berubah saat unduhan paralel")
                                                }
                                            }
                                            val body = resp.body ?: throw IOException("Potongan respons kosong")
                                            RandomAccessFile(dest, "rw").use { raf ->
                                                raf.seek(rangeStart)
                                                val buf = ByteArray(bufSize)
                                                body.byteStream().use { inp ->
                                                    while (!shouldFallback.get()) {
                                                        val maxRead = synchronized(lock) {
                                                            ((seg.end - (seg.start + seg.written) + 1L)).coerceAtMost(buf.size.toLong()).toInt()
                                                        }
                                                        if (maxRead <= 0) break
                                                        val n = inp.read(buf, 0, maxRead)
                                                        if (n <= 0) break
                                                        raf.write(buf, 0, n)
                                                        val curDone = totalDone.addAndGet(n.toLong())
                                                        synchronized(lock) { seg.written += n.toLong() }
                                                        onProgress(curDone.coerceAtMost(totalSize), totalSize)
                                                        val now = System.currentTimeMillis()
                                                        if (cfg.resumeNxpart && now - lastSaveMs.get() >= 650L) {
                                                            lastSaveMs.set(now)
                                                            synchronized(lock) { saveNxpart(nxFile, url, etag, totalSize, segments) }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: IOException) {
                                        attempts++
                                        if (attempts >= 3) {
                                            if (cfg.autoFallback429) {
                                                shouldFallback.set(true)
                                                return@async
                                            }
                                            throw e
                                        }
                                        delay(350L * attempts)
                                    }
                                }
                            } finally {
                                activeWorkers.decrementAndGet()
                                emitTelemetry()
                            }
                        }
                    }
                }.awaitAll()
            }
        } catch (e: CancellationException) {
            if (cfg.resumeNxpart) {
                synchronized(lock) { saveNxpart(nxFile, url, etag, totalSize, segments) }
            }
            throw e
        }

        if (shouldFallback.get()) {
            DebugLogger.log(DebugCategory.TRANSFER, "WARN", "Auto-fallback ke Stream 1x untuk ${dest.name}")
            onTelemetry?.invoke(TurboTelemetry("Fallback 1x", 1))
            streamSingle(url, headers, method, dest, bufSize, totalSize, onProgress)
            nxFile.delete()
            return@withContext
        }

        if (cfg.verifyIntegrity && totalSize > 0L && dest.length() != totalSize) {
            throw IOException("Verifikasi ukuran gagal: ${dest.length()} != $totalSize byte")
        }
        nxFile.delete()
        onProgress(totalSize, totalSize)
        DebugLogger.log(DebugCategory.TRANSFER, "OK", "Turbo selesai (${maxConns}x, buffer ${cfg.bufferKb} KB): ${dest.name}")
    }

    private fun streamSingle(
        url: String,
        headers: Map<String, String>,
        method: String,
        dest: File,
        bufSize: Int,
        knownSize: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        val req = buildRequest(url, headers, method)
        sharedClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Unduhan gagal (HTTP ${resp.code})")
            val body = resp.body ?: throw IOException("Respons unduhan kosong")
            val total = body.contentLength().takeIf { it > 0L } ?: knownSize
            body.byteStream().use { inp ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(bufSize)
                    var done = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
        }
    }
}
