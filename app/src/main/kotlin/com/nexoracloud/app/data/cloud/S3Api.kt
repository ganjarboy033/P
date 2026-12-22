package com.nexoracloud.app.data.cloud

import android.content.Context
import android.net.Uri
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class S3Preset(
    val id: String,
    val label: String,
    val sampleEndpoint: String,
    val defaultRegion: String,
    val subtitle: String,
)

data class S3Config(
    val preset: String,
    val endpoint: String,
    val bucket: String,
    val region: String,
    val accessKey: String,
    val secretKey: String,
    val prefix: String = "NexoraCloud",
    val publicDomain: String = "",
) {
    val isConfigured: Boolean
        get() = endpoint.isNotBlank() && bucket.isNotBlank() && accessKey.isNotBlank() && secretKey.isNotBlank()

    companion object {
        fun fromSettings(s: SettingsStore): S3Config = S3Config(
            preset = s.str("s3_preset", "r2"),
            endpoint = s.str("s3_endpoint").trim().trimEnd('/'),
            bucket = s.str("s3_bucket").trim(),
            region = s.str("s3_region", "auto").trim().ifBlank { "auto" },
            accessKey = s.str("s3_access_key").trim(),
            secretKey = s.str("s3_secret_key").trim(),
            prefix = s.str("s3_prefix", "NexoraCloud").trim().trim('/'),
            publicDomain = s.str("s3_public_domain").trim().trimEnd('/'),
        )
    }
}

/**
 * Klien S3-Compatible (Cloudflare R2, Backblaze B2, MinIO, Custom S3) dengan penandatanganan AWS Signature V4
 * langsung di perangkat (tanpa backend). Bebas CORS karena memakai OkHttp native.
 */
object S3Api {
    val presets = listOf(
        S3Preset("r2", "Cloudflare R2", "https://<account_id>.r2.cloudflarestorage.com", "auto", "10 GB gratis · Tanpa biaya egress"),
        S3Preset("b2", "Backblaze B2", "https://s3.us-west-004.backblazeb2.com", "us-west-004", "10 GB gratis · S3-Compatible API"),
        S3Preset("minio", "MinIO", "http://192.168.1.10:9000", "us-east-1", "Self-hosted S3 Object Storage"),
        S3Preset("custom", "Custom S3", "https://s3.amazonaws.com", "us-east-1", "AWS S3, DigitalOcean Spaces, Wasabi"),
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private val AMZ_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val DATE_STAMP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)
    private const val UNSIGNED_PAYLOAD = "UNSIGNED-PAYLOAD"

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun s3Encode(value: String, encodeSlash: Boolean): String {
        val enc = URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")
        return if (encodeSlash) enc else enc.replace("%2F", "/")
    }

    private fun buildSignedHeaders(
        cfg: S3Config,
        method: String,
        objectKey: String?,
        queryParams: Map<String, String> = emptyMap(),
        extraHeaders: Map<String, String> = emptyMap(),
        payloadHash: String = UNSIGNED_PAYLOAD,
    ): Pair<String, Map<String, String>> {
        val base = cfg.endpoint.trim().trimEnd('/')
        require(base.startsWith("http://") || base.startsWith("https://")) {
            "Endpoint S3 wajib diawali https:// atau http://"
        }
        val uri = URI(base)
        val hostHeader = if (uri.port > 0 && ((uri.scheme == "http" && uri.port != 80) || (uri.scheme == "https" && uri.port != 443))) {
            "${uri.host}:${uri.port}"
        } else {
            uri.host
        }
        val encodedBucket = s3Encode(cfg.bucket.trim(), true)
        val rawPath = if (objectKey.isNullOrBlank()) {
            "/$encodedBucket"
        } else {
            "/$encodedBucket/${s3Encode(objectKey.trimStart('/'), false)}"
        }
        val canonicalQuery = TreeMap<String, String>(queryParams).entries.joinToString("&") { (k, v) ->
            "${s3Encode(k, true)}=${s3Encode(v, true)}"
        }
        val fullUrl = buildString {
            append(uri.scheme).append("://").append(hostHeader).append(rawPath)
            if (canonicalQuery.isNotEmpty()) append('?').append(canonicalQuery)
        }

        val now = Instant.now()
        val amzDate = AMZ_DATE_FMT.format(now)
        val dateStamp = DATE_STAMP_FMT.format(now)
        val region = cfg.region.ifBlank { "auto" }

        val signHeaders = TreeMap<String, String>().apply {
            put("host", hostHeader)
            put("x-amz-content-sha256", payloadHash)
            put("x-amz-date", amzDate)
            extraHeaders.forEach { (k, v) -> put(k.lowercase(), v.trim()) }
        }
        val canonicalHeaders = signHeaders.entries.joinToString("") { (k, v) -> "$k:$v\n" }
        val signedHeaderNames = signHeaders.keys.joinToString(";")
        val canonicalRequest = listOf(
            method.uppercase(),
            rawPath,
            canonicalQuery,
            canonicalHeaders,
            signedHeaderNames,
            payloadHash,
        ).joinToString("\n")

        val scope = "$dateStamp/$region/s3/aws4_request"
        val stringToSign = listOf(
            "AWS4-HMAC-SHA256",
            amzDate,
            scope,
            sha256Hex(canonicalRequest.toByteArray(Charsets.UTF_8)),
        ).joinToString("\n")

        val kDate = hmacSha256(("AWS4" + cfg.secretKey).toByteArray(Charsets.UTF_8), dateStamp)
        val kRegion = hmacSha256(kDate, region)
        val kService = hmacSha256(kRegion, "s3")
        val kSigning = hmacSha256(kService, "aws4_request")
        val signature = hmacSha256(kSigning, stringToSign).joinToString("") { "%02x".format(it) }
        val authorization = "AWS4-HMAC-SHA256 Credential=${cfg.accessKey}/$scope, SignedHeaders=$signedHeaderNames, Signature=$signature"

        val outHeaders = LinkedHashMap<String, String>()
        signHeaders.forEach { (k, v) -> if (k != "host") outHeaders[k] = v }
        outHeaders["Authorization"] = authorization
        return fullUrl to outHeaders
    }

    suspend fun testConnection(cfg: S3Config): String = withContext(Dispatchers.IO) {
        require(cfg.isConfigured) { "Endpoint, Bucket, Access Key ID, dan Secret Access Key wajib diisi." }
        val q = mutableMapOf("list-type" to "2", "max-keys" to "25")
        if (cfg.prefix.isNotBlank()) q["prefix"] = "${cfg.prefix.trim('/')}/"
        val (url, headers) = buildSignedHeaders(cfg, "GET", null, q, payloadHash = sha256Hex(ByteArray(0)))
        val req = Request.Builder().url(url).get().apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        val t0 = System.currentTimeMillis()
        client.newCall(req).execute().use { resp ->
            val xml = resp.body?.string().orEmpty()
            DebugLogger.http("GET", url, resp.code, System.currentTimeMillis() - t0)
            if (!resp.isSuccessful) {
                throw IOException("S3 ${cfg.bucket} merespons HTTP ${resp.code}: ${xml.take(180)}")
            }
            val (items, _) = parseListObjectsV2Xml(xml)
            "OK: Terhubung ke bucket '${cfg.bucket}' (${items.size} objek di ${cfg.prefix.ifBlank { "/" }})"
        }
    }

    private data class S3Obj(val key: String, val size: Long, val lastModified: Long)

    suspend fun listFiles(cfg: S3Config): List<RemoteFile> = withContext(Dispatchers.IO) {
        if (!cfg.isConfigured) return@withContext emptyList()
        val out = ArrayList<RemoteFile>()
        var continuationToken: String? = null
        val emptySha = sha256Hex(ByteArray(0))

        do {
            val q = LinkedHashMap<String, String>().apply {
                put("list-type", "2")
                put("max-keys", "500")
                if (cfg.prefix.isNotBlank()) put("prefix", "${cfg.prefix.trim('/')}/")
                if (!continuationToken.isNullOrBlank()) put("continuation-token", continuationToken!!)
            }
            val (url, headers) = buildSignedHeaders(cfg, "GET", null, q, payloadHash = emptySha)
            val req = Request.Builder().url(url).get().apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            val t0 = System.currentTimeMillis()
            val xml = client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                DebugLogger.http("GET", url, resp.code, System.currentTimeMillis() - t0)
                if (!resp.isSuccessful) throw IOException("Gagal memuat S3 ListObjectsV2 (HTTP ${resp.code})")
                text
            }
            val (objs, nextTok) = parseListObjectsV2Xml(xml)
            for (o in objs) {
                if (o.key.endsWith("/")) continue
                val name = o.key.substringAfterLast('/')
                if (name.isBlank()) continue
                val folder = o.key.substringBeforeLast('/', "")
                val pubUrl = cfg.publicDomain.takeIf { it.isNotBlank() }?.let { "$it/${s3Encode(o.key, false)}" }.orEmpty()
                out += RemoteFile(
                    source = "s3",
                    id = o.key,
                    name = name,
                    folder = folder,
                    sizeBytes = o.size,
                    mime = mimeFromName(name),
                    dateMs = o.lastModified,
                    extra = pubUrl,
                )
            }
            continuationToken = nextTok
        } while (!continuationToken.isNullOrBlank() && out.size < 1000)

        out
    }

    private fun parseListObjectsV2Xml(xml: String): Pair<List<S3Obj>, String?> {
        val objs = ArrayList<S3Obj>()
        var nextToken: String? = null
        if (xml.isBlank()) return objs to null
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser().apply { setInput(StringReader(xml)) }
        var inContents = false
        var key = ""
        var size = 0L
        var lastMod = 0L
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name.orEmpty()
            when (event) {
                XmlPullParser.START_TAG -> when (tag) {
                    "Contents" -> { inContents = true; key = ""; size = 0L; lastMod = 0L }
                    "Key" -> if (inContents) key = parser.nextText().trim()
                    "Size" -> if (inContents) size = parser.nextText().trim().toLongOrNull() ?: 0L
                    "LastModified" -> if (inContents) lastMod = runCatching { Instant.parse(parser.nextText().trim()).toEpochMilli() }.getOrDefault(0L)
                    "NextContinuationToken" -> nextToken = parser.nextText().trim().takeIf { it.isNotBlank() }
                }
                XmlPullParser.END_TAG -> if (tag == "Contents" && inContents) {
                    inContents = false
                    if (key.isNotEmpty()) {
                        objs += S3Obj(key, size, if (lastMod > 0L) lastMod else System.currentTimeMillis())
                    }
                }
            }
            event = parser.next()
        }
        return objs to nextToken
    }

    suspend fun upload(
        ctx: Context,
        cfg: S3Config,
        uri: Uri,
        name: String,
        targetFolder: String,
        mime: String,
        size: Long,
        onProgress: (done: Long, total: Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        require(cfg.isConfigured) { "Konfigurasi S3 / R2 belum lengkap." }
        val key = listOf(targetFolder.ifBlank { cfg.prefix }.trim('/'), name.trim('/'))
            .filter { it.isNotEmpty() }
            .joinToString("/")
        var staged: File? = null
        var length = size
        if (length <= 0L) {
            val f = File(ctx.cacheDir, "s3_stage_${System.nanoTime()}").also { staged = it }
            ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
                ?: throw IOException("Tidak dapat membuka berkas lokal.")
            length = f.length()
        }
        try {
            val contentType = mime.ifBlank { mimeFromName(name) }
            val (url, headers) = buildSignedHeaders(
                cfg = cfg,
                method = "PUT",
                objectKey = key,
                extraHeaders = mapOf("content-type" to contentType),
                payloadHash = UNSIGNED_PAYLOAD,
            )
            val body = object : RequestBody() {
                override fun contentType() = contentType.toMediaTypeOrNull()
                override fun contentLength() = length
                override fun writeTo(sink: BufferedSink) {
                    val stream = staged?.inputStream() ?: ctx.contentResolver.openInputStream(uri)
                        ?: throw IOException("Gagal membaca berkas lokal untuk unggahan S3.")
                    stream.use { inp ->
                        val buf = ByteArray(65536)
                        var sent = 0L
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            sink.write(buf, 0, n)
                            sent += n
                            onProgress(sent, length)
                        }
                    }
                }
            }
            val t0 = System.currentTimeMillis()
            val req = Request.Builder().url(url).put(body).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            client.newCall(req).execute().use { resp ->
                DebugLogger.http("PUT", url, resp.code, System.currentTimeMillis() - t0)
                if (!resp.isSuccessful) {
                    throw IOException("Unggah S3 gagal (HTTP ${resp.code}): ${resp.body?.string()?.take(160).orEmpty()}")
                }
            }
            key
        } finally {
            staged?.delete()
        }
    }

    suspend fun download(
        cfg: S3Config,
        key: String,
        dest: File,
        onProgress: (Long, Long) -> Unit,
        ctx: Context? = null,
        knownSize: Long = -1L,
        onTelemetry: ((com.nexoracloud.app.transfer.TurboTelemetry) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        require(cfg.isConfigured) { "Konfigurasi S3 / R2 belum lengkap." }
        val (url, headers) = buildSignedHeaders(cfg, "GET", key, payloadHash = sha256Hex(ByteArray(0)))
        val t0 = System.currentTimeMillis()
        com.nexoracloud.app.transfer.TurboDownloadEngine.downloadToFile(
            url = url,
            headers = headers,
            dest = dest,
            ctx = ctx,
            knownSize = knownSize,
            onProgress = onProgress,
            onTelemetry = onTelemetry,
        )
        DebugLogger.http("GET", url, 200, System.currentTimeMillis() - t0, "unduh ${dest.name}")
    }

    suspend fun delete(cfg: S3Config, key: String) = withContext(Dispatchers.IO) {
        require(cfg.isConfigured) { "Konfigurasi S3 / R2 belum lengkap." }
        val (url, headers) = buildSignedHeaders(cfg, "DELETE", key, payloadHash = sha256Hex(ByteArray(0)))
        val t0 = System.currentTimeMillis()
        val req = Request.Builder().url(url).delete().apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        client.newCall(req).execute().use { resp ->
            DebugLogger.http("DELETE", url, resp.code, System.currentTimeMillis() - t0)
            if (!resp.isSuccessful && resp.code != 404) {
                throw IOException("Hapus objek S3 gagal (HTTP ${resp.code})")
            }
        }
    }

    suspend fun fetchHeaderBytes(cfg: S3Config, key: String): ByteArray? = withContext(Dispatchers.IO) {
        if (!cfg.isConfigured) return@withContext null
        runCatching {
            val (url, headers) = buildSignedHeaders(
                cfg,
                "GET",
                key,
                extraHeaders = mapOf("range" to "bytes=0-31"),
                payloadHash = sha256Hex(ByteArray(0)),
            )
            val req = Request.Builder().url(url).get().apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return@runCatching null
                resp.body?.byteStream()?.use { inp ->
                    val buf = ByteArray(32)
                    var r = 0
                    while (r < 32) {
                        val n = inp.read(buf, r, 32 - r)
                        if (n <= 0) break
                        r += n
                    }
                    if (r > 0) buf.copyOf(r) else null
                }
            }
        }.getOrNull()
    }

    suspend fun fetchBytes(cfg: S3Config, key: String, maxBytes: Int = 3 * 1024 * 1024): ByteArray? = withContext(Dispatchers.IO) {
        if (!cfg.isConfigured) return@withContext null
        runCatching {
            val (url, headers) = buildSignedHeaders(cfg, "GET", key, payloadHash = sha256Hex(ByteArray(0)))
            val req = Request.Builder().url(url).get().apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body ?: return@runCatching null
                if (body.contentLength() > maxBytes) return@runCatching null
                body.byteStream().use { inp ->
                    val baos = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    var total = 0
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > maxBytes) return@runCatching null
                        baos.write(buf, 0, n)
                    }
                    baos.toByteArray()
                }
            }
        }.getOrNull()
    }

    fun mediaStreamInfo(cfg: S3Config, key: String): Pair<String, Map<String, String>> {
        if (cfg.publicDomain.isNotBlank()) {
            return "${cfg.publicDomain.trimEnd('/')}/${s3Encode(key, false)}" to emptyMap()
        }
        return buildSignedHeaders(cfg, "GET", key, payloadHash = sha256Hex(ByteArray(0)))
    }
}
