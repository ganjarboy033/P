package com.nexoracloud.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import com.nexoracloud.app.data.tdlib.ProxyConfig
import com.nexoracloud.app.ui.theme.DarkMode
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.UiThemeId
import java.io.File

/** Kunci & nilai default untuk seluruh Switch ON/OFF fitur audit Nexora Cloud. */
object FeatureSwitches {
    const val BG_TRANSFER_ANTIKILL = "bg_transfer_antikill"
    const val TRANSFER_NOTIF_CONTROLS = "transfer_notif_controls"
    const val HTTP_AUTO_RETRY = "http_auto_retry"
    const val OAUTH_AUTO_REFRESH = "oauth_auto_refresh"
    const val BATTERY_BANNER_ENABLED = "battery_banner_enabled"
    const val DEBUG_RAM_MONITOR_ENABLED = "debug_ram_monitor_enabled"
    const val DEBUG_RAM_HUD = "debug_ram_hud"
    const val SMOOTH_GLASS_ANIMATIONS = "smooth_glass_animations"
    const val FLOATING_DEBUG_BUTTON = "floating_debug_button"
    const val SMART_GALLERY_AI_INDEXING = "smart_gallery_ai_indexing"

    val defaults: Map<String, Boolean> = mapOf(
        BG_TRANSFER_ANTIKILL to true,
        TRANSFER_NOTIF_CONTROLS to true,
        HTTP_AUTO_RETRY to true,
        OAUTH_AUTO_REFRESH to true,
        BATTERY_BANNER_ENABLED to true,
        DEBUG_RAM_MONITOR_ENABLED to true,
        DEBUG_RAM_HUD to false,
        SMOOTH_GLASS_ANIMATIONS to true,
        FLOATING_DEBUG_BUTTON to false,
        SMART_GALLERY_AI_INDEXING to true,
    )

    fun defaultOf(key: String): Boolean = defaults[key] ?: false

    @Volatile var bgTransferAntiKill: Boolean = true
    @Volatile var transferNotifControls: Boolean = true
    @Volatile var httpAutoRetry: Boolean = true
    @Volatile var oauthAutoRefresh: Boolean = true
    @Volatile var batteryBannerEnabled: Boolean = true
    @Volatile var debugRamMonitorEnabled: Boolean = true
    @Volatile var debugRamHud: Boolean = false
    @Volatile var smoothGlassAnimations: Boolean = true
    @Volatile var floatingDebugButton: Boolean = false
    @Volatile var smartGalleryAiIndexing: Boolean = true

    fun syncFrom(settings: SettingsStore) {
        bgTransferAntiKill = settings.featureEnabled(BG_TRANSFER_ANTIKILL)
        transferNotifControls = settings.featureEnabled(TRANSFER_NOTIF_CONTROLS)
        httpAutoRetry = settings.featureEnabled(HTTP_AUTO_RETRY)
        oauthAutoRefresh = settings.featureEnabled(OAUTH_AUTO_REFRESH)
        batteryBannerEnabled = settings.featureEnabled(BATTERY_BANNER_ENABLED)
        debugRamMonitorEnabled = settings.featureEnabled(DEBUG_RAM_MONITOR_ENABLED)
        debugRamHud = settings.featureEnabled(DEBUG_RAM_HUD)
        smoothGlassAnimations = settings.featureEnabled(SMOOTH_GLASS_ANIMATIONS)
        floatingDebugButton = settings.featureEnabled(FLOATING_DEBUG_BUTTON)
        smartGalleryAiIndexing = settings.featureEnabled(SMART_GALLERY_AI_INDEXING)
    }
}

/** Pengaturan tampilan, manajemen sesi terisolasi, scope API, & akun cloud. */
class SettingsStore(context: Context) {
    private val appCtx = context.applicationContext
    private val sp = appCtx.getSharedPreferences("nexora_native_settings", Context.MODE_PRIVATE)

    val appVersionName: String
    val appVersionCode: Long

    init {
        val pkg = runCatching { appCtx.packageManager.getPackageInfo(appCtx.packageName, 0) }.getOrNull()
        appVersionName = pkg?.versionName?.takeIf { it.isNotBlank() } ?: "9.0.0-native"
        appVersionCode = pkg?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 6L

        // Pembersihan sesi & kredensial Telegram satu kali saat install baru / upgrade ke rilis >= 4
        val cleanedVer = sp.getLong("tg_auth_clean_version", 0L)
        if (cleanedVer < 4L) {
            wipeTelegramDiskState(appCtx)
            sp.edit()
                .remove("tg_api_id")
                .remove("tg_api_hash")
                .remove("tg_session_verified")
                .remove("tg_read_chat_ids")
                .putLong("cloud_chat_id", 0L)
                .putString("cloud_chat_title", "Saved Messages (Pribadi)")
                .putLong("tg_auth_clean_version", 4L)
                .apply()
        }

        // Bersihkan sisa sesi disk Telegram pada cold-start apabila switch Simpan Sesi Telegram = OFF
        val tgSaveGlobal = sp.getString("kv_$KEY_SAVE_SESSION_GLOBAL", "true")?.toBooleanStrictOrNull() ?: true
        val tgSaveLocal = sp.getString("kv_$KEY_SAVE_SESSION_TELEGRAM", "true")?.toBooleanStrictOrNull() ?: true
        if (RamSessionStore.get("tg_ram_active") == null && (!tgSaveGlobal || !tgSaveLocal)) {
            wipeTelegramDiskState(appCtx)
            sp.edit()
                .remove("tg_api_id")
                .remove("tg_api_hash")
                .remove("tg_session_verified")
                .remove("tg_read_chat_ids")
                .apply()
        }
    }

    private fun <E : Enum<E>> readEnum(key: String, default: E, parse: (String) -> E): E =
        runCatching { parse(sp.getString(key, default.name) ?: default.name) }.getOrDefault(default)

    var themeId by mutableStateOf(readEnum("theme", UiThemeId.LIQUID) { UiThemeId.valueOf(it) }); private set
    @set:JvmName("assignDarkMode")
    var darkMode by mutableStateOf(readEnum("dark", DarkMode.SYSTEM) { DarkMode.valueOf(it) }); private set
    @set:JvmName("assignMotion")
    var motion by mutableStateOf(readEnum("motion", MotionLevel.PREMIUM) { MotionLevel.valueOf(it) }); private set
    @set:JvmName("assignAnimatedBg")
    var animatedBg by mutableStateOf(sp.getBoolean("animbg", true)); private set
    @set:JvmName("assignNavLabels")
    var navLabels by mutableStateOf(sp.getBoolean("navlabels", true)); private set
    @set:JvmName("assignGridColumns")
    var gridColumns by mutableStateOf(sp.getInt("cols", 3)); private set
    @set:JvmName("assignCardAlpha")
    var cardAlpha by mutableStateOf(sp.getFloat("alpha", 0.62f)); private set

    // --- Penyimpanan kunci-nilai generik + sesi terisolasi (terenkripsi di disk atau RAM-only) ---
    private val kv = mutableStateMapOf<String, String>().also { m ->
        sp.all.forEach { (k, v) ->
            if (k.startsWith("kv_") && v != null) {
                val plainKey = k.removePrefix("kv_")
                val raw = v.toString()
                val decoded = if (raw.startsWith("encv1:")) SessionVaultCrypto.decrypt(raw) else raw
                if (decoded.isNotEmpty()) {
                    m[plainKey] = decoded
                }
            }
        }
        // Gabungkan nilai sesi aktif dari RAM (menjaga sinkronisasi antar instance SettingsStore)
        RamSessionStore.snapshot().forEach { (rk, rv) ->
            if (!rk.startsWith("tg_ram_")) {
                m[rk] = rv
            }
        }
        // Pastikan nilai default plug & play tersedia
        defaultPlugAndPlayPairs.forEach { (dk, dv) ->
            if (dk !in m) m[dk] = dv
        }
    }

    init {
        // Hapus sisa legacy Google Photos jika ada dari versi sebelumnya
        listOf(
            "kv_gphotos_token", "kv_gphotos_refresh_token", "kv_gphotos_expiry_ms",
            "kv_gphotos_email", "kv_gphotos_granted_scopes", "kv_gphotos_picker_session_id",
            "kv_gphotos_picked_cache", "kv_save_session_gphotos",
            "kv_scope_photospicker_readonly", "kv_scope_photos_appendonly",
        ).forEach { legacyKey ->
            if (sp.contains(legacyKey)) sp.edit().remove(legacyKey).apply()
        }

        // Jika Simpan Sesi untuk suatu layanan OFF saat cold start, bersihkan residu disknya
        allCloudProviders.forEach { prov ->
            if (!shouldPersistSession(prov)) {
                scrubProviderSecretsFromDiskOnly(prov)
                if (RamSessionStore.get("ram_boot_checked_$prov") == null) {
                    secretKeysFor(prov).forEach { sk -> kv.remove(sk) }
                }
            }
            RamSessionStore.put("ram_boot_checked_$prov", "1")
        }
        FeatureSwitches.syncFrom(this)
    }

    fun str(k: String, d: String = ""): String {
        if (isSecretKey(k)) {
            RamSessionStore.get(k)?.let { return it }
        }
        return kv[k] ?: defaultPlugAndPlayPairs[k] ?: d
    }

    fun bool(k: String, d: Boolean = false): Boolean = kv[k]?.toBooleanStrictOrNull()
        ?: defaultPlugAndPlayPairs[k]?.toBooleanStrictOrNull()
        ?: d

    fun int(k: String, d: Int = 0): Int = kv[k]?.toIntOrNull() ?: d
    fun long(k: String, d: Long = 0L): Long = kv[k]?.toLongOrNull() ?: d
    fun featureEnabled(k: String): Boolean = bool(k, FeatureSwitches.defaultOf(k))
    fun setFeatureEnabled(k: String, enabled: Boolean) = put(k, enabled)

    fun put(k: String, v: Any) {
        val strVal = v.toString()
        val provider = providerForSecretKey(k)
        if (provider != null) {
            if (strVal.isEmpty()) {
                RamSessionStore.remove(k)
                kv.remove(k)
                sp.edit().remove("kv_$k").apply()
            } else {
                RamSessionStore.put(k, strVal)
                kv[k] = strVal
                if (shouldPersistSession(provider)) {
                    sp.edit().putString("kv_$k", SessionVaultCrypto.encrypt(strVal)).apply()
                } else {
                    sp.edit().remove("kv_$k").apply()
                }
            }
            return
        }
        if (k in legacyGoogleSecretKeys) {
            if (strVal.isEmpty()) {
                RamSessionStore.remove(k)
                kv.remove(k)
                sp.edit().remove("kv_$k").apply()
            } else {
                RamSessionStore.put(k, strVal)
                kv[k] = strVal
                if (shouldPersistSession(PROVIDER_GDRIVE)) {
                    sp.edit().putString("kv_$k", SessionVaultCrypto.encrypt(strVal)).apply()
                } else {
                    sp.edit().remove("kv_$k").apply()
                }
            }
            return
        }
        kv[k] = strVal
        sp.edit().putString("kv_$k", strVal).apply()
        if (k in FeatureSwitches.defaults) FeatureSwitches.syncFrom(this)
    }

    fun remove(k: String) {
        RamSessionStore.remove(k)
        kv.remove(k)
        sp.edit().remove("kv_$k").apply()
        if (k in FeatureSwitches.defaults) FeatureSwitches.syncFrom(this)
    }

    fun strSet(k: String): Set<String> = str(k).split("\u001f").filter { it.isNotEmpty() }.toSet()
    fun putStrSet(k: String, v: Set<String>) = put(k, v.joinToString("\u001f"))

    // --- Manajemen Switch "Simpan Sesi" (Default = ON) ---

    fun isSaveSessionGlobal(): Boolean = bool(KEY_SAVE_SESSION_GLOBAL, true)

    fun saveSessionKeyFor(provider: String): String = when (provider) {
        PROVIDER_GDRIVE -> KEY_SAVE_SESSION_GDRIVE
        PROVIDER_GITHUB -> KEY_SAVE_SESSION_GITHUB
        PROVIDER_TELEGRAM -> KEY_SAVE_SESSION_TELEGRAM
        PROVIDER_WEBDAV -> KEY_SAVE_SESSION_WEBDAV
        PROVIDER_FTP -> KEY_SAVE_SESSION_FTP
        PROVIDER_S3 -> KEY_SAVE_SESSION_S3
        PROVIDER_DROPBOX -> KEY_SAVE_SESSION_DROPBOX
        else -> KEY_SAVE_SESSION_GLOBAL
    }

    fun isSaveSessionProvider(provider: String): Boolean = bool(saveSessionKeyFor(provider), true)

    fun shouldPersistSession(provider: String): Boolean = isSaveSessionGlobal() && isSaveSessionProvider(provider)

    fun setSaveSessionGlobal(enabled: Boolean) {
        put(KEY_SAVE_SESSION_GLOBAL, enabled)
        (allCloudProviders + PROVIDER_TELEGRAM).forEach { prov ->
            syncPersistenceStateForProvider(prov)
        }
    }

    fun setSaveSessionProvider(provider: String, enabled: Boolean) {
        put(saveSessionKeyFor(provider), enabled)
        syncPersistenceStateForProvider(provider)
    }

    private fun syncPersistenceStateForProvider(provider: String) {
        val persist = shouldPersistSession(provider)
        if (provider == PROVIDER_TELEGRAM) {
            if (!persist) {
                sp.edit()
                    .remove("tg_api_id")
                    .remove("tg_api_hash")
                    .remove("tg_session_verified")
                    .apply()
            } else {
                val ed = sp.edit()
                if (apiId.isNotEmpty()) ed.putString("tg_api_id", SessionVaultCrypto.encrypt(apiId))
                if (apiHash.isNotEmpty()) ed.putString("tg_api_hash", SessionVaultCrypto.encrypt(apiHash))
                ed.putBoolean("tg_session_verified", tgSessionVerified)
                ed.apply()
            }
            return
        }
        val keys = secretKeysFor(provider)
        if (!persist) {
            scrubProviderSecretsFromDiskOnly(provider)
            if (provider == PROVIDER_GDRIVE) {
                val ed = sp.edit()
                legacyGoogleSecretKeys.forEach { ed.remove("kv_$it") }
                ed.apply()
            }
        } else {
            val ed = sp.edit()
            keys.forEach { sk ->
                val cur = RamSessionStore.get(sk) ?: kv[sk]
                if (!cur.isNullOrEmpty()) ed.putString("kv_$sk", SessionVaultCrypto.encrypt(cur))
            }
            ed.apply()
        }
    }

    private fun scrubProviderSecretsFromDiskOnly(provider: String) {
        val ed = sp.edit()
        secretKeysFor(provider).forEach { ed.remove("kv_$it") }
        ed.apply()
    }

    fun clearProviderSession(provider: String) {
        if (provider == PROVIDER_TELEGRAM) {
            clearTelegramAuthData()
            CloudGalleryStore.clearSource(GallerySource.TELEGRAM)
            return
        }
        val keys = secretKeysFor(provider)
        RamSessionStore.removeAll(keys)
        val ed = sp.edit()
        keys.forEach { k ->
            kv.remove(k)
            ed.remove("kv_$k")
        }
        ed.apply()
        when (provider) {
            PROVIDER_GDRIVE -> {
                CloudGalleryStore.clearSource(GallerySource.GOOGLE_DRIVE)
                clearLegacyGoogleSharedKeys()
            }
            PROVIDER_GITHUB -> {
                CloudGalleryStore.clearSource(GallerySource.GITHUB)
                appCtx.getSharedPreferences("nexora_github_oauth", Context.MODE_PRIVATE).edit().clear().apply()
            }
            PROVIDER_WEBDAV -> {
                CloudGalleryStore.clearSource(GallerySource.WEBDAV)
            }
            PROVIDER_FTP -> {
                CloudGalleryStore.clearSource(GallerySource.FTP_SFTP)
            }
            PROVIDER_S3 -> {
                CloudGalleryStore.clearSource(GallerySource.S3)
            }
            PROVIDER_DROPBOX -> {
                CloudGalleryStore.clearSource(GallerySource.DROPBOX)
                appCtx.getSharedPreferences("nexora_dropbox_oauth_pkce", Context.MODE_PRIVATE).edit().clear().apply()
            }
        }
    }

    private fun clearLegacyGoogleSharedKeys() {
        RamSessionStore.removeAll(legacyGoogleSecretKeys)
        val ed = sp.edit()
        legacyGoogleSecretKeys.forEach { k ->
            kv.remove(k)
            ed.remove("kv_$k")
        }
        ed.apply()
        appCtx.getSharedPreferences("nexora_google_oauth_pkce", Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun clearAllCloudSessions() {
        allCloudProviders.forEach { clearProviderSession(it) }
        clearProviderSession(PROVIDER_TELEGRAM)
        clearLegacyGoogleSharedKeys()
    }

    fun isProviderConnected(provider: String): Boolean = when (provider) {
        "local" -> true
        PROVIDER_TELEGRAM -> hasTelegramCreds && tgSessionVerified
        PROVIDER_GDRIVE -> str("gdrive_token").isNotBlank()
        PROVIDER_GITHUB -> str("gh_token").isNotBlank() && str("gh_repo").isNotBlank()
        PROVIDER_WEBDAV -> str("webdav_url").isNotBlank() && str("webdav_user").isNotBlank() && str("webdav_pass").isNotBlank()
        PROVIDER_FTP -> str("ftp_host").isNotBlank() && str("ftp_user").isNotBlank() &&
            (str("ftp_pass").isNotBlank() || str("ftp_private_key").isNotBlank())
        PROVIDER_S3 -> str("s3_endpoint").isNotBlank() && str("s3_bucket").isNotBlank() &&
            str("s3_access_key").isNotBlank() && str("s3_secret_key").isNotBlank()
        PROVIDER_DROPBOX -> str("dropbox_token").isNotBlank() || str("dropbox_refresh_token").isNotBlank()
        else -> false
    }

    // --- Kustomisasi Izin API / OAuth Scopes (Default: Semua Scope Utama Tercentang) ---

    fun customScopes(): List<String> =
        str(KEY_CUSTOM_OAUTH_SCOPES).split("\u001f").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun addCustomScope(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return false
        val next = (customScopes() + clean).distinct()
        put(KEY_CUSTOM_OAUTH_SCOPES, next.joinToString("\u001f"))
        return true
    }

    fun removeCustomScope(scope: String) {
        val next = customScopes().filterNot { it == scope }
        put(KEY_CUSTOM_OAUTH_SCOPES, next.joinToString("\u001f"))
    }

    fun activeDriveScopes(): List<String> {
        val out = LinkedHashSet<String>()
        if (bool(SCOPE_DRIVE_FULL, true)) out += URL_DRIVE_FULL
        customScopes().forEach { sc ->
            if (sc.startsWith("https://") && "photos" !in sc.lowercase()) {
                out += sc
            }
        }
        return out.toList()
    }

    fun activeGitHubScopes(): List<String> {
        val out = LinkedHashSet<String>()
        if (bool(SCOPE_GITHUB_DEFAULT, true)) {
            out += "repo"
            out += "read:user"
        }
        customScopes().forEach { sc ->
            if (!sc.startsWith("https://")) {
                sc.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.forEach { out += it }
            }
        }
        return out.toList()
    }

    fun resetToPlugAndPlayDefaults() {
        put(SCOPE_DRIVE_FULL, true)
        put(SCOPE_GITHUB_DEFAULT, true)
        put(KEY_CUSTOM_OAUTH_SCOPES, "")
        put(KEY_SAVE_SESSION_GLOBAL, true)
        put(KEY_SAVE_SESSION_GDRIVE, true)
        put(KEY_SAVE_SESSION_GITHUB, true)
        put(KEY_SAVE_SESSION_TELEGRAM, true)
        put(KEY_SAVE_SESSION_WEBDAV, true)
        put(KEY_SAVE_SESSION_FTP, true)
        put(KEY_SAVE_SESSION_S3, true)
        put(KEY_SAVE_SESSION_DROPBOX, true)
        put("gh_api", "https://api.github.com")
        put("gh_branch", "main")
        put("gh_folder", "Nexora")
        put("gdrive_folder", "Nexora")
        put("upload_prefix", "Cadangan")
        put("webdav_preset", "koofr")
        put("webdav_url", "https://app.koofr.net/dav/Koofr")
        put("webdav_folder", "/NexoraCloud")
        put("ftp_protocol", "SFTP")
        put("ftp_port", "22")
        put("ftp_root", "/")
        put("ftp_passive", "true")
        put("s3_preset", "r2")
        put("s3_region", "auto")
        put("s3_prefix", "NexoraCloud")
        put("dropbox_folder", "/NexoraCloud")
    }

    // --- Telegram / cloud ---
    var apiId by mutableStateOf(
        RamSessionStore.get("tg_api_id")
            ?: SessionVaultCrypto.decrypt(sp.getString("tg_api_id", "") ?: ""),
    ); private set

    var apiHash by mutableStateOf(
        RamSessionStore.get("tg_api_hash")
            ?: SessionVaultCrypto.decrypt(sp.getString("tg_api_hash", "") ?: ""),
    ); private set

    var tgSessionVerified by mutableStateOf(
        RamSessionStore.get("tg_session_verified")?.toBooleanStrictOrNull()
            ?: sp.getBoolean("tg_session_verified", false),
    ); private set

    var cloudChatId by mutableStateOf(sp.getLong("cloud_chat_id", 0L)); private set
    var cloudChatTitle by mutableStateOf(sp.getString("cloud_chat_title", "Saved Messages (Pribadi)") ?: "Saved Messages (Pribadi)"); private set
    var readChatIds by mutableStateOf(loadReadChatIds()); private set

    private fun loadReadChatIds(): Set<Long> {
        val raw = sp.getString("tg_read_chat_ids", "") ?: ""
        if (raw.isBlank()) return emptySet()
        return raw.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
    }

    var proxyType by mutableStateOf(sp.getString("px_type", "none") ?: "none"); private set
    var proxyHost by mutableStateOf(sp.getString("px_host", "") ?: ""); private set
    var proxyPort by mutableStateOf(sp.getString("px_port", "1080") ?: "1080"); private set
    var proxyUser by mutableStateOf(sp.getString("px_user", "") ?: ""); private set
    var proxyPass by mutableStateOf(sp.getString("px_pass", "") ?: ""); private set
    var proxySecret by mutableStateOf(sp.getString("px_secret", "") ?: ""); private set

    fun setProxy(type: String, host: String, port: String, user: String, pass: String, secret: String) {
        proxyType = type; proxyHost = host.trim(); proxyPort = port.trim(); proxyUser = user; proxyPass = pass; proxySecret = secret.trim()
        sp.edit().putString("px_type", type).putString("px_host", proxyHost).putString("px_port", proxyPort)
            .putString("px_user", user).putString("px_pass", pass).putString("px_secret", proxySecret).apply()
    }

    fun setTelegramCreds(id: String, hash: String) {
        apiId = id.trim(); apiHash = hash.trim()
        RamSessionStore.put("tg_ram_active", "1")
        RamSessionStore.put("tg_api_id", apiId)
        RamSessionStore.put("tg_api_hash", apiHash)
        if (shouldPersistSession(PROVIDER_TELEGRAM)) {
            sp.edit()
                .putString("tg_api_id", SessionVaultCrypto.encrypt(apiId))
                .putString("tg_api_hash", SessionVaultCrypto.encrypt(apiHash))
                .apply()
        } else {
            sp.edit().remove("tg_api_id").remove("tg_api_hash").apply()
        }
    }

    fun markTelegramSessionVerified(verified: Boolean) {
        if (tgSessionVerified == verified) return
        tgSessionVerified = verified
        RamSessionStore.put("tg_ram_active", "1")
        RamSessionStore.put("tg_session_verified", verified.toString())
        if (shouldPersistSession(PROVIDER_TELEGRAM)) {
            sp.edit().putBoolean("tg_session_verified", verified).apply()
        } else {
            sp.edit().remove("tg_session_verified").apply()
        }
    }

    fun proxyConfig(): ProxyConfig? =
        if (proxyType == "none" || proxyHost.isBlank()) null
        else ProxyConfig(proxyType, proxyHost, proxyPort.toIntOrNull() ?: 1080, proxyUser, proxyPass, proxySecret)

    fun setCloudChat(id: Long, title: String) {
        cloudChatId = id; cloudChatTitle = title
        sp.edit().putLong("cloud_chat_id", id).putString("cloud_chat_title", title).apply()
    }

    fun setReadChats(ids: Set<Long>) {
        readChatIds = ids
        sp.edit().putString("tg_read_chat_ids", ids.joinToString(",")).apply()
    }

    fun clearTelegramAuthData() {
        apiId = ""
        apiHash = ""
        tgSessionVerified = false
        cloudChatId = 0L
        cloudChatTitle = "Saved Messages (Pribadi)"
        readChatIds = emptySet()
        RamSessionStore.removeAll(listOf("tg_ram_active", "tg_api_id", "tg_api_hash", "tg_session_verified"))
        sp.edit()
            .remove("tg_api_id")
            .remove("tg_api_hash")
            .putBoolean("tg_session_verified", false)
            .putLong("cloud_chat_id", 0L)
            .putString("cloud_chat_title", "Saved Messages (Pribadi)")
            .remove("tg_read_chat_ids")
            .apply()
    }

    val hasTelegramCreds: Boolean get() = (apiId.toIntOrNull() ?: 0) > 0 && apiHash.length == 32

    fun setTheme(v: UiThemeId) { themeId = v; sp.edit().putString("theme", v.name).apply() }
    fun setDarkMode(v: DarkMode) { darkMode = v; sp.edit().putString("dark", v.name).apply() }
    fun setMotion(v: MotionLevel) { motion = v; sp.edit().putString("motion", v.name).apply() }
    fun setAnimatedBg(v: Boolean) { animatedBg = v; sp.edit().putBoolean("animbg", v).apply() }
    fun setNavLabels(v: Boolean) { navLabels = v; sp.edit().putBoolean("navlabels", v).apply() }
    fun setGridColumns(v: Int) { gridColumns = v.coerceIn(2, 5); sp.edit().putInt("cols", gridColumns).apply() }
    fun setCardAlpha(v: Float) { cardAlpha = v.coerceIn(0.3f, 0.95f); sp.edit().putFloat("alpha", cardAlpha).apply() }

    val downloadTreeUri: String get() = str(KEY_DOWNLOAD_TREE_URI)
    val downloadTreeLabel: String get() = str(KEY_DOWNLOAD_TREE_LABEL)
    val askDownloadLocation: Boolean get() = bool(KEY_ASK_DOWNLOAD_LOCATION, false)

    fun setCustomDownloadTree(uri: String, label: String) {
        put(KEY_DOWNLOAD_TREE_URI, uri.trim())
        put(KEY_DOWNLOAD_TREE_LABEL, label.trim())
    }

    fun clearCustomDownloadTree() {
        remove(KEY_DOWNLOAD_TREE_URI)
        remove(KEY_DOWNLOAD_TREE_LABEL)
    }

    fun setAskDownloadLocation(enabled: Boolean) {
        put(KEY_ASK_DOWNLOAD_LOCATION, enabled)
    }

    // --- Cosmic Storage Orbit configuration ---
    var cosmicOrbitConfig by mutableStateOf(loadCosmicConfig())
        private set

    private fun loadCosmicConfig(): com.nexoracloud.app.ui.orbit.CosmicOrbitConfig {
        val d = com.nexoracloud.app.ui.orbit.CosmicOrbitConfig()
        return com.nexoracloud.app.ui.orbit.CosmicOrbitConfig(
            enabled = sp.getBoolean("co_enabled", d.enabled),
            useAppTheme = sp.getBoolean("co_app_theme", d.useAppTheme),
            autoClose = sp.getBoolean("co_auto_close", d.autoClose),
            longPressDuration = sp.getLong("co_lp_ms", d.longPressDuration),
            orbitRadius = sp.getFloat("co_orbit_r", d.orbitRadius),
            centerOrbSize = sp.getFloat("co_center_sz", d.centerOrbSize),
            nodeSize = sp.getFloat("co_node_sz", d.nodeSize),
            nodeSpacing = sp.getFloat("co_node_sp", d.nodeSpacing),
            orbitRotation = sp.getFloat("co_rot", d.orbitRotation),
            openingDuration = sp.getInt("co_open_ms", d.openingDuration),
            closingDuration = sp.getInt("co_close_ms", d.closingDuration),
            nodeStaggerDelay = sp.getInt("co_stagger_ms", d.nodeStaggerDelay),
            animationSpeed = sp.getFloat("co_anim_spd", d.animationSpeed),
            springDamping = sp.getFloat("co_damping", d.springDamping),
            springStiffness = sp.getFloat("co_stiffness", d.springStiffness),
            particleEnabled = sp.getBoolean("co_pt_on", d.particleEnabled),
            particleCount = sp.getInt("co_pt_cnt", d.particleCount),
            particleSpeed = sp.getFloat("co_pt_spd", d.particleSpeed),
            particleSize = sp.getFloat("co_pt_sz", d.particleSize),
            particleOpacity = sp.getFloat("co_pt_op", d.particleOpacity),
            ringsEnabled = sp.getBoolean("co_rings_on", d.ringsEnabled),
            ringCount = sp.getInt("co_ring_cnt", d.ringCount),
            ringThickness = sp.getFloat("co_ring_th", d.ringThickness),
            ringRotationSpeed = sp.getFloat("co_ring_spd", d.ringRotationSpeed),
            ringGlow = sp.getFloat("co_ring_glow", d.ringGlow),
            backgroundBlur = sp.getFloat("co_blur", d.backgroundBlur),
            backgroundDim = sp.getFloat("co_dim", d.backgroundDim),
            glowIntensity = sp.getFloat("co_glow", d.glowIntensity),
            glassOpacity = sp.getFloat("co_glass", d.glassOpacity),
            bloomIntensity = sp.getFloat("co_bloom", d.bloomIntensity),
            hapticEnabled = sp.getBoolean("co_haptic", d.hapticEnabled),
            nodeScaleOnPress = sp.getFloat("co_press_sc", d.nodeScaleOnPress),
            dismissOnOutsideTap = sp.getBoolean("co_outside", d.dismissOnOutsideTap),
            targetFps = sp.getInt("co_fps", d.targetFps),
            reduceMotion = sp.getBoolean("co_reduce", d.reduceMotion),
        )
    }

    fun updateCosmicOrbitConfig(cfg: com.nexoracloud.app.ui.orbit.CosmicOrbitConfig) {
        cosmicOrbitConfig = cfg
        sp.edit()
            .putBoolean("co_enabled", cfg.enabled)
            .putBoolean("co_app_theme", cfg.useAppTheme)
            .putBoolean("co_auto_close", cfg.autoClose)
            .putLong("co_lp_ms", cfg.longPressDuration)
            .putFloat("co_orbit_r", cfg.orbitRadius)
            .putFloat("co_center_sz", cfg.centerOrbSize)
            .putFloat("co_node_sz", cfg.nodeSize)
            .putFloat("co_node_sp", cfg.nodeSpacing)
            .putFloat("co_rot", cfg.orbitRotation)
            .putInt("co_open_ms", cfg.openingDuration)
            .putInt("co_close_ms", cfg.closingDuration)
            .putInt("co_stagger_ms", cfg.nodeStaggerDelay)
            .putFloat("co_anim_spd", cfg.animationSpeed)
            .putFloat("co_damping", cfg.springDamping)
            .putFloat("co_stiffness", cfg.springStiffness)
            .putBoolean("co_pt_on", cfg.particleEnabled)
            .putInt("co_pt_cnt", cfg.particleCount)
            .putFloat("co_pt_spd", cfg.particleSpeed)
            .putFloat("co_pt_sz", cfg.particleSize)
            .putFloat("co_pt_op", cfg.particleOpacity)
            .putBoolean("co_rings_on", cfg.ringsEnabled)
            .putInt("co_ring_cnt", cfg.ringCount)
            .putFloat("co_ring_th", cfg.ringThickness)
            .putFloat("co_ring_spd", cfg.ringRotationSpeed)
            .putFloat("co_ring_glow", cfg.ringGlow)
            .putFloat("co_blur", cfg.backgroundBlur)
            .putFloat("co_dim", cfg.backgroundDim)
            .putFloat("co_glow", cfg.glowIntensity)
            .putFloat("co_glass", cfg.glassOpacity)
            .putFloat("co_bloom", cfg.bloomIntensity)
            .putBoolean("co_haptic", cfg.hapticEnabled)
            .putFloat("co_press_sc", cfg.nodeScaleOnPress)
            .putBoolean("co_outside", cfg.dismissOnOutsideTap)
            .putInt("co_fps", cfg.targetFps)
            .putBoolean("co_reduce", cfg.reduceMotion)
            .apply()
    }

    fun resetCosmicOrbitConfig() = updateCosmicOrbitConfig(com.nexoracloud.app.ui.orbit.CosmicOrbitConfig())

    fun kvCount(): Int = kv.size

    fun clearAllUserData() {
        clearTelegramAuthData()
        RamSessionStore.clearAll()
        kv.clear()
        sp.edit().clear().putLong("tg_auth_clean_version", 4L).apply()
        appCtx.getSharedPreferences("nexora_github_oauth", Context.MODE_PRIVATE).edit().clear().apply()
        appCtx.getSharedPreferences("nexora_google_oauth_pkce", Context.MODE_PRIVATE).edit().clear().apply()
        appCtx.getSharedPreferences("nexora_dropbox_oauth_pkce", Context.MODE_PRIVATE).edit().clear().apply()
        themeId = UiThemeId.LIQUID
        darkMode = DarkMode.SYSTEM
        motion = MotionLevel.PREMIUM
        animatedBg = true
        navLabels = true
        gridColumns = 3
        cardAlpha = 0.62f
        cosmicOrbitConfig = com.nexoracloud.app.ui.orbit.CosmicOrbitConfig()
        setProxy("none", "", "1080", "", "", "")
        resetToPlugAndPlayDefaults()
        FeatureSwitches.syncFrom(this)
    }

    companion object {
        const val PROVIDER_GDRIVE = "gdrive"
        const val PROVIDER_GITHUB = "github"
        const val PROVIDER_TELEGRAM = "telegram"
        const val PROVIDER_WEBDAV = "webdav"
        const val PROVIDER_FTP = "ftp"
        const val PROVIDER_S3 = "s3"
        const val PROVIDER_DROPBOX = "dropbox"

        val allCloudProviders = listOf(
            PROVIDER_GDRIVE,
            PROVIDER_GITHUB,
            PROVIDER_WEBDAV,
            PROVIDER_FTP,
            PROVIDER_S3,
            PROVIDER_DROPBOX,
        )

        const val KEY_SAVE_SESSION_GLOBAL = "save_session_global"
        const val KEY_SAVE_SESSION_GDRIVE = "save_session_gdrive"
        const val KEY_SAVE_SESSION_GITHUB = "save_session_github"
        const val KEY_SAVE_SESSION_TELEGRAM = "save_session_telegram"
        const val KEY_SAVE_SESSION_WEBDAV = "save_session_webdav"
        const val KEY_SAVE_SESSION_FTP = "save_session_ftp"
        const val KEY_SAVE_SESSION_S3 = "save_session_s3"
        const val KEY_SAVE_SESSION_DROPBOX = "save_session_dropbox"

        const val SCOPE_DRIVE_FULL = "scope_drive_full"
        const val SCOPE_GITHUB_DEFAULT = "scope_github_default"
        const val KEY_CUSTOM_OAUTH_SCOPES = "custom_oauth_scopes"
        const val KEY_DOWNLOAD_TREE_URI = "download_tree_uri"
        const val KEY_DOWNLOAD_TREE_LABEL = "download_tree_label"
        const val KEY_ASK_DOWNLOAD_LOCATION = "ask_download_location"

        // --- Identitas Aplikasi, Ikon & Privasi ---
        const val KEY_APP_ICON_ID = "app_icon_id"
        const val KEY_APP_LABEL_PRESET = "app_label_preset"
        const val KEY_APP_CUSTOM_NAME = "app_custom_name"
        const val KEY_APP_CUSTOM_TAGLINE = "app_custom_tagline"
        const val KEY_ICON_FOLLOW_THEME = "icon_follow_theme"
        const val KEY_QUICK_SHARE_SYNC_ICON = "quick_share_sync_icon"
        const val KEY_PRIVACY_FLAG_SECURE = "privacy_flag_secure"
        const val KEY_PRIVACY_FLIP_TO_LOCK = "privacy_flip_to_lock"
        const val KEY_PRIVACY_LOG_CHANGES = "privacy_log_changes"

        // --- Mode Download Turbo Dual-Lane (Anti-Batas RAM) ---
        const val KEY_TURBO_ENABLED = "turbo_download_enabled"
        const val KEY_TURBO_CONNECTIONS = "turbo_parallel_connections"
        const val KEY_TURBO_BUFFER_KB = "turbo_disk_buffer_kb"
        const val KEY_TURBO_MIN_SIZE_KB = "turbo_min_size_kb"
        const val KEY_TURBO_FAST_SMALL_BATCH = "turbo_fast_small_batch"
        const val KEY_TURBO_SINGLE_PASS_PROBE = "turbo_single_pass_probe"
        const val KEY_TURBO_WORK_STEALING = "turbo_work_stealing"
        const val KEY_TURBO_RESUME_NXPART = "turbo_resume_nxpart"
        const val KEY_TURBO_AUTO_FALLBACK_429 = "turbo_auto_fallback_429"
        const val KEY_TURBO_VERIFY_INTEGRITY = "turbo_verify_integrity"
        const val KEY_TURBO_PREFLIGHT_STATFS = "turbo_preflight_statfs"
        const val KEY_TURBO_WIFI_ONLY = "turbo_wifi_only"

        // --- Kualitas & Ketajaman Foto (Anti-Burem) ---
        const val KEY_PHOTO_QUALITY_MODE = "photo_quality_mode"
        const val KEY_PHOTO_EXIF_AUTO_ROTATE = "photo_exif_auto_rotate"
        const val KEY_PHOTO_HIGH_FILTER_QUALITY = "photo_high_filter_quality"
        const val KEY_PHOTO_CRISP_GRID_THUMBS = "photo_crisp_grid_thumbs"
        const val KEY_PHOTO_ZOOM_UPGRADE_FULL = "photo_zoom_upgrade_full"
        const val KEY_PHOTO_CLOUD_FULL_AUTO = "photo_cloud_full_auto"
        const val KEY_PHOTO_SHOW_RES_BADGE = "photo_show_res_badge"

        const val URL_DRIVE_FULL = "https://www.googleapis.com/auth/drive"

        val defaultPlugAndPlayPairs: Map<String, String> = mapOf(
            KEY_SAVE_SESSION_GLOBAL to "true",
            KEY_SAVE_SESSION_GDRIVE to "true",
            KEY_SAVE_SESSION_GITHUB to "true",
            KEY_SAVE_SESSION_TELEGRAM to "true",
            KEY_SAVE_SESSION_WEBDAV to "true",
            KEY_SAVE_SESSION_FTP to "true",
            KEY_SAVE_SESSION_S3 to "true",
            KEY_SAVE_SESSION_DROPBOX to "true",
            SCOPE_DRIVE_FULL to "true",
            SCOPE_GITHUB_DEFAULT to "true",
            KEY_APP_ICON_ID to "lavender",
            KEY_APP_LABEL_PRESET to "nexora_cloud",
            KEY_ICON_FOLLOW_THEME to "false",
            KEY_QUICK_SHARE_SYNC_ICON to "true",
            KEY_PRIVACY_FLAG_SECURE to "false",
            KEY_PRIVACY_FLIP_TO_LOCK to "false",
            KEY_PRIVACY_LOG_CHANGES to "true",
            KEY_TURBO_ENABLED to "true",
            KEY_TURBO_CONNECTIONS to "6",
            KEY_TURBO_BUFFER_KB to "256",
            KEY_TURBO_MIN_SIZE_KB to "2048",
            KEY_TURBO_FAST_SMALL_BATCH to "true",
            KEY_TURBO_SINGLE_PASS_PROBE to "true",
            KEY_TURBO_WORK_STEALING to "true",
            KEY_TURBO_RESUME_NXPART to "true",
            KEY_TURBO_AUTO_FALLBACK_429 to "true",
            KEY_TURBO_VERIFY_INTEGRITY to "true",
            KEY_TURBO_PREFLIGHT_STATFS to "true",
            KEY_TURBO_WIFI_ONLY to "false",
            KEY_PHOTO_QUALITY_MODE to "sharp",
            KEY_PHOTO_EXIF_AUTO_ROTATE to "true",
            KEY_PHOTO_HIGH_FILTER_QUALITY to "true",
            KEY_PHOTO_CRISP_GRID_THUMBS to "false",
            KEY_PHOTO_ZOOM_UPGRADE_FULL to "true",
            KEY_PHOTO_CLOUD_FULL_AUTO to "true",
            KEY_PHOTO_SHOW_RES_BADGE to "true",
            "gh_api" to "https://api.github.com",
            "gh_branch" to "main",
            "gh_folder" to "Nexora",
            "gdrive_folder" to "Nexora",
            "upload_prefix" to "Cadangan",
            "webdav_preset" to "koofr",
            "webdav_url" to "https://app.koofr.net/dav/Koofr",
            "webdav_folder" to "/NexoraCloud",
            "ftp_protocol" to "SFTP",
            "ftp_port" to "22",
            "ftp_root" to "/",
            "ftp_passive" to "true",
            "s3_preset" to "r2",
            "s3_region" to "auto",
            "s3_prefix" to "NexoraCloud",
            "dropbox_folder" to "/NexoraCloud",
        )

        private val gdriveSecretKeys = setOf(
            "gdrive_token",
            "gdrive_refresh_token",
            "gdrive_expiry_ms",
            "gdrive_email",
            "gdrive_granted_scopes",
        )

        private val githubSecretKeys = setOf(
            "gh_token",
            "gh_user",
            "gh_repos_cache",
        )

        private val webdavSecretKeys = setOf(
            "webdav_user",
            "webdav_pass",
        )

        private val ftpSecretKeys = setOf(
            "ftp_user",
            "ftp_pass",
            "ftp_private_key",
        )

        private val s3SecretKeys = setOf(
            "s3_access_key",
            "s3_secret_key",
        )

        private val dropboxSecretKeys = setOf(
            "dropbox_token",
            "dropbox_refresh_token",
            "dropbox_expiry_ms",
            "dropbox_email",
        )

        private val legacyGoogleSecretKeys = setOf(
            "google_refresh_token",
            "google_token_expiry_ms",
            "google_account_email",
        )

        fun secretKeysFor(provider: String): Set<String> = when (provider) {
            PROVIDER_GDRIVE -> gdriveSecretKeys
            PROVIDER_GITHUB -> githubSecretKeys
            PROVIDER_WEBDAV -> webdavSecretKeys
            PROVIDER_FTP -> ftpSecretKeys
            PROVIDER_S3 -> s3SecretKeys
            PROVIDER_DROPBOX -> dropboxSecretKeys
            else -> emptySet()
        }

        fun providerForSecretKey(k: String): String? = when (k) {
            in gdriveSecretKeys -> PROVIDER_GDRIVE
            in githubSecretKeys -> PROVIDER_GITHUB
            in webdavSecretKeys -> PROVIDER_WEBDAV
            in ftpSecretKeys -> PROVIDER_FTP
            in s3SecretKeys -> PROVIDER_S3
            in dropboxSecretKeys -> PROVIDER_DROPBOX
            else -> null
        }

        fun isSecretKey(k: String): Boolean =
            k in gdriveSecretKeys ||
                k in githubSecretKeys ||
                k in webdavSecretKeys ||
                k in ftpSecretKeys ||
                k in s3SecretKeys ||
                k in dropboxSecretKeys ||
                k in legacyGoogleSecretKeys

        fun wipeTelegramDiskState(ctx: Context) {
            ctx.getSharedPreferences("nexora_tdlib_prefs", Context.MODE_PRIVATE).edit().clear().apply()
            File(ctx.filesDir, "tdlib").deleteRecursively()
            ctx.cacheDir.listFiles()?.forEach { f ->
                if (f.name == "td_upload_stage" || f.name.startsWith("cloud_prev_TELEGRAM")) {
                    f.deleteRecursively()
                }
            }
            File(ctx.filesDir, "cloud_offline_cache").listFiles()?.forEach { f ->
                if (f.name.startsWith("TELEGRAM_")) f.deleteRecursively()
            }
        }
    }
}
