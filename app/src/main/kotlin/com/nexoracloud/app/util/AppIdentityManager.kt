package com.nexoracloud.app.util

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.nexoracloud.app.R
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.theme.UiThemeId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppIconOption(
    val id: String,
    val title: String,
    val subtitle: String,
    @DrawableRes val previewRes: Int,
    val bgColor: Color,
    val quickShareAlias: String,
)

data class AppLabelPreset(
    val id: String,
    val label: String,
    val subtitle: String,
)

object ShortcutNavigationBus {
    const val ACTION_SYNC_SCAN = "com.nexoracloud.app.ACTION_SHORTCUT_SYNC_SCAN"
    const val ACTION_SEARCH = "com.nexoracloud.app.ACTION_SHORTCUT_SEARCH"
    const val ACTION_TRANSFERS = "com.nexoracloud.app.ACTION_SHORTCUT_TRANSFERS"

    private val _pendingAction = MutableStateFlow<String?>(null)
    val pendingAction = _pendingAction.asStateFlow()

    fun emit(action: String?) {
        if (action == ACTION_SYNC_SCAN || action == ACTION_SEARCH || action == ACTION_TRANSFERS) {
            _pendingAction.value = action
        }
    }

    fun consume() {
        _pendingAction.value = null
    }
}

object AppIdentityManager {
    const val DEFAULT_ICON_ID = "lavender"
    const val DEFAULT_LABEL_ID = "nexora_cloud"
    const val DEFAULT_APP_NAME = "Nexora Cloud"
    const val DEFAULT_TAGLINE = "Galeri multi-cloud native"
    const val MAX_NAME_LEN = 30
    const val MAX_TAGLINE_LEN = 48

    val iconOptions: List<AppIconOption> = listOf(
        AppIconOption(
            id = "lavender",
            title = "Lavender Default",
            subtitle = "Awan kosmik ungu modern",
            previewRes = R.drawable.ic_art_lavender,
            bgColor = Color(0xFF664AFF),
            quickShareAlias = ".QuickShareAlias",
        ),
        AppIconOption(
            id = "dark",
            title = "Dark Cosmic",
            subtitle = "Gelap pekat & pendar violet",
            previewRes = R.drawable.ic_art_dark,
            bgColor = Color(0xFF0D0B20),
            quickShareAlias = ".QuickShareAliasDark",
        ),
        AppIconOption(
            id = "aurora",
            title = "Neon Aurora",
            subtitle = "Cyan-teal & lavender malam",
            previewRes = R.drawable.ic_art_aurora,
            bgColor = Color(0xFF0B2735),
            quickShareAlias = ".QuickShareAliasAurora",
        ),
        AppIconOption(
            id = "white",
            title = "Minimalis Putih",
            subtitle = "Putih mutiara & siluet ungu",
            previewRes = R.drawable.ic_art_white,
            bgColor = Color(0xFFF5F4FC),
            quickShareAlias = ".QuickShareAliasWhite",
        ),
    )

    val labelPresets: List<AppLabelPreset> = listOf(
        AppLabelPreset("nexora_cloud", "Nexora Cloud", "Default lengkap"),
        AppLabelPreset("nexora", "Nexora", "Ringkas & modern"),
        AppLabelPreset("cloud_vault", "Cloud Vault", "Netral"),
        AppLabelPreset("galeri_awan", "Galeri Awan", "Bahasa Indonesia"),
    )

    fun iconOption(id: String): AppIconOption =
        iconOptions.firstOrNull { it.id == id } ?: iconOptions.first()

    fun labelPreset(id: String): AppLabelPreset =
        labelPresets.firstOrNull { it.id == id } ?: labelPresets.first()

    fun iconForTheme(themeId: UiThemeId): String = when (themeId) {
        UiThemeId.MIDNIGHT -> "dark"
        UiThemeId.AURORA, UiThemeId.FOREST -> "aurora"
        UiThemeId.PHOTOS -> "white"
        else -> "lavender"
    }

    fun effectiveAppName(settings: SettingsStore): String {
        val custom = settings.str(SettingsStore.KEY_APP_CUSTOM_NAME).trim()
        if (custom.isNotEmpty()) return custom.take(MAX_NAME_LEN)
        return labelPreset(settings.str(SettingsStore.KEY_APP_LABEL_PRESET, DEFAULT_LABEL_ID)).label
    }

    fun effectiveTagline(settings: SettingsStore): String {
        val custom = settings.str(SettingsStore.KEY_APP_CUSTOM_TAGLINE).trim()
        return custom.ifEmpty { DEFAULT_TAGLINE }.take(MAX_TAGLINE_LEN)
    }

    private fun aliasNameFor(iconId: String, labelId: String): String {
        val safeIcon = iconOption(iconId).id
        val safeLabel = labelPreset(labelId).id
        return ".Launcher_${safeIcon}_${safeLabel}"
    }

    private fun allLauncherAliases(): List<Triple<String, String, String>> = buildList {
        iconOptions.forEach { icon ->
            labelPresets.forEach { preset ->
                add(Triple(aliasNameFor(icon.id, preset.id), icon.id, preset.id))
            }
        }
    }

    /** Membaca langsung status alias aktif dari PackageManager agar state selalu sinkron pasca-update. */
    fun reconcileActiveState(ctx: Context): Pair<String, String> {
        val pm = ctx.packageManager
        val pkg = ctx.packageName
        for ((alias, iconId, labelId) in allLauncherAliases()) {
            val state = runCatching {
                pm.getComponentEnabledSetting(ComponentName(pkg, pkg + alias))
            }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                return iconId to labelId
            }
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                iconId == DEFAULT_ICON_ID && labelId == DEFAULT_LABEL_ID
            ) {
                return iconId to labelId
            }
        }
        return DEFAULT_ICON_ID to DEFAULT_LABEL_ID
    }

    /**
     * Mengaktifkan alias launcher target TERLEBIH DAHULU sebelum menonaktifkan alias lain
     * menggunakan DONT_KILL_APP agar aplikasi tidak menghilang sementara atau force-close.
     */
    fun applyLauncherIdentity(
        ctx: Context,
        iconId: String,
        labelId: String,
        syncQuickShare: Boolean,
    ): Result<Unit> = runCatching {
        val pm = ctx.packageManager
        val pkg = ctx.packageName
        val targetAlias = aliasNameFor(iconId, labelId)

        // 1. Aktifkan alias launcher baru terlebih dahulu
        pm.setComponentEnabledSetting(
            ComponentName(pkg, pkg + targetAlias),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )

        // 2. Nonaktifkan seluruh alias launcher lainnya agar tepat 1 ikon tampil
        allLauncherAliases().forEach { (alias, _, _) ->
            if (alias != targetAlias) {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, pkg + alias),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }

        // 3. Sinkronkan ikon Quick NexoraCloud di menu Bagikan sistem (tepat 1 aktif)
        val quickTarget = if (syncQuickShare) iconOption(iconId).quickShareAlias else ".QuickShareAlias"
        pm.setComponentEnabledSetting(
            ComponentName(pkg, pkg + quickTarget),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        iconOptions.forEach { opt ->
            if (opt.quickShareAlias != quickTarget) {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, pkg + opt.quickShareAlias),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }

    fun applyWindowSecurity(activity: Activity?, secure: Boolean) {
        val win = activity?.window ?: return
        if (secure) {
            win.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            win.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
