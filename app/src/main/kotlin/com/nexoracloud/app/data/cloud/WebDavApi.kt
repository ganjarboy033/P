package com.nexoracloud.app.data.cloud

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class WebDavPreset(
    val id: String,
    val label: String,
    val defaultUrl: String,
    val appPasswordHelpUrl: String,
    val subtitle: String,
)

/**
 * Klien WebDAV Universal berbasis OkHttp (bebas CORS WebView, mendukung MKCOL, PROPFIND, GET, PUT, DELETE).
 */
object WebDavApi {
    val presets = listOf(
        WebDavPreset(
            id = "koofr",
            label = "Koofr (10 GB)",
            defaultUrl = "https://app.koofr.net/dav/Koofr",
            appPasswordHelpUrl = "https://app.koofr.net/app/admin/preferences/password",
            subtitle = "Gratis 10 GB · Gunakan App Password akun Koofr",
        ),
        WebDavPreset(
            id = "infinicloud",
            label = "InfiniCLOUD (20 GB)",
            defaultUrl = "https://dav.teracloud.jp/dav/",
            appPasswordHelpUrl = "https://infini-cloud.net/en/modules/mypage/",
            subtitle = "Gratis 20 GB · Aktifkan Apps Connection di My Page",
        ),
        WebDavPreset(
            id = "nextcloud",
            label = "Nextcloud",
            defaultUrl = "",
            appPasswordHelpUrl = "",
            subtitle = "Format: https://domain.tld/remote.php/dav/files/<user>/",
        ),
        WebDavPreset(
            id = "custom",
            label = "Custom Server",
            defaultUrl = "",
            appPasswordHelpUrl = "",
            subtitle = "OwnCloud, Synology NAS, Box, atau server WebDAV lain",
        ),
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun basicAuth(user: String, pass: String): String {
        val creds = "${user.trim()}:$pass".toByteArray(Charsets.UTF_8)
        return "Basic " + Base64.encodeToString(creds, Base64.NO_WRAP)
    }

    private fun normalizeBaseUrl(rawUrl: String): String {
        val clean = rawUrl.trim().trimEnd('/')
        require(clean.startsWith("http://") || clean.startsWith("https://")) {
            "URL Server WebDAV harus diawali https:// atau http://"
        }
        return clean
    }

    private fun encodeSegments(path: String): String =
        path.split('/').filter { it.isNotBlank() }.joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }

    private fun joinUrl(baseUrl: String, relativePath: String): String {
        val base = normalizeBaseUrl(baseUrl)
        val rel = encodeSegments(relativePath)
        return if (rel.isEmpty()) "$base/" else "$base/$rel"
    }

    private fun joinDirUrl(baseUrl: String, folder: String): String {
        val u = joinUrl(baseUrl, folder)
        return if (u.endsWith("/")) u else "$u/"
    }

    /** Memastikan folder tujuan (default `/NexoraCloud`) ada menggunakan MKCOL bertingkat. */
    suspend fun ensureFolder(baseUrl: String, user: String, pass: String, folder: String) = withContext(Dispatchers.IO) {
        val auth = basicAuth(user, pass)
        val base = normalizeBaseUrl(baseUrl)
        val segments = folder.split('/').filter { it.isNotBlank() }
        var cur = base
        for (seg in segments) {
            cur = "$cur/${URLEncoder.encode(seg, "UTF-8").replace("+", "%20")}"
            val req = Request.Builder()
                .url("$cur/")
                .method("MKCOL", ByteArray(0).toRequestBody(null))
                .header("Authorization", auth)
                .build()
            val t0 = System.currentTimeMillis()
            client.newCall(req).execute().use { resp ->
                DebugLogger.http("MKCOL", "$cur/", resp.code, System.currentTimeMillis() - t0)
                // 201 Created, 405 Method Not Allowed (sudah ada), 301/302/200 OK semuanya aman
                if (resp.code == 401 || resp.code == 403) {
                    throw IOException("Autentikasi WebDAV ditolak saat membuat folder (HTTP ${resp.code})")
                }
            }
        }
    }

    suspend fun testConnection(baseUrl: String, user: String, pass: String, folder: String): String = withContext(Dispatchers.IO) {
        require(user.isNotBlank() && pass.isNotBlank()) { "Username dan App Password WebDAV wajib diisi." }
        val target = joinDirUrl(baseUrl, folder)
        val auth = basicAuth(user, pass)
        val propBody = """<?xml version="1.0" encoding="utf-8"?><D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/><D:getcontentlength/><D:getlastmodified/><D:getcontenttype/></D:prop></D:propfind>"""
            .toByteArray(Charsets.UTF_8)
            .toRequestBody("application/xml; charset=utf-8".toMediaTypeOrNull())

        suspend fun probe(url: String): Pair<Int, String> {
            val t0 = System.currentTimeMillis()
            val req = Request.Builder()
                .url(url)
                .method("PROPFIND", propBody)
                .header("Authorization", auth)
                .header("Depth", "1")
                .build()
            return client.newCall(req).execute().use { r ->
                val txt = r.body?.string().orEmpty()
                DebugLogger.http("PROPFIND", url, r.code, System.currentTimeMillis() - t0)
                r.code to txt
            }
        }

        var (code, body) = probe(target)
        if (code == 404 && folder.trim('/').isNotEmpty()) {
            ensureFolder(baseUrl, user, pass, folder)
            val second = probe(target)
            code = second.first
            body = second.second
        }
        if (code == 401 || code == 403) {
            throw IOException("Login WebDAV gagal (HTTP $code). Periksa username atau App Password.")
        }
        if (code !in listOf(200, 207)) {
            throw IOException("Server WebDAV merespons HTTP $code: ${body.take(140)}")
        }
        val parsed = parsePropfindXml(body, baseUrl, target)
        val folderPath = folder.ifBlank { "/" }
        "OK: WebDAV terhubung ke $folderPath (${parsed.count { !it.isDir }} berkas, ${parsed.count { it.isDir }} subfolder)"
    }

    private data class DavEntry(
        val href: String,
        val relId: String,
        val name: String,
        val folder: String,
        val isDir: Boolean,
        val size: Long,
        val dateMs: Long,
        val mime: String,
    )

    suspend fun listFiles(baseUrl: String, user: String, pass: String, folder: String): List<RemoteFile> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank() || user.isBlank() || pass.isBlank()) return@withContext emptyList()
        val auth = basicAuth(user, pass)
        val rootTarget = joinDirUrl(baseUrl, folder)
        val out = ArrayList<RemoteFile>()
        val visited = HashSet<String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootTarget to 0)

        val propBodyBytes = """<?xml version="1.0" encoding="utf-8"?><D:propfind xmlns:D="DAV:"><D:prop><D:displayname/><D:resourcetype/><D:getcontentlength/><D:getlastmodified/><D:getcontenttype/></D:prop></D:propfind>"""
            .toByteArray(Charsets.UTF_8)

        while (queue.isNotEmpty() && out.size < 800) {
            val (dirUrl, depth) = queue.removeFirst()
            if (!visited.add(dirUrl)) continue

            val t0 = System.currentTimeMillis()
            val req = Request.Builder()
                .url(dirUrl)
                .method("PROPFIND", propBodyBytes.toRequestBody("application/xml; charset=utf-8".toMediaTypeOrNull()))
                .header("Authorization", auth)
                .header("Depth", "1")
                .build()
            val (code, xml) = client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                DebugLogger.http("PROPFIND", dirUrl, r.code, System.currentTimeMillis() - t0)
                r.code to text
            }
            if (code == 404 && depth == 0) {
                ensureFolder(baseUrl, user, pass, folder)
                continue
            }
            if (code !in listOf(200, 207)) {
                if (depth == 0) throw IOException("Gagal memuat daftar WebDAV (HTTP $code)")
                continue
            }
            val entries = parsePropfindXml(xml, baseUrl, dirUrl)
            for (e in entries) {
                if (e.isDir) {
                    if (depth < 2) {
                        val subUrl = joinDirUrl(baseUrl, e.relId)
                        if (subUrl !in visited) queue.add(subUrl to (depth + 1))
                    }
                } else {
                    out += RemoteFile(
                        source = "webdav",
                        id = e.relId,
                        name = e.name,
                        folder = e.folder,
                        sizeBytes = e.size,
                        mime = e.mime.ifBlank { mimeFromName(e.name) },
                        dateMs = e.dateMs,
                        extra = joinUrl(baseUrl, e.relId),
                    )
                }
            }
        }
        out
    }

    private fun parsePropfindXml(xml: String, baseUrl: String, requestUrl: String): List<DavEntry> {
        if (xml.isBlank()) return emptyList()
        val entries = ArrayList<DavEntry>()
        val basePath = runCatching { java.net.URI(normalizeBaseUrl(baseUrl)).rawPath.trimEnd('/') }.getOrDefault("")
        val reqPath = runCatching { java.net.URI(requestUrl).rawPath.trimEnd('/') }.getOrDefault("")

        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser().apply { setInput(StringReader(xml)) }

        var inResponse = false
        var href = ""
        var displayName = ""
        var contentLength = 0L
        var lastModified = 0L
        var contentType = ""
        var isCollection = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.lowercase().orEmpty()
            when (event) {
                XmlPullParser.START_TAG -> when (tag) {
                    "response" -> {
                        inResponse = true
                        href = ""; displayName = ""; contentLength = 0L
                        lastModified = 0L; contentType = ""; isCollection = false
                    }
                    "href" -> if (inResponse) href = parser.nextText().trim()
                    "displayname" -> if (inResponse) displayName = parser.nextText().trim()
                    "getcontentlength" -> if (inResponse) contentLength = parser.nextText().trim().toLongOrNull() ?: 0L
                    "getlastmodified" -> if (inResponse) lastModified = parseWebDavDate(parser.nextText().trim())
                    "getcontenttype" -> if (inResponse) contentType = parser.nextText().trim()
                    "collection" -> if (inResponse) isCollection = true
                }
                XmlPullParser.END_TAG -> if (tag == "response" && inResponse) {
                    inResponse = false
                    val rawPath = runCatching {
                        if (href.startsWith("http://") || href.startsWith("https://")) java.net.URI(href).rawPath else href
                    }.getOrDefault(href).trimEnd('/')

                    // Abaikan folder container itu sendiri
                    if (rawPath.isNotEmpty() && rawPath != reqPath) {
                        val decodedFull = runCatching { URLDecoder.decode(rawPath, "UTF-8") }.getOrDefault(rawPath)
                        val decodedBase = runCatching { URLDecoder.decode(basePath, "UTF-8") }.getOrDefault(basePath)
                        val rel = if (decodedBase.isNotEmpty() && decodedFull.startsWith(decodedBase)) {
                            decodedFull.removePrefix(decodedBase).trim('/')
                        } else {
                            decodedFull.trim('/')
                        }
                        if (rel.isNotEmpty()) {
                            val fileName = displayName.takeIf { it.isNotBlank() && !it.contains('/') }
                                ?: rel.substringAfterLast('/')
                            val parentFolder = rel.substringBeforeLast('/', "")
                            val guessedIsDir = isCollection || href.endsWith("/")
                            entries += DavEntry(
                                href = href,
                                relId = rel,
                                name = fileName,
                                folder = parentFolder,
                                isDir = guessedIsDir,
                                size = contentLength,
                                dateMs = if (lastModified > 0L) lastModified else System.currentTimeMillis(),
                                mime = contentType,
                            )
                        }
                    }
                }
            }
            event = parser.next()
        }
        return entries
    }

    private fun parseWebDavDate(raw: String): Long {
        if (raw.isBlank()) return 0L
        runCatching { return Instant.parse(raw).toEpochMilli() }
        runCatching { return ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        runCatching {
            val sdf = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            return sdf.parse(raw)?.time ?: 0L
        }
        return 0L
    }

    suspend fun upload(
        ctx: Context,
        baseUrl: String,
        user: String,
        pass: String,
        uri: Uri,
        name: String,
        folder: String,
        mime: String,
        size: Long,
        onProgress: (done: Long, total: Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        require(baseUrl.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
            "Konfigurasi WebDAV belum lengkap."
        }
        ensureFolder(baseUrl, user, pass, folder)
        val cleanRel = listOf(folder.trim('/'), name.trim('/')).filter { it.isNotEmpty() }.joinToString("/")
        val destUrl = joinUrl(baseUrl, cleanRel)

        var staged: File? = null
        var length = size
        if (length <= 0L) {
            val f = File(ctx.cacheDir, "dav_stage_${System.nanoTime()}").also { staged = it }
            ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
                ?: throw IOException("Tidak dapat membuka berkas lokal.")
            length = f.length()
        }
        try {
            val contentType = mime.ifBlank { mimeFromName(name) }.toMediaTypeOrNull()
            val body = object : RequestBody() {
                override fun contentType() = contentType
                override fun contentLength() = length
                override fun writeTo(sink: BufferedSink) {
                    val stream = staged?.inputStream() ?: ctx.contentResolver.openInputStream(uri)
                        ?: throw IOException("Gagal membaca berkas untuk unggahan WebDAV.")
                    stream.use { input ->
                        val buf = ByteArray(65536)
                        var sent = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            sink.write(buf, 0, n)
                            sent += n
                            onProgress(sent, length)
                        }
                    }
                }
            }
            val t0 = System.currentTimeMillis()
            val req = Request.Builder()
                .url(destUrl)
                .put(body)
                .header("Authorization", basicAuth(user, pass))
                .build()
            client.newCall(req).execute().use { resp ->
                DebugLogger.http("PUT", destUrl, resp.code, System.currentTimeMillis() - t0)
                if (!resp.isSuccessful) {
                    throw IOException("Unggah WebDAV gagal (HTTP ${resp.code}): ${resp.body?.string()?.take(140).orEmpty()}")
                }
            }
            cleanRel
        } finally {
            staged?.delete()
        }
    }

    suspend fun download(
        baseUrl: String,
        user: String,
        pass: String,
        relPath: String,
        dest: File,
        onProgress: (Long, Long) -> Unit,
        ctx: Context? = null,
        knownSize: Long = -1L,
        onTelemetry: ((com.nexoracloud.app.transfer.TurboTelemetry) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        val url = joinUrl(baseUrl, relPath)
        val t0 = System.currentTimeMillis()
        com.nexoracloud.app.transfer.TurboDownloadEngine.downloadToFile(
            url = url,
            headers = mapOf("Authorization" to basicAuth(user, pass)),
            dest = dest,
            ctx = ctx,
            knownSize = knownSize,
            onProgress = onProgress,
            onTelemetry = onTelemetry,
        )
        DebugLogger.http("GET", url, 200, System.currentTimeMillis() - t0, "unduh ${dest.name}")
    }

    suspend fun delete(baseUrl: String, user: String, pass: String, relPath: String) = withContext(Dispatchers.IO) {
        val url = joinUrl(baseUrl, relPath)
        val t0 = System.currentTimeMillis()
        val req = Request.Builder()
            .url(url)
            .delete()
            .header("Authorization", basicAuth(user, pass))
            .build()
        client.newCall(req).execute().use { resp ->
            DebugLogger.http("DELETE", url, resp.code, System.currentTimeMillis() - t0)
            if (!resp.isSuccessful && resp.code != 404) {
                throw IOException("Hapus WebDAV gagal (HTTP ${resp.code})")
            }
        }
    }

    suspend fun fetchHeaderBytes(baseUrl: String, user: String, pass: String, relPath: String): ByteArray? =
        withContext(Dispatchers.IO) {
            if (baseUrl.isBlank() || user.isBlank() || pass.isBlank()) return@withContext null
            runCatching {
                val req = Request.Builder()
                    .url(joinUrl(baseUrl, relPath))
                    .get()
                    .header("Authorization", basicAuth(user, pass))
                    .header("Range", "bytes=0-31")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) return@runCatching null
                    resp.body?.byteStream()?.use { input ->
                        val buf = ByteArray(32)
                        var read = 0
                        while (read < 32) {
                            val n = input.read(buf, read, 32 - read)
                            if (n <= 0) break
                            read += n
                        }
                        if (read > 0) buf.copyOf(read) else null
                    }
                }
            }.getOrNull()
        }

    suspend fun fetchBytes(baseUrl: String, user: String, pass: String, relPath: String, maxBytes: Int = 3 * 1024 * 1024): ByteArray? =
        withContext(Dispatchers.IO) {
            if (baseUrl.isBlank() || user.isBlank() || pass.isBlank()) return@withContext null
            runCatching {
                val req = Request.Builder()
                    .url(joinUrl(baseUrl, relPath))
                    .get()
                    .header("Authorization", basicAuth(user, pass))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val body = resp.body ?: return@runCatching null
                    if (body.contentLength() > maxBytes) return@runCatching null
                    body.byteStream().use { input ->
                        val baos = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16384)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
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

    fun mediaStreamInfo(baseUrl: String, user: String, pass: String, relPath: String): Pair<String, Map<String, String>> =
        joinUrl(baseUrl, relPath) to mapOf("Authorization" to basicAuth(user, pass))
}
