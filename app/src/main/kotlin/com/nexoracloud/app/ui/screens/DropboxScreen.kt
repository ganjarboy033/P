package com.nexoracloud.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Lock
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
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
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
fun DropboxScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenGallery: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var token by remember { mutableStateOf(settings.str("dropbox_token")) }
    var account by remember { mutableStateOf(settings.str("dropbox_email")) }
    var folder by remember { mutableStateOf(settings.str("dropbox_folder", "/NexoraCloud").ifBlank { "/NexoraCloud" }) }
    var appKey by remember { mutableStateOf(settings.str("dropbox_app_key")) }
    var appSecret by remember { mutableStateOf(settings.str("dropbox_app_secret")) }
    var redirectUri by remember { mutableStateOf(settings.str("dropbox_redirect_uri", DropboxAuthManager.DEFAULT_REDIRECT_URI)) }
    var manualAccess by remember { mutableStateOf("") }
    var manualRefresh by remember { mutableStateOf("") }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_DROPBOX)) }
    var showAdvanced by remember { mutableStateOf(false) }

    var files by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var statusLog by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RemoteFile?>(null) }

    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val oauthEvent by DropboxAuthManager.lastEvent.collectAsState()
    val connected = token.isNotBlank() || settings.str("dropbox_refresh_token").isNotBlank()

    fun saveConfig() {
        settings.put("dropbox_app_key", appKey.trim())
        settings.put("dropbox_app_secret", appSecret.trim())
        settings.put("dropbox_redirect_uri", redirectUri.trim().ifBlank { DropboxAuthManager.DEFAULT_REDIRECT_URI })
        settings.put("dropbox_folder", folder.trim().ifBlank { "/NexoraCloud" })
    }

    fun testAndLoad() {
        saveConfig()
        scope.launch {
            busy = true
            isError = false
            runCatching {
                DropboxAuthManager.withFreshToken(settings) { fresh ->
                    val acc = DropboxApi.testToken(fresh)
                    val list = DropboxApi.listFiles(fresh, folder)
                    acc to list
                }
            }.onSuccess { (acc, list) ->
                token = settings.str("dropbox_token")
                account = acc
                settings.put("dropbox_email", acc)
                files = list
                statusLog = "OK: Dropbox terhubung ($acc) • ${list.size} berkas"
                CloudGalleryStore.load(GallerySource.DROPBOX, settings, force = true)
            }.onFailure { e ->
                isError = true
                statusLog = e.message ?: "Gagal terhubung ke Dropbox"
            }
            busy = false
        }
    }

    LaunchedEffect(oauthEvent) {
        val ev = oauthEvent ?: return@LaunchedEffect
        DropboxAuthManager.clearEvent()
        busy = false
        if (ev.ok) {
            token = ev.accessToken
            account = ev.accountLabel
            isError = false
            statusLog = ev.message
            Toast.makeText(ctx, ev.message, Toast.LENGTH_SHORT).show()
            testAndLoad()
        } else if (ev.message.isNotBlank()) {
            isError = true
            statusLog = ev.message
        }
    }

    LaunchedEffect(Unit) {
        if (connected) {
            scope.launch {
                runCatching {
                    DropboxAuthManager.withFreshToken(settings) { fresh -> DropboxApi.listFiles(fresh, folder) }
                }.onSuccess { files = it }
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
                UploadRequest(u, n, folder.trim('/'), 0L, sz, SettingsStore.PROVIDER_DROPBOX, mimeFromName(n))
            }
            Graph.transfers.enqueueUploads(reqs)
            Toast.makeText(ctx, "${reqs.size} berkas masuk antrean Dropbox", Toast.LENGTH_SHORT).show()
        }
    }

    val unhiddenFiles = remember(files, safeEntries) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(GallerySource.DROPBOX)
        files.filter { it.id !in hidden }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("Dropbox", onBack) }

        item {
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0), strong = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF3B82F6).copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = Color(0xFF3B82F6))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CloudStatusPill(connected = connected, label = account.ifBlank { "Dropbox" })
                            Text(
                                "Mendukung Login OAuth 2.0 PKCE & Tempel Token Langsung",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    // Metode 1: OAuth 2.0 PKCE Langsung
                    PrimaryButton(
                        text = "Login OAuth 2.0 Langsung",
                        onClick = {
                            saveConfig()
                            isError = false
                            DropboxAuthManager.launchOAuthBrowser(ctx, settings)
                                .onSuccess {
                                    statusLog = "Menunggu callback OAuth 2.0 dari browser…"
                                }.onFailure { e ->
                                    showAdvanced = true
                                    isError = true
                                    statusLog = e.message
                                }
                        },
                        icon = Icons.Rounded.AccountCircle,
                        loading = busy,
                        modifier = Modifier.testTag("dropbox_oauth_btn"),
                    )

                    // Metode 2: Tempel Access Token / Refresh Token langsung (bypass login browser)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(t.palette.surface.copy(alpha = 0.45f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "Tempel Access / Refresh Token Langsung",
                            color = t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                        )
                        GlassField(
                            value = manualAccess,
                            onValueChange = { manualAccess = it },
                            label = "Access Token Dropbox (sl. / Opsional)",
                            password = true,
                            modifier = Modifier.testTag("dropbox_manual_access_input"),
                        )
                        GlassField(
                            value = manualRefresh,
                            onValueChange = { manualRefresh = it },
                            label = "Refresh Token (Opsional, auto-refresh)",
                            password = true,
                            modifier = Modifier.testTag("dropbox_manual_refresh_input"),
                        )
                        PrimaryButton(
                            text = "Validasi & Simpan Token",
                            onClick = {
                                saveConfig()
                                val candidateAccess = manualAccess.trim().ifBlank {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                                        .also { if (it.isNotBlank()) manualAccess = it }
                                }
                                scope.launch {
                                    busy = true
                                    isError = false
                                    val res = DropboxAuthManager.verifyAndSaveManualTokens(
                                        settings = settings,
                                        rawAccessToken = candidateAccess,
                                        rawRefreshToken = manualRefresh,
                                    )
                                    busy = false
                                    if (res.ok) {
                                        token = res.accessToken
                                        account = res.accountLabel
                                        statusLog = res.message
                                        testAndLoad()
                                    } else {
                                        isError = true
                                        statusLog = res.message
                                    }
                                }
                            },
                            tonal = true,
                            loading = busy,
                            icon = Icons.Rounded.ContentPaste,
                            modifier = Modifier.testTag("dropbox_validate_token_btn"),
                        )
                    }

                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Terenkripsi",
                        subtitle = if (saveSession) "Aktif (Default) — Access & Refresh Token terenkripsi aman."
                        else "Nonaktif — hanya di RAM sementara sesi berjalan.",
                        checked = saveSession,
                        testTag = "dropbox_save_session_switch",
                        onCheckedChange = {
                            saveSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_DROPBOX, it)
                        },
                    )

                    ExpandableAdvancedDrawer(
                        title = "Kustomisasi Lanjutan (App Key, Folder & Redirect URI)",
                        expanded = showAdvanced,
                        testTag = "dropbox_advanced_drawer",
                        onToggle = { showAdvanced = !showAdvanced },
                    ) {
                        GlassField(
                            value = folder,
                            onValueChange = { folder = it },
                            label = "Folder Tujuan (default /NexoraCloud)",
                            modifier = Modifier.testTag("dropbox_folder_input"),
                        )
                        GlassField(
                            value = appKey,
                            onValueChange = { appKey = it },
                            label = "Dropbox App Key / Client ID",
                            modifier = Modifier.testTag("dropbox_app_key_input"),
                        )
                        GlassField(
                            value = appSecret,
                            onValueChange = { appSecret = it },
                            label = "App Secret (Opsional untuk PKCE)",
                            password = true,
                            modifier = Modifier.testTag("dropbox_app_secret_input"),
                        )
                        GlassField(
                            value = redirectUri,
                            onValueChange = { redirectUri = it },
                            label = "Redirect URI (${DropboxAuthManager.DEFAULT_REDIRECT_URI})",
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(t.palette.surface.copy(alpha = 0.55f))
                                .pressable {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Dropbox Redirect URI", DropboxAuthManager.DEFAULT_REDIRECT_URI))
                                    Toast.makeText(ctx, "Redirect URI Dropbox disalin", Toast.LENGTH_SHORT).show()
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Callback URI Dropbox", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                Text(DropboxAuthManager.DEFAULT_REDIRECT_URI, color = t.palette.text, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                            Icon(Icons.Rounded.ContentCopy, "Salin Callback URI", tint = t.accent, modifier = Modifier.size(16.dp))
                        }
                        PrimaryButton(
                            text = "Simpan Pengaturan Dropbox",
                            onClick = {
                                saveConfig()
                                Toast.makeText(ctx, "Konfigurasi Dropbox disimpan", Toast.LENGTH_SHORT).show()
                            },
                            tonal = true,
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Tes Koneksi",
                            onClick = ::testAndLoad,
                            enabled = connected && !busy,
                            loading = busy,
                            icon = Icons.Rounded.Refresh,
                            modifier = Modifier.weight(1.1f).testTag("dropbox_test_btn"),
                        )
                        PrimaryButton(
                            text = "Unggah",
                            onClick = {
                                if (!connected) Toast.makeText(ctx, "Hubungkan akun Dropbox dulu", Toast.LENGTH_SHORT).show()
                                else uploadPicker.launch(arrayOf("*/*"))
                            },
                            enabled = connected && !busy,
                            tonal = true,
                            icon = Icons.Rounded.Upload,
                            modifier = Modifier.weight(0.9f).testTag("dropbox_upload_btn"),
                        )
                    }

                    if (connected && onOpenGallery != null) {
                        PrimaryButton(
                            text = "Buka Galeri Native Dropbox",
                            onClick = { saveConfig(); onOpenGallery() },
                            icon = Icons.Rounded.Cloud,
                            modifier = Modifier.testTag("dropbox_open_gallery_btn"),
                        )
                    }

                    if (connected) {
                        PrimaryButton(
                            text = "Logout / Hapus Sesi Dropbox",
                            onClick = {
                                DropboxAuthManager.logout(settings)
                                token = ""; account = ""; manualAccess = ""; manualRefresh = ""; files = emptyList()
                                CloudGalleryStore.clearSource(GallerySource.DROPBOX)
                                statusLog = "Sesi Dropbox berhasil dihapus"
                                isError = false
                                Toast.makeText(ctx, "Sesi Dropbox dihapus", Toast.LENGTH_SHORT).show()
                            },
                            tonal = true,
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            modifier = Modifier.testTag("dropbox_logout_btn"),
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
                            source = GallerySource.DROPBOX,
                            id = f.id,
                            name = f.name,
                            folder = f.folder.ifEmpty { "Dropbox" },
                            mime = f.mime,
                            sizeBytes = f.sizeBytes,
                            dateMs = f.dateMs,
                            isVideo = f.mime.startsWith("video/"),
                            isAudio = f.mime.startsWith("audio/"),
                            isDocument = !f.mime.startsWith("image/") && !f.mime.startsWith("video/") && !f.mime.startsWith("audio/"),
                            isVault = false,
                        )
                        Graph.safeRegistry.protectCloudItems(listOf(cm))
                        Toast.makeText(ctx, "${f.name} dipindah ke Aman Dropbox", Toast.LENGTH_SHORT).show()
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
            sourceLabel = "Dropbox",
            detailNote = "Berkas \"${f.name}\" akan dihapus permanen dari Dropbox.",
            onDismiss = { pendingDelete = null },
            onConfirmDelete = {
                pendingDelete = null
                scope.launch {
                    runCatching {
                        DropboxAuthManager.withFreshToken(settings) { fresh -> DropboxApi.delete(fresh, f.id) }
                    }.onSuccess {
                        files = files.filterNot { it.id == f.id }
                        Toast.makeText(ctx, "${f.name} dihapus", Toast.LENGTH_SHORT).show()
                    }.onFailure { Toast.makeText(ctx, it.message ?: "Gagal hapus", Toast.LENGTH_SHORT).show() }
                }
            },
        )
    }
}
