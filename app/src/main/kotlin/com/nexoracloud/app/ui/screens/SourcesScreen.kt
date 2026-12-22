package com.nexoracloud.app.ui.screens

import android.app.Activity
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyOff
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
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GitHubAuthManager
import com.nexoracloud.app.data.cloud.GitHubAuthStart
import com.nexoracloud.app.data.cloud.GitHubDevicePrompt
import com.nexoracloud.app.data.cloud.GoogleAuthManager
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
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.launch

@Composable
fun SourcesScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(SettingsStore.PROVIDER_GDRIVE) }

    // Isolated per-provider token & email states
    var driveToken by remember { mutableStateOf(settings.str("gdrive_token")) }
    var driveEmail by remember { mutableStateOf(settings.str("gdrive_email")) }
    var manualGoogleToken by remember { mutableStateOf("") }

    var gFolder by remember { mutableStateOf(settings.str("gdrive_folder", "Nexora")) }
    var gClientId by remember { mutableStateOf(settings.str("google_client_id")) }
    var gClientSecret by remember { mutableStateOf(settings.str("google_client_secret")) }
    var gRedirectUri by remember { mutableStateOf(settings.str("google_redirect_uri", GoogleAuthManager.DEFAULT_REDIRECT_URI)) }
    var showGoogleAdvanced by remember { mutableStateOf(false) }

    var ghToken by remember { mutableStateOf(settings.str("gh_token")) }
    var ghUser by remember { mutableStateOf(settings.str("gh_user")) }
    var ghRepo by remember { mutableStateOf(settings.str("gh_repo")) }
    var ghBranch by remember { mutableStateOf(settings.str("gh_branch", "main")) }
    var ghFolder by remember { mutableStateOf(settings.str("gh_folder", "Nexora")) }
    var manualPat by remember { mutableStateOf("") }
    var ghClientId by remember { mutableStateOf(settings.str("gh_client_id")) }
    var ghClientSecret by remember { mutableStateOf(settings.str("gh_client_secret")) }
    var showGhAdvanced by remember { mutableStateOf(false) }
    var ghDevicePrompt by remember { mutableStateOf<GitHubDevicePrompt?>(null) }

    var saveDriveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_GDRIVE)) }
    var saveGhSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_GITHUB)) }

    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var repos by remember { mutableStateOf<List<RepoEntry>>(emptyList()) }
    var newRepo by remember { mutableStateOf("nexora-cloud") }
    var pendingDelete by remember { mutableStateOf<RemoteFile?>(null) }
    val signing = remember { DebugLogger.getApkSigningInfo(ctx) }
    val googleEvent by GoogleAuthManager.lastEvent.collectAsState()
    val ghEvent by GitHubAuthManager.lastEvent.collectAsState()

    LaunchedEffect(googleEvent) {
        val ev = googleEvent ?: return@LaunchedEffect
        GoogleAuthManager.clearEvent()
        busy = false
        if (ev.ok && ev.accessToken.isNotBlank()) {
            driveToken = ev.accessToken
            driveEmail = ev.email
            status = ev.message
            Toast.makeText(ctx, ev.message, Toast.LENGTH_SHORT).show()
        } else if (!ev.ok && ev.message.isNotBlank()) {
            status = ev.message
        }
    }

    LaunchedEffect(ghEvent) {
        val ev = ghEvent ?: return@LaunchedEffect
        GitHubAuthManager.clearEvent()
        busy = false
        ghDevicePrompt = null
        if (ev.ok && ev.accessToken.isNotBlank()) {
            ghToken = ev.accessToken
            ghUser = ev.username
            status = ev.message
            Toast.makeText(ctx, ev.message, Toast.LENGTH_SHORT).show()
        } else if (!ev.ok && ev.message.isNotBlank()) {
            status = ev.message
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
                driveToken = out.accessToken
                driveEmail = out.email
                status = out.message
                Toast.makeText(ctx, out.message, Toast.LENGTH_SHORT).show()
            },
            onError = { msg -> status = msg },
        )
    }

    fun startGoogleLogin(targetProvider: String) {
        val act = ctx as? Activity ?: return
        status = null
        settings.put("google_client_id", gClientId.trim())
        settings.put("google_client_secret", gClientSecret.trim())
        settings.put("google_redirect_uri", gRedirectUri.trim().ifEmpty { GoogleAuthManager.DEFAULT_REDIRECT_URI })
        scope.launch {
            GoogleAuthManager.connectProvider(
                activity = act,
                settings = settings,
                provider = targetProvider,
                onNeedResolution = { req -> googleResolutionLauncher.launch(req) },
                onAuthorized = { out ->
                    driveToken = out.accessToken
                    driveEmail = out.email
                    status = out.message
                    Toast.makeText(ctx, out.message, Toast.LENGTH_SHORT).show()
                },
                onFallbackBrowser = { reason ->
                    if (gClientId.isNotBlank()) {
                        GoogleAuthManager.launchCustomOAuthBrowser(ctx, settings, targetProvider)
                            .onFailure { status = it.message }
                    } else {
                        showGoogleAdvanced = true
                        status = "$reason. Isi Client ID OAuth atau tempel token manual pada Metode Lanjutan."
                    }
                },
            )
        }
    }

    fun guard(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                block()
            } catch (e: Exception) {
                status = e.message ?: "Terjadi kesalahan"
                Toast.makeText(ctx, status, Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    fun copyInfo(label: String, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(ctx, "$label disalin", Toast.LENGTH_SHORT).show()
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
                UploadRequest(u, n, "", 0L, sz, tab, mimeFromName(n))
            }
            Graph.transfers.enqueueUploads(reqs)
            Toast.makeText(ctx, "${reqs.size} berkas masuk antrean ($tab)", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding() + 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("Akun Cloud & OAuth", onBack) }
        item {
            GlassSurface(Modifier.fillMaxWidth(), shape = CircleShape, strong = true) {
                Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        SettingsStore.PROVIDER_GDRIVE to "Google Drive",
                        SettingsStore.PROVIDER_GITHUB to "GitHub Repo",
                    ).forEach { (id, label) ->
                        val sel = tab == id
                        Box(
                            Modifier.weight(1f).height(44.dp).clip(CircleShape)
                                .background(if (sel) t.accent else Color.Transparent)
                                .pressable { tab = id; files = emptyList(); status = null },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = if (sel) Color.White else t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (tab == SettingsStore.PROVIDER_GDRIVE) {
            val activeToken = driveToken
            val activeEmail = driveEmail
            val providerName = GoogleAuthManager.providerLabel(SettingsStore.PROVIDER_GDRIVE)
            val saveSess = saveDriveSession

            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(providerName, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        CloudStatusPill(connected = activeToken.isNotBlank(), label = activeEmail.ifBlank { providerName })
                        Text(
                            "Login 1-tap langsung dengan akun Google Anda. Kredensial OAuth murni untuk Google Drive.",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        )
                        PrimaryButton(
                            text = "Login Langsung dengan Akun Google",
                            onClick = { startGoogleLogin(SettingsStore.PROVIDER_GDRIVE) },
                            icon = Icons.Rounded.AccountCircle,
                            modifier = Modifier.testTag("sources_google_login_gdrive"),
                            loading = busy,
                        )

                        if (activeToken.isNotBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PrimaryButton(
                                    text = "Logout",
                                    onClick = {
                                        scope.launch {
                                            GoogleAuthManager.signOutProvider(ctx, settings, SettingsStore.PROVIDER_GDRIVE)
                                            driveToken = ""; driveEmail = ""
                                            status = "Logout $providerName selesai"
                                        }
                                    },
                                    modifier = Modifier.weight(1f).testTag("sources_logout_gdrive"),
                                    tonal = true,
                                    icon = Icons.AutoMirrored.Rounded.Logout,
                                )
                                PrimaryButton(
                                    text = "Cabut Akses",
                                    onClick = {
                                        scope.launch {
                                            GoogleAuthManager.revokeAccessProvider(ctx, settings, SettingsStore.PROVIDER_GDRIVE)
                                            driveToken = ""; driveEmail = ""
                                            status = "Akses $providerName dicabut"
                                        }
                                    },
                                    modifier = Modifier.weight(1f).testTag("sources_revoke_gdrive"),
                                    tonal = true,
                                    icon = Icons.Rounded.KeyOff,
                                )
                            }
                        }

                        SaveSessionSwitchRow(
                            label = "Simpan Sesi $providerName",
                            subtitle = if (saveSess) "Aktif — terenkripsi & terisolasi."
                            else "Nonaktif — RAM-only, hilang saat app ditutup.",
                            checked = saveSess,
                            testTag = "sources_save_session_gdrive",
                            onCheckedChange = { checked ->
                                saveDriveSession = checked
                                settings.setSaveSessionProvider(SettingsStore.PROVIDER_GDRIVE, checked)
                            },
                        )

                        ExpandableAdvancedDrawer(
                            title = "Metode Lanjutan (Token Manual & Client ID PKCE)",
                            expanded = showGoogleAdvanced,
                            testTag = "sources_google_advanced",
                            onToggle = { showGoogleAdvanced = !showGoogleAdvanced },
                        ) {
                            GlassField(manualGoogleToken, { manualGoogleToken = it }, "Access Token Google (Opsional)", password = true)
                            PrimaryButton(
                                text = "Tempel & Validasi Token",
                                onClick = {
                                    val candidate = manualGoogleToken.trim().ifBlank {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                                            .also { if (it.isNotBlank()) manualGoogleToken = it }
                                    }
                                    guard {
                                        val res = GoogleAuthManager.validateAndSaveManualToken(settings, SettingsStore.PROVIDER_GDRIVE, candidate)
                                        status = res.message
                                        if (res.ok) {
                                            driveToken = res.accessToken; driveEmail = res.email
                                        }
                                    }
                                },
                                tonal = true,
                                icon = Icons.Rounded.ContentPaste,
                                loading = busy,
                            )
                            GlassField(gFolder, {
                                gFolder = it
                                settings.put("gdrive_folder", it.trim().ifEmpty { "Nexora" })
                            }, "Folder tujuan di Drive")
                            GlassField(gClientId, { gClientId = it }, "Google OAuth Client ID (Opsional)")
                            GlassField(gClientSecret, { gClientSecret = it }, "Client Secret (Opsional)", password = true)
                            GlassField(gRedirectUri, { gRedirectUri = it }, "Redirect URI (${GoogleAuthManager.DEFAULT_REDIRECT_URI})")
                            PrimaryButton(
                                text = "Simpan Konfigurasi OAuth",
                                onClick = {
                                    settings.put("google_client_id", gClientId.trim())
                                    settings.put("google_client_secret", gClientSecret.trim())
                                    settings.put("google_redirect_uri", gRedirectUri.trim().ifEmpty { GoogleAuthManager.DEFAULT_REDIRECT_URI })
                                    Toast.makeText(ctx, "Kredensial Google OAuth disimpan", Toast.LENGTH_SHORT).show()
                                },
                                tonal = true,
                                modifier = Modifier.testTag("sources_save_oauth"),
                            )
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.palette.surface.copy(alpha = 0.5f))
                                    .pressable { copyInfo("SHA-1 APK", signing.sha1) }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("SHA-1 Sertifikat APK (${signing.packageName})", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                    Text(signing.sha1, color = t.palette.text, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Icons.Rounded.ContentCopy, "Salin SHA-1", tint = t.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        } else {
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Repositori GitHub", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        CloudStatusPill(
                            connected = ghToken.isNotBlank(),
                            label = if (ghUser.isNotBlank()) "@$ghUser" else ghRepo,
                        )
                        PrimaryButton(
                            text = "Login Langsung via GitHub OAuth",
                            onClick = {
                                busy = true
                                status = null
                                settings.put("gh_client_id", ghClientId.trim())
                                settings.put("gh_client_secret", ghClientSecret.trim())
                                scope.launch {
                                    when (val start = GitHubAuthManager.startOneTapOAuth(ctx, settings)) {
                                        is GitHubAuthStart.WebBrowserLaunched -> {
                                            status = "Menunggu callback GitHub OAuth…"
                                        }
                                        is GitHubAuthStart.DeviceCodeReady -> {
                                            ghDevicePrompt = start.prompt
                                            GitHubAuthManager.pollDeviceToken(settings, settings.str("gh_client_id").trim(), start.prompt)
                                        }
                                        is GitHubAuthStart.NeedsClientId -> {
                                            busy = false
                                            showGhAdvanced = true
                                            status = start.reason
                                        }
                                        is GitHubAuthStart.Error -> {
                                            busy = false
                                            status = start.message
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.testTag("sources_gh_oauth_btn"),
                            loading = busy && ghDevicePrompt == null,
                            icon = Icons.Rounded.Code,
                        )

                        ghDevicePrompt?.let { dp ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(1.dp, t.accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                                    .background(t.accent.copy(alpha = 0.12f))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("Kode Aktivasi GitHub: ${dp.userCode}", color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, fontFamily = FontFamily.Monospace)
                                PrimaryButton(
                                    text = "Salin & Buka github.com/login/device",
                                    onClick = {
                                        copyInfo("Kode GitHub", dp.userCode)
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
                            GlassField(ghRepo, { ghRepo = it }, "Repo (owner/nama)")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PrimaryButton(
                                    text = "Pilih Repo Saya",
                                    onClick = { guard { repos = GitHubApi.listRepos(ghToken) } },
                                    modifier = Modifier.weight(1f),
                                    tonal = true,
                                    enabled = !busy,
                                )
                                PrimaryButton(
                                    text = "Logout",
                                    onClick = {
                                        GitHubAuthManager.logout(settings)
                                        ghToken = ""
                                        ghUser = ""
                                        repos = emptyList()
                                        files = emptyList()
                                        status = "Sesi GitHub dibersihkan."
                                    },
                                    modifier = Modifier.weight(0.75f).testTag("sources_logout_github"),
                                    tonal = true,
                                    icon = Icons.AutoMirrored.Rounded.Logout,
                                )
                            }
                        }

                        SaveSessionSwitchRow(
                            label = "Simpan Sesi GitHub",
                            subtitle = if (saveGhSession) "Aktif — PAT/OAuth disimpan terenkripsi."
                            else "Nonaktif — RAM-only, hilang saat app ditutup.",
                            checked = saveGhSession,
                            testTag = "sources_save_session_github",
                            onCheckedChange = {
                                saveGhSession = it
                                settings.setSaveSessionProvider(SettingsStore.PROVIDER_GITHUB, it)
                            },
                        )

                        repos.take(20).forEach { r ->
                            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), onClick = {
                                ghRepo = r.fullName
                                ghBranch = r.defaultBranch
                                settings.put("gh_repo", ghRepo)
                                settings.put("gh_branch", ghBranch)
                                repos = emptyList()
                            }) {
                                Text("${r.fullName}${if (r.isPrivate) "  🔒" else ""}", color = t.palette.text, modifier = Modifier.padding(14.dp), fontWeight = FontWeight.SemiBold)
                            }
                        }

                        ExpandableAdvancedDrawer(
                            title = "Metode Lanjutan (PAT Manual, Branch & OAuth Client ID)",
                            expanded = showGhAdvanced,
                            testTag = "sources_gh_advanced",
                            onToggle = { showGhAdvanced = !showGhAdvanced },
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
                                    guard {
                                        val res = GitHubAuthManager.verifyAndSavePat(settings, candidate)
                                        status = res.message
                                        if (res.ok) {
                                            ghToken = res.accessToken
                                            ghUser = res.username
                                            if (ghRepo.contains('/')) {
                                                settings.put("gh_repo", ghRepo.trim())
                                                settings.put("gh_branch", ghBranch.trim().ifEmpty { "main" })
                                            }
                                        }
                                    }
                                },
                                tonal = true,
                                icon = Icons.Rounded.ContentPaste,
                                loading = busy,
                            )
                            GlassField(ghBranch, {
                                ghBranch = it
                                settings.put("gh_branch", it.trim().ifEmpty { "main" })
                            }, "Branch (default: main)")
                            GlassField(ghFolder, {
                                ghFolder = it
                                settings.put("gh_folder", it.trim().ifEmpty { "Nexora" })
                            }, "Folder tujuan di repo")
                            GlassField(ghClientId, { ghClientId = it }, "GitHub OAuth Client ID (Opsional)")
                            GlassField(ghClientSecret, { ghClientSecret = it }, "Client Secret (Opsional)", password = true)
                            PrimaryButton("Simpan OAuth Config", {
                                settings.put("gh_client_id", ghClientId.trim())
                                settings.put("gh_client_secret", ghClientSecret.trim())
                                Toast.makeText(ctx, "Konfigurasi GitHub OAuth disimpan", Toast.LENGTH_SHORT).show()
                            }, tonal = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { GlassField(newRepo, { newRepo = it }, "Nama repo baru") }
                                Box(Modifier.weight(0.6f)) {
                                    PrimaryButton("Buat", {
                                        guard {
                                            val r = GitHubApi.createRepo(ghToken, newRepo, true)
                                            ghRepo = r.fullName
                                            ghBranch = r.defaultBranch
                                            settings.put("gh_repo", ghRepo)
                                            settings.put("gh_branch", ghBranch)
                                            status = "Repo ${r.fullName} dibuat"
                                        }
                                    }, tonal = true, enabled = ghToken.isNotBlank() && !busy)
                                }
                            }
                        }
                    }
                }
            }
        }

        status?.let { item { Text(it, color = t.palette.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp)) } }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Unggah berkas", { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f))
                PrimaryButton("Muat daftar", {
                    guard {
                        files = if (tab == SettingsStore.PROVIDER_GDRIVE) {
                            DriveApi.listFiles(settings.str("gdrive_token"))
                        } else {
                            GitHubApi.listFiles(settings.str("gh_repo"), settings.str("gh_branch", "main"), settings.str("gh_token"))
                        }
                        status = "${files.size} berkas ditemukan"
                    }
                }, Modifier.weight(1f), tonal = true, loading = busy)
            }
        }

        itemsIndexed(files, key = { _, f -> f.source + f.id }) { i, f ->
            GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(humanSize(f.sizeBytes), f.folder.ifEmpty { "/" }).joinToString(" • "), color = t.palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        Graph.transfers.enqueueRemoteDownload(f); Toast.makeText(ctx, "Mengunduh ${f.name}", Toast.LENGTH_SHORT).show()
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, "Unduh", tint = t.accent) }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        pendingDelete = f
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Delete, "Hapus", tint = t.palette.muted) }
                }
            }
        }
        item { if (busy) Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
    }

    pendingDelete?.let { f ->
        SlideToDeleteSheet(
            itemCount = 1,
            sourceLabel = if (f.source == "gdrive") "Google Drive" else "GitHub",
            detailNote = "Berkas \"${f.name}\" akan dihapus permanen dari server ${f.source}.",
            onDismiss = { pendingDelete = null },
            onConfirmDelete = {
                pendingDelete = null
                guard {
                    if (f.source == "gdrive") DriveApi.delete(settings.str("gdrive_token"), f.id)
                    else GitHubApi.delete(settings.str("gh_repo"), settings.str("gh_branch", "main"), settings.str("gh_token"), f.id, f.extra)
                    files = files.filterNot { it.id == f.id }
                    Graph.log.info("Hapus ${f.name} dari ${f.source}")
                }
            },
        )
    }
}
