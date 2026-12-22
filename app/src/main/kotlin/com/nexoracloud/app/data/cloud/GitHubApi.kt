package com.nexoracloud.app.data.cloud

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder

/** Port dari bagian GitHub di cloudApis.ts. */
object GitHubApi {
    private fun base(api: String) = api.trim().trimEnd('/').ifEmpty { "https://api.github.com" }
    private fun headers(token: String, raw: Boolean = false): Map<String, String> {
        val h = HashMap<String, String>()
        h["Accept"] = if (raw) "application/vnd.github.raw+json" else "application/vnd.github+json"
        h["X-GitHub-Api-Version"] = "2022-11-28"
        if (token.isNotBlank()) h["Authorization"] = "Bearer ${token.trim()}"
        return h
    }
    private fun encPath(p: String) = p.split('/').filter { it.isNotEmpty() }.joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    suspend fun verifyUser(token: String, api: String = ""): String = withContext(Dispatchers.IO) {
        val r = Http.request("GET", "${base(api)}/user", headers(token))
        if (!r.ok) throw IOException("GitHub PAT ditolak (HTTP ${r.code})")
        JSONObject(r.text).optString("login", "")
    }

    suspend fun listRepos(token: String, api: String = ""): List<RepoEntry> = withContext(Dispatchers.IO) {
        require(token.isNotBlank()) { "Personal Access Token (PAT) GitHub diperlukan." }
        val out = ArrayList<RepoEntry>()
        for (page in 1..3) {
            val r = Http.request("GET", "${base(api)}/user/repos?per_page=100&sort=updated&page=$page", headers(token))
            if (!r.ok) throw IOException("Gagal memuat repositori (HTTP ${r.code})")
            val arr = JSONArray(r.text)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += RepoEntry(o.getString("full_name"), o.optBoolean("private"), o.optString("default_branch", "main").ifEmpty { "main" })
            }
            if (arr.length() < 100) break
        }
        out
    }

    suspend fun createRepo(token: String, name: String, isPrivate: Boolean, api: String = ""): RepoEntry = withContext(Dispatchers.IO) {
        require(Regex("^[A-Za-z0-9_.-]{1,100}$").matches(name.trim())) { "Nama repo hanya boleh huruf, angka, titik, minus, dan garis bawah." }
        val body = JSONObject().put("name", name.trim()).put("private", isPrivate).put("auto_init", true)
            .put("description", "Penyimpanan Nexora Cloud").toString().toByteArray()
        val r = Http.request("POST", "${base(api)}/user/repos", headers(token) + ("Content-Type" to "application/json"), body)
        if (!r.ok) throw IOException("Gagal membuat repo (HTTP ${r.code}): ${r.text.take(140)}")
        val o = JSONObject(r.text)
        RepoEntry(o.getString("full_name"), o.optBoolean("private"), o.optString("default_branch", "main").ifEmpty { "main" })
    }

    suspend fun verifyRepo(repo: String, token: String, api: String = ""): String = withContext(Dispatchers.IO) {
        require(repo.trim().contains('/')) { "Format repo harus owner/repo." }
        val r = Http.request("GET", "${base(api)}/repos/${repo.trim()}", headers(token))
        if (!r.ok) throw IOException("Verifikasi repo gagal (HTTP ${r.code})")
        val o = JSONObject(r.text)
        val push = if (o.optJSONObject("permissions")?.optBoolean("push") == true) "ya" else "tidak"
        "OK: ${o.optString("full_name")} · ${if (o.optBoolean("private")) "privat" else "publik"} · akses tulis: $push"
    }

    suspend fun listFiles(repo: String, branch: String, token: String, api: String = ""): List<RemoteFile> = withContext(Dispatchers.IO) {
        val r = Http.request("GET", "${base(api)}/repos/$repo/git/trees/${URLEncoder.encode(branch, "UTF-8")}?recursive=1", headers(token))
        if (!r.ok) throw IOException("GitHub API HTTP ${r.code}")
        val tree = JSONObject(r.text).optJSONArray("tree") ?: JSONArray()
        val out = ArrayList<RemoteFile>()
        for (i in 0 until tree.length()) {
            val o = tree.getJSONObject(i)
            if (o.optString("type") != "blob") continue
            val path = o.getString("path")
            val name = path.substringAfterLast('/')
            out += RemoteFile("github", path, name, path.substringBeforeLast('/', ""), o.optLong("size"), mimeFromName(name), 0L, o.optString("sha"))
        }
        out
    }

    /** GitHub membatasi isi via Contents API ±25 MB; berkas lebih besar ditolak dengan pesan jelas. */
    suspend fun putFile(
        ctx: Context, repo: String, branch: String, token: String, path: String, uri: Uri, message: String, api: String = "",
    ): String = withContext(Dispatchers.IO) {
        require(token.isNotBlank()) { "Token PAT GitHub diperlukan untuk menulis ke repo." }
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Tidak dapat membuka berkas lokal.")
        if (bytes.size > 25 * 1024 * 1024) throw IOException("Berkas > 25 MB tidak didukung GitHub Contents API. Gunakan Telegram atau Drive.")
        val b = base(api)
        val ep = encPath(path)
        var existing: String? = null
        val check = Http.request("GET", "$b/repos/$repo/contents/$ep?ref=${URLEncoder.encode(branch, "UTF-8")}", headers(token))
        if (check.ok && check.text.isNotEmpty()) existing = runCatching { JSONObject(check.text).optString("sha") }.getOrNull()?.takeIf { it.isNotEmpty() }
        val body = JSONObject().put("message", message).put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("branch", branch)
        if (existing != null) body.put("sha", existing)
        val r = Http.request("PUT", "$b/repos/$repo/contents/$ep", headers(token) + ("Content-Type" to "application/json"), body.toString().toByteArray(), 180_000)
        if (!r.ok) throw IOException("Unggah GitHub gagal (HTTP ${r.code}): ${r.text.take(140)}")
        JSONObject(r.text).optJSONObject("content")?.optString("sha").orEmpty()
    }

    suspend fun download(
        repo: String,
        branch: String,
        token: String,
        path: String,
        dest: File,
        api: String = "",
        onProgress: (Long, Long) -> Unit,
        ctx: Context? = null,
        knownSize: Long = -1L,
        onTelemetry: ((com.nexoracloud.app.transfer.TurboTelemetry) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        com.nexoracloud.app.transfer.TurboDownloadEngine.downloadToFile(
            url = "${base(api)}/repos/$repo/contents/${encPath(path)}?ref=${URLEncoder.encode(branch, "UTF-8")}",
            headers = headers(token, raw = true),
            dest = dest,
            ctx = ctx,
            knownSize = knownSize,
            onProgress = onProgress,
            onTelemetry = onTelemetry,
        )
    }

    suspend fun delete(repo: String, branch: String, token: String, path: String, sha: String, api: String = "") = withContext(Dispatchers.IO) {
        require(token.isNotBlank()) { "Token PAT GitHub diperlukan untuk menghapus dari repo." }
        val body = JSONObject().put("message", "Hapus via Nexora").put("sha", sha).put("branch", branch).toString().toByteArray()
        val r = Http.request("DELETE", "${base(api)}/repos/$repo/contents/${encPath(path)}", headers(token) + ("Content-Type" to "application/json"), body)
        if (!r.ok) throw IOException("Hapus berkas GitHub gagal (HTTP ${r.code})")
    }

    suspend fun fetchHeaderBytes(repo: String, branch: String, token: String, path: String, api: String = ""): ByteArray? =
        withContext(Dispatchers.IO) {
            if (token.isBlank() || !repo.contains('/')) return@withContext null
            val url = "${base(api)}/repos/$repo/contents/${encPath(path)}?ref=${URLEncoder.encode(branch, "UTF-8")}"
            runCatching { Http.fetchHeaderBytes(url, headers(token, raw = true), 32) }.getOrNull()
        }

    fun mediaStreamInfo(repo: String, branch: String, token: String, path: String, api: String = ""): Pair<String, Map<String, String>> =
        "${base(api)}/repos/$repo/contents/${encPath(path)}?ref=${URLEncoder.encode(branch, "UTF-8")}" to headers(token, raw = true)

    suspend fun fetchRawBytes(repo: String, branch: String, token: String, path: String, api: String = ""): ByteArray? =
        withContext(Dispatchers.IO) {
            if (token.isBlank() || !repo.contains('/')) return@withContext null
            val url = "${base(api)}/repos/$repo/contents/${encPath(path)}?ref=${URLEncoder.encode(branch, "UTF-8")}"
            runCatching { Http.fetchBytes(url, headers(token, raw = true), 3 * 1024 * 1024) }.getOrNull()
        }
}
