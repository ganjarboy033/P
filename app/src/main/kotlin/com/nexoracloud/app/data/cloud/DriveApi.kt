package com.nexoracloud.app.data.cloud

import android.content.Context
import android.net.Uri
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant

/** Port dari bagian Google Drive di cloudApis.ts (token akses dimasukkan pengguna, sama seperti versi web). */
object DriveApi {
    private const val BASE = "https://www.googleapis.com/drive/v3"
    private fun auth(token: String) = mapOf("Authorization" to "Bearer ${token.trim()}")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    suspend fun testToken(token: String): String = withContext(Dispatchers.IO) {
        val r = Http.request("GET", "$BASE/about?fields=user(emailAddress,displayName)", auth(token))
        if (!r.ok) throw IOException("Google Drive API HTTP ${r.code} (token kedaluwarsa? buat token baru)")
        val u = JSONObject(r.text).optJSONObject("user")
        u?.optString("emailAddress")?.takeIf { it.isNotEmpty() } ?: u?.optString("displayName") ?: "Akun Google"
    }

    private fun ensureFolderPath(token: String, folderPath: String): String {
        val clean = folderPath.trim('/')
        if (clean.isEmpty()) return "root"
        var parent = "root"
        for (seg in clean.split('/').filter { it.isNotEmpty() }) {
            val q = enc("name='${seg.replace("'", "\\'")}' and mimeType='application/vnd.google-apps.folder' and '$parent' in parents and trashed=false")
            val find = Http.request("GET", "$BASE/files?q=$q&fields=files(id,name)&pageSize=1", auth(token))
            if (find.ok) {
                val id = JSONObject(find.text).optJSONArray("files")?.optJSONObject(0)?.optString("id").orEmpty()
                if (id.isNotEmpty()) { parent = id; continue }
            }
            val body = JSONObject().put("name", seg).put("mimeType", "application/vnd.google-apps.folder").put("parents", JSONArray().put(parent)).toString().toByteArray()
            val create = Http.request("POST", "$BASE/files?fields=id", auth(token) + ("Content-Type" to "application/json"), body)
            if (!create.ok) throw IOException("Gagal membuat folder Drive \"$seg\" (HTTP ${create.code})")
            parent = JSONObject(create.text).getString("id")
        }
        return parent
    }

    suspend fun upload(
        ctx: Context, token: String, uri: Uri, name: String, mime: String, folder: String, size: Long,
        onProgress: (done: Long, total: Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        require(token.isNotBlank()) { "Google Access Token belum diisi." }
        // Pastikan panjang konten diketahui (stage ke cache bila perlu)
        var staged: File? = null
        var length = size
        var openStream: () -> java.io.InputStream? = { ctx.contentResolver.openInputStream(uri) }
        if (length <= 0L) {
            val f = File(ctx.cacheDir, "drive_stage_${System.nanoTime()}").also { staged = it }
            ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } ?: throw IOException("Tidak dapat membuka berkas lokal.")
            length = f.length()
            openStream = { f.inputStream() }
        }
        try {
            val parent = ensureFolderPath(token, folder)
            val m = mime.ifEmpty { "application/octet-stream" }
            val initHeaders = auth(token) + mapOf(
                "Content-Type" to "application/json; charset=UTF-8",
                "X-Upload-Content-Type" to m,
                "X-Upload-Content-Length" to length.toString(),
            )
            val init = Http.request(
                "POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id", initHeaders,
                JSONObject().put("name", name).put("parents", JSONArray().put(parent)).toString().toByteArray(),
            )
            if (!init.ok) throw IOException("Inisiasi unggahan Drive gagal (HTTP ${init.code}): ${init.text.take(140)}")
            val url = init.headers["location"] ?: throw IOException("Drive tidak mengembalikan URL unggahan.")
            val total = length
            val put = openStream()!!.use { input ->
                Http.sendStream("PUT", url, mapOf("Content-Type" to m), input, total) { onProgress(it, total) }
            }
            if (!put.ok) throw IOException("Unggahan Drive gagal (HTTP ${put.code}): ${put.text.take(140)}")
            JSONObject(put.text.ifEmpty { "{}" }).optString("id")
        } finally {
            staged?.delete()
        }
    }

    suspend fun download(
        token: String,
        fileId: String,
        mime: String,
        dest: File,
        onProgress: (Long, Long) -> Unit,
        ctx: Context? = null,
        knownSize: Long = -1L,
        onTelemetry: ((com.nexoracloud.app.transfer.TurboTelemetry) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        val url = if (mime.startsWith("application/vnd.google-apps."))
            "$BASE/files/${enc(fileId)}/export?mimeType=application/pdf" else "$BASE/files/${enc(fileId)}?alt=media"
        com.nexoracloud.app.transfer.TurboDownloadEngine.downloadToFile(
            url = url,
            headers = auth(token),
            dest = dest,
            ctx = ctx,
            knownSize = knownSize,
            onProgress = onProgress,
            onTelemetry = onTelemetry,
        )
    }

    suspend fun delete(token: String, fileId: String) = withContext(Dispatchers.IO) {
        val r = Http.request("DELETE", "$BASE/files/${enc(fileId)}", auth(token))
        if (!r.ok && r.code != 404) throw IOException("Hapus Drive gagal (HTTP ${r.code})")
    }

    suspend fun fetchHeaderBytes(token: String, fileId: String): ByteArray? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        runCatching { Http.fetchHeaderBytes("$BASE/files/${enc(fileId)}?alt=media", auth(token), 32) }.getOrNull()
    }

    suspend fun fetchThumbnailBytes(token: String, fileId: String, thumbUrl: String): ByteArray? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        if (thumbUrl.isNotBlank()) {
            runCatching { Http.fetchBytes(thumbUrl, auth(token), 1024 * 1024) }.getOrNull()?.let { return@withContext it }
        }
        runCatching { Http.fetchBytes("$BASE/files/${enc(fileId)}?alt=media", auth(token), 3 * 1024 * 1024) }.getOrNull()
    }

    fun mediaStreamInfo(token: String, fileId: String): Pair<String, Map<String, String>> =
        "$BASE/files/${enc(fileId)}?alt=media" to auth(token)

    suspend fun listFiles(token: String): List<RemoteFile> = withContext(Dispatchers.IO) {
        require(token.isNotBlank()) { "Access token Google tidak tersedia." }
        val rootRes = Http.request("GET", "$BASE/files/root?fields=id", auth(token))
        if (!rootRes.ok) throw IOException("Gagal membaca Drive root (HTTP ${rootRes.code})")
        val rootId = JSONObject(rootRes.text).getString("id")
        class Node(
            val id: String,
            val name: String,
            val mime: String,
            val parent: String?,
            val size: Long,
            val modified: Long,
            val thumb: String,
            val durationMs: Long,
            val width: Int,
            val height: Int,
        )
        val nodes = ArrayList<Node>()
        var pageToken: String? = null
        do {
            val fields = enc("nextPageToken,files(id,name,mimeType,parents,size,modifiedTime,thumbnailLink,videoMediaMetadata(durationMillis,width,height),imageMediaMetadata(width,height))")
            val url = "$BASE/files?pageSize=200&q=${enc("trashed=false")}&fields=$fields" + (pageToken?.let { "&pageToken=${enc(it)}" } ?: "")
            val r = Http.request("GET", url, auth(token))
            if (!r.ok) throw IOException("Gagal memuat Drive (HTTP ${r.code})")
            val o = JSONObject(r.text)
            val arr = o.optJSONArray("files") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                val ms = runCatching { Instant.parse(f.optString("modifiedTime")).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
                val vMeta = f.optJSONObject("videoMediaMetadata")
                val iMeta = f.optJSONObject("imageMediaMetadata")
                val durMs = vMeta?.optString("durationMillis", "0")?.toLongOrNull() ?: 0L
                val w = vMeta?.optInt("width", 0)?.takeIf { it > 0 } ?: iMeta?.optInt("width", 0) ?: 0
                val h = vMeta?.optInt("height", 0)?.takeIf { it > 0 } ?: iMeta?.optInt("height", 0) ?: 0
                nodes += Node(
                    f.getString("id"),
                    f.getString("name"),
                    f.optString("mimeType"),
                    f.optJSONArray("parents")?.optString(0),
                    f.optString("size", "0").toLongOrNull() ?: 0L,
                    ms,
                    f.optString("thumbnailLink"),
                    durMs,
                    w,
                    h,
                )
            }
            pageToken = if (o.has("nextPageToken")) o.getString("nextPageToken") else null
        } while (pageToken != null && nodes.size < 1000)
        val byId = nodes.associateBy { it.id }
        fun pathOf(n: Node): String {
            val parts = ArrayList<String>()
            var cur = n.parent
            var depth = 0
            while (cur != null && cur != rootId && depth++ < 25) {
                val p = byId[cur] ?: break
                parts.add(0, p.name)
                cur = p.parent
            }
            return parts.joinToString("/")
        }
        nodes.filter { it.mime != "application/vnd.google-apps.folder" }
            .map {
                RemoteFile(
                    source = "gdrive",
                    id = it.id,
                    name = it.name,
                    folder = pathOf(it),
                    sizeBytes = it.size,
                    mime = it.mime.ifEmpty { mimeFromName(it.name) },
                    dateMs = it.modified,
                    extra = it.thumb,
                    durationMs = it.durationMs,
                    width = it.width,
                    height = it.height,
                )
            }
    }
}
