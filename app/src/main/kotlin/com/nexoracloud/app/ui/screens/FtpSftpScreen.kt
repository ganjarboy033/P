package com.nexoracloud.app.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.RemoteFile
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.ui.components.CloudStatusPill
import com.nexoracloud.app.ui.components.ExpandableAdvancedDrawer
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SaveSessionSwitchRow
import com.nexoracloud.app.ui.components.SlideToDeleteSheet
import com.nexoracloud.app.ui.components.formatTimeHms
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.launch

@Composable
fun FtpSftpScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenGallery: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var protocol by remember { mutableStateOf(settings.str("ftp_protocol", "SFTP").uppercase().ifBlank { "SFTP" }) }
    var host by remember { mutableStateOf(settings.str("ftp_host")) }
    var port by remember { mutableStateOf(settings.str("ftp_port", if (protocol == "SFTP") "22" else "21")) }
    var user by remember { mutableStateOf(settings.str("ftp_user")) }
    var pass by remember { mutableStateOf(settings.str("ftp_pass")) }
    var privateKey by remember { mutableStateOf(settings.str("ftp_private_key")) }
    var rootDir by remember { mutableStateOf(settings.str("ftp_root", "/").ifBlank { "/" }) }
    var passive by remember { mutableStateOf(settings.bool("ftp_passive", true)) }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_FTP)) }
    var showAdvanced by remember { mutableStateOf(false) }

    var files by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var statusLog by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RemoteFile?>(null) }

    val safeEntries by Graph.safeRegistry.entries.collectAsState()

    fun currentConfig() = FtpConfig(
        protocol = protocol,
        host = host.trim(),
        port = port.toIntOrNull() ?: if (protocol == "SFTP") 22 else 21,
        username = user.trim(),
        password = pass,
        privateKeyPem = privateKey.trim(),
        rootDir = rootDir.trim().ifBlank { "/" },
        passiveMode = passive,
    )

    fun saveConfig() {
        settings.put("ftp_protocol", protocol)
        settings.put("ftp_host", host.trim())
        settings.put("ftp_port", (port.toIntOrNull() ?: if (protocol == "SFTP") 22 else 21).toString())
        settings.put("ftp_user", user.trim())
        settings.put("ftp_pass", pass)
        settings.put("ftp_private_key", privateKey.trim())
        settings.put("ftp_root", rootDir.trim().ifBlank { "/" })
        settings.put("ftp_passive", passive)
    }

    val connected = currentConfig().isConfigured

    fun testAndLoad() {
        saveConfig()
        val cfg = currentConfig()
        scope.launch {
            busy = true
            isError = false
            runCatching {
                val msg = NexoraNetBridge.testConnection(cfg)
                val list = NexoraNetBridge.listFiles(cfg)
                msg to list
            }.onSuccess { (msg, list) ->
                statusLog = "$msg • ${list.size} berkas"
                files = list
                CloudGalleryStore.load(GallerySource.FTP_SFTP, settings, force = true)
            }.onFailure { e ->
                isError = true
                statusLog = e.message ?: "Gagal terhubung ke $protocol"
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        val cfg = currentConfig()
        if (cfg.isConfigured) {
            scope.launch {
                runCatching { NexoraNetBridge.listFiles(cfg) }
                    .onSuccess { files = it }
            }
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            saveConfig()
            val reqs = uris.map { u: Uri ->
                var n = u.lastPathSegment ?: "file"
                var sz = 0L
                runCatching {
                    ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getString(0)?.let { n = it }
                            sz = c.getLong(1)
                        }
                    }
                }
                UploadRequest(u, n, "NexoraCloud", 0L, sz, SettingsStore.PROVIDER_FTP, mimeFromName(n))
            }
            Graph.transfers.enqueueUploads(reqs)
            Toast.makeText(ctx, "${reqs.size} berkas masuk antrean $protocol", Toast.LENGTH_SHORT).show()
        }
    }

    val unhiddenFiles = remember(files, safeEntries) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(GallerySource.FTP_SFTP)
        files.filter { it.id !in hidden }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("FTP / FTPS / SFTP", onBack) }

        item {
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0), strong = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color(0xFFFB923C).copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Dns, contentDescription = null, tint = Color(0xFFFB923C))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CloudStatusPill(connected = connected, label = "$protocol ${host.ifBlank { "" }}")
                            Text(
                                "Soket native TCP/SSH via NexoraNetBridge (kebal CORS)",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Text("Pilih Protokol Instan", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("SFTP" to "22", "FTPS" to "21", "FTP" to "21").forEach { (proto, defPort) ->
                            val sel = protocol == proto
                            Box(
                                Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.72f))
                                    .pressable {
                                        protocol = proto
                                        if (port == "21" || port == "22" || port.isBlank()) {
                                            port = defPort
                                        }
                                        saveConfig()
                                    }
                                    .testTag("ftp_proto_${proto.lowercase()}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$proto :$defPort",
                                    color = if (sel) Color.White else t.palette.text,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                )
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1.5f)) {
                            GlassField(
                                value = host,
                                onValueChange = { host = it },
                                label = "Host / IP Server",
                                modifier = Modifier.testTag("ftp_host_input"),
                            )
                        }
                        Box(Modifier.weight(0.75f)) {
                            GlassField(
                                value = port,
                                onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                                label = "Port",
                                keyboardType = KeyboardType.Number,
                                modifier = Modifier.testTag("ftp_port_input"),
                            )
                        }
                    }

                    GlassField(
                        value = user,
                        onValueChange = { user = it },
                        label = "Username",
                        modifier = Modifier.testTag("ftp_user_input"),
                    )
                    GlassField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = "Password (atau Passphrase Key)",
                        password = true,
                        modifier = Modifier.testTag("ftp_pass_input"),
                    )

                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Terenkripsi",
                        subtitle = if (saveSession) "Aktif (Default) — host, sandi & SSH key terenkripsi."
                        else "Nonaktif — hanya di RAM sementara sesi berjalan.",
                        checked = saveSession,
                        testTag = "ftp_save_session_switch",
                        onCheckedChange = {
                            saveSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_FTP, it)
                        },
                    )

                    ExpandableAdvancedDrawer(
                        title = "Kustomisasi Lanjutan (Private Key, Root & Pasif Mode)",
                        expanded = showAdvanced,
                        testTag = "ftp_advanced_drawer",
                        onToggle = { showAdvanced = !showAdvanced },
                    ) {
                        GlassField(
                            value = rootDir,
                            onValueChange = { rootDir = it },
                            label = "Root Directory (default /)",
                            modifier = Modifier.testTag("ftp_root_input"),
                        )
                        GlassField(
                            value = privateKey,
                            onValueChange = { privateKey = it },
                            label = "SSH Private Key / PEM Token (Khusus SFTP)",
                            password = true,
                            modifier = Modifier.testTag("ftp_key_input"),
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Mode Koneksi Pasif (PASV)", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(if (passive) "Aktif — direkomendasikan di balik NAT/Wi-Fi" else "Mode Aktif (PORT)", color = t.palette.muted, fontSize = 11.5.sp)
                            }
                            Switch(
                                checked = passive,
                                onCheckedChange = { passive = it; saveConfig() },
                                modifier = Modifier.testTag("ftp_passive_switch"),
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Tes Koneksi",
                            onClick = ::testAndLoad,
                            loading = busy,
                            icon = Icons.Rounded.Refresh,
                            modifier = Modifier.weight(1.1f).testTag("ftp_test_btn"),
                        )
                        PrimaryButton(
                            text = "Unggah",
                            onClick = {
                                if (!connected) Toast.makeText(ctx, "Lengkapi host & kredensial dulu", Toast.LENGTH_SHORT).show()
                                else uploadPicker.launch(arrayOf("*/*"))
                            },
                            enabled = connected && !busy,
                            tonal = true,
                            icon = Icons.Rounded.Upload,
                            modifier = Modifier.weight(0.9f).testTag("ftp_upload_btn"),
                        )
                    }

                    if (connected && onOpenGallery != null) {
                        PrimaryButton(
                            text = "Buka Galeri Native $protocol",
                            onClick = { saveConfig(); onOpenGallery() },
                            icon = Icons.Rounded.Terminal,
                            modifier = Modifier.testTag("ftp_open_gallery_btn"),
                        )
                    }

                    if (connected || settings.str("ftp_host").isNotBlank()) {
                        PrimaryButton(
                            text = "Logout / Hapus Sesi FTP/SFTP",
                            onClick = {
                                settings.clearProviderSession(SettingsStore.PROVIDER_FTP)
                                host = ""; user = ""; pass = ""; privateKey = ""; files = emptyList()
                                CloudGalleryStore.clearSource(GallerySource.FTP_SFTP)
                                statusLog = "Sesi FTP/SFTP berhasil dihapus"
                                isError = false
                                Toast.makeText(ctx, "Sesi FTP/SFTP dihapus", Toast.LENGTH_SHORT).show()
                            },
                            tonal = true,
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            modifier = Modifier.testTag("ftp_logout_btn"),
                        )
                    }

                    statusLog?.let { msg ->
                        val logColor = if (isError) Color(0xFFEF4444) else Color(0xFF10B981)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(logColor.copy(alpha = 0.14f))
                                .padding(12.dp),
                        ) {
                            Text(msg, color = logColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }

        if (busy && unhiddenFiles.isEmpty()) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
        }

        itemsIndexed(unhiddenFiles, key = { _, f -> f.id }) { i, f ->
            GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${humanSize(f.sizeBytes)} • ${formatTimeHms(f.dateMs)} • ${f.folder.ifEmpty { rootDir }}",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        val cm = CloudMediaItem(
                            source = GallerySource.FTP_SFTP,
                            id = f.id,
                            name = f.name,
                            folder = f.folder.ifEmpty { rootDir },
                            mime = f.mime,
                            sizeBytes = f.sizeBytes,
                            dateMs = f.dateMs,
                            isVideo = f.mime.startsWith("video/"),
                            isAudio = f.mime.startsWith("audio/"),
                            isDocument = !f.mime.startsWith("image/") && !f.mime.startsWith("video/") && !f.mime.startsWith("audio/"),
                            isVault = false,
                        )
                        Graph.safeRegistry.protectCloudItems(listOf(cm))
                        Toast.makeText(ctx, "${f.name} dipindah ke Aman FTP/SFTP", Toast.LENGTH_SHORT).show()
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Lock, "Ke Aman", tint = t.accent) }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        Graph.transfers.enqueueRemoteDownload(f)
                        Toast.makeText(ctx, "Mengunduh ${f.name}", Toast.LENGTH_SHORT).show()
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, "Unduh", tint = t.accent) }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        pendingDelete = f
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Delete, "Hapus", tint = t.palette.muted) }
                }
            }
        }
    }

    pendingDelete?.let { f ->
        SlideToDeleteSheet(
            itemCount = 1,
            sourceLabel = protocol,
            detailNote = "Berkas \"${f.name}\" akan dihapus permanen dari server $protocol.",
            onDismiss = { pendingDelete = null },
            onConfirmDelete = {
                pendingDelete = null
                scope.launch {
                    runCatching { NexoraNetBridge.delete(currentConfig(), f.id) }
                        .onSuccess {
                            files = files.filterNot { it.id == f.id }
                            Toast.makeText(ctx, "${f.name} dihapus", Toast.LENGTH_SHORT).show()
                        }.onFailure { Toast.makeText(ctx, it.message ?: "Gagal hapus", Toast.LENGTH_SHORT).show() }
                }
            },
        )
    }
}
