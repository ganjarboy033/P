package com.nexoracloud.app.data.cloud

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.result.IntentSenderRequest
import androidx.browser.customtabs.CustomTabsIntent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DebugLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

data class GoogleOAuthResult(
    val ok: Boolean,
    val provider: String = SettingsStore.PROVIDER_GDRIVE,
    val email: String = "",
    val accessToken: String = "",
    val grantedScopes: Set<String> = emptySet(),
    val missingScopes: List<String> = emptyList(),
    val message: String = "",
)

data class TokenInfoResult(
    val valid: Boolean,
    val email: String = "",
    val expiresInSec: Long = 0L,
    val grantedScopes: Set<String> = emptySet(),
    val rawJson: String = "",
    val error: String = "",
)

/**
 * Pengelola login & verifikasi OAuth Akun Google khusus untuk Google Drive:
 * - Selalu memverifikasi scope aktif via `oauth2.googleapis.com/tokeninfo` dan `AuthorizationResult.grantedScopes`.
 * - Mendukung dialog resmi Android (`AuthorizationClient`), fallback browser Chrome Custom Tabs OAuth 2.0 PKCE,
 *   validasi token manual, serta Logout / Revoke Access.
 */
object GoogleAuthManager {
    const val DEFAULT_REDIRECT_URI = "com.nexoracloud.app:/oauth2redirect"
    private const val OAUTH_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token"
    private const val OAUTH_TOKENINFO_URL = "https://oauth2.googleapis.com/tokeninfo"
    private const val OAUTH_REVOKE_URL = "https://oauth2.googleapis.com/revoke"
    private const val EMAIL_SCOPE = "https://www.googleapis.com/auth/userinfo.email"
    private const val SP_PKCE = "nexora_google_oauth_pkce"

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _lastEvent = MutableStateFlow<GoogleOAuthResult?>(null)
    val lastEvent: StateFlow<GoogleOAuthResult?> = _lastEvent.asStateFlow()

    fun clearEvent() {
        _lastEvent.value = null
    }

    fun tokenKeyFor(provider: String): String = "gdrive_token"

    fun refreshKeyFor(provider: String): String = "gdrive_refresh_token"

    fun expiryKeyFor(provider: String): String = "gdrive_expiry_ms"

    fun emailKeyFor(provider: String): String = "gdrive_email"

    fun grantedScopesKeyFor(provider: String): String = "gdrive_granted_scopes"

    fun requiredScopesFor(settings: SettingsStore, provider: String): List<String> =
        settings.activeDriveScopes()

    fun requestedOAuthScopesFor(settings: SettingsStore, provider: String): List<String> =
        (requiredScopesFor(settings, provider) + EMAIL_SCOPE).distinct()

    fun missingScopesFor(granted: Set<String>, required: List<String>): List<String> {
        if (required.isEmpty()) return emptyList()
        return required.filter { req ->
            req !in granted && !(req == SettingsStore.URL_DRIVE_FULL && "https://www.googleapis.com/auth/drive" in granted)
        }
    }

    /** Memeriksa token akses secara langsung ke endpoint resmi `tokeninfo` milik Google. */
    suspend fun fetchTokenInfo(token: String): TokenInfoResult = withContext(Dispatchers.IO) {
        val clean = token.trim()
        if (clean.isEmpty()) return@withContext TokenInfoResult(valid = false, error = "Token kosong")
        try {
            val enc = URLEncoder.encode(clean, "UTF-8")
            val r = Http.request("GET", "$OAUTH_TOKENINFO_URL?access_token=$enc")
            if (!r.ok) {
                val errMsg = runCatching { JSONObject(r.text).optString("error_description") }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: "HTTP ${r.code}"
                return@withContext TokenInfoResult(valid = false, rawJson = r.text, error = errMsg)
            }
            val j = JSONObject(r.text)
            val scopes = j.optString("scope", "")
                .split(' ')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            val expSec = j.optString("expires_in", "0").toLongOrNull() ?: j.optLong("expires_in", 0L)
            val email = j.optString("email", "")
            TokenInfoResult(
                valid = true,
                email = email,
                expiresInSec = expSec,
                grantedScopes = scopes,
                rawJson = r.text,
            )
        } catch (e: Exception) {
            TokenInfoResult(valid = false, error = e.message ?: "Gagal menghubungi Google tokeninfo")
        }
    }

    /**
     * Memulai koneksi terisolasi untuk `gdrive`.
     */
    suspend fun connectProvider(
        activity: Activity,
        settings: SettingsStore,
        provider: String,
        onNeedResolution: (IntentSenderRequest) -> Unit,
        onAuthorized: (GoogleOAuthResult) -> Unit,
        onFallbackBrowser: (reason: String) -> Unit,
    ) {
        val required = requiredScopesFor(settings, provider)
        val existing = settings.str(tokenKeyFor(provider)).trim()
        if (existing.isNotEmpty()) {
            val info = fetchTokenInfo(existing)
            val missing = missingScopesFor(info.grantedScopes, required)
            if (info.valid && info.expiresInSec > 30L && missing.isEmpty()) {
                saveProviderToken(
                    settings = settings,
                    provider = provider,
                    accessToken = existing,
                    expiresSec = info.expiresInSec,
                    refreshToken = null,
                    accountEmail = info.email.ifEmpty { settings.str(emailKeyFor(provider)) },
                    grantedScopes = info.grantedScopes,
                )
                val out = GoogleOAuthResult(
                    ok = true,
                    provider = provider,
                    email = info.email.ifEmpty { settings.str(emailKeyFor(provider)) },
                    accessToken = existing,
                    grantedScopes = info.grantedScopes,
                    message = "Sesi ${providerLabel(provider)} valid (${info.email.ifEmpty { "Terhubung" }})",
                )
                _lastEvent.value = out
                onAuthorized(out)
                return
            }
            if (info.valid && missing.isNotEmpty()) {
                DebugLogger.auth(
                    "WARN",
                    "Token ${providerLabel(provider)} kekurangan scope (${missing.joinToString()}); meminta izin ulang",
                )
            }
        }
        launchAuthorizationClient(
            activity = activity,
            settings = settings,
            provider = provider,
            onNeedResolution = onNeedResolution,
            onAuthorized = onAuthorized,
            onFallbackBrowser = onFallbackBrowser,
        )
    }

    fun startNativePicker(
        activity: Activity,
        settings: SettingsStore,
        provider: String = SettingsStore.PROVIDER_GDRIVE,
        onNeedResolution: (IntentSenderRequest) -> Unit,
        onAuthorized: (GoogleOAuthResult) -> Unit,
        onFallbackBrowser: (reason: String) -> Unit,
    ) {
        launchAuthorizationClient(activity, settings, provider, onNeedResolution, onAuthorized, onFallbackBrowser)
    }

    private fun launchAuthorizationClient(
        activity: Activity,
        settings: SettingsStore,
        provider: String,
        onNeedResolution: (IntentSenderRequest) -> Unit,
        onAuthorized: (GoogleOAuthResult) -> Unit,
        onFallbackBrowser: (reason: String) -> Unit,
    ) {
        val scopes = requestedOAuthScopesFor(settings, provider)
        val req = AuthorizationRequest.builder()
            .setRequestedScopes(scopes.map { Scope(it) })
            .build()
        DebugLogger.auth("INFO", "Memulai Google AuthorizationClient untuk ${providerLabel(provider)}", "scopes=${scopes.joinToString()}")
        Identity.getAuthorizationClient(activity)
            .authorize(req)
            .addOnSuccessListener { result ->
                val pi = result.pendingIntent
                if (result.hasResolution() && pi != null) {
                    DebugLogger.auth("INFO", "Dialog persetujuan Google dibuka untuk ${providerLabel(provider)}")
                    onNeedResolution(IntentSenderRequest.Builder(pi.intentSender).build())
                } else {
                    val token = result.accessToken
                    if (!token.isNullOrBlank()) {
                        completeNativeToken(settings, provider, token, result.grantedScopes.orEmpty().toSet(), onAuthorized, onFallbackBrowser)
                    } else {
                        DebugLogger.auth("WARN", "AuthorizationClient tidak mengembalikan accessToken; beralih ke OAuth Browser")
                        onFallbackBrowser("Token kosong dari dialog resmi Google")
                    }
                }
            }
            .addOnFailureListener { e ->
                val code = (e as? ApiException)?.statusCode
                val msg = "Dialog Google gagal${if (code != null) " (kode $code)" else ""}: ${e.message.orEmpty()}"
                DebugLogger.auth("WARN", msg, "Periksa SHA-1 di Setelan → Debug Center atau gunakan Client ID Kustom / Token Manual")
                onFallbackBrowser(msg)
            }
    }

    fun handleNativeResolutionResult(
        activity: Activity,
        data: Intent?,
        settings: SettingsStore,
        provider: String = SettingsStore.PROVIDER_GDRIVE,
        onAuthorized: (GoogleOAuthResult) -> Unit,
        onError: (String) -> Unit,
    ) {
        try {
            val result: AuthorizationResult = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                completeNativeToken(
                    settings = settings,
                    provider = provider,
                    token = token,
                    sdkScopes = result.grantedScopes.orEmpty().toSet(),
                    onAuthorized = onAuthorized,
                    onFallbackOrError = onError,
                )
            } else {
                onError("Dialog Google tidak mengembalikan token akses.")
            }
        } catch (e: ApiException) {
            val msg = "Persetujuan Google dibatalkan/gagal (kode ${e.statusCode}): ${e.message.orEmpty()}"
            DebugLogger.auth("ERROR", msg)
            onError(msg)
        } catch (e: Exception) {
            val msg = e.message ?: "Gagal membaca hasil Google Sign-In"
            DebugLogger.auth("ERROR", msg)
            onError(msg)
        }
    }

    private fun completeNativeToken(
        settings: SettingsStore,
        provider: String,
        token: String,
        sdkScopes: Set<String>,
        onAuthorized: (GoogleOAuthResult) -> Unit,
        onFallbackOrError: (String) -> Unit,
    ) {
        ioScope.launch {
            val info = fetchTokenInfo(token)
            val granted = (sdkScopes + info.grantedScopes).filter { it.isNotBlank() }.toSet()
            val required = requiredScopesFor(settings, provider)
            val missing = missingScopesFor(granted, required)
            val email = info.email.ifEmpty {
                if (provider == SettingsStore.PROVIDER_GDRIVE) {
                    runCatching { DriveApi.testToken(token) }.getOrDefault("")
                } else {
                    ""
                }
            }
            val exp = if (info.expiresInSec > 0L) info.expiresInSec else 3500L
            withContext(Dispatchers.Main) {
                saveProviderToken(
                    settings = settings,
                    provider = provider,
                    accessToken = token,
                    expiresSec = exp,
                    refreshToken = null,
                    accountEmail = email,
                    grantedScopes = granted,
                )
                val out = GoogleOAuthResult(
                    ok = true,
                    provider = provider,
                    email = email,
                    accessToken = token,
                    grantedScopes = granted,
                    missingScopes = missing,
                    message = if (missing.isEmpty()) {
                        "${providerLabel(provider)} terhubung${if (email.isNotEmpty()) " ($email)" else ""}"
                    } else {
                        "${providerLabel(provider)} terhubung, namun ada scope belum aktif: ${missing.joinToString { it.substringAfterLast('/') }}"
                    },
                )
                DebugLogger.auth(
                    if (missing.isEmpty()) "OK" else "WARN",
                    out.message,
                    "granted=${granted.joinToString()}",
                )
                _lastEvent.value = out
                onAuthorized(out)
            }
        }
    }

    /** Meluncurkan Chrome Custom Tabs OAuth 2.0 PKCE untuk Google Drive. */
    fun launchCustomOAuthBrowser(
        ctx: Context,
        settings: SettingsStore,
        provider: String = SettingsStore.PROVIDER_GDRIVE,
    ): Result<Unit> = runCatching {
        val clientId = settings.str("google_client_id").trim()
        require(clientId.isNotBlank()) {
            "Client ID Google OAuth belum diisi. Buka Metode Lanjutan atau Setelan → Debug/OAuth untuk mengisinya, atau gunakan Token Manual."
        }
        val redirectUri = settings.str("google_redirect_uri", DEFAULT_REDIRECT_URI).trim().ifEmpty { DEFAULT_REDIRECT_URI }
        val scopes = requestedOAuthScopesFor(settings, provider)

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
            .putString("provider", provider)
            .apply()

        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        val url = "$OAUTH_AUTH_URL" +
            "?client_id=${enc(clientId)}" +
            "&redirect_uri=${enc(redirectUri)}" +
            "&response_type=code" +
            "&scope=${enc(scopes.joinToString(" "))}" +
            "&code_challenge=${enc(challenge)}" +
            "&code_challenge_method=S256" +
            "&access_type=offline" +
            "&prompt=select_account%20consent" +
            "&state=${enc(state)}"

        DebugLogger.auth(
            "INFO",
            "Membuka Chrome Custom Tabs OAuth PKCE (${providerLabel(provider)})",
            "redirect=$redirectUri scopes=${scopes.joinToString()}",
        )
        val customTabs = CustomTabsIntent.Builder().setShowTitle(true).build()
        customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        customTabs.launchUrl(ctx, Uri.parse(url))
    }

    /** Menangani callback deep-link OAuth dari `MainActivity` dan menukar `code` khusus untuk penyedia pemanggil. */
    suspend fun handleRedirectUri(ctx: Context, settings: SettingsStore, uri: Uri): GoogleOAuthResult? {
        val sp = ctx.applicationContext.getSharedPreferences(SP_PKCE, Context.MODE_PRIVATE)
        val provider = sp.getString("provider", SettingsStore.PROVIDER_GDRIVE).orEmpty()
            .ifEmpty { SettingsStore.PROVIDER_GDRIVE }

        val code = uri.getQueryParameter("code")
        val error = uri.getQueryParameter("error")
        if (error != null) {
            sp.edit().clear().apply()
            val res = GoogleOAuthResult(false, provider = provider, message = "OAuth ${providerLabel(provider)} ditolak: $error")
            DebugLogger.auth("WARN", res.message)
            _lastEvent.value = res
            return res
        }
        if (code.isNullOrBlank()) return null

        val savedState = sp.getString("state", "")
        val incomingState = uri.getQueryParameter("state")
        if (!savedState.isNullOrBlank() && savedState != incomingState) {
            val res = GoogleOAuthResult(false, provider = provider, message = "State OAuth tidak cocok (keamanan CSRF).")
            DebugLogger.auth("ERROR", res.message)
            _lastEvent.value = res
            return res
        }
        val verifier = sp.getString("verifier", "").orEmpty()
        val redirectUri = sp.getString("redirect", DEFAULT_REDIRECT_URI).orEmpty().ifEmpty { DEFAULT_REDIRECT_URI }
        val clientId = settings.str("google_client_id").trim()
        val clientSecret = settings.str("google_client_secret").trim()
        sp.edit().clear().apply()

        return withContext(Dispatchers.IO) {
            try {
                fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
                val params = ArrayList<String>().apply {
                    add("client_id=${enc(clientId)}")
                    add("code=${enc(code)}")
                    add("redirect_uri=${enc(redirectUri)}")
                    add("grant_type=authorization_code")
                    if (verifier.isNotBlank()) add("code_verifier=${enc(verifier)}")
                    if (clientSecret.isNotBlank()) add("client_secret=${enc(clientSecret)}")
                }
                val resp = Http.request(
                    "POST",
                    OAUTH_TOKEN_URL,
                    mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                    params.joinToString("&").toByteArray(Charsets.UTF_8),
                )
                if (!resp.ok) {
                    val errText = runCatching { JSONObject(resp.text).optString("error_description", resp.text) }.getOrDefault(resp.text)
                    val out = GoogleOAuthResult(
                        false,
                        provider = provider,
                        message = "Gagal menukar kode OAuth (HTTP ${resp.code}): ${errText.take(160)}",
                    )
                    DebugLogger.auth("ERROR", out.message, resp.text)
                    _lastEvent.value = out
                    return@withContext out
                }
                val json = JSONObject(resp.text)
                val accessToken = json.optString("access_token")
                val refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() }
                val expiresIn = json.optLong("expires_in", 3600L)
                val info = fetchTokenInfo(accessToken)
                val email = info.email.ifEmpty {
                    if (provider == SettingsStore.PROVIDER_GDRIVE) {
                        runCatching { DriveApi.testToken(accessToken) }.getOrDefault("Akun Google")
                    } else {
                        "Akun Google"
                    }
                }
                val missing = missingScopesFor(info.grantedScopes, requiredScopesFor(settings, provider))
                saveProviderToken(settings, provider, accessToken, info.expiresInSec.takeIf { it > 0 } ?: expiresIn, refreshToken, email, info.grantedScopes)
                val out = GoogleOAuthResult(
                    ok = true,
                    provider = provider,
                    email = email,
                    accessToken = accessToken,
                    grantedScopes = info.grantedScopes,
                    missingScopes = missing,
                    message = "${providerLabel(provider)} terhubung sebagai $email",
                )
                DebugLogger.auth("OK", "OAuth ${providerLabel(provider)} berhasil ($email)", "granted=${info.grantedScopes.joinToString()}")
                Graph.log.ok("Login ${providerLabel(provider)} berhasil: $email")
                _lastEvent.value = out
                out
            } catch (e: Exception) {
                val out = GoogleOAuthResult(false, provider = provider, message = e.message ?: "Kesalahan pertukaran token OAuth")
                DebugLogger.auth("ERROR", out.message)
                _lastEvent.value = out
                out
            }
        }
    }

    /** Validasi token manual dari Metode Lanjutan langsung via `tokeninfo` dan simpan hanya ke penyedia target. */
    suspend fun validateAndSaveManualToken(
        settings: SettingsStore,
        provider: String,
        rawToken: String,
    ): GoogleOAuthResult {
        val clean = rawToken.trim()
        if (clean.isBlank()) {
            return GoogleOAuthResult(false, provider = provider, message = "Token kosong.")
        }
        val info = fetchTokenInfo(clean)
        if (!info.valid) {
            DebugLogger.auth("ERROR", "Token manual ${providerLabel(provider)} ditolak: ${info.error}", info.rawJson)
            return GoogleOAuthResult(false, provider = provider, message = "Token tidak valid / kedaluwarsa (${info.error})")
        }
        val required = requiredScopesFor(settings, provider)
        val missing = missingScopesFor(info.grantedScopes, required)
        val email = info.email.ifEmpty {
            if (provider == SettingsStore.PROVIDER_GDRIVE) {
                runCatching { DriveApi.testToken(clean) }.getOrDefault("Akun Google")
            } else {
                "Akun Google"
            }
        }
        saveProviderToken(
            settings = settings,
            provider = provider,
            accessToken = clean,
            expiresSec = info.expiresInSec.takeIf { it > 0L } ?: 3600L,
            refreshToken = null,
            accountEmail = email,
            grantedScopes = info.grantedScopes,
        )
        val msg = if (missing.isEmpty()) {
            "Token ${providerLabel(provider)} valid (${email.ifEmpty { "Terhubung" }}, sisa ${info.expiresInSec}s)"
        } else {
            "Token aktif (${email}), tetapi scope kurang: ${missing.joinToString { it.substringAfterLast('/') }}"
        }
        DebugLogger.auth(if (missing.isEmpty()) "OK" else "WARN", msg, "granted=${info.grantedScopes.joinToString()}")
        return GoogleOAuthResult(
            ok = true,
            provider = provider,
            email = email,
            accessToken = clean,
            grantedScopes = info.grantedScopes,
            missingScopes = missing,
            message = msg,
        )
    }

    suspend fun verifyAndSaveToken(
        settings: SettingsStore,
        token: String,
        provider: String = SettingsStore.PROVIDER_GDRIVE,
    ): String {
        val res = validateAndSaveManualToken(settings, provider, token)
        if (!res.ok) throw IllegalStateException(res.message)
        return res.email.ifEmpty { "Akun Google" }
    }

    fun saveProviderToken(
        settings: SettingsStore,
        provider: String,
        accessToken: String,
        expiresSec: Long,
        refreshToken: String?,
        accountEmail: String,
        grantedScopes: Set<String> = emptySet(),
    ) {
        val clean = accessToken.trim()
        settings.put(tokenKeyFor(provider), clean)
        settings.put(expiryKeyFor(provider), System.currentTimeMillis() + expiresSec * 1000L)
        if (!refreshToken.isNullOrBlank()) {
            settings.put(refreshKeyFor(provider), refreshToken)
        }
        if (accountEmail.isNotBlank()) {
            settings.put(emailKeyFor(provider), accountEmail)
        }
        if (grantedScopes.isNotEmpty()) {
            settings.put(grantedScopesKeyFor(provider), grantedScopes.joinToString(" "))
        }
    }

    suspend fun refreshTokenIfPossible(
        settings: SettingsStore,
        provider: String = SettingsStore.PROVIDER_GDRIVE,
    ): Boolean = withContext(Dispatchers.IO) {
        val refresh = settings.str(refreshKeyFor(provider)).trim()
            .ifBlank { settings.str("google_refresh_token").trim() }
        val clientId = settings.str("google_client_id").trim()
        val clientSecret = settings.str("google_client_secret").trim()
        if (refresh.isBlank() || clientId.isBlank()) return@withContext false
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        val params = ArrayList<String>().apply {
            add("client_id=${enc(clientId)}")
            add("refresh_token=${enc(refresh)}")
            add("grant_type=refresh_token")
            if (clientSecret.isNotBlank()) add("client_secret=${enc(clientSecret)}")
        }
        val resp = Http.request(
            "POST",
            OAUTH_TOKEN_URL,
            mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            params.joinToString("&").toByteArray(Charsets.UTF_8),
        )
        if (!resp.ok) {
            DebugLogger.auth("WARN", "Refresh token ${providerLabel(provider)} gagal HTTP ${resp.code}", resp.text)
            return@withContext false
        }
        val json = JSONObject(resp.text)
        val accessToken = json.optString("access_token")
        if (accessToken.isBlank()) return@withContext false
        val expiresIn = json.optLong("expires_in", 3600L)
        val info = fetchTokenInfo(accessToken)
        saveProviderToken(
            settings = settings,
            provider = provider,
            accessToken = accessToken,
            expiresSec = info.expiresInSec.takeIf { it > 0L } ?: expiresIn,
            refreshToken = refresh,
            accountEmail = info.email.ifEmpty { settings.str(emailKeyFor(provider)) },
            grantedScopes = info.grantedScopes,
        )
        DebugLogger.auth("OK", "Access token ${providerLabel(provider)} diperbarui otomatis")
        true
    }

    suspend fun ensureFreshToken(settings: SettingsStore, provider: String): String {
        val key = tokenKeyFor(provider)
        val current = settings.str(key).trim()
        if (!FeatureSwitches.oauthAutoRefresh) return current
        val expiry = settings.long(expiryKeyFor(provider), 0L)
        val hasRefresh = (settings.str(refreshKeyFor(provider)).isNotBlank() || settings.str("google_refresh_token").isNotBlank()) &&
            settings.str("google_client_id").isNotBlank()
        if (hasRefresh && (current.isBlank() || (expiry > 0L && System.currentTimeMillis() >= expiry - 120_000L))) {
            if (refreshTokenIfPossible(settings, provider)) {
                return settings.str(key).trim()
            }
        }
        return current
    }

    suspend fun <T> withFreshToken(settings: SettingsStore, provider: String, block: suspend (String) -> T): T {
        val firstToken = ensureFreshToken(settings, provider)
        return try {
            block(firstToken)
        } catch (e: Exception) {
            val isUnauthorized = e.message?.contains("401") == true
            if (isUnauthorized && FeatureSwitches.oauthAutoRefresh && refreshTokenIfPossible(settings, provider)) {
                block(settings.str(tokenKeyFor(provider)).trim())
            } else {
                throw e
            }
        }
    }

    suspend fun <T> withFreshDriveToken(settings: SettingsStore, block: suspend (String) -> T): T =
        withFreshToken(settings, SettingsStore.PROVIDER_GDRIVE, block)

    suspend fun signOutProvider(ctx: Context, settings: SettingsStore, provider: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()
                GoogleSignIn.getClient(ctx.applicationContext, gso).signOut()
            }
        }
        settings.clearProviderSession(provider)
        DebugLogger.auth("INFO", "Logout sesi ${providerLabel(provider)} selesai")
    }

    suspend fun revokeAccessProvider(ctx: Context, settings: SettingsStore, provider: String) {
        val tok = settings.str(tokenKeyFor(provider)).trim()
        val ref = settings.str(refreshKeyFor(provider)).trim()
        withContext(Dispatchers.IO) {
            listOf(tok, ref).filter { it.isNotBlank() }.forEach { secret ->
                runCatching {
                    val enc = URLEncoder.encode(secret, "UTF-8")
                    Http.request(
                        "POST",
                        "$OAUTH_REVOKE_URL?token=$enc",
                        mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                        ByteArray(0),
                    )
                }
            }
            runCatching {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()
                GoogleSignIn.getClient(ctx.applicationContext, gso).revokeAccess()
            }
        }
        settings.clearProviderSession(provider)
        DebugLogger.auth("WARN", "Akses & token ${providerLabel(provider)} dicabut (Revoke Access)")
    }

    fun providerLabel(provider: String): String = when (provider) {
        SettingsStore.PROVIDER_GDRIVE -> "Google Drive"
        else -> provider
    }
}
