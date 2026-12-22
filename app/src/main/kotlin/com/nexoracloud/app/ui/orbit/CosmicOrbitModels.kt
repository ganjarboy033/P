package com.nexoracloud.app.ui.orbit

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.theme.NexoraTokens

data class CosmicOrbitTheme(
    val background: Color,
    val primaryGlow: Color,
    val secondaryGlow: Color,
    val particleColor: Color,
    val ringColor: Color,
    val nodeBackground: Color,
    val nodeBorder: Color,
    val centerOrbColor: Color,
    val textColor: Color,
)

val DeepSpacePurpleOrbitTheme = CosmicOrbitTheme(
    background = Color(0xFF090612),
    primaryGlow = Color(0xFF6C24FF),
    secondaryGlow = Color(0xFFA855FF),
    particleColor = Color(0xFFE6B5FF),
    ringColor = Color(0xFFC99AFF),
    nodeBackground = Color(0xAD28144B),
    nodeBorder = Color(0x8CBE78FF),
    centerOrbColor = Color(0xFF170B2D),
    textColor = Color(0xFFF5EEFF),
)

fun cosmicThemeFromTokens(tokens: NexoraTokens, useAppTheme: Boolean): CosmicOrbitTheme {
    if (!useAppTheme) return DeepSpacePurpleOrbitTheme
    val accent = tokens.accent
    val bgBase = if (tokens.isDark) tokens.palette.bg else lerp(tokens.palette.bg, Color(0xFF0B0816), 0.78f)
    val surfaceBase = if (tokens.isDark) tokens.palette.surface else lerp(tokens.palette.surface, Color(0xFF181229), 0.72f)
    return CosmicOrbitTheme(
        background = bgBase,
        primaryGlow = accent,
        secondaryGlow = lerp(accent, Color.White, 0.25f),
        particleColor = lerp(accent, Color.White, 0.62f),
        ringColor = lerp(accent, Color.White, 0.42f),
        nodeBackground = surfaceBase.copy(alpha = 0.72f),
        nodeBorder = lerp(accent, Color.White, 0.35f).copy(alpha = 0.60f),
        centerOrbColor = lerp(surfaceBase, accent, 0.22f),
        textColor = Color(0xFFF7F4FF),
    )
}

data class CosmicOrbitConfig(
    // GENERAL
    val enabled: Boolean = true,
    val useAppTheme: Boolean = false,
    val autoClose: Boolean = true,
    val longPressDuration: Long = 450L,

    // ORBIT GEOMETRY
    val orbitRadius: Float = 155f,
    val centerOrbSize: Float = 170f,
    val nodeSize: Float = 92f,
    val nodeSpacing: Float = 45f,
    val orbitRotation: Float = 0f,

    // ANIMATION
    val openingDuration: Int = 1200,
    val closingDuration: Int = 450,
    val nodeStaggerDelay: Int = 80,
    val animationSpeed: Float = 1f,
    val springDamping: Float = 0.65f,
    val springStiffness: Float = 180f,

    // PARTICLES
    val particleEnabled: Boolean = true,
    val particleCount: Int = 65,
    val particleSpeed: Float = 1f,
    val particleSize: Float = 2f,
    val particleOpacity: Float = 0.8f,

    // ORBITAL RINGS
    val ringsEnabled: Boolean = true,
    val ringCount: Int = 5,
    val ringThickness: Float = 1.5f,
    val ringRotationSpeed: Float = 0.8f,
    val ringGlow: Float = 1f,

    // VISUAL EFFECTS
    val backgroundBlur: Float = 18f,
    val backgroundDim: Float = 0.65f,
    val glowIntensity: Float = 1f,
    val glassOpacity: Float = 0.68f,
    val bloomIntensity: Float = 1f,

    // INTERACTION
    val hapticEnabled: Boolean = true,
    val nodeScaleOnPress: Float = 1.15f,
    val dismissOnOutsideTap: Boolean = true,

    // PERFORMANCE
    val targetFps: Int = 60,
    val reduceMotion: Boolean = false,
)

enum class CosmicOrbitState {
    CLOSED,
    OPENING,
    ACTIVE,
    SELECTING,
    CLOSING,
}

enum class OrbitRing {
    INNER,
    OUTER,
}

sealed class StorageDestination(val route: String) {
    data object UnifiedCloud : StorageDestination("orbit_cloud")
    data object Local : StorageDestination("orbit_local")
    data object Telegram : StorageDestination("orbit_telegram")
    data object GoogleDrive : StorageDestination("orbit_drive")
    data object GitHub : StorageDestination("orbit_github")
    data object IndexedDB : StorageDestination("orbit_cache")
    data object Vault : StorageDestination("orbit_vault")
    data object WebDav : StorageDestination("orbit_webdav")
    data object FtpSftp : StorageDestination("orbit_ftp")
    data object S3 : StorageDestination("orbit_s3")
    data object Dropbox : StorageDestination("orbit_dropbox")
}

data class StorageNode(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val ring: OrbitRing,
    val providerKey: String? = null,
    val destination: StorageDestination,
)

val CosmicStorageNodes: List<StorageNode> = listOf(
    // Cincin Dalam (Core Storage)
    StorageNode(
        id = "cloud",
        title = "Cloud",
        subtitle = "Semua Cloud",
        icon = Icons.Rounded.Cloud,
        accent = Color(0xFFB388FF),
        ring = OrbitRing.INNER,
        destination = StorageDestination.UnifiedCloud,
    ),
    StorageNode(
        id = "telegram",
        title = "Telegram",
        subtitle = "Telegram Cloud",
        icon = Icons.AutoMirrored.Rounded.Send,
        accent = Color(0xFF60A5FA),
        ring = OrbitRing.INNER,
        providerKey = SettingsStore.PROVIDER_TELEGRAM,
        destination = StorageDestination.Telegram,
    ),
    StorageNode(
        id = "drive",
        title = "Drive",
        subtitle = "Google Drive",
        icon = Icons.Rounded.Workspaces,
        accent = Color(0xFF38BDF8),
        ring = OrbitRing.INNER,
        providerKey = SettingsStore.PROVIDER_GDRIVE,
        destination = StorageDestination.GoogleDrive,
    ),
    StorageNode(
        id = "vault",
        title = "Vault",
        subtitle = "Brankas Pribadi",
        icon = Icons.Rounded.Lock,
        accent = Color(0xFFF472B6),
        ring = OrbitRing.INNER,
        destination = StorageDestination.Vault,
    ),
    StorageNode(
        id = "cache",
        title = "Lainnya",
        subtitle = "IndexedDB / Cache",
        icon = Icons.Rounded.Layers,
        accent = Color(0xFF34D399),
        ring = OrbitRing.INNER,
        destination = StorageDestination.IndexedDB,
    ),
    StorageNode(
        id = "local",
        title = "Lokal",
        subtitle = "Perangkat",
        icon = Icons.Rounded.Folder,
        accent = Color(0xFFA78BFA),
        ring = OrbitRing.INNER,
        destination = StorageDestination.Local,
    ),

    // Cincin Luar (Protokol & Cloud Eksternal)
    StorageNode(
        id = "webdav",
        title = "WebDAV",
        subtitle = "Koofr / InfiniCLOUD",
        icon = Icons.Rounded.Language,
        accent = Color(0xFF22D3EE),
        ring = OrbitRing.OUTER,
        providerKey = SettingsStore.PROVIDER_WEBDAV,
        destination = StorageDestination.WebDav,
    ),
    StorageNode(
        id = "ftp",
        title = "FTP/SFTP",
        subtitle = "Server Transfer",
        icon = Icons.Rounded.Dns,
        accent = Color(0xFFFB923C),
        ring = OrbitRing.OUTER,
        providerKey = SettingsStore.PROVIDER_FTP,
        destination = StorageDestination.FtpSftp,
    ),
    StorageNode(
        id = "s3",
        title = "S3 / R2",
        subtitle = "Bucket Storage",
        icon = Icons.Rounded.Storage,
        accent = Color(0xFFFACC15),
        ring = OrbitRing.OUTER,
        providerKey = SettingsStore.PROVIDER_S3,
        destination = StorageDestination.S3,
    ),
    StorageNode(
        id = "dropbox",
        title = "Dropbox",
        subtitle = "OAuth & Token",
        icon = Icons.Rounded.Inventory2,
        accent = Color(0xFF3B82F6),
        ring = OrbitRing.OUTER,
        providerKey = SettingsStore.PROVIDER_DROPBOX,
        destination = StorageDestination.Dropbox,
    ),
    StorageNode(
        id = "github",
        title = "GitHub",
        subtitle = "Repositories",
        icon = Icons.Rounded.Code,
        accent = Color(0xFFC084FC),
        ring = OrbitRing.OUTER,
        providerKey = SettingsStore.PROVIDER_GITHUB,
        destination = StorageDestination.GitHub,
    ),
)
