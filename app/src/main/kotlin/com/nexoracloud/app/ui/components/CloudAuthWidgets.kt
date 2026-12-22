package com.nexoracloud.app.ui.components

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GitHubAuthManager
import com.nexoracloud.app.data.cloud.GitHubAuthStart
import com.nexoracloud.app.data.cloud.GitHubDevicePrompt
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.data.cloud.RepoEntry
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.launch

@Composable
fun CloudStatusPill(
    connected: Boolean,
    label: String = "",
    modifier: Modifier = Modifier,
) {
    val color = if (connected) Color(0xFF10B981) else Color(0xFFF59E0B)
    val text = if (connected) {
        if (label.isNotBlank()) "Terhubung ($label)" else "Terhubung"
    } else {
        "Sesi Terputus / Belum Login"
    }
    Row(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            if (connected) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = text,
            tint = color,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = text,
            color = color,
            fontWeight = FontWeight.Bold,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SaveSessionSwitchRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(t.palette.surface.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(subtitle, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
fun ExpandableAdvancedDrawer(
    title: String,
    expanded: Boolean,
    testTag: String,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = Nx.tokens
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(t.accent.copy(alpha = 0.12f))
                .pressable(onClick = onToggle)
                .testTag(testTag)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Tutup $title" else "Buka $title",
                tint = t.accent,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(t.palette.surface.copy(alpha = 0.4f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

private fun readClipboardText(ctx: Context): String {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    val item = cm.primaryClip?.getItemAt(0) ?: return ""
    return item.coerceToText(ctx)?.toString()?.trim().orEmpty()
}

@Composable
fun GoogleConnectDialog(
    provider: String,
    settings: SettingsStore,
    onDismiss: () -> Unit,
    onConnected: (String) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val providerName = GoogleAuthManager.providerLabel(provider)
    val tokenKey = GoogleAuthManager.tokenKeyFor(provider)
    val emailKey = GoogleAuthManager.emailKeyFor(provider)

    var manualToken by remember { mutableStateOf("") }
    var clientId by remember { mutableStateOf(settings.str("google_client_id")) }
    var clientSecret by remember { mutableStateOf(settings.str("google_client_secret")) }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(provider)) }
    var showAdvanced by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val activeToken = settings.str(tokenKey)
    val activeEmail = settings.str(emailKey)
    val oauthEvent by GoogleAuthManager.lastEvent.collectAsState()

    LaunchedEffect(oauthEvent) {
        val ev = oauthEvent ?: return@LaunchedEffect
        if (ev.provider != provider) return@LaunchedEffect
        GoogleAuthManager.clearEvent()
        busy = false
        if (ev.ok && ev.accessToken.isNotBlank()) {
            Toast.makeText(ctx, ev.message, Toast.LENGTH_SHORT).show()
            onConnected(ev.email)
        } else if (!ev.ok && ev.message.isNotBlank()) {
            statusMsg = ev.message
        }
    }

    val resolutionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val act = ctx as? Activity ?: return@rememberLauncherForActivityResult
        GoogleAuthManager.handleNativeResolutionResult(
            activity = act,
            data = res.data,
            settings = settings,
            provider = provider,
            onAuthorized = { out ->
                busy = false
                Toast.makeText(ctx, out.message, Toast.LENGTH_SHORT).show()
                onConnected(out.email)
            },
            onError = { msg ->
                busy = false
                statusMsg = msg
            },
        )
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassSurface(strong = true, shape = RoundedCornerShape(26.dp)) {
            Column(
                Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Hubungkan $providerName",
                    color = t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 19.sp,
                )
                CloudStatusPill(
                    connected = activeToken.isNotBlank(),
                    label = activeEmail.ifBlank { providerName },
                )
                Text(
                    "Masuk 1-tap dengan akun Google Anda tanpa perlu menyalin token manual.",
                    color = t.palette.muted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )

                PrimaryButton(
                    text = "Login Langsung dengan Akun Google",
                    onClick = {
                        val act = ctx as? Activity ?: return@PrimaryButton
                        busy = true
                        statusMsg = null
                        scope.launch {
                            GoogleAuthManager.connectProvider(
                                activity = act,
                                settings = settings,
                                provider = provider,
                                onNeedResolution = { req -> resolutionLauncher.launch(req) },
                                onAuthorized = { out ->
                                    busy = false
                                    Toast.makeText(ctx, out.message, Toast.LENGTH_SHORT).show()
                                    onConnected(out.email)
                                },
                                onFallbackBrowser = { reason ->
                                    if (settings.str("google_client_id").isNotBlank()) {
                                        GoogleAuthManager.launchCustomOAuthBrowser(ctx, settings, provider)
                                            .onFailure {
                                                busy = false
                                                statusMsg = it.message
                                            }
                                    } else {
                                        busy = false
                                        showAdvanced = true
                                        statusMsg = "$reason. Gunakan Token Manual di Metode Lanjutan atau isi Client ID OAuth."
                                    }
                                },
                            )
                        }
                    },
                    modifier = Modifier.testTag("dialog_google_1tap_${provider}"),
                    loading = busy,
                    icon = Icons.Rounded.AccountCircle,
                )

                SaveSessionSwitchRow(
                    label = "Simpan Sesi $providerName",
                    subtitle = if (saveSession) "Aktif — disimpan terenkripsi agar tidak perlu login ulang."
                    else "Nonaktif — hanya di RAM, otomatis bersih saat aplikasi ditutup.",
                    checked = saveSession,
                    testTag = "dialog_save_session_$provider",
                    onCheckedChange = {
                        saveSession = it
                        settings.setSaveSessionProvider(provider, it)
                    },
                )

                if (activeToken.isNotBlank()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Logout",
                            onClick = {
                                scope.launch {
                                    busy = true
                                    GoogleAuthManager.signOutProvider(ctx, settings, provider)
                                    manualToken = ""
                                    busy = false
                                    Toast.makeText(ctx, "Sesi $providerName keluar", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("dialog_logout_$provider"),
                            tonal = true,
                            icon = Icons.AutoMirrored.Rounded.Logout,
                        )
                        PrimaryButton(
                            text = "Cabut Akses",
                            onClick = {
                                scope.launch {
                                    busy = true
                                    GoogleAuthManager.revokeAccessProvider(ctx, settings, provider)
                                    manualToken = ""
                                    busy = false
                                    Toast.makeText(ctx, "Akses $providerName dicabut", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.weight(1.1f).testTag("dialog_revoke_$provider"),
                            tonal = true,
                            icon = Icons.Rounded.KeyOff,
                        )
                    }
                }

                ExpandableAdvancedDrawer(
                    title = "Metode Lanjutan / Token Manual",
                    expanded = showAdvanced,
                    testTag = "dialog_google_advanced_$provider",
                    onToggle = { showAdvanced = !showAdvanced },
                ) {
                    GlassField(
                        value = manualToken,
                        onValueChange = { manualToken = it },
                        label = "Access Token Google (Opsional)",
                        password = true,
                    )
                    PrimaryButton(
                        text = "Tempel & Validasi Token",
                        onClick = {
                            val candidate = manualToken.trim().ifBlank {
                                readClipboardText(ctx).also { if (it.isNotBlank()) manualToken = it }
                            }
                            if (candidate.isBlank()) {
                                statusMsg = "Clipboard kosong dan kolom token belum diisi."
                                return@PrimaryButton
                            }
                            busy = true
                            statusMsg = null
                            scope.launch {
                                val res = GoogleAuthManager.validateAndSaveManualToken(settings, provider, candidate)
                                busy = false
                                if (res.ok) {
                                    Toast.makeText(ctx, res.message, Toast.LENGTH_SHORT).show()
                                    onConnected(res.email)
                                } else {
                                    statusMsg = res.message
                                }
                            }
                        },
                        modifier = Modifier.testTag("dialog_google_validate_manual_$provider"),
                        loading = busy,
                        tonal = true,
                        icon = Icons.Rounded.ContentPaste,
                    )
                    GlassField(clientId, { clientId = it }, "Client ID OAuth Kustom (Opsional)")
                    GlassField(clientSecret, { clientSecret = it }, "Client Secret (Opsional)", password = true)
                    PrimaryButton(
                        text = "Simpan Kredensial OAuth",
                        onClick = {
                            settings.put("google_client_id", clientId.trim())
                            settings.put("google_client_secret", clientSecret.trim())
                            Toast.makeText(ctx, "Kredensial OAuth disimpan", Toast.LENGTH_SHORT).show()
                        },
                        tonal = true,
                    )
                }

                statusMsg?.let { msg ->
                    Text(msg, color = Color(0xFFEF4444), fontSize = 12.sp, lineHeight = 16.sp)
                }

                PrimaryButton("Tutup", onDismiss, tonal = true)
            }
        }
    }
}

@Composable
fun GitHubConnectDialog(
    settings: SettingsStore,
    requireRepo: Boolean = true,
    onDismiss: () -> Unit,
    onConnected: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var pat by remember { mutableStateOf("") }
    var repo by remember { mutableStateOf(settings.str("gh_repo")) }
    var branch by remember { mutableStateOf(settings.str("gh_branch", "main").ifEmpty { "main" }) }
    var clientId by remember { mutableStateOf(settings.str("gh_client_id")) }
    var clientSecret by remember { mutableStateOf(settings.str("gh_client_secret")) }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_GITHUB)) }
    var showAdvanced by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var devicePrompt by remember { mutableStateOf<GitHubDevicePrompt?>(null) }
    var repos by remember { mutableStateOf<List<RepoEntry>>(emptyList()) }

    val activeToken = settings.str("gh_token")
    val activeUser = settings.str("gh_user")
    val oauthEvent by GitHubAuthManager.lastEvent.collectAsState()

    LaunchedEffect(oauthEvent) {
        val ev = oauthEvent ?: return@LaunchedEffect
        GitHubAuthManager.clearEvent()
        busy = false
        devicePrompt = null
        if (ev.ok && ev.accessToken.isNotBlank()) {
            Toast.makeText(ctx, ev.message, Toast.LENGTH_SHORT).show()
            if (!requireRepo || settings.str("gh_repo").contains('/')) {
                onConnected()
            } else {
                statusMsg = "Login @${ev.username} berhasil. Pilih atau isi repositori di bawah."
            }
        } else if (!ev.ok && ev.message.isNotBlank()) {
            statusMsg = ev.message
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassSurface(strong = true, shape = RoundedCornerShape(26.dp)) {
            Column(
                Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Hubungkan GitHub", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp)
                CloudStatusPill(
                    connected = activeToken.isNotBlank(),
                    label = activeUser.ifBlank { settings.str("gh_repo") },
                )

                PrimaryButton(
                    text = "Login Langsung via GitHub OAuth",
                    onClick = {
                        busy = true
                        statusMsg = null
                        settings.put("gh_client_id", clientId.trim())
                        settings.put("gh_client_secret", clientSecret.trim())
                        scope.launch {
                            when (val start = GitHubAuthManager.startOneTapOAuth(ctx, settings)) {
                                is GitHubAuthStart.WebBrowserLaunched -> {
                                    statusMsg = "Menunggu callback GitHub OAuth dari browser…"
                                }
                                is GitHubAuthStart.DeviceCodeReady -> {
                                    devicePrompt = start.prompt
                                    val cid = settings.str("gh_client_id").trim()
                                    GitHubAuthManager.pollDeviceToken(settings, cid, start.prompt)
                                }
                                is GitHubAuthStart.NeedsClientId -> {
                                    busy = false
                                    showAdvanced = true
                                    statusMsg = start.reason
                                }
                                is GitHubAuthStart.Error -> {
                                    busy = false
                                    statusMsg = start.message
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("dialog_github_oauth"),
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
                        Text("Kode Aktivasi GitHub Device Flow:", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(dp.userCode, color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, fontFamily = FontFamily.Monospace)
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = t.accent)
                        }
                        PrimaryButton(
                            text = "Salin Kode & Buka GitHub",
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

                SaveSessionSwitchRow(
                    label = "Simpan Sesi GitHub",
                    subtitle = if (saveSession) "Aktif — token PAT/OAuth terenkripsi & siap pakai."
                    else "Nonaktif — hanya di RAM sampai aplikasi ditutup.",
                    checked = saveSession,
                    testTag = "dialog_save_session_github",
                    onCheckedChange = {
                        saveSession = it
                        settings.setSaveSessionProvider(SettingsStore.PROVIDER_GITHUB, it)
                    },
                )

                if (requireRepo || activeToken.isNotBlank()) {
                    GlassField(repo, { repo = it }, "Repositori (owner/repo)")
                    if (activeToken.isNotBlank()) {
                        PrimaryButton(
                            text = "Pilih dari Repo Saya",
                            onClick = {
                                scope.launch {
                                    busy = true
                                    runCatching { GitHubApi.listRepos(settings.str("gh_token")) }
                                        .onSuccess { repos = it }
                                        .onFailure { statusMsg = it.message }
                                    busy = false
                                }
                            },
                            tonal = true,
                            icon = Icons.Rounded.Folder,
                        )
                        repos.take(8).forEach { r ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(t.palette.surface.copy(alpha = 0.5f))
                                    .pressable {
                                        repo = r.fullName
                                        branch = r.defaultBranch
                                        repos = emptyList()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(r.fullName, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(r.defaultBranch, color = t.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (activeToken.isNotBlank()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Logout / Hapus Sesi",
                            onClick = {
                                GitHubAuthManager.logout(settings)
                                pat = ""
                                repos = emptyList()
                                Toast.makeText(ctx, "Sesi GitHub dibersihkan", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f).testTag("dialog_logout_github"),
                            tonal = true,
                            icon = Icons.AutoMirrored.Rounded.Logout,
                        )
                        if (!requireRepo || repo.contains('/')) {
                            PrimaryButton(
                                text = "Simpan & Buka",
                                onClick = {
                                    if (repo.isNotBlank()) settings.put("gh_repo", repo.trim())
                                    settings.put("gh_branch", branch.trim().ifEmpty { "main" })
                                    onConnected()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                ExpandableAdvancedDrawer(
                    title = "Metode Lanjutan / PAT Manual",
                    expanded = showAdvanced,
                    testTag = "dialog_github_advanced",
                    onToggle = { showAdvanced = !showAdvanced },
                ) {
                    GlassField(pat, { pat = it }, "Personal Access Token (PAT)", password = true)
                    PrimaryButton(
                        text = "Tempel & Validasi PAT",
                        onClick = {
                            val candidate = pat.trim().ifBlank {
                                readClipboardText(ctx).also { if (it.isNotBlank()) pat = it }
                            }
                            if (candidate.isBlank()) {
                                statusMsg = "Clipboard kosong dan PAT belum diisi."
                                return@PrimaryButton
                            }
                            busy = true
                            statusMsg = null
                            scope.launch {
                                val res = GitHubAuthManager.verifyAndSavePat(settings, candidate)
                                busy = false
                                if (res.ok) {
                                    if (repo.contains('/')) {
                                        settings.put("gh_repo", repo.trim())
                                        settings.put("gh_branch", branch.trim().ifEmpty { "main" })
                                    }
                                    Toast.makeText(ctx, res.message, Toast.LENGTH_SHORT).show()
                                    if (!requireRepo || settings.str("gh_repo").contains('/')) {
                                        onConnected()
                                    }
                                } else {
                                    statusMsg = res.message
                                }
                            }
                        },
                        modifier = Modifier.testTag("dialog_github_validate_pat"),
                        loading = busy,
                        tonal = true,
                        icon = Icons.Rounded.ContentPaste,
                    )
                    GlassField(branch, { branch = it }, "Branch (default: main)")
                    GlassField(clientId, { clientId = it }, "GitHub OAuth Client ID (Opsional)")
                    GlassField(clientSecret, { clientSecret = it }, "Client Secret (Opsional Web OAuth)", password = true)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(t.palette.surface.copy(alpha = 0.55f))
                            .pressable {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("GitHub Redirect URI", GitHubAuthManager.DEFAULT_REDIRECT_URI))
                                Toast.makeText(ctx, "Callback URI GitHub disalin", Toast.LENGTH_SHORT).show()
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Callback URI", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            Text(GitHubAuthManager.DEFAULT_REDIRECT_URI, color = t.palette.text, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        Icon(Icons.Rounded.ContentCopy, "Salin Callback URI", tint = t.accent, modifier = Modifier.size(16.dp))
                    }
                    PrimaryButton(
                        text = "Simpan OAuth Config",
                        onClick = {
                            settings.put("gh_client_id", clientId.trim())
                            settings.put("gh_client_secret", clientSecret.trim())
                            Toast.makeText(ctx, "Konfigurasi GitHub OAuth disimpan", Toast.LENGTH_SHORT).show()
                        },
                        tonal = true,
                    )
                }

                statusMsg?.let { msg ->
                    Text(msg, color = Color(0xFFEF4444), fontSize = 12.sp, lineHeight = 16.sp)
                }

                PrimaryButton("Tutup", onDismiss, tonal = true)
            }
        }
    }
}

fun isEncryptedBackupJson(rawText: String): Boolean = runCatching {
    org.json.JSONObject(rawText).optBoolean("encrypted", false)
}.getOrDefault(false)

@Composable
fun BackupExportChoiceDialog(
    onDismiss: () -> Unit,
    onExportEncrypted: (password: String) -> Unit,
    onExportPlain: () -> Unit,
) {
    val t = Nx.tokens
    var showPasswordStep by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        GlassSurface(strong = true, shape = RoundedCornerShape(26.dp)) {
            Column(
                Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (!showPasswordStep) "Pilih Format Ekspor JSON" else "Enkripsi Cadangan JSON (AES-256-GCM)",
                    color = t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                )
                Text(
                    if (!showPasswordStep) {
                        "File konfigurasi berisi kredensial cloud sensitif (App Password WebDAV, Password/Key FTP, Secret Key S3/R2, dan Token Dropbox)."
                    } else {
                        "Masukkan kata sandi untuk melindungi file cadangan menggunakan PBKDF2-SHA256 + AES-256-GCM."
                    },
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )

                if (!showPasswordStep) {
                    PrimaryButton(
                        text = "Ekspor Terenkripsi dengan Password (Direkomendasikan)",
                        onClick = { showPasswordStep = true },
                        modifier = Modifier.testTag("export_choice_encrypted"),
                    )
                    PrimaryButton(
                        text = "Ekspor JSON Standar",
                        onClick = onExportPlain,
                        tonal = true,
                        modifier = Modifier.testTag("export_choice_plain"),
                    )
                    PrimaryButton(
                        text = "Batal",
                        onClick = onDismiss,
                        tonal = true,
                    )
                } else {
                    GlassField(
                        value = password,
                        onValueChange = { password = it; err = null },
                        label = "Kata Sandi Enkripsi",
                        password = true,
                        modifier = Modifier.testTag("export_encrypt_password_input"),
                    )
                    GlassField(
                        value = confirm,
                        onValueChange = { confirm = it; err = null },
                        label = "Ulangi Kata Sandi",
                        password = true,
                        modifier = Modifier.testTag("export_encrypt_confirm_input"),
                    )
                    err?.let {
                        Text(it, color = Color(0xFFEF4444), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Kembali",
                            onClick = { showPasswordStep = false; err = null },
                            tonal = true,
                            modifier = Modifier.weight(0.75f),
                        )
                        PrimaryButton(
                            text = "Enkripsi & Simpan",
                            onClick = {
                                when {
                                    password.length < 4 -> err = "Kata sandi minimal 4 karakter."
                                    password != confirm -> err = "Konfirmasi kata sandi tidak cocok."
                                    else -> onExportEncrypted(password)
                                }
                            },
                            modifier = Modifier.weight(1.25f).testTag("export_encrypt_confirm_btn"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BackupDecryptPasswordDialog(
    errorText: String? = null,
    onDismiss: () -> Unit,
    onDecrypt: (password: String) -> Unit,
) {
    val t = Nx.tokens
    var password by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        GlassSurface(strong = true, shape = RoundedCornerShape(26.dp)) {
            Column(
                Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "File Cadangan Terenkripsi",
                    color = t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                )
                Text(
                    "Masukkan kata sandi yang digunakan saat ekspor untuk mendekripsi dan memulihkan seluruh sesi cloud Anda.",
                    color = t.palette.muted,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )
                GlassField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Kata Sandi Dekripsi",
                    password = true,
                    modifier = Modifier.testTag("import_decrypt_password_input"),
                )
                errorText?.let {
                    Text(it, color = Color(0xFFEF4444), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = "Batal",
                        onClick = onDismiss,
                        tonal = true,
                        modifier = Modifier.weight(0.75f),
                    )
                    PrimaryButton(
                        text = "Dekripsi & Pulihkan",
                        onClick = { onDecrypt(password) },
                        enabled = password.isNotBlank(),
                        modifier = Modifier.weight(1.25f).testTag("import_decrypt_confirm_btn"),
                    )
                }
            }
        }
    }
}
