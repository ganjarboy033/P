package com.nexoracloud.app.data.cloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

data class DropboxOAuthResult(
    val ok: Boolean,
    val accountLabel: String = "",
    val accessToken: String = "",
    val message: String = "",
)

/**
 * Pengelola autentikasi Dropbox (OAuth 2.0 PKCE Chrome Custom Tabs + Auto-Refresh + Direct Token / Refresh Token).
 */
object DropboxAuthManager {
    const val DEFAULT_REDIRECT_URI = "com.nexoracloud.app:/dropboxoauth"
    private const val AUTH_URL = "https://www.dropbox.com/oauth2/authorize"
    private const val TOKEN_URL = "https://api.dropboxapi.com/oauth2/token"
    private const val SP_PKCE = "nexora_dropbox_oauth_pkce"

    private val _lastEvent = MutableStateFlow<DropboxOAuthResult?>(null)
    val lastEvent: StateFlow<DropboxOAuthResult?> = _lastEvent.asStateFlow()

    fun clearEvent() {
        _lastEvent.value = null
    }

    fun launchOAuthBrowser(ctx: Context, settings: SettingsStore): Result<Unit> = runCatching {
        val appKey = settings.str("dropbox_app_key").trim()
        require(appKey.isNotBlank()) {
            "App Key (Client ID) Dropbox belum diisi. Isi pada pengaturan Dropbox atau gunakan metode Tempel Token Langsung."
        }
        val redirectUri = settings.str("dropbox_redirect_uri", DEFAULT_REDIRECT_URI).trim().ifEmpty { DEFAULT_REDIRECT_URI }

        val verifierBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        val stateBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val state = Base64.encodeToString(stateBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        ctx.applicationContext.getSharedPreferences(SP_PKCE, Context.MODE_PRIVATE).edit()
            .putString("verifier", verifier)
            .putString("state", state)
            .putString("redirect", redirectUri)
            .apply()

        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        val url = "$AUTH_URL" +
            "?client_id=${enc(appKey)}" +
            "&redirect_uri=${enc(redirectUri)}" +
            "&response_type=code" +
            "&token_access_type=offline" +
            "&code_challenge=${enc(challenge)}" +
            "&code_challenge_method=S256" +
            "&state=${enc(state)}"

        DebugLogger.auth("INFO", "Membuka Dropbox OAuth 2.0 PKCE", "redirect=$redirectUri")
        val customTabs = CustomTabsIntent.Builder().setShowTitle(true).build()
        customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        customTabs.launchUrl(ctx, Uri.parse(url))
    }

    suspend fun handleRedirectUri(ctx: Context, settings: SettingsStore, uri: Uri): DropboxOAuthResult? {
        val err = uri.getQueryParameter("error")
        if (err != null) {
            val res = DropboxOAuthResult(false, message = "OAuth Dropbox ditolak: $err")
            DebugLogger.auth("WARN", res.message)
            _lastEvent.value = res
            return res
        }
        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank()) return null

        val sp = ctx.applicationContext.getSharedPreferences(SP_PKCE, Context.MODE_PRIVATE)
        val savedState = sp.getString("state", "")
        val incomingState = uri.getQueryParameter("state")
        if (!savedState.isNullOrBlank() && savedState != incomingState) {
            val res = DropboxOAuthResult(false, message = "State OAuth Dropbox tidak cocok.")
            DebugLogger.auth("ERROR", res.message)
            _lastEvent.value = res
            return res
        }
        val verifier = sp.getString("verifier", "").orEmpty()
        val redirectUri = sp.getString("redirect", DEFAULT_REDIRECT_URI).orEmpty().ifEmpty { DEFAULT_REDIRECT_URI }
        sp.edit().clear().apply()

        val appKey = settings.str("dropbox_app_key").trim()
        val appSecret = settings.str("dropbox_app_secret").trim()
        return withContext(Dispatchers.IO) {
            try {
                fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
                val params = ArrayList<String>().apply {
                    add("code=${enc(code)}")
                    add("grant_type=authorization_code")
                    add("client_id=${enc(appKey)}")
                    add("redirect_uri=${enc(redirectUri)}")
                    if (verifier.isNotBlank()) add("code_verifier=${enc(verifier)}")
                    if (appSecret.isNotBlank()) add("client_secret=${enc(appSecret)}")
                }
                val r = Http.request(
                    "POST",
                    TOKEN_URL,
                    mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                    params.joinToString("&").toByteArray(Charsets.UTF_8),
                )
                if (!r.ok) {
                    val msg = runCatching { JSONObject(r.text).optString("error_description") }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: "Gagal menukar kode Dropbox (HTTP ${r.code})"
                    val out = DropboxOAuthResult(false, message = msg)
                    DebugLogger.auth("ERROR", msg, r.text)
                    _lastEvent.value = out
                    return@withContext out
                }
                val j = JSONObject(r.text)
                val accessToken = j.optString("access_token")
                val refreshToken = j.optString("refresh_token").takeIf { it.isNotBlank() }
                val expiresIn = j.optLong("expires_in", 14400L)
                val label = runCatching { DropboxApi.testToken(accessToken) }.getOrDefault("Akun Dropbox")
                saveTokens(settings, accessToken, refreshToken, expiresIn, label)
                val out = DropboxOAuthResult(
                    ok = true,
                    accountLabel = label,
                    accessToken = accessToken,
                    message = "Dropbox terhubung sebagai $label",
                )
                DebugLogger.auth("OK", out.message)
                Graph.log.ok("Login Dropbox berhasil: $label")
                _lastEvent.value = out
                out
            } catch (e: Exception) {
                val out = DropboxOAuthResult(false, message = e.message ?: "Kesalahan pertukaran token Dropbox")
                DebugLogger.auth("ERROR", out.message)
                _lastEvent.value = out
                out
            }
        }
    }

    suspend fun verifyAndSaveManualTokens(
        settings: SettingsStore,
        rawAccessToken: String,
        rawRefreshToken: String = "",
    ): DropboxOAuthResult = withContext(Dispatchers.IO) {
        val tok = rawAccessToken.trim()
        val ref = rawRefreshToken.trim()
        if (tok.isBlank() && ref.isBlank()) {
            return@withContext DropboxOAuthResult(false, message = "Isi Access Token atau Refresh Token Dropbox.")
        }
        if (tok.isNotBlank()) {
            return@withContext try {
                val label = DropboxApi.testToken(tok)
                saveTokens(settings, tok, ref.takeIf { it.isNotBlank() }, 14400L, label)
                DropboxOAuthResult(true, label, tok, "Token Dropbox valid ($label)")
            } catch (e: Exception) {
                if (ref.isNotBlank() && settings.str("dropbox_app_key").isNotBlank()) {
                    settings.put("dropbox_refresh_token", ref)
                    if (refreshTokenIfPossible(settings)) {
                        val fresh = settings.str("dropbox_token")
                        val label = settings.str("dropbox_email", "Akun Dropbox")
                        return@withContext DropboxOAuthResult(true, label, fresh, "Refresh Token Dropbox berhasil ($label)")
                    }
                }
                DropboxOAuthResult(false, message = e.message ?: "Token Dropbox tidak valid")
            }
        }
        settings.put("dropbox_refresh_token", ref)
        if (refreshTokenIfPossible(settings)) {
            val fresh = settings.str("dropbox_token")
            val label = settings.str("dropbox_email", "Akun Dropbox")
            DropboxOAuthResult(true, label, fresh, "Refresh Token Dropbox berhasil ($label)")
        } else {
            DropboxOAuthResult(false, message = "Refresh Token gagal. Pastikan App Key Dropbox sudah diisi.")
        }
    }

    fun saveTokens(
        settings: SettingsStore,
        accessToken: String,
        refreshToken: String?,
        expiresInSec: Long,
        accountLabel: String,
    ) {
        settings.put("dropbox_token", accessToken.trim())
        settings.put("dropbox_expiry_ms", System.currentTimeMillis() + expiresInSec * 1000L)
        if (!refreshToken.isNullOrBlank()) settings.put("dropbox_refresh_token", refreshToken.trim())
        if (accountLabel.isNotBlank()) settings.put("dropbox_email", accountLabel)
    }

    suspend fun refreshTokenIfPossible(settings: SettingsStore): Boolean = withContext(Dispatchers.IO) {
        val refresh = settings.str("dropbox_refresh_token").trim()
        val appKey = settings.str("dropbox_app_key").trim()
        val appSecret = settings.str("dropbox_app_secret").trim()
        if (refresh.isBlank() || appKey.isBlank()) return@withContext false
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        val params = ArrayList<String>().apply {
            add("grant_type=refresh_token")
            add("refresh_token=${enc(refresh)}")
            add("client_id=${enc(appKey)}")
            if (appSecret.isNotBlank()) add("client_secret=${enc(appSecret)}")
        }
        val r = Http.request(
            "POST",
            TOKEN_URL,
            mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            params.joinToString("&").toByteArray(Charsets.UTF_8),
        )
        if (!r.ok) return@withContext false
        val j = runCatching { JSONObject(r.text) }.getOrNull() ?: return@withContext false
        val newToken = j.optString("access_token")
        if (newToken.isBlank()) return@withContext false
        val expires = j.optLong("expires_in", 14400L)
        val label = runCatching { DropboxApi.testToken(newToken) }.getOrDefault(settings.str("dropbox_email", "Akun Dropbox"))
        saveTokens(settings, newToken, refresh, expires, label)
        DebugLogger.auth("OK", "Access token Dropbox diperbarui otomatis")
        true
    }

    suspend fun ensureFreshToken(settings: SettingsStore): String {
        val cur = settings.str("dropbox_token").trim()
        if (!FeatureSwitches.oauthAutoRefresh) return cur
        val exp = settings.long("dropbox_expiry_ms", 0L)
        val hasRefresh = settings.str("dropbox_refresh_token").isNotBlank() && settings.str("dropbox_app_key").isNotBlank()
        if (hasRefresh && (cur.isBlank() || (exp > 0L && System.currentTimeMillis() >= exp - 120_000L))) {
            if (refreshTokenIfPossible(settings)) return settings.str("dropbox_token").trim()
        }
        return cur
    }

    suspend fun <T> withFreshToken(settings: SettingsStore, block: suspend (String) -> T): T {
        val tok = ensureFreshToken(settings)
        return try {
            block(tok)
        } catch (e: Exception) {
            if (e.message?.contains("401") == true && FeatureSwitches.oauthAutoRefresh && refreshTokenIfPossible(settings)) {
                block(settings.str("dropbox_token").trim())
            } else {
                throw e
            }
        }
    }

    fun logout(settings: SettingsStore) {
        settings.clearProviderSession(SettingsStore.PROVIDER_DROPBOX)
        clearEvent()
        DebugLogger.auth("INFO", "Logout sesi Dropbox selesai")
    }
}
