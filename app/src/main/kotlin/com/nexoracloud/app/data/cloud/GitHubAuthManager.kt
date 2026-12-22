package com.nexoracloud.app.data.cloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom

data class GitHubOAuthResult(
    val ok: Boolean,
    val username: String = "",
    val accessToken: String = "",
    val message: String = "",
)

data class GitHubDevicePrompt(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSec: Int,
    val intervalSec: Int,
)

sealed class GitHubAuthStart {
    data object WebBrowserLaunched : GitHubAuthStart()
    data class DeviceCodeReady(val prompt: GitHubDevicePrompt) : GitHubAuthStart()
    data class NeedsClientId(val reason: String) : GitHubAuthStart()
    data class Error(val message: String) : GitHubAuthStart()
}

/**
 * Pengelola autentikasi GitHub (OAuth deep-link callback, Device Flow, & validasi PAT opsional).
 */
object GitHubAuthManager {
    const val DEFAULT_REDIRECT_URI = "com.nexoracloud.app:/githuboauth"
    private const val AUTH_URL = "https://github.com/login/oauth/authorize"
    private const val TOKEN_URL = "https://github.com/login/oauth/access_token"
    private const val DEVICE_CODE_URL = "https://github.com/login/device/code"
    private const val SP_GH_OAUTH = "nexora_github_oauth"

    private val _lastEvent = MutableStateFlow<GitHubOAuthResult?>(null)
    val lastEvent: StateFlow<GitHubOAuthResult?> = _lastEvent.asStateFlow()

    fun clearEvent() {
        _lastEvent.value = null
    }

    /**
     * Memulai 1-tap GitHub OAuth:
     * - Jika `gh_client_id` & `gh_client_secret` diisi, langsung membuka Chrome Custom Tabs OAuth deep-link.
     * - Jika hanya `gh_client_id` diisi, otomatis memulai GitHub Device Flow (`login/device/code`).
     * - Jika `gh_client_id` belum diisi, memberi sinyal rapi agar user mengisi Client ID atau memakai PAT.
     */
    suspend fun startOneTapOAuth(ctx: Context, settings: SettingsStore): GitHubAuthStart {
        val clientId = settings.str("gh_client_id").trim()
        val clientSecret = settings.str("gh_client_secret").trim()
        val redirectUri = settings.str("gh_redirect_uri", DEFAULT_REDIRECT_URI).trim().ifEmpty { DEFAULT_REDIRECT_URI }
        val scopes = settings.activeGitHubScopes().joinToString(" ").ifBlank { "repo read:user" }

        if (clientId.isBlank()) {
            return GitHubAuthStart.NeedsClientId(
                "GitHub OAuth Client ID belum dikonfigurasi. Isi Client ID pada Metode Lanjutan atau tempel Personal Access Token (PAT).",
            )
        }

        if (clientSecret.isNotBlank()) {
            return launchWebOAuth(ctx, clientId, redirectUri, scopes)
        }

        return requestDeviceCode(clientId, scopes)
    }

    private fun launchWebOAuth(ctx: Context, clientId: String, redirectUri: String, scopes: String): GitHubAuthStart {
        return try {
            val stateBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val state = Base64.encodeToString(stateBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            ctx.applicationContext.getSharedPreferences(SP_GH_OAUTH, Context.MODE_PRIVATE).edit()
                .putString("state", state)
                .putString("redirect", redirectUri)
                .apply()

            fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
            val url = "$AUTH_URL?client_id=${enc(clientId)}&redirect_uri=${enc(redirectUri)}&scope=${enc(scopes)}&state=${enc(state)}"
            DebugLogger.auth("INFO", "Membuka GitHub OAuth via Chrome Custom Tabs", "redirect=$redirectUri scopes=$scopes")
            val customTabs = CustomTabsIntent.Builder().setShowTitle(true).build()
            customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            customTabs.launchUrl(ctx, Uri.parse(url))
            GitHubAuthStart.WebBrowserLaunched
        } catch (e: Exception) {
            GitHubAuthStart.Error(e.message ?: "Gagal membuka browser GitHub OAuth")
        }
    }

    private suspend fun requestDeviceCode(clientId: String, scopes: String): GitHubAuthStart = withContext(Dispatchers.IO) {
        try {
            fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
            val body = "client_id=${enc(clientId)}&scope=${enc(scopes)}".toByteArray(Charsets.UTF_8)
            val r = Http.request(
                "POST",
                DEVICE_CODE_URL,
                mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/x-www-form-urlencoded",
                ),
                body,
            )
            if (!r.ok) {
                return@withContext GitHubAuthStart.Error("GitHub Device Flow gagal (HTTP ${r.code}): ${r.text.take(180)}")
            }
            val j = JSONObject(r.text)
            val err = j.optString("error")
            if (err.isNotBlank()) {
                return@withContext GitHubAuthStart.Error(j.optString("error_description", err))
            }
            val prompt = GitHubDevicePrompt(
                deviceCode = j.getString("device_code"),
                userCode = j.getString("user_code"),
                verificationUri = j.optString("verification_uri", "https://github.com/login/device"),
                expiresInSec = j.optInt("expires_in", 900),
                intervalSec = j.optInt("interval", 5).coerceAtLeast(5),
            )
            DebugLogger.auth("INFO", "Kode GitHub Device Flow siap (${prompt.userCode})")
            GitHubAuthStart.DeviceCodeReady(prompt)
        } catch (e: Exception) {
            GitHubAuthStart.Error(e.message ?: "Gagal memulai GitHub Device Flow")
        }
    }

    suspend fun pollDeviceToken(
        settings: SettingsStore,
        clientId: String,
        prompt: GitHubDevicePrompt,
    ): GitHubOAuthResult = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + prompt.expiresInSec * 1000L
        var intervalMs = prompt.intervalSec * 1000L
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        while (System.currentTimeMillis() < deadline) {
            delay(intervalMs)
            val body = ("client_id=${enc(clientId)}" +
                "&device_code=${enc(prompt.deviceCode)}" +
                "&grant_type=${enc("urn:ietf:params:oauth:grant-type:device_code")}")
                .toByteArray(Charsets.UTF_8)
            val r = Http.request(
                "POST",
                TOKEN_URL,
                mapOf("Accept" to "application/json", "Content-Type" to "application/x-www-form-urlencoded"),
                body,
            )
            if (!r.ok) continue
            val j = JSONObject(r.text)
            val tok = j.optString("access_token")
            if (tok.isNotBlank()) {
                return@withContext finalizeToken(settings, tok)
            }
            when (j.optString("error")) {
                "authorization_pending" -> continue
                "slow_down" -> intervalMs += 5_000L
                "expired_token", "access_denied" -> {
                    val out = GitHubOAuthResult(false, message = j.optString("error_description", "Otorisasi dibatalkan/kedaluwarsa"))
                    _lastEvent.value = out
                    return@withContext out
                }
            }
        }
        val expired = GitHubOAuthResult(false, message = "Waktu kode Device Flow GitHub habis.")
        _lastEvent.value = expired
        expired
    }

    suspend fun handleRedirectUri(ctx: Context, settings: SettingsStore, uri: Uri): GitHubOAuthResult? {
        val code = uri.getQueryParameter("code")
        val err = uri.getQueryParameter("error")
        if (err != null) {
            val res = GitHubOAuthResult(false, message = "GitHub OAuth ditolak: $err")
            DebugLogger.auth("WARN", res.message)
            _lastEvent.value = res
            return res
        }
        if (code.isNullOrBlank()) return null

        val sp = ctx.applicationContext.getSharedPreferences(SP_GH_OAUTH, Context.MODE_PRIVATE)
        val savedState = sp.getString("state", "")
        val incomingState = uri.getQueryParameter("state")
        if (!savedState.isNullOrBlank() && savedState != incomingState) {
            val res = GitHubOAuthResult(false, message = "State GitHub OAuth tidak cocok.")
            DebugLogger.auth("ERROR", res.message)
            _lastEvent.value = res
            return res
        }
        val redirectUri = sp.getString("redirect", DEFAULT_REDIRECT_URI).orEmpty().ifEmpty { DEFAULT_REDIRECT_URI }
        sp.edit().clear().apply()

        val clientId = settings.str("gh_client_id").trim()
        val clientSecret = settings.str("gh_client_secret").trim()
        return withContext(Dispatchers.IO) {
            try {
                fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
                val body = ("client_id=${enc(clientId)}" +
                    "&client_secret=${enc(clientSecret)}" +
                    "&code=${enc(code)}" +
                    "&redirect_uri=${enc(redirectUri)}")
                    .toByteArray(Charsets.UTF_8)
                val r = Http.request(
                    "POST",
                    TOKEN_URL,
                    mapOf("Accept" to "application/json", "Content-Type" to "application/x-www-form-urlencoded"),
                    body,
                )
                val j = runCatching { JSONObject(r.text) }.getOrNull()
                val token = j?.optString("access_token").orEmpty()
                if (!r.ok || token.isBlank()) {
                    val msg = j?.optString("error_description")?.takeIf { it.isNotBlank() } ?: "Gagal menukar kode GitHub (HTTP ${r.code})"
                    val out = GitHubOAuthResult(false, message = msg)
                    DebugLogger.auth("ERROR", msg, r.text)
                    _lastEvent.value = out
                    return@withContext out
                }
                finalizeToken(settings, token)
            } catch (e: Exception) {
                val out = GitHubOAuthResult(false, message = e.message ?: "Kesalahan GitHub OAuth")
                DebugLogger.auth("ERROR", out.message)
                _lastEvent.value = out
                out
            }
        }
    }

    suspend fun verifyAndSavePat(settings: SettingsStore, pat: String): GitHubOAuthResult = withContext(Dispatchers.IO) {
        val clean = pat.trim()
        if (clean.isBlank()) {
            return@withContext GitHubOAuthResult(false, message = "Personal Access Token (PAT) kosong.")
        }
        finalizeToken(settings, clean)
    }

    private suspend fun finalizeToken(settings: SettingsStore, token: String): GitHubOAuthResult {
        return try {
            val user = GitHubApi.verifyUser(token, settings.str("gh_api"))
            settings.put("gh_token", token)
            settings.put("gh_user", user)
            val out = GitHubOAuthResult(
                ok = true,
                username = user,
                accessToken = token,
                message = "GitHub terhubung sebagai @$user",
            )
            DebugLogger.auth("OK", out.message)
            Graph.log.ok("Login GitHub berhasil: @$user")
            _lastEvent.value = out
            out
        } catch (e: Exception) {
            val out = GitHubOAuthResult(false, message = e.message ?: "Token GitHub ditolak")
            DebugLogger.auth("ERROR", out.message)
            _lastEvent.value = out
            out
        }
    }

    fun logout(settings: SettingsStore) {
        settings.clearProviderSession(SettingsStore.PROVIDER_GITHUB)
        clearEvent()
        DebugLogger.auth("INFO", "Logout sesi GitHub selesai")
    }
}
