package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.LocalFilesRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.orbit.StorageDestination
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.text.DateFormat
import java.util.Date

private data class ProviderSummary(
    val id: String,
    val name: String,
    val connected: Boolean,
    val statusText: String,
    val fileCount: Int,
    val totalBytes: Long,
    val icon: ImageVector,
    val accent: Color,
    val destination: StorageDestination,
)

private data class UnifiedRecentItem(
    val id: String,
    val title: String,
    val source: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val destination: StorageDestination,
)

@Composable
fun UnifiedCloudScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onNavigate: (StorageDestination) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val auth by Graph.td.auth.collectAsState()

    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var providers by remember { mutableStateOf<List<ProviderSummary>>(emptyList()) }
    var recents by remember { mutableStateOf<List<UnifiedRecentItem>>(emptyList()) }

    val driveToken = settings.str("gdrive_token")
    val ghToken = settings.str("gh_token")
    val ghRepo = settings.str("gh_repo")
    val ghBranch = settings.str("gh_branch", "main")
    val webdavConnected = settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)
    val ftpConnected = settings.isProviderConnected(SettingsStore.PROVIDER_FTP)
    val s3Connected = settings.isProviderConnected(SettingsStore.PROVIDER_S3)
    val dropboxConnected = settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)

    val safeEntries by Graph.safeRegistry.entries.collectAsState()

    LaunchedEffect(
        reload,
        auth.ready,
        settings.cloudChatId,
        driveToken,
        ghToken,
        ghRepo,
        webdavConnected,
        ftpConnected,
        s3Connected,
        dropboxConnected,
        safeEntries.size,
    ) {
        loading = true
        val recentPool = ArrayList<UnifiedRecentItem>()
        val list = coroutineScope {
            val tgJob = async {
                if (!auth.ready) {
                    ProviderSummary("tg", "Telegram Cloud", false, "Belum login", 0, 0L, Icons.AutoMirrored.Rounded.Send, Color(0xFF60A5FA), StorageDestination.Telegram)
                } else {
                    val hiddenTrash = Graph.trash.hiddenIds(settings.cloudChatId)
                    val hiddenSafe = Graph.safeRegistry.hiddenCloudIds(GallerySource.TELEGRAM)
                    val files = runCatching { Graph.td.getChatHistory(settings.cloudChatId, 200) }.getOrDefault(emptyList())
                        .filter { it.messageId !in hiddenTrash && "${it.chatId}:${it.messageId}" !in hiddenSafe }
                    files.take(6).forEach {
                        recentPool += UnifiedRecentItem("tg_${it.messageId}", it.name, "Telegram", it.sizeBytes, it.dateMs, StorageDestination.Telegram)
                    }
                    ProviderSummary(
                        "tg", "Telegram Cloud", true,
                        auth.displayName.ifEmpty { settings.cloudChatTitle },
                        files.size, files.sumOf { it.sizeBytes },
                        Icons.AutoMirrored.Rounded.Send, Color(0xFF60A5FA), StorageDestination.Telegram,
                    )
                }
            }

            val driveJob = async {
                if (driveToken.isBlank()) {
                    ProviderSummary("drive", "Google Drive", false, "Token belum diisi", 0, 0L, Icons.Rounded.Workspaces, Color(0xFF38BDF8), StorageDestination.GoogleDrive)
                } else {
                    val hiddenSafe = Graph.safeRegistry.hiddenCloudIds(GallerySource.GOOGLE_DRIVE)
                    val files = runCatching { DriveApi.listFiles(driveToken) }.getOrNull()?.filter { it.id !in hiddenSafe }
                    if (files == null) {
                        ProviderSummary("drive", "Google Drive", false, "Token kedaluwarsa / gagal memuat", 0, 0L, Icons.Rounded.Workspaces, Color(0xFF38BDF8), StorageDestination.GoogleDrive)
                    } else {
                        files.take(6).forEach {
                            recentPool += UnifiedRecentItem("dr_${it.id}", it.name, "Google Drive", it.sizeBytes, it.dateMs, StorageDestination.GoogleDrive)
                        }
                        ProviderSummary("drive", "Google Drive", true, "Terhubung • ${files.size} berkas", files.size, files.sumOf { it.sizeBytes }, Icons.Rounded.Workspaces, Color(0xFF38BDF8), StorageDestination.GoogleDrive)
                    }
                }
            }

            val ghJob = async {
                if (ghToken.isBlank() || !ghRepo.contains('/')) {
                    ProviderSummary("gh", "GitHub", false, "Token / repo belum diatur", 0, 0L, Icons.Rounded.Code, Color(0xFFC084FC), StorageDestination.GitHub)
                } else {
                    val hiddenSafe = Graph.safeRegistry.hiddenCloudIds(GallerySource.GITHUB)
                    val files = runCatching { GitHubApi.listFiles(ghRepo, ghBranch, ghToken) }.getOrNull()?.filter { it.id !in hiddenSafe }
                    if (files == null) {
                        ProviderSummary("gh", "GitHub", false, "Gagal memuat $ghRepo", 0, 0L, Icons.Rounded.Code, Color(0xFFC084FC), StorageDestination.GitHub)
                    } else {
                        files.take(6).forEach {
                            recentPool += UnifiedRecentItem("gh_${it.id}", it.name, "GitHub", it.sizeBytes, System.currentTimeMillis(), StorageDestination.GitHub)
                        }
                        ProviderSummary("gh", "GitHub", true, "$ghRepo ($ghBranch)", files.size, files.sumOf { it.sizeBytes }, Icons.Rounded.Code, Color(0xFFC084FC), StorageDestination.GitHub)
                    }
                }
            }

            val webdavJob = async {
                if (!settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)) {
                    ProviderSummary("webdav", "WebDAV Universal", false, "Koofr / InfiniCLOUD / Nextcloud belum diatur", 0, 0L, Icons.Rounded.Dns, Color(0xFF10B981), StorageDestination.WebDav)
                } else {
                    val hiddenSafe = Graph.safeRegistry.hiddenCloudIds(GallerySource.WEBDAV)
                    val files = runCatching {
                        WebDavApi.listFiles(
                            settings.str("webdav_url"),
                            settings.str("webdav_user"),
                            settings.str("webdav_pass"),
                            settings.str("webdav_folder", "/NexoraCloud"),
                        )
                    }.getOrNull()?.filter { it.id !in hiddenSafe }
                    if (files == null) {
                        ProviderSummary("webdav", "WebDAV Universal", false, "Gagal memuat daftar WebDAV", 0, 0L, Icons.Rounded.Dns, Color(0xFF10B981), StorageDestination.WebDav)
                    } else {
                        files.take(6).forEach {
                            recentPool += UnifiedRecentItem("wd_${it.id}", it.name, "WebDAV", it.sizeBytes, it.dateMs, StorageDestination.WebDav)
                        }
                        ProviderSummary("webdav", "WebDAV Universal", true, "${settings.str("webdav_preset", "custom").uppercase()} • ${files.size} berkas", files.size, files.sumOf { it.sizeBytes }, Icons.Rounded.Dns, Color(0xFF10B981), StorageDestination.WebDav)
                    }
                }
            }

            val ftpJob = async {
                val cfg = FtpConfig.fromSettings(settings)
                if (!cfg.isConfigured) {
                    ProviderSummary("ftp", "FTP / SFTP", false, "Host / port server belum diatur", 0, 0L, Icons.Rounded.Terminal, Color(0xFFF59E0B), StorageDestination.FtpSftp)
                } else {
                    val hiddenSafe = Graph.safeRegistry.hiddenCloudIds(GallerySource.FTP_SFTP)
                    val files = runCatching { NexoraNetBridge.listFiles(cfg) }.getOrNull()?.filter { it.id !in hiddenSafe }
                    if (files == null) {
                        ProviderSummary("ftp", "FTP / SFTP", false, "Gagal memuat ${cfg.protocol}://${cfg.host}", 0, 0L, Icons.Rounded.Terminal, Color(0xFFF59E0B), StorageDestination.FtpSftp)
                    } else {
                        files.take(6).forEach {
                            recentPool += UnifiedRecentItem("ftp_${it.id}", it.name, cfg.protocol, it.sizeBytes, it.dateMs, StorageDestination.FtpSftp)
                        }
                        ProviderSummary("ftp", "FTP / SFTP", true, "${cfg.protocol} • ${cfg.host}", files.size, files.sumOf { it.sizeBytes }, Icons.Rounded.Terminal, Color(0xFFF59E0B), StorageDestination.FtpSftp)
                    }
                }
            }

            val s3Job = async {
                val cfg = S3Config.fromSettings(settings)
                if (!cfg.isConfigured) {
                    ProviderSummary("s3", "S3 / R2 Bucket", false, "Cloudflare R2 / Backblaze B2 belum diatur", 0, 0L, Icons.Rounded.Inventory2, Color(0xFFEC4899), StorageDestination.S3)
                } else {
                    val hiddenSafe = Graph.safeRegistry.hiddenCloudIds(GallerySource.S3)
                    val files = runCatching { S3Api.listFiles(cfg) }.getOrNull()?.filter { it.id !in hiddenSafe }
                    if (files == null) {
                        ProviderSummary("s3", "S3 / R2 Bucket", false, "Gagal memuat bucket ${cfg.bucket}", 0, 0L, Icons.Rounded.Inventory2, Color(0xFFEC4899), StorageDestination.S3)
                    } else {
                        files.take(6).forEach {
                            recentPool += UnifiedRecentItem("s3_${it.id}", it.name, "S3 / ${cfg.bucket}", it.sizeBytes, it.dateMs, StorageDestination.S3)
                        }
                        ProviderSummary("s3", "S3 / R2 Bucket", true, "Bucket ${cfg.bucket} • ${files.size} objek", files.size, files.sumOf { it.sizeBytes }, Icons.Rounded.Inventory2, Color(0xFFEC4899), StorageDestination.S3)
                    }
                }
            }

            val dropboxJob = async {
                if (!settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)) {
                    ProviderSummary("dropbox", "Dropbox", false, "Belum login / token kosong", 0, 0L, Icons.Rounded.CloudQueue, Color(0xFF3B82F6), StorageDestination.Dropbox)
                } else {
                    val hiddenSafe = Graph.safeRegistry.hiddenCloudIds(GallerySource.DROPBOX)
                    val files = runCatching {
                        DropboxAuthManager.withFreshToken(settings) { tok ->
                            DropboxApi.listFiles(tok, settings.str("dropbox_folder", "/NexoraCloud"))
                        }
                    }.getOrNull()?.filter { it.id !in hiddenSafe }
                    if (files == null) {
                        ProviderSummary("dropbox", "Dropbox", false, "Token kedaluwarsa / gagal memuat", 0, 0L, Icons.Rounded.CloudQueue, Color(0xFF3B82F6), StorageDestination.Dropbox)
                    } else {
                        files.take(6).forEach {
                            recentPool += UnifiedRecentItem("dbx_${it.id}", it.name, "Dropbox", it.sizeBytes, it.dateMs, StorageDestination.Dropbox)
                        }
                        ProviderSummary("dropbox", "Dropbox", true, settings.str("dropbox_email", "Terhubung"), files.size, files.sumOf { it.sizeBytes }, Icons.Rounded.CloudQueue, Color(0xFF3B82F6), StorageDestination.Dropbox)
                    }
                }
            }

            val localJob = async {
                val stats = LocalFilesRepository.deviceStats()
                val hiddenLocal = Graph.safeRegistry.hiddenLocalIds()
                val files = if (hasMediaAccess(ctx)) LocalFilesRepository.loadFiles(ctx).filter { it.id !in hiddenLocal } else emptyList()
                files.take(6).forEach {
                    recentPool += UnifiedRecentItem("loc_${it.id}", it.name, "Lokal (${it.category})", it.sizeBytes, it.dateMs, StorageDestination.Local)
                }
                ProviderSummary(
                    "local", "Penyimpanan Lokal", hasMediaAccess(ctx),
                    "Tersisa ${humanSize(stats.freeBytes)} dari ${humanSize(stats.totalBytes)}",
                    files.size, files.sumOf { it.sizeBytes },
                    Icons.Rounded.Folder, Color(0xFFA78BFA), StorageDestination.Local,
                )
            }

            listOf(
                tgJob.await(),
                driveJob.await(),
                ghJob.await(),
                webdavJob.await(),
                ftpJob.await(),
                s3Job.await(),
                dropboxJob.await(),
                localJob.await(),
            )
        }
        providers = list
        recents = recentPool.sortedByDescending { it.dateMs }.take(24)
        loading = false
    }

    val connectedCount = providers.count { it.connected }
    val totalCloudFiles = providers.sumOf { it.fileCount }
    val totalBytes = providers.sumOf { it.totalBytes }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ScreenHeader("Unified Cloud", onBack) }
                Box(
                    Modifier.padding(end = 12.dp).size(44.dp).clip(CircleShape).pressable {
                        reload++
                        Toast.makeText(ctx, "Menyinkronkan status penyimpanan…", Toast.LENGTH_SHORT).show()
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Refresh, "Muat ulang", tint = t.palette.text)
                }
            }
        }

        item {
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Cloud, null, tint = t.accent) }
                        Column(Modifier.weight(1f)) {
                            Text("Semua Penyimpanan Terpadu", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                            Text("$connectedCount dari ${providers.size.coerceAtLeast(8)} sumber aktif", color = t.palette.muted, fontSize = 13.sp)
                        }
                        if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = t.accent, strokeWidth = 2.5.dp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Total Kapasitas Terindeks", color = t.palette.muted, fontSize = 12.sp)
                            Text(humanSize(totalBytes), color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Total Berkas", color = t.palette.muted, fontSize = 12.sp)
                            Text("$totalCloudFiles", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                        }
                    }
                }
            }
        }

        item {
            Text("Sumber Penyimpanan", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
        }

        itemsIndexed(providers, key = { _, p -> p.id }) { i, p ->
            GlassSurface(Modifier.fillMaxWidth().staggerIn(i + 1), shape = RoundedCornerShape(20.dp), onClick = { onNavigate(p.destination) }) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(p.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(p.icon, null, tint = p.accent) }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(p.name, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (p.connected) Color(0xFF10B981) else t.palette.muted.copy(alpha = 0.45f)),
                            )
                        }
                        Text(p.statusText, color = t.palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${p.fileCount} item", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                        if (p.totalBytes > 0) Text(humanSize(p.totalBytes), color = t.palette.muted, fontSize = 11.5.sp)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = t.palette.muted)
                }
            }
        }

        if (recents.isNotEmpty()) {
            item {
                Text("Berkas Terbaru Lintas Sumber", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
            }
            itemsIndexed(recents, key = { _, r -> r.id }) { i, item ->
                GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(18.dp), onClick = { onNavigate(item.destination) }) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(
                                    item.source,
                                    item.sizeBytes.takeIf { it > 0 }?.let { humanSize(it) },
                                    DateFormat.getDateInstance(DateFormat.SHORT).format(Date(item.dateMs)),
                                ).joinToString(" • "),
                                color = t.palette.muted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = t.palette.muted)
                    }
                }
            }
        }
    }
}
