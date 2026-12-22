package com.nexoracloud.app.ui.screens

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Workspaces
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.data.cloud.RemoteFile
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.ui.components.CloudStatusPill
import com.nexoracloud.app.ui.components.ExpandableAdvancedDrawer
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SaveSessionSwitchRow
import com.nexoracloud.app.ui.components.SlideToDeleteSheet
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.launch

@Composable
fun GoogleDriveScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var token by remember { mutableStateOf(settings.str("gdrive_token")) }
    var manualToken by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf(settings.str("gdrive_folder", "Nexora")) }
    var account by remember {
        mutableStateOf(settings.str("gdrive_email").ifBlank { settings.str("google_account_email") }.takeIf { it.isNotBlank() })
    }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_GDRIVE)) }
    var showAdvanced by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var selectedFolder by remember { mutableStateOf("Semua") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<RemoteFile?>(null) }

    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val oauthEvent by GoogleAuthManager.lastEvent.collectAsState()

    fun loadDrive() {
        val cur = settings.str("gdrive_token")
        if (cur.isBlank()) return
        scope.launch {
            busy = true
            error = null
            try {
                val (acc, list) = GoogleAuthManager.withFreshDriveToken(settings) { fresh ->
                    DriveApi.testToken(fresh) to DriveApi.listFiles(fresh)
                }
                token = settings.str("gdrive_token")
                account = acc
                files = list
            } catch (e: Exception) {
                error = e.message ?: "Gagal terhubung ke Google Drive"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { if (token.isNotBlank()) loadDrive() }
    LaunchedEffect(oauthEvent) {
        val ev = oauthEvent ?: return@LaunchedEffect
        if (ev.provider != SettingsStore.PROVIDER_GDRIVE) return@LaunchedEffect
        GoogleAuthManager.clearEvent()
        if (ev.ok && ev.accessToken.isNotBlank()) {
            token = ev.accessToken
            if (ev.email.isNotBlank()) account = ev.email
            loadDrive()
        } else if (!ev.ok && ev.message.isNotBlank()) {
            error = ev.message
        }
    }

    val googleResolutionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val act = ctx as? Activity ?: return@rememberLauncherForActivityResult
        GoogleAuthManager.handleNativeResolutionResult(
            activity = act,
            data = res.data,
            settings = settings,
            provider = SettingsStore.PROVIDER_GDRIVE,
            onAuthorized = { out ->
                token = out.accessToken
                if (out.email.isNotBlank()) account = out.email
                Toast.makeText(ctx, out.message, Toast.LENGTH_SHORT).show()
                loadDrive()
            },
            onError = { msg -> error = msg },
        )
    }

    fun startGoogleLogin() {
        val act = ctx as? Activity ?: return
        error = null
        scope.launch {
            GoogleAuthManager.connectProvider(
                activity = act,
                settings = settings,
                provider = SettingsStore.PROVIDER_GDRIVE,
                onNeedResolution = { req -> googleResolutionLauncher.launch(req) },
                onAuthorized = { out ->
                    token = out.accessToken
                    if (out.email.isNotBlank()) account = out.email
                    Toast.makeText(ctx, out.message, Toast.LENGTH_SHORT).show()
                    loadDrive()
                },
                onFallbackBrowser = { reason ->
                    if (settings.str("google_client_id").isNotBlank()) {
                        GoogleAuthManager.launchCustomOAuthBrowser(ctx, settings, SettingsStore.PROVIDER_GDRIVE)
                            .onFailure { error = it.message }
                    } else {
                        showAdvanced = true
                        error = "$reason. Gunakan Metode Lanjutan di bawah untuk menempel Access Token atau mengatur Client ID."
                    }
                },
            )
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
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
                UploadRequest(u, n, "", 0L, sz, "gdrive", mimeFromName(n))
            }
            Graph.transfers.enqueueUploads(reqs)
            Toast.makeText(ctx, "${reqs.size} berkas masuk antrean Google Drive", Toast.LENGTH_SHORT).show()
        }
    }

    val unhiddenFiles = remember(files, safeEntries) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(GallerySource.GOOGLE_DRIVE)
        files.filter { it.id !in hidden }
    }
    val folders = remember(unhiddenFiles) {
        listOf("Semua") + unhiddenFiles.map { it.folder.ifEmpty { "Root" } }.distinct().sorted()
    }
    val visibleFiles = remember(unhiddenFiles, selectedFolder) {
        if (selectedFolder == "Semua") unhiddenFiles else unhiddenFiles.filter { it.folder.ifEmpty { "Root" } == selectedFolder }
    }
    val usedBytes = remember(unhiddenFiles) { unhiddenFiles.sumOf { it.sizeBytes } }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("Google Drive", onBack) }

        item {
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF38BDF8).copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Workspaces, null, tint = Color(0xFF38BDF8)) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CloudStatusPill(connected = token.isNotBlank(), label = account.orEmpty())
                            Text(
                                if (token.isNotBlank()) "${files.size} berkas • ${humanSize(usedBytes)}"
                                else "Login 1-tap dengan Akun Google tanpa perlu token manual",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    PrimaryButton(
                        text = if (token.isBlank()) "Login Langsung dengan Akun Google" else "Muat Ulang / Verifikasi Akun",
                        onClick = {
                            if (token.isBlank()) startGoogleLogin() else loadDrive()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("gdrive_google_login"),
                        icon = Icons.Rounded.AccountCircle,
                        loading = busy,
                    )

                    if (token.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = "Unggah ke Drive",
                                onClick = { picker.launch(arrayOf("*/*")) },
                                modifier = Modifier.weight(1f),
                                tonal = true,
                            )
                            PrimaryButton(
                                text = "Logout",
                                onClick = {
                                    scope.launch {
                                        GoogleAuthManager.signOutProvider(ctx, settings, SettingsStore.PROVIDER_GDRIVE)
                                        token = ""
                                        account = null
                                        files = emptyList()
                                        Toast.makeText(ctx, "Sesi Google Drive keluar", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(0.75f).testTag("gdrive_logout_btn"),
                                tonal = true,
                                icon = Icons.AutoMirrored.Rounded.Logout,
                            )
                        }
                        PrimaryButton(
                            text = "Cabut Akses (Revoke Access)",
                            onClick = {
                                scope.launch {
                                    GoogleAuthManager.revokeAccessProvider(ctx, settings, SettingsStore.PROVIDER_GDRIVE)
                                    token = ""
                                    account = null
                                    files = emptyList()
                                    Toast.makeText(ctx, "Akses Google Drive dicabut", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.testTag("gdrive_revoke_btn"),
                            tonal = true,
                            icon = Icons.Rounded.KeyOff,
                        )
                    }

                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Google Drive",
                        subtitle = if (saveSession) "Aktif — disimpan terenkripsi terpisah dari Google Photos."
                        else "Nonaktif — hanya di RAM sampai aplikasi ditutup.",
                        checked = saveSession,
                        testTag = "gdrive_save_session_switch",
                        onCheckedChange = {
                            saveSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_GDRIVE, it)
                        },
                    )

                    ExpandableAdvancedDrawer(
                        title = "Metode Lanjutan / Token Manual & Folder",
                        expanded = showAdvanced,
                        testTag = "gdrive_advanced_drawer",
                        onToggle = { showAdvanced = !showAdvanced },
                    ) {
                        GlassField(folder, {
                            folder = it
                            settings.put("gdrive_folder", it.trim().ifEmpty { "Nexora" })
                        }, "Folder tujuan di Drive (default: Nexora)")
                        GlassField(manualToken, { manualToken = it }, "Access Token Google (Opsional)", password = true)
                        PrimaryButton(
                            text = "Tempel & Validasi Token",
                            onClick = {
                                val candidate = manualToken.trim().ifBlank {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                                        .also { if (it.isNotBlank()) manualToken = it }
                                }
                                if (candidate.isBlank()) {
                                    error = "Clipboard kosong dan kolom token belum diisi."
                                    return@PrimaryButton
                                }
                                scope.launch {
                                    busy = true
                                    val res = GoogleAuthManager.validateAndSaveManualToken(settings, SettingsStore.PROVIDER_GDRIVE, candidate)
                                    busy = false
                                    if (res.ok) {
                                        token = res.accessToken
                                        account = res.email
                                        Toast.makeText(ctx, res.message, Toast.LENGTH_SHORT).show()
                                        loadDrive()
                                    } else {
                                        error = res.message
                                    }
                                }
                            },
                            modifier = Modifier.testTag("gdrive_validate_manual_btn"),
                            loading = busy,
                            tonal = true,
                            icon = Icons.Rounded.ContentPaste,
                        )
                    }

                    error?.let { Text(it, color = Color(0xFFEF4444), fontSize = 12.5.sp) }
                }
            }
        }

        if (folders.size > 1) {
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    folders.forEach { fName ->
                        val sel = selectedFolder == fName
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.65f))
                                .pressable { selectedFolder = fName }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Folder, null, tint = if (sel) Color.White else t.accent, modifier = Modifier.size(16.dp))
                            Text(fName, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        if (busy && unhiddenFiles.isEmpty()) {
            item { Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
        }

        itemsIndexed(visibleFiles, key = { _, f -> f.id }) { i, f ->
            GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${humanSize(f.sizeBytes)} • ${f.folder.ifEmpty { "Root" }}", color = t.palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        val cm = CloudMediaItem(
                            source = GallerySource.GOOGLE_DRIVE,
                            id = f.id,
                            name = f.name,
                            folder = f.folder.ifEmpty { "Root" },
                            mime = f.mime,
                            sizeBytes = f.sizeBytes,
                            dateMs = f.dateMs,
                            isVideo = f.mime.startsWith("video/"),
                            isVault = false,
                            thumbUrl = f.extra,
                            width = f.width,
                            height = f.height,
                            durationMs = f.durationMs,
                        )
                        Graph.safeRegistry.protectCloudItems(listOf(cm))
                        Toast.makeText(ctx, "${f.name} disembunyikan ke Aman Google Drive", Toast.LENGTH_SHORT).show()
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
            sourceLabel = "Google Drive",
            detailNote = "Berkas \"${f.name}\" akan dihapus permanen dari Google Drive.",
            onDismiss = { pendingDelete = null },
            onConfirmDelete = {
                pendingDelete = null
                scope.launch {
                    runCatching {
                        GoogleAuthManager.withFreshDriveToken(settings) { fresh -> DriveApi.delete(fresh, f.id) }
                    }.onSuccess {
                        files = files.filterNot { it.id == f.id }
                        Graph.log.info("Hapus ${f.name} dari Drive")
                        Toast.makeText(ctx, "${f.name} dihapus", Toast.LENGTH_SHORT).show()
                    }.onFailure { Toast.makeText(ctx, it.message ?: "Gagal hapus", Toast.LENGTH_SHORT).show() }
                }
            },
        )
    }
}
