package com.nexoracloud.app.data.cloud

import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.util.DebugLogger
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Klien HTTP native dengan auto-retry eksponensial (dikendalikan Switch ON/OFF) dan pembersihan koneksi aman. */
object Http {
    class Response(val code: Int, val headers: Map<String, String>, val text: String) {
        val ok: Boolean get() = code in 200..299
    }

    private fun isRetryableStatus(code: Int): Boolean = code == 408 || code == 429 || code in 500..599

    private fun open(method: String, url: String, headers: Map<String, String>, timeoutMs: Int): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 30_000
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = true
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        return c
    }

    private fun read(c: HttpURLConnection, method: String, url: String, startMs: Long): Response {
        return try {
            val code = c.responseCode
            val stream = if (code in 200..399) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val hdr = HashMap<String, String>()
            c.headerFields.forEach { (k, v) -> if (k != null && v != null && v.isNotEmpty()) hdr[k.lowercase()] = v.last() }
            DebugLogger.http(method, url, code, System.currentTimeMillis() - startMs, if (code !in 200..299) text else "")
            Response(code, hdr, text)
        } finally {
            c.disconnect()
        }
    }

    private fun backoffDelay(attempt: Int) {
        val ms = 600L * (1L shl attempt)
        runCatching { Thread.sleep(ms) }
    }

    fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        timeoutMs: Int = 60_000,
    ): Response {
        val maxAttempts = if (FeatureSwitches.httpAutoRetry) 3 else 1
        var lastError: IOException? = null
        for (attempt in 0 until maxAttempts) {
            val t0 = System.currentTimeMillis()
            val c = open(method, url, headers, timeoutMs)
            try {
                if (body != null) {
                    c.doOutput = true
                    c.setFixedLengthStreamingMode(body.size)
                    c.outputStream.use { it.write(body) }
                }
                val resp = read(c, method, url, t0)
                if (resp.ok || !isRetryableStatus(resp.code) || attempt == maxAttempts - 1) {
                    return resp
                }
                DebugLogger.http(method, url, resp.code, System.currentTimeMillis() - t0, "Auto-retry ${attempt + 1}/$maxAttempts")
            } catch (e: IOException) {
                c.disconnect()
                lastError = e
                if (attempt == maxAttempts - 1) throw e
                DebugLogger.http(method, url, 0, System.currentTimeMillis() - t0, "Jaringan drop (${e.message}), retry ${attempt + 1}/$maxAttempts")
            }
            backoffDelay(attempt)
        }
        throw lastError ?: IOException("Permintaan HTTP gagal")
    }

    /** PUT/POST dengan isi dari stream (panjang diketahui) + callback progres. */
    fun sendStream(
        method: String,
        url: String,
        headers: Map<String, String>,
        input: InputStream,
        length: Long,
        timeoutMs: Int = 300_000,
        onProgress: (Long) -> Unit,
    ): Response {
        val t0 = System.currentTimeMillis()
        val c = open(method, url, headers, timeoutMs)
        return try {
            c.doOutput = true
            c.setFixedLengthStreamingMode(length)
            c.outputStream.use { out ->
                val buf = ByteArray(65536)
                var sent = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    sent += n
                    onProgress(sent)
                }
            }
            read(c, method, url, t0)
        } catch (e: IOException) {
            c.disconnect()
            throw e
        }
    }

    /** Mengunduh ke file dengan auto-retry (bila sakelar ON); mengembalikan kode HTTP. */
    fun download(
        url: String,
        headers: Map<String, String>,
        dest: File,
        timeoutMs: Int = 180_000,
        onProgress: (done: Long, total: Long) -> Unit,
    ): Int {
        val maxAttempts = if (FeatureSwitches.httpAutoRetry) 3 else 1
        var lastError: IOException? = null
        for (attempt in 0 until maxAttempts) {
            val t0 = System.currentTimeMillis()
            val c = open("GET", url, headers, timeoutMs)
            try {
                val code = c.responseCode
                if (code !in 200..299) {
                    val e = c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    DebugLogger.http("GET", url, code, System.currentTimeMillis() - t0, e)
                    if (isRetryableStatus(code) && attempt < maxAttempts - 1) {
                        backoffDelay(attempt)
                        continue
                    }
                    throw IOException("HTTP $code ${e.take(400)}")
                }
                val total = c.contentLengthLong
                c.inputStream.use { input ->
                    FileOutputStream(dest).use { out ->
                        val buf = ByteArray(65536)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(done, total)
                        }
                    }
                }
                DebugLogger.http("GET", url, code, System.currentTimeMillis() - t0, "unduh ${dest.name}")
                return code
            } catch (e: IOException) {
                lastError = e
                if (attempt == maxAttempts - 1) throw e
                DebugLogger.http("GET", url, 0, System.currentTimeMillis() - t0, "Unduhan terputus (${e.message}), retry ${attempt + 1}/$maxAttempts")
                backoffDelay(attempt)
            } finally {
                c.disconnect()
            }
        }
        throw lastError ?: IOException("Gagal mengunduh berkas")
    }

    /** Mengambil maksimal [byteCount] byte pertama via HTTP Range untuk validasi magic bytes tanpa mengunduh penuh. */
    fun fetchHeaderBytes(url: String, headers: Map<String, String>, byteCount: Int = 32, timeoutMs: Int = 15_000): ByteArray? {
        val reqHeaders = headers + ("Range" to "bytes=0-${(byteCount - 1).coerceAtLeast(15)}")
        val c = open("GET", url, reqHeaders, timeoutMs)
        return try {
            val code = c.responseCode
            if (code !in 200..299 && code != 206) return null
            c.inputStream.use { input ->
                val out = ByteArray(byteCount)
                var read = 0
                while (read < byteCount) {
                    val n = input.read(out, read, byteCount - read)
                    if (n <= 0) break
                    read += n
                }
                if (read > 0) out.copyOf(read) else null
            }
        } finally {
            c.disconnect()
        }
    }

    /** Mengambil byte terbatas untuk thumbnail/preview ringan (maks [maxBytes]). */
    fun fetchBytes(url: String, headers: Map<String, String>, maxBytes: Int = 2 * 1024 * 1024, timeoutMs: Int = 25_000): ByteArray? {
        val c = open("GET", url, headers, timeoutMs)
        return try {
            val code = c.responseCode
            if (code !in 200..299) return null
            if (c.contentLengthLong > maxBytes) return null
            c.inputStream.use { input ->
                val baos = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16384)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) return null
                    baos.write(buf, 0, n)
                }
                baos.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }
}
