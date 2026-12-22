package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.backup.BackupCodec
import com.nexoracloud.app.data.backup.BackupManager
import com.nexoracloud.app.ui.components.BackupDecryptPasswordDialog
import com.nexoracloud.app.ui.components.BackupExportChoiceDialog
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.isEncryptedBackupJson
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiScopesScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var driveScope by remember { mutableStateOf(settings.bool(SettingsStore.SCOPE_DRIVE_FULL, true)) }
    var ghScope by remember { mutableStateOf(settings.bool(SettingsStore.SCOPE_GITHUB_DEFAULT, true)) }
    var customInput by remember { mutableStateOf("") }
    var customList by remember { mutableStateOf(settings.customScopes()) }

    var showExportDialog by remember { mutableStateOf(false) }
    var pendingExportPass by remember { mutableStateOf("") }
    var pendingEncryptedImportRaw by remember { mutableStateOf<String?>(null) }
    var importDecryptError by remember { mutableStateOf<String?>(null) }

    fun syncStateFromSettings() {
        driveScope = settings.bool(SettingsStore.SCOPE_DRIVE_FULL, true)
        ghScope = settings.bool(SettingsStore.SCOPE_GITHUB_DEFAULT, true)
        customList = settings.customScopes()
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val pass = pendingExportPass
        pendingExportPass = ""
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = withContext(Dispatchers.Default) {
                        BackupCodec.encode(BackupManager.build(settings, includeSecrets = pass.isNotBlank()), pass)
                    }
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    }
                }.onSuccess {
                    Toast.makeText(ctx, "Konfigurasi scope & OAuth diekspor (.json)", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(ctx, "Gagal ekspor: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    suspend fun applyScopeJson(raw: String, pass: String) {
        val obj = withContext(Dispatchers.Default) { BackupCodec.decode(raw, pass) }
        val msg = BackupManager.apply(settings, obj)
        syncStateFromSettings()
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                    }
                    if (isEncryptedBackupJson(raw)) {
                        pendingEncryptedImportRaw = raw
                        importDecryptError = null
                    } else {
                        applyScopeJson(raw, "")
                    }
                }.onFailure {
                    Toast.makeText(ctx, "Gagal impor: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("Kustomisasi Izin & Scope API", onBack)
        Column(
            Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Scope OAuth Utama (Default: Tercentang Semua)", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    Text(
                        "Autentikasi Google kini murni difokuskan untuk Google Drive bersama scope GitHub & Dropbox.",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                        lineHeight = 16.5.sp,
                    )

                    ScopeCheckItem(
                        title = "Google Drive Full Access",
                        scopeUrl = SettingsStore.URL_DRIVE_FULL,
                        checked = driveScope,
                        tag = "scope_cb_drive",
                    ) {
                        driveScope = it
                        settings.put(SettingsStore.SCOPE_DRIVE_FULL, it)
                    }

                    ScopeCheckItem(
                        title = "GitHub Repository & User Access",
                        scopeUrl = "repo, read:user",
                        checked = ghScope,
                        tag = "scope_cb_github",
                    ) {
                        ghScope = it
                        settings.put(SettingsStore.SCOPE_GITHUB_DEFAULT, it)
                    }
                }
            }

            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Custom Scope Tambahan", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    Text(
                        "Masukkan URL scope Google (https://www.googleapis.com/auth/...) atau scope GitHub (mis. gist) untuk ditambahkan ke permintaan OAuth.",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                    )
                    GlassField(
                        value = customInput,
                        onValueChange = { customInput = it },
                        label = "https://www.googleapis.com/auth/...",
                    )
                    PrimaryButton(
                        text = "Tambah ke Daftar & Simpan",
                        onClick = {
                            if (settings.addCustomScope(customInput)) {
                                customInput = ""
                                customList = settings.customScopes()
                                Toast.makeText(ctx, "Custom scope ditambahkan", Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = customInput.isNotBlank(),
                        icon = Icons.Rounded.Add,
                        modifier = Modifier.testTag("scope_add_custom_btn"),
                    )

                    if (customList.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            customList.forEach { sc ->
                                Row(
                                    Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clip(CircleShape)
                                        .background(t.accent.copy(alpha = 0.14f))
                                        .pressable {
                                            settings.removeCustomScope(sc)
                                            customList = settings.customScopes()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(sc, color = t.accent, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
                                    Icon(Icons.Rounded.Close, "Hapus scope $sc", tint = t.accent, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        text = "Reset ke Default Normal (Centang Semua)",
                        onClick = {
                            settings.resetToPlugAndPlayDefaults()
                            syncStateFromSettings()
                            Toast.makeText(ctx, "Scope, Simpan Sesi & endpoint direset ke default Plug & Play", Toast.LENGTH_SHORT).show()
                        },
                        icon = Icons.Rounded.Restore,
                        modifier = Modifier.testTag("scope_reset_default_btn"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Ekspor Scope (.json)",
                            onClick = { showExportDialog = true },
                            modifier = Modifier.weight(1f).testTag("scope_export_btn"),
                            tonal = true,
                            icon = Icons.Rounded.Upload,
                        )
                        PrimaryButton(
                            text = "Impor (.json)",
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.weight(0.85f).testTag("scope_import_btn"),
                            tonal = true,
                            icon = Icons.Rounded.Download,
                        )
                    }
                }
            }
        }
    }

    if (showExportDialog) {
        BackupExportChoiceDialog(
            onDismiss = { showExportDialog = false },
            onExportEncrypted = { pass ->
                showExportDialog = false
                pendingExportPass = pass
                exportLauncher.launch("nexora-scopes-encrypted-${System.currentTimeMillis()}.json")
            },
            onExportPlain = {
                showExportDialog = false
                pendingExportPass = ""
                exportLauncher.launch("nexora-scopes-${System.currentTimeMillis()}.json")
            },
        )
    }

    pendingEncryptedImportRaw?.let { raw ->
        BackupDecryptPasswordDialog(
            errorText = importDecryptError,
            onDismiss = {
                pendingEncryptedImportRaw = null
                importDecryptError = null
            },
            onDecrypt = { pass ->
                scope.launch {
                    runCatching { applyScopeJson(raw, pass) }
                        .onSuccess {
                            pendingEncryptedImportRaw = null
                            importDecryptError = null
                        }.onFailure { e ->
                            importDecryptError = e.message ?: "Password dekripsi salah"
                        }
                }
            },
        )
    }
}

@Composable
private fun ScopeCheckItem(
    title: String,
    scopeUrl: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(t.palette.surface.copy(alpha = 0.5f))
            .pressable { onCheckedChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
        )
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(title, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(scopeUrl, color = t.accent, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
    }
}
