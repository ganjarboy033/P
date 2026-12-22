package com.nexoracloud.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.RemoteFile
import com.nexoracloud.app.data.cloud.WebDavApi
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
fun WebDavScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenGallery: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var presetId by remember { mutableStateOf(settings.str("webdav_preset", "koofr").ifBlank { "koofr" }) }
    var url by remember { mutableStateOf(settings.str("webdav_url", "https://app.koofr.net/dav/Koofr")) }
    var user by remember { mutableStateOf(settings.str("webdav_user")) }
    var pass by remember { mutableStateOf(settings.str("webdav_pass")) }
    var folder by remember { mutableStateOf(settings.str("webdav_folder", "/NexoraCloud").ifBlank { "/NexoraCloud" }) }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_WEBDAV)) }
    var showAdvanced by remember { mutableStateOf(false) }

    var files by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var statusLog by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RemoteFile?>(null) }

    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val currentPreset = remember(presetId) { WebDavApi.presets.firstOrNull { it.id == presetId } ?: WebDavApi.presets.first() }
    val connected = url.isNotBlank() && user.isNotBlank() && pass.isNotBlank()

    fun saveConfig() {
        settings.put("webdav_preset", presetId)
        settings.put("webdav_url", url.trim())
        settings.put("webdav_user", user.trim())
        settings.put("webdav_pass", pass)
        settings.put("webdav_folder", folder.trim().ifBlank { "/NexoraCloud" })
    }

    fun testAndLoad() {
        saveConfig()
        scope.launch {
            busy = true
            isError = false
            runCatching {
                val msg = WebDavApi.testConnection(url, user, pass, folder)
                val list = WebDavApi.listFiles(url, user, pass, folder)
                msg to list
            }.onSuccess { (msg, list) ->
                statusLog = msg
                files = list
                CloudGalleryStore.load(GallerySource.WEBDAV, settings, force = true)
            }.onFailure { e ->
                isError = true
                statusLog = e.message ?: "Gagal terhubung ke server WebDAV"
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        if (connected) {
            scope.launch {
                runCatching { WebDavApi.listFiles(url, user, pass, folder) }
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
                UploadRequest(u, n, folder.trim('/'), 0L, sz, SettingsStore.PROVIDER_WEBDAV, mimeFromName(n))
            }
            Graph.transfers.enqueueUploads(reqs)
            Toast.makeText(ctx, "${reqs.size} berkas masuk antrean WebDAV", Toast.LENGTH_SHORT).show()
        }
    }

    val unhiddenFiles = remember(files, safeEntries) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(GallerySource.WEBDAV)
        files.filter { it.id !in hidden }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("WebDAV Universal", onBack) }

        item {
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0), strong = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF22D3EE).copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Language, contentDescription = null, tint = Color(0xFF22D3EE))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CloudStatusPill(connected = connected, label = currentPreset.label)
                            Text(
                                currentPreset.subtitle,
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Text("Preset Sekali Klik (Instan)", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WebDavApi.presets.forEach { preset ->
                            val sel = presetId == preset.id
                            Row(
                                Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.72f))
                                    .pressable {
                                        presetId = preset.id
                                        if (preset.defaultUrl.isNotBlank()) url = preset.defaultUrl
                                        saveConfig()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("webdav_preset_${preset.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (sel) Icon(Icons.Rounded.CheckCircle, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Text(
                                    preset.label,
                                    color = if (sel) Color.White else t.palette.text,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                )
                            }
                        }
                    }

                    GlassField(
                        value = user,
                        onValueChange = { user = it },
                        label = "Username / Email WebDAV",
                        modifier = Modifier.testTag("webdav_user_input"),
                    )
                    GlassField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = "App Password WebDAV",
                        password = true,
                        modifier = Modifier.testTag("webdav_pass_input"),
                    )

                    if (currentPreset.appPasswordHelpUrl.isNotBlank()) {
                        PrimaryButton(
                            text = "Buka Halaman App Password (${currentPreset.label})",
                            onClick = {
                                runCatching {
                                    val ct = CustomTabsIntent.Builder().setShowTitle(true).build()
                                    ct.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    ct.launchUrl(ctx, Uri.parse(currentPreset.appPasswordHelpUrl))
                                }
                            },
                            tonal = true,
                            icon = Icons.Rounded.OpenInBrowser,
                            modifier = Modifier.testTag("webdav_open_help_btn"),
                        )
                    }

                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Terenkripsi",
                        subtitle = if (saveSession) "Aktif (Default) — kredensial WebDAV tersimpan aman di perangkat."
                        else "Nonaktif — hanya di RAM sementara sesi berjalan.",
                        checked = saveSession,
                        testTag = "webdav_save_session_switch",
                        onCheckedChange = {
                            saveSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_WEBDAV, it)
                        },
                    )

                    ExpandableAdvancedDrawer(
                        title = "Kustomisasi Lanjutan (Server URL & Folder Tujuan)",
                        expanded = showAdvanced,
                        testTag = "webdav_advanced_drawer",
                        onToggle = { showAdvanced = !showAdvanced },
                    ) {
                        GlassField(
                            value = url,
                            onValueChange = { url = it },
                            label = "Server URL WebDAV (https://...)",
                            modifier = Modifier.testTag("webdav_url_input"),
                        )
                        GlassField(
                            value = folder,
                            onValueChange = { folder = it },
                            label = "Folder Tujuan (default /NexoraCloud)",
                            modifier = Modifier.testTag("webdav_folder_input"),
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Tes Koneksi",
                            onClick = ::testAndLoad,
                            loading = busy,
                            icon = Icons.Rounded.Refresh,
                            modifier = Modifier.weight(1.1f).testTag("webdav_test_btn"),
                        )
                        PrimaryButton(
                            text = "Unggah",
                            onClick = {
                                if (!connected) {
                                    Toast.makeText(ctx, "Isi kredensial WebDAV dulu", Toast.LENGTH_SHORT).show()
                                } else {
                                    uploadPicker.launch(arrayOf("*/*"))
                                }
                            },
                            enabled = connected && !busy,
                            tonal = true,
                            icon = Icons.Rounded.Upload,
                            modifier = Modifier.weight(0.9f).testTag("webdav_upload_btn"),
                        )
                    }

                    if (connected && onOpenGallery != null) {
                        PrimaryButton(
                            text = "Buka Galeri Native WebDAV",
                            onClick = { saveConfig(); onOpenGallery() },
                            icon = Icons.Rounded.Language,
                            modifier = Modifier.testTag("webdav_open_gallery_btn"),
                        )
                    }

                    if (connected || settings.str("webdav_user").isNotBlank()) {
                        PrimaryButton(
                            text = "Logout / Hapus Sesi WebDAV",
                            onClick = {
                                settings.clearProviderSession(SettingsStore.PROVIDER_WEBDAV)
                                user = ""; pass = ""; files = emptyList()
                                CloudGalleryStore.clearSource(GallerySource.WEBDAV)
                                statusLog = "Sesi WebDAV berhasil dihapus"
                                isError = false
                                Toast.makeText(ctx, "Sesi WebDAV dihapus", Toast.LENGTH_SHORT).show()
                            },
                            tonal = true,
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            modifier = Modifier.testTag("webdav_logout_btn"),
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
                            "${humanSize(f.sizeBytes)} • ${formatTimeHms(f.dateMs)} • ${f.folder.ifEmpty { folder }}",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        val cm = CloudMediaItem(
                            source = GallerySource.WEBDAV,
                            id = f.id,
                            name = f.name,
                            folder = f.folder.ifEmpty { "WebDAV" },
                            mime = f.mime,
                            sizeBytes = f.sizeBytes,
                            dateMs = f.dateMs,
                            isVideo = f.mime.startsWith("video/"),
                            isAudio = f.mime.startsWith("audio/"),
                            isDocument = !f.mime.startsWith("image/") && !f.mime.startsWith("video/") && !f.mime.startsWith("audio/"),
                            isVault = false,
                            thumbUrl = f.extra,
                        )
                        Graph.safeRegistry.protectCloudItems(listOf(cm))
                        Toast.makeText(ctx, "${f.name} dipindah ke Aman WebDAV", Toast.LENGTH_SHORT).show()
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
            sourceLabel = "WebDAV",
            detailNote = "Berkas \"${f.name}\" akan dihapus permanen dari server WebDAV.",
            onDismiss = { pendingDelete = null },
            onConfirmDelete = {
                pendingDelete = null
                scope.launch {
                    runCatching { WebDavApi.delete(url, user, pass, f.id) }
                        .onSuccess {
                            files = files.filterNot { it.id == f.id }
                            Toast.makeText(ctx, "${f.name} dihapus", Toast.LENGTH_SHORT).show()
                        }.onFailure { Toast.makeText(ctx, it.message ?: "Gagal hapus", Toast.LENGTH_SHORT).show() }
                }
            },
        )
    }
}
