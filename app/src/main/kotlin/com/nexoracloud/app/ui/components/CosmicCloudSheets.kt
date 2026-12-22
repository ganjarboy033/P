package com.nexoracloud.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.tdlib.CloudChat
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.launch

enum class CosmicTransferMode { UPLOAD, COPY, MOVE }

data class CosmicDestinationChoice(
    val provider: String, // "telegram" | "gdrive" | "github" | "webdav" | "ftp" | "s3" | "dropbox"
    val chatId: Long,
    val folder: String,
)

private data class CosmicProviderOption(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val connected: Boolean,
    val statusLine: String,
)

/**
 * Dialog Cosmic Material 3 untuk memilih tujuan multi-cloud:
 * Telegram, Google Drive, GitHub, WebDAV, FTP/SFTP, S3/R2, atau Dropbox.
 */
@Composable
fun CosmicDestinationSheet(
    title: String,
    itemCount: Int,
    mode: CosmicTransferMode,
    settings: SettingsStore,
    defaultFolder: String = "",
    excludeProvider: String? = null,
    onRequestTelegramLogin: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (CosmicDestinationChoice) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()

    val tgReady = auth.ready
    val driveReady = settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE)
    val ghReady = settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB) && settings.str("gh_repo").contains('/')
    val davReady = settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)
    val ftpReady = settings.isProviderConnected(SettingsStore.PROVIDER_FTP)
    val s3Ready = settings.isProviderConnected(SettingsStore.PROVIDER_S3)
    val dbReady = settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)

    val providers = remember(tgReady, driveReady, ghReady, davReady, ftpReady, s3Ready, dbReady, auth.displayName, excludeProvider) {
        buildList {
            if (excludeProvider != "telegram") {
                add(
                    CosmicProviderOption(
                        "telegram",
                        "Telegram Cloud",
                        Icons.AutoMirrored.Rounded.Send,
                        tgReady,
                        if (tgReady) auth.displayName.ifEmpty { "Terhubung" } else "Perlu login Telegram",
                    ),
                )
            }
            if (excludeProvider != "gdrive") {
                add(
                    CosmicProviderOption(
                        "gdrive",
                        "Google Drive",
                        Icons.Rounded.Workspaces,
                        driveReady,
                        if (driveReady) "Folder: ${settings.str("gdrive_folder", "Nexora")}" else "Token Drive belum diisi",
                    ),
                )
            }
            if (excludeProvider != "webdav") {
                add(
                    CosmicProviderOption(
                        "webdav",
                        "WebDAV (Koofr/InfiniCLOUD)",
                        Icons.Rounded.Language,
                        davReady,
                        if (davReady) settings.str("webdav_folder", "/NexoraCloud") else "Akun WebDAV belum diisi",
                    ),
                )
            }
            if (excludeProvider != "ftp") {
                add(
                    CosmicProviderOption(
                        "ftp",
                        "FTP / SFTP",
                        Icons.Rounded.Dns,
                        ftpReady,
                        if (ftpReady) "${settings.str("ftp_protocol", "SFTP")} • ${settings.str("ftp_host")}" else "Server FTP/SFTP belum diatur",
                    ),
                )
            }
            if (excludeProvider != "s3") {
                add(
                    CosmicProviderOption(
                        "s3",
                        "S3 / Cloudflare R2 / B2",
                        Icons.Rounded.Storage,
                        s3Ready,
                        if (s3Ready) "Bucket: ${settings.str("s3_bucket")}" else "Bucket S3/R2 belum diatur",
                    ),
                )
            }
            if (excludeProvider != "dropbox") {
                add(
                    CosmicProviderOption(
                        "dropbox",
                        "Dropbox",
                        Icons.Rounded.Inventory2,
                        dbReady,
                        if (dbReady) settings.str("dropbox_email", "Terhubung") else "Akun Dropbox belum terhubung",
                    ),
                )
            }
            if (excludeProvider != "github") {
                add(
                    CosmicProviderOption(
                        "github",
                        "GitHub",
                        Icons.Rounded.Code,
                        ghReady,
                        if (ghReady) settings.str("gh_repo") else "Repo / PAT belum diatur",
                    ),
                )
            }
        }
    }

    var selectedProvider by remember {
        mutableStateOf(
            providers.firstOrNull { it.connected && it.id != excludeProvider }?.id
                ?: providers.firstOrNull { it.connected }?.id
                ?: providers.first().id,
        )
    }
    var selectedChatId by remember { mutableLongStateOf(settings.cloudChatId) }
    var writableChats by remember { mutableStateOf<List<CloudChat>>(emptyList()) }
    var chatsLoading by remember { mutableStateOf(false) }
    var showCreateChannel by remember { mutableStateOf(false) }
    var newChannelTitle by remember { mutableStateOf("Nexora Cloud") }
    var creatingChannel by remember { mutableStateOf(false) }
    var folderInput by remember { mutableStateOf(defaultFolder) }

    LaunchedEffect(tgReady, selectedProvider) {
        if (tgReady && selectedProvider == "telegram" && writableChats.isEmpty()) {
            chatsLoading = true
            writableChats = runCatching { Graph.td.getChats(150, writableOnly = true) }.getOrDefault(emptyList())
            if (writableChats.isNotEmpty() && writableChats.none { it.chatId == selectedChatId }) {
                selectedChatId = writableChats.first().chatId
            }
            chatsLoading = false
        }
    }

    val chosenOption = providers.firstOrNull { it.id == selectedProvider }
    val actionWord = when (mode) {
        CosmicTransferMode.UPLOAD -> "Unggah"
        CosmicTransferMode.COPY -> "Salin"
        CosmicTransferMode.MOVE -> "Pindahkan"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            strong = true,
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(
                    "$itemCount berkas • Pilih penyedia cloud & folder/channel tujuan.",
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    providers.forEach { p ->
                        val selected = p.id == selectedProvider
                        val borderMod = if (selected) {
                            Modifier.border(1.5.dp, t.accent, RoundedCornerShape(18.dp))
                        } else Modifier
                        GlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(borderMod)
                                .testTag("dest_provider_${p.id}"),
                            shape = RoundedCornerShape(18.dp),
                            onClick = { selectedProvider = p.id },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) t.accent else t.accent.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(p.icon, p.title, tint = if (selected) Color.White else t.accent, modifier = Modifier.size(20.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(p.title, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(
                                        p.statusLine,
                                        color = if (p.connected) t.palette.muted else Color(0xFFD97706),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (selected) {
                                    Icon(Icons.Rounded.CheckCircle, "Dipilih", tint = t.accent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }

                if (selectedProvider == "telegram") {
                    if (!tgReady) {
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("Akun Telegram belum masuk.", color = t.palette.muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                                if (onRequestTelegramLogin != null) {
                                    Text(
                                        "Login",
                                        color = t.accent,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(t.accent.copy(alpha = 0.16f))
                                            .pressable { onDismiss(); onRequestTelegramLogin() }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Channel / Chat Tujuan",
                                color = t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(t.accent.copy(alpha = 0.14f))
                                    .pressable { showCreateChannel = !showCreateChannel }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.Add, "Buat channel", tint = t.accent, modifier = Modifier.size(16.dp))
                                Text("Channel Baru", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                            }
                        }

                        if (showCreateChannel) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    GlassField(newChannelTitle, { newChannelTitle = it }, "Nama channel privat")
                                }
                                PrimaryButton(
                                    text = "Buat",
                                    onClick = {
                                        scope.launch {
                                            creatingChannel = true
                                            runCatching { Graph.td.createPrivateChannel(newChannelTitle) }
                                                .onSuccess { c ->
                                                    writableChats = listOf(c) + writableChats
                                                    selectedChatId = c.chatId
                                                    showCreateChannel = false
                                                    Toast.makeText(ctx, "Channel \"${c.title}\" siap dipakai", Toast.LENGTH_SHORT).show()
                                                }
                                                .onFailure {
                                                    Toast.makeText(ctx, it.message ?: "Gagal membuat channel", Toast.LENGTH_SHORT).show()
                                                }
                                            creatingChannel = false
                                        }
                                    },
                                    modifier = Modifier.size(width = 86.dp, height = 48.dp),
                                    loading = creatingChannel,
                                )
                            }
                        }

                        if (chatsLoading) {
                            Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(22.dp), color = t.accent, strokeWidth = 2.5.dp)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 170.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(writableChats, key = { it.chatId }) { c ->
                                    val chosen = c.chatId == selectedChatId
                                    val icon = when (c.type) {
                                        "saved" -> Icons.Rounded.Bookmark
                                        "forum" -> Icons.Rounded.Forum
                                        "supergroup" -> Icons.Rounded.Group
                                        else -> Icons.Rounded.Campaign
                                    }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (chosen) t.accent.copy(alpha = 0.16f) else t.palette.variant.copy(alpha = 0.65f))
                                            .clickable { selectedChatId = c.chatId }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(icon, null, tint = if (chosen) t.accent else t.palette.muted, modifier = Modifier.size(18.dp))
                                        Text(
                                            c.title,
                                            color = t.palette.text,
                                            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (chosen) Icon(Icons.Rounded.CheckCircle, "Dipilih", tint = t.accent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                GlassField(
                    value = folderInput,
                    onValueChange = { folderInput = it },
                    label = "Folder / Album Tujuan (opsional)",
                )

                if (mode == CosmicTransferMode.MOVE) {
                    Text(
                        "Mode Pindahkan: berkas di cloud asal akan dihapus otomatis setelah unggahan ke tujuan selesai 100%.",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Batal", onDismiss, Modifier.weight(1f), tonal = true)
                    PrimaryButton(
                        text = "$actionWord ($itemCount)",
                        onClick = {
                            onConfirm(
                                CosmicDestinationChoice(
                                    provider = selectedProvider,
                                    chatId = selectedChatId,
                                    folder = folderInput.trim(),
                                ),
                            )
                        },
                        modifier = Modifier.weight(1.3f).testTag("cosmic_dest_confirm"),
                        enabled = chosenOption?.connected == true,
                    )
                }
            }
        }
    }
}

/**
 * Dialog Checklist Multi-Channel Telegram:
 * Pengguna dapat memilih 1 channel atau mencentang beberapa channel (termasuk channel baca-saja)
 * untuk digabungkan dalam satu tampilan galeri Telegram Cloud.
 */
@Composable
fun TelegramChannelChecklistSheet(
    settings: SettingsStore,
    onDismiss: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    var chats by remember { mutableStateOf<List<CloudChat>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var checked by remember(settings.readChatIds, settings.cloudChatId) {
        mutableStateOf(settings.readChatIds.ifEmpty { setOf(settings.cloudChatId) })
    }

    LaunchedEffect(Unit) {
        loading = true
        chats = runCatching { Graph.td.getChats(150, writableOnly = false) }.getOrDefault(emptyList())
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            strong = true,
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Sumber Channel Telegram", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(
                    "Centang 1 atau lebih channel untuk menggabungkan media & dokumen dalam galeri ini.",
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        "Semua (${chats.size})",
                        { if (chats.isNotEmpty()) checked = chats.map { it.chatId }.toSet() },
                        Modifier.weight(1f),
                        tonal = true,
                    )
                    PrimaryButton(
                        "Hanya Tujuan Unggah",
                        { checked = setOf(settings.cloudChatId) },
                        Modifier.weight(1f),
                        tonal = true,
                    )
                }

                if (loading) {
                    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = t.accent)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(chats, key = { it.chatId }) { c ->
                            val isChecked = c.chatId in checked
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isChecked) t.accent.copy(alpha = 0.14f) else t.palette.variant.copy(alpha = 0.65f))
                                    .clickable {
                                        checked = if (isChecked) {
                                            (checked - c.chatId).ifEmpty { setOf(c.chatId) }
                                        } else {
                                            checked + c.chatId
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { on ->
                                        checked = if (on) checked + c.chatId else (checked - c.chatId).ifEmpty { setOf(c.chatId) }
                                    },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        c.title,
                                        color = t.palette.text,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val role = if (c.canPost) "Baca & Tulis" else "Baca-saja"
                                    Text("${c.type} • $role", color = t.palette.muted, fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Batal", onDismiss, Modifier.weight(1f), tonal = true)
                    PrimaryButton(
                        text = "Terapkan (${checked.size})",
                        onClick = {
                            val chosen = checked.ifEmpty { setOf(settings.cloudChatId) }
                            settings.setReadChats(chosen)
                            CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
                            Toast.makeText(ctx, "${chosen.size} channel dipilih untuk galeri", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1.2f).testTag("checklist_apply_button"),
                    )
                }
            }
        }
    }
}
