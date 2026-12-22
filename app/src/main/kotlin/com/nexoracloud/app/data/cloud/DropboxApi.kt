package com.nexoracloud.app.data.cloud

import android.content.Context
import android.net.Uri
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Klien Dropbox HTTP v2 API berbasis OkHttp (`list_folder`, `upload` / `upload_session`, `download`, `delete_v2`, `get_temporary_link`).
 */
object DropboxApi {
    private const val API_RPC = "https://api.dropboxapi.com/2"
    private const val API_CONTENT = "https://content.dropboxapi.com/2"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private fun normalizePath(folder: String): String {
        val clean = folder.trim().trim('/')
        return if (clean.isEmpty()) "" else "/$clean"
    }

    suspend fun testToken(token: String): String = withContext(Dispatchers.IO) {
        require(token.isNotBlank()) { "Access Token Dropbox belum diisi." }
        val req = Request.Builder()
            .url("$API_RPC/users/get_current_account")
            .post(RequestBody.create("application/json".toMediaTypeOrNull(), "null"))
            .header("Authorization", "Bearer ${token.trim()}")
            .build()
        val t0 = System.currentTimeMillis()
        client.newCall(req).execute().use { resp ->
            val txt = resp.body?.string().orEmpty()
            DebugLogger.http("POST", "$API_RPC/users/get_current_account", resp.code, System.currentTimeMillis() - t0)
            if (!resp.isSuccessful) throw IOException("Dropbox API HTTP ${resp.code}: ${txt.take(150)}")
            val j = JSONObject(txt)
            j.optString("email").takeIf { it.isNotBlank() }
                ?: j.optJSONObject("name")?.optString("display_name")
                ?: "Akun Dropbox"
        }
    }

    suspend fun listFiles(token: String, folder: String): List<RemoteFile> = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext emptyList()
        val out = ArrayList<RemoteFile>()
        val basePath = normalizePath(folder)
        var cursor: String? = null
        var hasMore = true

        while (hasMore && out.size < 1000) {
            val url = if (cursor == null) "$API_RPC/files/list_folder" else "$API_RPC/files/list_folder/continue"
            val payload = if (cursor == null) {
                JSONObject().put("path", basePath).put("recursive", true).put("include_deleted", false).toString()
            } else {
                JSONObject().put("cursor", cursor).toString()
            }
            val req = Request.Builder()
                .url(url)
                .post(RequestBody.create("application/json".toMediaTypeOrNull(), payload))
                .header("Authorization", "Bearer ${token.trim()}")
                .build()
            val t0 = System.currentTimeMillis()
            val (code, txt) = client.newCall(req).execute().use { r ->
                val t = r.body?.string().orEmpty()
                DebugLogger.http("POST", url, r.code, System.currentTimeMillis() - t0)
                r.code to t
            }
            if (code == 409 && cursor == null && basePath.isNotEmpty()) {
                // Folder tujuan belum dibuat di Dropbox -> kembalikan kosong saja
                return@withContext emptyList()
            }
            if (code !in 200..299) {
                throw IOException("Gagal memuat Dropbox (HTTP $code): ${txt.take(160)}")
            }
            val j = JSONObject(txt)
            val entries = j.optJSONArray("entries") ?: JSONArray()
            for (i in 0 until entries.length()) {
                val e = entries.getJSONObject(i)
                if (e.optString(".tag") != "file") continue
                val pathDisplay = e.optString("path_display").ifBlank { e.optString("path_lower") }
                val name = e.optString("name").ifBlank { pathDisplay.substringAfterLast('/') }
                val parent = pathDisplay.substringBeforeLast('/', "").trim('/')
                val modified = runCatching {
                    Instant.parse(e.optString("server_modified").ifBlank { e.optString("client_modified") }).toEpochMilli()
                }.getOrDefault(System.currentTimeMillis())
                out += RemoteFile(
                    source = "dropbox",
                    id = pathDisplay,
                    name = name,
                    folder = parent,
                    sizeBytes = e.optLong("size", 0L),
                    mime = mimeFromName(name),
                    dateMs = modified,
                    extra = e.optString("rev"),
                )
            }
            hasMore = j.optBoolean("has_more", false)
            cursor = j.optString("cursor").takeIf { it.isNotBlank() }
        }
        out
    }

    suspend fun upload(
        ctx: Context,
        token: String,
        uri: Uri,
        name: String,
        folder: String,
        size: Long,
        onProgress: (done: Long, total: Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        require(token.isNotBlank()) { "Access Token Dropbox diperlukan." }
        val baseDir = normalizePath(folder)
        val remotePath = "$baseDir/${name.trim('/')}"
        var staged: File? = null
        var length = size
        if (length <= 0L) {
            val f = File(ctx.cacheDir, "dbx_stage_${System.nanoTime()}").also { staged = it }
            ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
                ?: throw IOException("Tidak dapat membuka berkas lokal.")
            length = f.length()
        }
        try {
            val apiArg = JSONObject()
                .put("path", remotePath)
                .put("mode", "add")
                .put("autorename", true)
                .put("mute", false)
                .toString()
            val body = object : RequestBody() {
                override fun contentType() = "application/octet-stream".toMediaTypeOrNull()
                override fun contentLength() = length
                override fun writeTo(sink: BufferedSink) {
                    val stream = staged?.inputStream() ?: ctx.contentResolver.openInputStream(uri)
                        ?: throw IOException("Gagal membaca berkas lokal untuk Dropbox.")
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
            val req = Request.Builder()
                .url("$API_CONTENT/files/upload")
                .post(body)
                .header("Authorization", "Bearer ${token.trim()}")
                .header("Dropbox-API-Arg", apiArg)
                .build()
            client.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                DebugLogger.http("POST", "$API_CONTENT/files/upload", resp.code, System.currentTimeMillis() - t0)
                if (!resp.isSuccessful) throw IOException("Unggah Dropbox gagal (HTTP ${resp.code}): ${txt.take(150)}")
                JSONObject(txt).optString("path_display", remotePath)
            }
        } finally {
            staged?.delete()
        }
    }

    suspend fun download(
        token: String,
        path: String,
        dest: File,
        onProgress: (Long, Long) -> Unit,
        ctx: Context? = null,
        knownSize: Long = -1L,
        onTelemetry: ((com.nexoracloud.app.transfer.TurboTelemetry) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        val arg = JSONObject().put("path", path).toString()
        val t0 = System.currentTimeMillis()
        com.nexoracloud.app.transfer.TurboDownloadEngine.downloadToFile(
            url = "$API_CONTENT/files/download",
            headers = mapOf(
                "Authorization" to "Bearer ${token.trim()}",
                "Dropbox-API-Arg" to arg,
            ),
            dest = dest,
            ctx = ctx,
            method = "POST",
            knownSize = knownSize,
            onProgress = onProgress,
            onTelemetry = onTelemetry,
        )
        DebugLogger.http("POST", "$API_CONTENT/files/download", 200, System.currentTimeMillis() - t0, "unduh ${dest.name}")
    }

    suspend fun delete(token: String, path: String) = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("path", path).toString()
        val req = Request.Builder()
            .url("$API_RPC/files/delete_v2")
            .post(RequestBody.create("application/json".toMediaTypeOrNull(), payload))
            .header("Authorization", "Bearer ${token.trim()}")
            .build()
        val t0 = System.currentTimeMillis()
        client.newCall(req).execute().use { resp ->
            DebugLogger.http("POST", "$API_RPC/files/delete_v2", resp.code, System.currentTimeMillis() - t0)
            if (!resp.isSuccessful) throw IOException("Hapus Dropbox gagal (HTTP ${resp.code})")
        }
    }

    suspend fun fetchHeaderBytes(token: String, path: String): ByteArray? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        runCatching {
            val arg = JSONObject().put("path", path).toString()
            val req = Request.Builder()
                .url("$API_CONTENT/files/download")
                .post(RequestBody.create(null, ByteArray(0)))
                .header("Authorization", "Bearer ${token.trim()}")
                .header("Dropbox-API-Arg", arg)
                .header("Range", "bytes=0-31")
                .build()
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

    suspend fun fetchThumbnailBytes(token: String, path: String): ByteArray? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        runCatching {
            val thumbArg = JSONObject()
                .put("resource", JSONObject().put(".tag", "path").put("path", path))
                .put("format", "jpeg")
                .put("size", "w256h256")
                .toString()
            val tReq = Request.Builder()
                .url("$API_CONTENT/files/get_thumbnail_v2")
                .post(RequestBody.create(null, ByteArray(0)))
                .header("Authorization", "Bearer ${token.trim()}")
                .header("Dropbox-API-Arg", thumbArg)
                .build()
            client.newCall(tReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    return@runCatching resp.body?.bytes()
                }
            }
            val dlArg = JSONObject().put("path", path).toString()
            val dReq = Request.Builder()
                .url("$API_CONTENT/files/download")
                .post(RequestBody.create(null, ByteArray(0)))
                .header("Authorization", "Bearer ${token.trim()}")
                .header("Dropbox-API-Arg", dlArg)
                .build()
            client.newCall(dReq).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body ?: return@runCatching null
                if (body.contentLength() > 3 * 1024 * 1024) return@runCatching null
                body.byteStream().use { inp ->
                    val baos = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    var total = 0
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > 3 * 1024 * 1024) return@runCatching null
                        baos.write(buf, 0, n)
                    }
                    baos.toByteArray()
                }
            }
        }.getOrNull()
    }

    suspend fun getTemporaryLink(token: String, path: String): String = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("path", path).toString()
        val req = Request.Builder()
            .url("$API_RPC/files/get_temporary_link")
            .post(RequestBody.create("application/json".toMediaTypeOrNull(), payload))
            .header("Authorization", "Bearer ${token.trim()}")
            .build()
        client.newCall(req).execute().use { resp ->
            val txt = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("Gagal memuat tautan sementara Dropbox (HTTP ${resp.code})")
            JSONObject(txt).getString("link")
        }
    }
}
