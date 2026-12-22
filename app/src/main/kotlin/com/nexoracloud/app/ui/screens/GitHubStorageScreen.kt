package com.nexoracloud.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInBrowser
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
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GitHubAuthManager
import com.nexoracloud.app.data.cloud.GitHubAuthStart
import com.nexoracloud.app.data.cloud.GitHubDevicePrompt
import com.nexoracloud.app.data.cloud.RemoteFile
import com.nexoracloud.app.data.cloud.RepoEntry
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
fun GitHubStorageScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var ghToken by remember { mutableStateOf(settings.str("gh_token")) }
    var ghUser by remember { mutableStateOf(settings.str("gh_user")) }
    var ghRepo by remember { mutableStateOf(settings.str("gh_repo")) }
    var ghBranch by remember { mutableStateOf(settings.str("gh_branch", "main").ifEmpty { "main" }) }
    var ghFolder by remember { mutableStateOf(settings.str("gh_folder", "Nexora")) }
    var manualPat by remember { mutableStateOf("") }
    var ghClientId by remember { mutableStateOf(settings.str("gh_client_id")) }
    var ghClientSecret by remember { mutableStateOf(settings.str("gh_client_secret")) }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_GITHUB)) }
    var showAdvanced by remember { mutableStateOf(false) }

    var tokenStatus by remember { mutableStateOf<String?>(null) }
    var devicePrompt by remember { mutableStateOf<GitHubDevicePrompt?>(null) }
    var repos by remember { mutableStateOf<List<RepoEntry>>(emptyList()) }
    var files by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RemoteFile?>(null) }

    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val oauthEvent by GitHubAuthManager.lastEvent.collectAsState()
    val visibleFiles = remember(files, safeEntries) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(GallerySource.GITHUB)
        files.filter { it.id !in hidden }
    }

    fun loadRepoFiles() {
        val tok = settings.str("gh_token")
        if (tok.isBlank() || !ghRepo.contains('/')) return
        scope.launch {
            busy = true
            try {
                val u = GitHubApi.verifyUser(tok)
                ghUser = u
                settings.put("gh_user", u)
                tokenStatus = "Akun: @$u — " + GitHubApi.verifyRepo(ghRepo, tok)
                files = GitHubApi.listFiles(ghRepo, ghBranch.ifEmpty { "main" }, tok)
            } catch (e: Exception) {
                tokenStatus = e.message ?: "Gagal memuat repositori"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (ghToken.isNotBlank() && ghRepo.contains('/')) loadRepoFiles()
    }

    LaunchedEffect(oauthEvent) {
        val ev = oauthEvent ?: return@LaunchedEffect
        GitHubAuthManager.clearEvent()
        busy = false
        devicePrompt = null
        if (ev.ok && ev.accessToken.isNotBlank()) {
            ghToken = ev.accessToken
            ghUser = ev.username
            tokenStatus = ev.message
            Toast.makeText(ctx, ev.message, Toast.LENGTH_SHORT).show()
            if (ghRepo.contains('/')) loadRepoFiles()
        } else if (!ev.ok && ev.message.isNotBlank()) {
            tokenStatus = ev.message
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
                UploadRequest(u, n, "", 0L, sz, "github", mimeFromName(n))
            }
            Graph.transfers.enqueueUploads(reqs)
            Toast.makeText(ctx, "${reqs.size} berkas masuk antrean GitHub", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("GitHub Storage", onBack) }

        item {
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color(0xFFC084FC).copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Code, null, tint = Color(0xFFC084FC)) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CloudStatusPill(
                                connected = ghToken.isNotBlank(),
                                label = if (ghUser.isNotBlank()) "@$ghUser" else ghRepo,
                            )
                            Text(
                                tokenStatus ?: "Login langsung via GitHub OAuth untuk mengakses repositori cloud Anda.",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    PrimaryButton(
                        text = if (ghToken.isBlank()) "Login Langsung via GitHub OAuth" else "Hubungkan Ulang via GitHub OAuth",
                        onClick = {
                            busy = true
                            tokenStatus = null
                            settings.put("gh_client_id", ghClientId.trim())
                            settings.put("gh_client_secret", ghClientSecret.trim())
                            scope.launch {
                                when (val start = GitHubAuthManager.startOneTapOAuth(ctx, settings)) {
                                    is GitHubAuthStart.WebBrowserLaunched -> {
                                        tokenStatus = "Menunggu callback GitHub OAuth dari browser…"
                                    }
                                    is GitHubAuthStart.DeviceCodeReady -> {
                                        devicePrompt = start.prompt
                                        GitHubAuthManager.pollDeviceToken(settings, settings.str("gh_client_id").trim(), start.prompt)
                                    }
                                    is GitHubAuthStart.NeedsClientId -> {
                                        busy = false
                                        showAdvanced = true
                                        tokenStatus = start.reason
                                    }
                                    is GitHubAuthStart.Error -> {
                                        busy = false
                                        tokenStatus = start.message
                                    }
                                }
                            }
                        },
                        modifier = Modifier.testTag("gh_oauth_login_btn"),
                        loading = busy && devicePrompt == null,
                        icon = Icons.Rounded.Code,
                    )

                    devicePrompt?.let { dp ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, t.accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                                .background(t.accent.copy(alpha = 0.12f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Kode GitHub Device Flow:", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            Text(dp.userCode, color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, fontFamily = FontFamily.Monospace)
                            PrimaryButton(
                                text = "Salin Kode & Buka github.com/login/device",
                                onClick = {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("GitHub Code", dp.userCode))
                                    Toast.makeText(ctx, "Kode ${dp.userCode} disalin", Toast.LENGTH_SHORT).show()
                                    runCatching {
                                        val ct = CustomTabsIntent.Builder().setShowTitle(true).build()
                                        ct.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        ct.launchUrl(ctx, Uri.parse(dp.verificationUri))
                                    }
                                },
                                tonal = true,
                                icon = Icons.Rounded.OpenInBrowser,
                            )
                        }
                    }

                    if (ghToken.isNotBlank()) {
                        GlassField(ghRepo, { ghRepo = it }, "Repositori (owner/repo)")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = "Muat Isi Repo",
                                onClick = {
                                    settings.put("gh_repo", ghRepo.trim())
                                    settings.put("gh_branch", ghBranch.trim().ifEmpty { "main" })
                                    settings.put("gh_folder", ghFolder.trim().ifEmpty { "Nexora" })
                                    loadRepoFiles()
                                },
                                modifier = Modifier.weight(1f),
                                loading = busy,
                                enabled = ghRepo.contains('/'),
                            )
                            PrimaryButton(
                                text = "Daftar Repo",
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        runCatching { GitHubApi.listRepos(ghToken) }
                                            .onSuccess { repos = it }
                                            .onFailure { tokenStatus = it.message }
                                        busy = false
                                    }
                                },
                                modifier = Modifier.weight(0.75f),
                                tonal = true,
                                enabled = !busy,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ghRepo.contains('/')) {
                                PrimaryButton(
                                    text = "Unggah ke Repo",
                                    onClick = { picker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f),
                                    tonal = true,
                                )
                            }
                            PrimaryButton(
                                text = "Logout / Hapus Sesi",
                                onClick = {
                                    GitHubAuthManager.logout(settings)
                                    ghToken = ""
                                    ghUser = ""
                                    files = emptyList()
                                    repos = emptyList()
                                    tokenStatus = "Sesi GitHub dibersihkan."
                                    Toast.makeText(ctx, "Logout GitHub berhasil", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f).testTag("gh_logout_btn"),
                                tonal = true,
                                icon = Icons.AutoMirrored.Rounded.Logout,
                            )
                        }
                    }

                    SaveSessionSwitchRow(
                        label = "Simpan Sesi GitHub",
                        subtitle = if (saveSession) "Aktif — token & user terenkripsi di perangkat."
                        else "Nonaktif — hanya di RAM sampai aplikasi ditutup.",
                        checked = saveSession,
                        testTag = "gh_save_session_switch",
                        onCheckedChange = {
                            saveSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_GITHUB, it)
                        },
                    )

                    ExpandableAdvancedDrawer(
                        title = "Metode Lanjutan / PAT Manual & OAuth Config",
                        expanded = showAdvanced,
                        testTag = "gh_advanced_drawer",
                        onToggle = { showAdvanced = !showAdvanced },
                    ) {
                        GlassField(manualPat, { manualPat = it }, "Personal Access Token (PAT)", password = true)
                        PrimaryButton(
                            text = "Tempel & Validasi PAT",
                            onClick = {
                                val candidate = manualPat.trim().ifBlank {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                                        .also { if (it.isNotBlank()) manualPat = it }
                                }
                                if (candidate.isBlank()) {
                                    tokenStatus = "Clipboard kosong dan PAT belum diisi."
                                    return@PrimaryButton
                                }
                                scope.launch {
                                    busy = true
                                    val res = GitHubAuthManager.verifyAndSavePat(settings, candidate)
                                    busy = false
                                    tokenStatus = res.message
                                    if (res.ok) {
                                        ghToken = res.accessToken
                                        ghUser = res.username
                                        Toast.makeText(ctx, res.message, Toast.LENGTH_SHORT).show()
                                        if (ghRepo.contains('/')) loadRepoFiles()
                                    }
                                }
                            },
                            modifier = Modifier.testTag("gh_validate_pat_btn"),
                            loading = busy,
                            tonal = true,
                            icon = Icons.Rounded.ContentPaste,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                GlassField(ghBranch, {
                                    ghBranch = it
                                    settings.put("gh_branch", it.trim().ifEmpty { "main" })
                                }, "Branch")
                            }
                            Box(Modifier.weight(1f)) {
                                GlassField(ghFolder, {
                                    ghFolder = it
                                    settings.put("gh_folder", it.trim().ifEmpty { "Nexora" })
                                }, "Folder")
                            }
                        }
                        GlassField(ghClientId, { ghClientId = it }, "GitHub OAuth Client ID (Opsional)")
                        GlassField(ghClientSecret, { ghClientSecret = it }, "Client Secret (Opsional Web OAuth)", password = true)
                        PrimaryButton(
                            text = "Simpan OAuth Config",
                            onClick = {
                                settings.put("gh_client_id", ghClientId.trim())
                                settings.put("gh_client_secret", ghClientSecret.trim())
                                Toast.makeText(ctx, "Konfigurasi GitHub OAuth disimpan", Toast.LENGTH_SHORT).show()
                            },
                            tonal = true,
                        )
                    }
                }
            }
        }

        if (repos.isNotEmpty()) {
            item { Text("Pilih Repositori (${repos.size})", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, modifier = Modifier.padding(start = 6.dp)) }
            itemsIndexed(repos.take(25), key = { _, r -> r.fullName }) { _, r ->
                GlassSurface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    onClick = {
                        ghRepo = r.fullName
                        ghBranch = r.defaultBranch
                        repos = emptyList()
                        settings.put("gh_repo", ghRepo)
                        settings.put("gh_branch", ghBranch)
                        loadRepoFiles()
                    },
                ) {
                    Text("${r.fullName} (${r.defaultBranch})${if (r.isPrivate) " • Privat" else ""}", color = t.palette.text, modifier = Modifier.padding(14.dp), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (busy && visibleFiles.isEmpty()) {
            item { Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
        }

        itemsIndexed(visibleFiles, key = { _, f -> f.id }) { i, f ->
            GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${humanSize(f.sizeBytes)} • ${f.folder.ifEmpty { "/" }}", color = t.palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        val cm = CloudMediaItem(
                            source = GallerySource.GITHUB,
                            id = f.id,
                            name = f.name,
                            folder = f.folder.ifEmpty { "/" },
                            mime = f.mime,
                            sizeBytes = f.sizeBytes,
                            dateMs = f.dateMs,
                            isVideo = f.mime.startsWith("video/"),
                            isVault = false,
                            sha = f.extra,
                        )
                        Graph.safeRegistry.protectCloudItems(listOf(cm))
                        Toast.makeText(ctx, "${f.name} disembunyikan ke Aman GitHub", Toast.LENGTH_SHORT).show()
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
            sourceLabel = "GitHub",
            detailNote = "Berkas \"${f.name}\" akan dihapus permanen dari repositori $ghRepo.",
            onDismiss = { pendingDelete = null },
            onConfirmDelete = {
                pendingDelete = null
                scope.launch {
                    runCatching { GitHubApi.delete(ghRepo, ghBranch, ghToken, f.id, f.extra) }
                        .onSuccess {
                            files = files.filterNot { it.id == f.id }
                            Graph.log.info("Hapus ${f.name} dari GitHub")
                            Toast.makeText(ctx, "${f.name} dihapus", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { Toast.makeText(ctx, it.message ?: "Gagal hapus", Toast.LENGTH_SHORT).show() }
                }
            },
        )
    }
}
