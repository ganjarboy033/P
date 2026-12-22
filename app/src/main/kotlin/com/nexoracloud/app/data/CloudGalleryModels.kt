package com.nexoracloud.app.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.ui.graphics.vector.ImageVector

enum class GallerySource(
    val displayName: String,
    val searchPlaceholder: String,
    val icon: ImageVector,
) {
    LOCAL("Lokal", "Cari di Nexora Cloud", Icons.Rounded.Folder),
    GOOGLE_DRIVE("Google Drive", "Cari di Google Drive", Icons.Rounded.Workspaces),
    GITHUB("GitHub", "Cari di GitHub", Icons.Rounded.Code),
    TELEGRAM("Telegram", "Cari di Telegram Cloud", Icons.AutoMirrored.Rounded.Send),
    WEBDAV("WebDAV", "Cari di WebDAV", Icons.Rounded.Language),
    FTP_SFTP("FTP / SFTP", "Cari di Server FTP/SFTP", Icons.Rounded.Dns),
    S3("S3 / R2", "Cari di Bucket S3 / R2", Icons.Rounded.Storage),
    DROPBOX("Dropbox", "Cari di Dropbox", Icons.Rounded.Inventory2),
}

data class CloudMediaItem(
    val source: GallerySource,
    val id: String,
    val name: String,
    val folder: String,
    val mime: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val isVideo: Boolean,
    val isVault: Boolean,
    val thumbUrl: String = "",
    val sha: String = "",
    val messageId: Long = 0L,
    val fileId: Int = 0,
    val chatId: Long = 0L,
    val localPath: String = "",
    val thumbFileId: Int = 0,
    val thumbLocalPath: String = "",
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val cachedOffline: Boolean = false,
    val magic: MagicResult = MagicResult(MagicStatus.PENDING),
    val originChatTitle: String = "",
    val isAudio: Boolean = false,
    val isDocument: Boolean = false,
    val labels: List<String> = emptyList(),
    val lat: Double? = null,
    val lng: Double? = null,
    val caption: String = "",
)

data class CloudSourceData(
    val loading: Boolean = false,
    val connected: Boolean = false,
    val statusText: String = "",
    val error: String? = null,
    val items: List<CloudMediaItem> = emptyList(),
    val albumNames: List<String> = emptyList(),
)

fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return ""
    val totalSec = (ms / 1000L).coerceAtLeast(1L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
