package com.nexoracloud.app.data.backup

import android.content.Context
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.RamSessionStore
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.ThumbCache
import com.nexoracloud.app.ui.theme.DarkMode
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.UiThemeId
import com.nexoracloud.app.util.DebugLogger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** Membangun & menerapkan isi backup serta manajemen data menyeluruh (Simpan Konfigurasi & Buang Data). */
object BackupManager {
    fun build(s: SettingsStore, includeSecrets: Boolean): JSONObject {
        val tg = JSONObject()
            .put("apiId", s.apiId).put("apiHash", if (includeSecrets) s.apiHash else "")
            .put("proxyType", s.proxyType).put("proxyHost", s.proxyHost).put("proxyPort", s.proxyPort)
            .put("proxyUser", s.proxyUser)
            .put("proxyPass", if (includeSecrets) s.proxyPass else "")
            .put("proxySecret", if (includeSecrets) s.proxySecret else "")
        val link = JSONObject()
            .put("githubRepo", s.str("gh_repo"))
            .put("githubBranch", s.str("gh_branch", "main"))
            .put("githubApi", s.str("gh_api", "https://api.github.com"))
            .put("githubClientId", s.str("gh_client_id"))
            .put("githubClientSecret", if (includeSecrets) s.str("gh_client_secret") else "")
            .put("githubRedirectUri", s.str("gh_redirect_uri"))
            .put("githubToken", if (includeSecrets) s.str("gh_token") else "")
            .put("googleAccessToken", if (includeSecrets) s.str("gdrive_token") else "")
            .put("googleClientId", s.str("google_client_id"))
            .put("googleClientSecret", if (includeSecrets) s.str("google_client_secret") else "")
            .put("googleRedirectUri", s.str("google_redirect_uri"))
            .put("googleRefreshToken", if (includeSecrets) s.str("google_refresh_token") else "")
            .put("gdriveRefreshToken", if (includeSecrets) s.str("gdrive_refresh_token") else "")
            .put("gdriveEmail", s.str("gdrive_email"))
            .put("googleAccountEmail", s.str("google_account_email"))
            // WebDAV
            .put("webdavPreset", s.str("webdav_preset", "koofr"))
            .put("webdavUrl", s.str("webdav_url"))
            .put("webdavFolder", s.str("webdav_folder", "/NexoraCloud"))
            .put("webdavUser", if (includeSecrets) s.str("webdav_user") else "")
            .put("webdavPass", if (includeSecrets) s.str("webdav_pass") else "")
            // FTP / FTPS / SFTP
            .put("ftpProtocol", s.str("ftp_protocol", "SFTP"))
            .put("ftpHost", s.str("ftp_host"))
            .put("ftpPort", s.str("ftp_port", "22"))
            .put("ftpRoot", s.str("ftp_root", "/"))
            .put("ftpPassive", s.bool("ftp_passive", true))
            .put("ftpUser", if (includeSecrets) s.str("ftp_user") else "")
            .put("ftpPass", if (includeSecrets) s.str("ftp_pass") else "")
            .put("ftpPrivateKey", if (includeSecrets) s.str("ftp_private_key") else "")
            // S3 / R2 / B2
            .put("s3Preset", s.str("s3_preset", "r2"))
            .put("s3Endpoint", s.str("s3_endpoint"))
            .put("s3Bucket", s.str("s3_bucket"))
            .put("s3Region", s.str("s3_region", "auto"))
            .put("s3Prefix", s.str("s3_prefix", "NexoraCloud"))
            .put("s3PublicDomain", s.str("s3_public_domain"))
            .put("s3AccessKey", if (includeSecrets) s.str("s3_access_key") else "")
            .put("s3SecretKey", if (includeSecrets) s.str("s3_secret_key") else "")
            // Dropbox
            .put("dropboxAppKey", s.str("dropbox_app_key"))
            .put("dropboxAppSecret", if (includeSecrets) s.str("dropbox_app_secret") else "")
            .put("dropboxRedirectUri", s.str("dropbox_redirect_uri"))
            .put("dropboxFolder", s.str("dropbox_folder", "/NexoraCloud"))
            .put("dropboxEmail", s.str("dropbox_email"))
            .put("dropboxToken", if (includeSecrets) s.str("dropbox_token") else "")
            .put("dropboxRefreshToken", if (includeSecrets) s.str("dropbox_refresh_token") else "")
        val switchesJson = JSONObject().apply {
            FeatureSwitches.defaults.keys.forEach { key ->
                put(key, s.featureEnabled(key))
            }
        }
        val saveSessionsJson = JSONObject()
            .put("global", s.isSaveSessionGlobal())
            .put("gdrive", s.isSaveSessionProvider(SettingsStore.PROVIDER_GDRIVE))
            .put("github", s.isSaveSessionProvider(SettingsStore.PROVIDER_GITHUB))
            .put("telegram", s.isSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM))
            .put("webdav", s.isSaveSessionProvider(SettingsStore.PROVIDER_WEBDAV))
            .put("ftp", s.isSaveSessionProvider(SettingsStore.PROVIDER_FTP))
            .put("s3", s.isSaveSessionProvider(SettingsStore.PROVIDER_S3))
            .put("dropbox", s.isSaveSessionProvider(SettingsStore.PROVIDER_DROPBOX))
        val scopesJson = JSONObject()
            .put(SettingsStore.SCOPE_DRIVE_FULL, s.bool(SettingsStore.SCOPE_DRIVE_FULL, true))
            .put(SettingsStore.SCOPE_GITHUB_DEFAULT, s.bool(SettingsStore.SCOPE_GITHUB_DEFAULT, true))
            .put("customScopes", JSONArray(s.customScopes()))
        val native = JSONObject()
            .put("theme", s.themeId.name).put("darkMode", s.darkMode.name).put("motion", s.motion.name)
            .put("animatedBg", s.animatedBg).put("navLabels", s.navLabels).put("gridColumns", s.gridColumns).put("cardAlpha", s.cardAlpha.toDouble())
            .put("cloudChatId", s.cloudChatId).put("cloudChatTitle", s.cloudChatTitle)
            .put("gdriveFolder", s.str("gdrive_folder", "Nexora")).put("githubFolder", s.str("gh_folder", "Nexora"))
            .put("uploadPrefix", s.str("upload_prefix", "Cadangan")).put("confirmDelete", s.bool("confirm_delete", true))
            .put("featureSwitches", switchesJson)
            .put("saveSession", saveSessionsJson)
            .put("apiScopes", scopesJson)
            .put("autoBackup", JSONObject()
                .put("enabled", s.bool("ab_enabled")).put("intervalHours", s.int("ab_hours", 12)).put("wifiOnly", s.bool("ab_wifi", true))
                .put("charging", s.bool("ab_charging")).put("target", s.str("ab_target", "telegram")).put("albums", s.str("ab_buckets")))
            .put("appIdentity", JSONObject()
                .put("iconId", s.str(SettingsStore.KEY_APP_ICON_ID, "lavender"))
                .put("labelPreset", s.str(SettingsStore.KEY_APP_LABEL_PRESET, "nexora_cloud"))
                .put("customName", s.str(SettingsStore.KEY_APP_CUSTOM_NAME))
                .put("customTagline", s.str(SettingsStore.KEY_APP_CUSTOM_TAGLINE))
                .put("followTheme", s.bool(SettingsStore.KEY_ICON_FOLLOW_THEME, false))
                .put("quickShareSync", s.bool(SettingsStore.KEY_QUICK_SHARE_SYNC_ICON, true))
                .put("flagSecure", s.bool(SettingsStore.KEY_PRIVACY_FLAG_SECURE, false))
                .put("flipToLock", s.bool(SettingsStore.KEY_PRIVACY_FLIP_TO_LOCK, false))
                .put("logChanges", s.bool(SettingsStore.KEY_PRIVACY_LOG_CHANGES, true)))
            .put("turboDownload", JSONObject()
                .put("enabled", s.bool(SettingsStore.KEY_TURBO_ENABLED, true))
                .put("connections", s.int(SettingsStore.KEY_TURBO_CONNECTIONS, 6))
                .put("bufferKb", s.int(SettingsStore.KEY_TURBO_BUFFER_KB, 256))
                .put("minSizeKb", s.int(SettingsStore.KEY_TURBO_MIN_SIZE_KB, 2048))
                .put("fastSmallBatch", s.bool(SettingsStore.KEY_TURBO_FAST_SMALL_BATCH, true))
                .put("singlePassProbe", s.bool(SettingsStore.KEY_TURBO_SINGLE_PASS_PROBE, true))
                .put("workStealing", s.bool(SettingsStore.KEY_TURBO_WORK_STEALING, true))
                .put("resumeNxpart", s.bool(SettingsStore.KEY_TURBO_RESUME_NXPART, true))
                .put("autoFallback429", s.bool(SettingsStore.KEY_TURBO_AUTO_FALLBACK_429, true))
                .put("verifyIntegrity", s.bool(SettingsStore.KEY_TURBO_VERIFY_INTEGRITY, true))
                .put("preflightStatfs", s.bool(SettingsStore.KEY_TURBO_PREFLIGHT_STATFS, true))
                .put("wifiOnly", s.bool(SettingsStore.KEY_TURBO_WIFI_ONLY, false)))
            .put("photoQuality", JSONObject()
                .put("mode", s.str(SettingsStore.KEY_PHOTO_QUALITY_MODE, "sharp"))
                .put("exifAutoRotate", s.bool(SettingsStore.KEY_PHOTO_EXIF_AUTO_ROTATE, true))
                .put("highFilterQuality", s.bool(SettingsStore.KEY_PHOTO_HIGH_FILTER_QUALITY, true))
                .put("crispGridThumbs", s.bool(SettingsStore.KEY_PHOTO_CRISP_GRID_THUMBS, false))
                .put("zoomUpgradeFull", s.bool(SettingsStore.KEY_PHOTO_ZOOM_UPGRADE_FULL, true))
                .put("cloudFullAuto", s.bool(SettingsStore.KEY_PHOTO_CLOUD_FULL_AUTO, true))
                .put("showResBadge", s.bool(SettingsStore.KEY_PHOTO_SHOW_RES_BADGE, true)))
        val root = JSONObject()
            .put("format", "nexora-backup-v3").put("exportedAt", Instant.now().toString()).put("version", s.appVersionName)
            .put("storageTitle", s.cloudChatTitle).put("storageChatId", s.cloudChatId)
            .put("tgConfig", tg).put("linkConfig", link).put("native", native)
            .put("safeConfig", Graph.safeRegistry.exportConfigJson())
        if (includeSecrets) {
            root.put("secrets", JSONObject()
                .put("telegram_app_api_id", s.apiId).put("telegram_app_api_hash", s.apiHash)
                .put("github_pat", s.str("gh_token")).put("github_repo", s.str("gh_repo"))
                .put("github_client_secret", s.str("gh_client_secret"))
                .put("google_access_token", s.str("gdrive_token"))
                .put("google_client_id", s.str("google_client_id"))
                .put("google_client_secret", s.str("google_client_secret"))
                .put("google_refresh_token", s.str("google_refresh_token"))
                .put("gdrive_refresh_token", s.str("gdrive_refresh_token"))
                .put("webdav_user", s.str("webdav_user")).put("webdav_pass", s.str("webdav_pass"))
                .put("ftp_user", s.str("ftp_user")).put("ftp_pass", s.str("ftp_pass"))
                .put("ftp_private_key", s.str("ftp_private_key"))
                .put("s3_access_key", s.str("s3_access_key")).put("s3_secret_key", s.str("s3_secret_key"))
                .put("dropbox_token", s.str("dropbox_token")).put("dropbox_refresh_token", s.str("dropbox_refresh_token"))
                .put("dropbox_app_secret", s.str("dropbox_app_secret"))
                .put("proxy_secret", s.proxySecret).put("proxy_password", s.proxyPass))
        }
        return root
    }

    /** Menerapkan backup (.json / .nexora). Mengembalikan ringkasan. */
    fun apply(s: SettingsStore, p: JSONObject): String {
        var n = 0
        val sec = p.optJSONObject("secrets")
        val tg = p.optJSONObject("tgConfig")
        val link = p.optJSONObject("linkConfig")
        fun pick(vararg v: String?): String = v.firstOrNull { !it.isNullOrBlank() }.orEmpty()

        val apiId = pick(sec?.optString("telegram_app_api_id"), tg?.optString("apiId"))
        val apiHash = pick(sec?.optString("telegram_app_api_hash"), tg?.optString("apiHash"))
        if (apiId.isNotEmpty() || apiHash.isNotEmpty()) { s.setTelegramCreds(apiId.ifEmpty { s.apiId }, apiHash.ifEmpty { s.apiHash }); n++ }
        if (tg != null && tg.optString("proxyType").isNotEmpty()) {
            s.setProxy(
                tg.optString("proxyType", "none").let { if (it in listOf("none", "socks5", "mtproto")) it else "none" },
                tg.optString("proxyHost"), tg.optString("proxyPort", "1080"), tg.optString("proxyUser"),
                pick(sec?.optString("proxy_password"), tg.optString("proxyPass")), pick(sec?.optString("proxy_secret"), tg.optString("proxySecret")),
            ); n++
        }
        pick(sec?.optString("github_pat"), link?.optString("githubToken")).takeIf { it.isNotEmpty() }?.let { s.put("gh_token", it); n++ }
        pick(sec?.optString("github_repo"), link?.optString("githubRepo")).takeIf { it.isNotEmpty() }?.let { s.put("gh_repo", it); n++ }
        link?.optString("githubBranch")?.takeIf { it.isNotEmpty() }?.let { s.put("gh_branch", it) }
        link?.optString("githubApi")?.takeIf { it.isNotEmpty() }?.let { s.put("gh_api", it) }
        link?.optString("githubClientId")?.takeIf { it.isNotEmpty() }?.let { s.put("gh_client_id", it) }
        pick(sec?.optString("github_client_secret"), link?.optString("githubClientSecret")).takeIf { it.isNotEmpty() }?.let { s.put("gh_client_secret", it) }
        link?.optString("githubRedirectUri")?.takeIf { it.isNotEmpty() }?.let { s.put("gh_redirect_uri", it) }

        pick(sec?.optString("google_access_token"), link?.optString("googleAccessToken")).takeIf { it.isNotEmpty() }?.let { s.put("gdrive_token", it); n++ }
        pick(sec?.optString("google_client_id"), link?.optString("googleClientId")).takeIf { it.isNotEmpty() }?.let { s.put("google_client_id", it); n++ }
        pick(sec?.optString("google_client_secret"), link?.optString("googleClientSecret")).takeIf { it.isNotEmpty() }?.let { s.put("google_client_secret", it) }
        link?.optString("googleRedirectUri")?.takeIf { it.isNotEmpty() }?.let { s.put("google_redirect_uri", it) }
        pick(sec?.optString("google_refresh_token"), link?.optString("googleRefreshToken")).takeIf { it.isNotEmpty() }?.let { s.put("google_refresh_token", it) }
        pick(sec?.optString("gdrive_refresh_token"), link?.optString("gdriveRefreshToken")).takeIf { it.isNotEmpty() }?.let { s.put("gdrive_refresh_token", it) }
        link?.optString("gdriveEmail")?.takeIf { it.isNotEmpty() }?.let { s.put("gdrive_email", it) }
        link?.optString("googleAccountEmail")?.takeIf { it.isNotEmpty() }?.let { s.put("google_account_email", it) }

        // WebDAV
        link?.optString("webdavPreset")?.takeIf { it.isNotEmpty() }?.let { s.put("webdav_preset", it) }
        link?.optString("webdavUrl")?.takeIf { it.isNotEmpty() }?.let { s.put("webdav_url", it); n++ }
        link?.optString("webdavFolder")?.takeIf { it.isNotEmpty() }?.let { s.put("webdav_folder", it) }
        pick(sec?.optString("webdav_user"), link?.optString("webdavUser")).takeIf { it.isNotEmpty() }?.let { s.put("webdav_user", it) }
        pick(sec?.optString("webdav_pass"), link?.optString("webdavPass")).takeIf { it.isNotEmpty() }?.let { s.put("webdav_pass", it) }

        // FTP / SFTP
        link?.optString("ftpProtocol")?.takeIf { it.isNotEmpty() }?.let { s.put("ftp_protocol", it) }
        link?.optString("ftpHost")?.takeIf { it.isNotEmpty() }?.let { s.put("ftp_host", it); n++ }
        link?.optString("ftpPort")?.takeIf { it.isNotEmpty() }?.let { s.put("ftp_port", it) }
        link?.optString("ftpRoot")?.takeIf { it.isNotEmpty() }?.let { s.put("ftp_root", it) }
        if (link?.has("ftpPassive") == true) s.put("ftp_passive", link.optBoolean("ftpPassive", true))
        pick(sec?.optString("ftp_user"), link?.optString("ftpUser")).takeIf { it.isNotEmpty() }?.let { s.put("ftp_user", it) }
        pick(sec?.optString("ftp_pass"), link?.optString("ftpPass")).takeIf { it.isNotEmpty() }?.let { s.put("ftp_pass", it) }
        pick(sec?.optString("ftp_private_key"), link?.optString("ftpPrivateKey")).takeIf { it.isNotEmpty() }?.let { s.put("ftp_private_key", it) }

        // S3 / R2 / B2
        link?.optString("s3Preset")?.takeIf { it.isNotEmpty() }?.let { s.put("s3_preset", it) }
        link?.optString("s3Endpoint")?.takeIf { it.isNotEmpty() }?.let { s.put("s3_endpoint", it); n++ }
        link?.optString("s3Bucket")?.takeIf { it.isNotEmpty() }?.let { s.put("s3_bucket", it) }
        link?.optString("s3Region")?.takeIf { it.isNotEmpty() }?.let { s.put("s3_region", it) }
        link?.optString("s3Prefix")?.takeIf { it.isNotEmpty() }?.let { s.put("s3_prefix", it) }
        link?.optString("s3PublicDomain")?.takeIf { it.isNotEmpty() }?.let { s.put("s3_public_domain", it) }
        pick(sec?.optString("s3_access_key"), link?.optString("s3AccessKey")).takeIf { it.isNotEmpty() }?.let { s.put("s3_access_key", it) }
        pick(sec?.optString("s3_secret_key"), link?.optString("s3SecretKey")).takeIf { it.isNotEmpty() }?.let { s.put("s3_secret_key", it) }

        // Dropbox
        link?.optString("dropboxAppKey")?.takeIf { it.isNotEmpty() }?.let { s.put("dropbox_app_key", it) }
        pick(sec?.optString("dropbox_app_secret"), link?.optString("dropboxAppSecret")).takeIf { it.isNotEmpty() }?.let { s.put("dropbox_app_secret", it) }
        link?.optString("dropboxRedirectUri")?.takeIf { it.isNotEmpty() }?.let { s.put("dropbox_redirect_uri", it) }
        link?.optString("dropboxFolder")?.takeIf { it.isNotEmpty() }?.let { s.put("dropbox_folder", it) }
        link?.optString("dropboxEmail")?.takeIf { it.isNotEmpty() }?.let { s.put("dropbox_email", it) }
        pick(sec?.optString("dropbox_token"), link?.optString("dropboxToken")).takeIf { it.isNotEmpty() }?.let { s.put("dropbox_token", it); n++ }
        pick(sec?.optString("dropbox_refresh_token"), link?.optString("dropboxRefreshToken")).takeIf { it.isNotEmpty() }?.let { s.put("dropbox_refresh_token", it) }

        if (p.has("storageChatId")) { s.setCloudChat(p.optLong("storageChatId"), p.optString("storageTitle", "Saved Messages")); n++ }

        p.optJSONObject("native")?.let { nat ->
            runCatching { s.setTheme(UiThemeId.valueOf(nat.optString("theme"))) }
            runCatching { s.setDarkMode(DarkMode.valueOf(nat.optString("darkMode"))) }
            runCatching { s.setMotion(MotionLevel.valueOf(nat.optString("motion"))) }
            if (nat.has("animatedBg")) s.setAnimatedBg(nat.optBoolean("animatedBg", true))
            if (nat.has("navLabels")) s.setNavLabels(nat.optBoolean("navLabels", true))
            if (nat.has("gridColumns")) s.setGridColumns(nat.optInt("gridColumns", 3))
            if (nat.has("cardAlpha")) s.setCardAlpha(nat.optDouble("cardAlpha", 0.62).toFloat())
            nat.optString("gdriveFolder").takeIf { it.isNotEmpty() }?.let { s.put("gdrive_folder", it) }
            nat.optString("githubFolder").takeIf { it.isNotEmpty() }?.let { s.put("gh_folder", it) }
            nat.optString("uploadPrefix").takeIf { it.isNotEmpty() }?.let { s.put("upload_prefix", it) }
            if (nat.has("confirmDelete")) s.put("confirm_delete", nat.optBoolean("confirmDelete", true))
            nat.optJSONObject("featureSwitches")?.let { sw ->
                FeatureSwitches.defaults.forEach { (key, def) ->
                    if (sw.has(key)) s.setFeatureEnabled(key, sw.optBoolean(key, def))
                }
            }
            nat.optJSONObject("saveSession")?.let { ss ->
                if (ss.has("global")) s.setSaveSessionGlobal(ss.optBoolean("global", true))
                if (ss.has("gdrive")) s.setSaveSessionProvider(SettingsStore.PROVIDER_GDRIVE, ss.optBoolean("gdrive", true))
                if (ss.has("github")) s.setSaveSessionProvider(SettingsStore.PROVIDER_GITHUB, ss.optBoolean("github", true))
                if (ss.has("telegram")) s.setSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM, ss.optBoolean("telegram", true))
                if (ss.has("webdav")) s.setSaveSessionProvider(SettingsStore.PROVIDER_WEBDAV, ss.optBoolean("webdav", true))
                if (ss.has("ftp")) s.setSaveSessionProvider(SettingsStore.PROVIDER_FTP, ss.optBoolean("ftp", true))
                if (ss.has("s3")) s.setSaveSessionProvider(SettingsStore.PROVIDER_S3, ss.optBoolean("s3", true))
                if (ss.has("dropbox")) s.setSaveSessionProvider(SettingsStore.PROVIDER_DROPBOX, ss.optBoolean("dropbox", true))
            }
            nat.optJSONObject("apiScopes")?.let { sc ->
                if (sc.has(SettingsStore.SCOPE_DRIVE_FULL)) {
                    s.put(SettingsStore.SCOPE_DRIVE_FULL, sc.optBoolean(SettingsStore.SCOPE_DRIVE_FULL, true))
                }
                if (sc.has(SettingsStore.SCOPE_GITHUB_DEFAULT)) {
                    s.put(SettingsStore.SCOPE_GITHUB_DEFAULT, sc.optBoolean(SettingsStore.SCOPE_GITHUB_DEFAULT, true))
                }
                sc.optJSONArray("customScopes")?.let { arr ->
                    val list = (0 until arr.length()).mapNotNull { i -> arr.optString(i).trim().takeIf { it.isNotEmpty() } }
                    s.put(SettingsStore.KEY_CUSTOM_OAUTH_SCOPES, list.joinToString("\u001f"))
                }
            }
            nat.optJSONObject("autoBackup")?.let { ab ->
                s.put("ab_enabled", ab.optBoolean("enabled")); s.put("ab_hours", ab.optInt("intervalHours", 12))
                s.put("ab_wifi", ab.optBoolean("wifiOnly", true)); s.put("ab_charging", ab.optBoolean("charging"))
                s.put("ab_target", ab.optString("target", "telegram")); s.put("ab_buckets", ab.optString("albums"))
            }
            nat.optJSONObject("appIdentity")?.let { ai ->
                ai.optString("iconId").takeIf { it.isNotEmpty() }?.let { s.put(SettingsStore.KEY_APP_ICON_ID, it) }
                ai.optString("labelPreset").takeIf { it.isNotEmpty() }?.let { s.put(SettingsStore.KEY_APP_LABEL_PRESET, it) }
                if (ai.has("customName")) s.put(SettingsStore.KEY_APP_CUSTOM_NAME, ai.optString("customName"))
                if (ai.has("customTagline")) s.put(SettingsStore.KEY_APP_CUSTOM_TAGLINE, ai.optString("customTagline"))
                if (ai.has("followTheme")) s.put(SettingsStore.KEY_ICON_FOLLOW_THEME, ai.optBoolean("followTheme", false))
                if (ai.has("quickShareSync")) s.put(SettingsStore.KEY_QUICK_SHARE_SYNC_ICON, ai.optBoolean("quickShareSync", true))
                if (ai.has("flagSecure")) s.put(SettingsStore.KEY_PRIVACY_FLAG_SECURE, ai.optBoolean("flagSecure", false))
                if (ai.has("flipToLock")) s.put(SettingsStore.KEY_PRIVACY_FLIP_TO_LOCK, ai.optBoolean("flipToLock", false))
                if (ai.has("logChanges")) s.put(SettingsStore.KEY_PRIVACY_LOG_CHANGES, ai.optBoolean("logChanges", true))
            }
            nat.optJSONObject("turboDownload")?.let { td ->
                if (td.has("enabled")) s.put(SettingsStore.KEY_TURBO_ENABLED, td.optBoolean("enabled", true))
                if (td.has("connections")) s.put(SettingsStore.KEY_TURBO_CONNECTIONS, td.optInt("connections", 6))
                if (td.has("bufferKb")) s.put(SettingsStore.KEY_TURBO_BUFFER_KB, td.optInt("bufferKb", 256))
                if (td.has("minSizeKb")) s.put(SettingsStore.KEY_TURBO_MIN_SIZE_KB, td.optInt("minSizeKb", 2048))
                if (td.has("fastSmallBatch")) s.put(SettingsStore.KEY_TURBO_FAST_SMALL_BATCH, td.optBoolean("fastSmallBatch", true))
                if (td.has("singlePassProbe")) s.put(SettingsStore.KEY_TURBO_SINGLE_PASS_PROBE, td.optBoolean("singlePassProbe", true))
                if (td.has("workStealing")) s.put(SettingsStore.KEY_TURBO_WORK_STEALING, td.optBoolean("workStealing", true))
                if (td.has("resumeNxpart")) s.put(SettingsStore.KEY_TURBO_RESUME_NXPART, td.optBoolean("resumeNxpart", true))
                if (td.has("autoFallback429")) s.put(SettingsStore.KEY_TURBO_AUTO_FALLBACK_429, td.optBoolean("autoFallback429", true))
                if (td.has("verifyIntegrity")) s.put(SettingsStore.KEY_TURBO_VERIFY_INTEGRITY, td.optBoolean("verifyIntegrity", true))
                if (td.has("preflightStatfs")) s.put(SettingsStore.KEY_TURBO_PREFLIGHT_STATFS, td.optBoolean("preflightStatfs", true))
                if (td.has("wifiOnly")) s.put(SettingsStore.KEY_TURBO_WIFI_ONLY, td.optBoolean("wifiOnly", false))
            }
            nat.optJSONObject("photoQuality")?.let { pq ->
                pq.optString("mode").takeIf { it.isNotEmpty() }?.let { s.put(SettingsStore.KEY_PHOTO_QUALITY_MODE, it) }
                if (pq.has("exifAutoRotate")) s.put(SettingsStore.KEY_PHOTO_EXIF_AUTO_ROTATE, pq.optBoolean("exifAutoRotate", true))
                if (pq.has("highFilterQuality")) s.put(SettingsStore.KEY_PHOTO_HIGH_FILTER_QUALITY, pq.optBoolean("highFilterQuality", true))
                if (pq.has("crispGridThumbs")) s.put(SettingsStore.KEY_PHOTO_CRISP_GRID_THUMBS, pq.optBoolean("crispGridThumbs", false))
                if (pq.has("zoomUpgradeFull")) s.put(SettingsStore.KEY_PHOTO_ZOOM_UPGRADE_FULL, pq.optBoolean("zoomUpgradeFull", true))
                if (pq.has("cloudFullAuto")) s.put(SettingsStore.KEY_PHOTO_CLOUD_FULL_AUTO, pq.optBoolean("cloudFullAuto", true))
                if (pq.has("showResBadge")) s.put(SettingsStore.KEY_PHOTO_SHOW_RES_BADGE, pq.optBoolean("showResBadge", true))
            }
            n++
        }
        p.optJSONObject("safeConfig")?.let { sc ->
            Graph.safeRegistry.importConfigJson(sc)
            n++
        }
        return if (n == 0) "Tidak ada data yang dikenali di file ini." else "Pemulihan selesai ($n kelompok pengaturan diterapkan)."
    }

    /** Menghapus bersih seluruh sesi, cache, indeks Safe Registry, log, dan konfigurasi lokal (Buang Data). */
    suspend fun wipeAllData(ctx: Context, settings: SettingsStore) {
        val appCtx = ctx.applicationContext
        runCatching { Graph.td.logoutAndWipe { settings.clearTelegramAuthData() } }
        GallerySource.entries.forEach { if (it != GallerySource.LOCAL) CloudGalleryStore.clearSource(it) }
        Graph.safeRegistry.clearAll()
        Graph.vault.clearCache()
        File(appCtx.filesDir, "vault").deleteRecursively()
        File(appCtx.filesDir, "cloud_offline_cache").deleteRecursively()
        ThumbCache.clear()
        appCtx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        appCtx.getSharedPreferences("nexora_backup_ledger", Context.MODE_PRIVATE).edit().clear().apply()
        appCtx.getSharedPreferences("nexora_google_oauth_pkce", Context.MODE_PRIVATE).edit().clear().apply()
        appCtx.getSharedPreferences("nexora_github_oauth", Context.MODE_PRIVATE).edit().clear().apply()
        appCtx.getSharedPreferences("nexora_dropbox_oauth_pkce", Context.MODE_PRIVATE).edit().clear().apply()
        RamSessionStore.clearAll()
        Graph.log.clear()
        Graph.trash.clear()
        settings.clearAllUserData()
        AutoBackup.apply(appCtx, settings)
        DebugLogger.clear()
        DebugLogger.system("WARN", "Seluruh data lokal aplikasi telah dibuang melalui menu Buang Data")
    }
}
