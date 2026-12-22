package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.nexoracloud.app.util.AppIdentityManager
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.backup.AutoBackup
import com.nexoracloud.app.data.backup.BackupCodec
import com.nexoracloud.app.data.backup.BackupManager
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.GitHubAuthManager
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.ui.components.BackupDecryptPasswordDialog
import com.nexoracloud.app.ui.components.BackupExportChoiceDialog
import com.nexoracloud.app.ui.components.CloudStatusPill
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SaveSessionSwitchRow
import com.nexoracloud.app.ui.components.groupShape
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.BatteryOptimizationHelper
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material3.Switch
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SettingRow(val icon: ImageVector, val title: String, val subtitle: String? = null, val route: String? = null)

private val PengaturanRows = listOf(
    SettingRow(Icons.Rounded.Settings, "Umum", "Folder unggahan & tujuan default", route = "general"),
    SettingRow(Icons.Rounded.Shield, "Privasi & Keamanan", "Kunci aplikasi, Sandi Aman & format portabel", route = "privacy"),
    SettingRow(Icons.Rounded.Palette, "Tampilan & Nuansa", "Ikon & nama aplikasi, tema, Mode Jernih foto & grid", route = "appearance"),
    SettingRow(Icons.Rounded.AutoAwesome, "Cosmic Storage Orbit", "Menu radial long-press, partikel, FPS", route = "orbit_settings"),
    SettingRow(Icons.Rounded.Tune, "Perilaku & Sakelar Fitur", "Download Turbo Dual-Lane, Switch ON/OFF & konfirmasi hapus", route = "behavior"),
    SettingRow(Icons.Rounded.Storage, "Memori & Penyimpanan", "Pemakaian cache, TDLib & Aman Lokal", route = "memory"),
)
private val CloudRows = listOf(
    SettingRow(Icons.AutoMirrored.Rounded.Send, "Telegram & Channel", "Login nomor HP/OTP, folder & multi-channel", route = "cloud"),
    SettingRow(Icons.Rounded.Cloud, "Google Drive, OAuth & GitHub", "Akun Google Drive, Client ID OAuth & GitHub PAT", route = "sources"),
    SettingRow(Icons.Rounded.VerifiedUser, "Kustomisasi Izin & Scope API", "Centang modular scope OAuth Google & GitHub (Default: Aktif)", route = "api_scopes"),
    SettingRow(Icons.Rounded.SwapVert, "Transfer & Antrean", "Progres unggah, unduh & pindah lintas cloud + Gabung & Ekstrak Arsip", route = "transfers"),
    SettingRow(Icons.Rounded.Shield, "Scan Sinkronisasi & Aman Dihapus", "Cocokkan file lintas cloud & hapus lokal aman tanpa risiko", route = "sync_scan"),
    SettingRow(Icons.Rounded.ContentCopy, "Deteksi Duplikat", "Cloud & perangkat (SHA-256)", route = "duplicates"),
    SettingRow(Icons.Rounded.Delete, "Sampah", "Pulihkan berkas dalam 30 hari", route = "trash"),
    SettingRow(Icons.Rounded.History, "Riwayat Aktivitas", "Catatan aksi pengguna & transfer", route = "activity"),
    SettingRow(Icons.Rounded.PieChart, "Storage & Analitik", "Analitik multi-cloud, Magic Bytes & pembersih cache", route = "storage"),
    SettingRow(Icons.Rounded.BugReport, "Debug & Diagnostik Center", "RAM, Tokeninfo Live, HTTP, TDLib & SHA-1", route = "debug"),
)

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit) {
    val t = Nx.tokens
    Row(
        Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassSurface(Modifier.size(48.dp), shape = CircleShape, strong = true, onClick = onBack) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = t.palette.text)
            }
        }
        Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
    }
}

@Composable
private fun Section(title: String, hint: String? = null) {
    Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 22.dp, bottom = 8.dp)) {
        Text(title, color = Nx.tokens.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (!hint.isNullOrBlank()) {
            Text(hint, color = Nx.tokens.palette.muted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun Group(rows: List<SettingRow>, startIndex: Int, onRoute: (String) -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEachIndexed { i, row ->
            GlassSurface(
                Modifier.fillMaxWidth().staggerIn(startIndex + i),
                shape = groupShape(i, rows.size),
                onClick = {
                    if (row.route != null) onRoute(row.route)
                    else Toast.makeText(ctx, "${row.title}: belum tersedia", Toast.LENGTH_SHORT).show()
                },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(row.icon, null, tint = t.accent, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.title, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        if (row.subtitle != null) Text(row.subtitle, color = t.palette.muted, fontSize = 12.5.sp)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = t.palette.muted)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit, onRoute: (String) -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val tgAuth by Graph.td.auth.collectAsState()
    var confirmWipe by remember { mutableStateOf(false) }
    var confirmClearSessions by remember { mutableStateOf(false) }
    var wiping by remember { mutableStateOf(false) }
    var batteryIgnored by remember { mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)) }
    val isMiui = remember { BatteryOptimizationHelper.isMiuiOrHyperOs(ctx) }
    var showBatteryBanner by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED)) }
    var bgAntiKill by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL)) }
    var ramHud by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.DEBUG_RAM_HUD)) }
    var floatingDebug by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON)) }
    var saveSessionGlobal by remember { mutableStateOf(settings.isSaveSessionGlobal()) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                batteryIgnored = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    var showExportDialog by remember { mutableStateOf(false) }
    var pendingExportPass by remember { mutableStateOf("") }
    var pendingEncryptedImportRaw by remember { mutableStateOf<String?>(null) }
    var importDecryptError by remember { mutableStateOf<String?>(null) }

    val saveConfigLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val pass = pendingExportPass
        pendingExportPass = ""
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = withContext(Dispatchers.Default) {
                        BackupCodec.encode(BackupManager.build(settings, includeSecrets = true), pass)
                    }
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    }
                }.onSuccess {
                    Graph.log.ok("Konfigurasi ${if (pass.isNotBlank()) "terenkripsi" else "JSON standar"} disimpan")
                    Toast.makeText(ctx, "Konfigurasi tersimpan ke .json", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(ctx, "Gagal menyimpan: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    suspend fun applyBackupJson(raw: String, pass: String) {
        val obj = withContext(Dispatchers.Default) { BackupCodec.decode(raw, pass) }
        val msg = BackupManager.apply(settings, obj)
        AutoBackup.apply(ctx, settings)
        bgAntiKill = settings.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL)
        showBatteryBanner = settings.featureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED)
        ramHud = settings.featureEnabled(FeatureSwitches.DEBUG_RAM_HUD)
        floatingDebug = settings.featureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON)
        saveSessionGlobal = settings.isSaveSessionGlobal()
        Graph.log.ok(msg)
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    val restoreConfigLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                    }
                    if (com.nexoracloud.app.ui.components.isEncryptedBackupJson(raw)) {
                        pendingEncryptedImportRaw = raw
                        importDecryptError = null
                    } else {
                        applyBackupJson(raw, "")
                    }
                }.onFailure {
                    Toast.makeText(ctx, "Gagal memulihkan: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val verName = settings.appVersionName
    val verCode = settings.appVersionCode
    val aboutRows = remember(verName, verCode) {
        listOf(SettingRow(Icons.Rounded.Info, "Tentang Aplikasi & Developer", "Nexora Cloud v$verName (Build $verCode) • GANDZAR", route = "about"))
    }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("Pengaturan", onBack)
        Column(Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding() + 18.dp)) {
            val activeIcon = AppIdentityManager.iconOption(settings.str(SettingsStore.KEY_APP_ICON_ID, AppIdentityManager.DEFAULT_ICON_ID))
            val effectiveName = AppIdentityManager.effectiveAppName(settings)
            val effectiveTagline = AppIdentityManager.effectiveTagline(settings)
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(activeIcon.previewRes),
                        contentDescription = "Ikon aplikasi $effectiveName",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .border(2.dp, t.accent.copy(alpha = 0.45f), RoundedCornerShape(26.dp)),
                    )
                    Text(effectiveName, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, modifier = Modifier.padding(top = 12.dp))
                    Text(effectiveTagline, color = t.palette.muted, fontSize = 13.sp)
                    Row(
                        Modifier
                            .padding(top = 8.dp)
                            .clip(CircleShape)
                            .background(t.accent.copy(alpha = 0.16f))
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            "v$verName • Build $verCode",
                            color = t.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            if (showBatteryBanner) {
                Section(
                    "Baterai & Latar Belakang Anti-Kill",
                    "Pastikan transfer cloud tetap berjalan saat layar mati atau aplikasi disapu dari Recent Apps.",
                )
                val accentColor = if (batteryIgnored) Color(0xFF10B981) else Color(0xFFF59E0B)
                GlassSurface(
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                        .testTag("settings_battery_banner"),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (batteryIgnored) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryAlert,
                                    contentDescription = null,
                                    tint = accentColor,
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (batteryIgnored) "Optimasi Baterai Diabaikan" else "Optimasi Baterai Masih Aktif",
                                    color = t.palette.text,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.5.sp,
                                )
                                Text(
                                    if (batteryIgnored) "Transfer latar belakang berjalan optimal."
                                    else "Ketuk tombol di bawah agar MIUI/HyperOS & sistem tidak memutus transfer.",
                                    color = t.palette.muted,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!batteryIgnored) {
                                PrimaryButton(
                                    text = "Abai Optimasi Baterai",
                                    onClick = { BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(ctx) },
                                    modifier = Modifier.weight(1f).testTag("settings_ignore_battery_btn"),
                                )
                            }
                            PrimaryButton(
                                text = if (isMiui) "Autostart MIUI/HyperOS" else "Izin Latar Belakang",
                                onClick = { BatteryOptimizationHelper.openMiuiAutostartSettings(ctx) },
                                tonal = true,
                                modifier = Modifier.weight(1f).testTag("settings_miui_autostart_btn"),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Transfer Latar Belakang Anti-Kill", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                Text("Foreground Service + WakeLock + WorkManager", color = t.palette.muted, fontSize = 11.5.sp)
                            }
                            Switch(
                                checked = bgAntiKill,
                                onCheckedChange = {
                                    bgAntiKill = it
                                    settings.setFeatureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL, it)
                                },
                                modifier = Modifier.testTag("settings_switch_bg_antikill"),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Mini HUD RAM Melayang", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                Text("Pantau pemakaian RAM app langsung di sudut atas layar", color = t.palette.muted, fontSize = 11.5.sp)
                            }
                            Switch(
                                checked = ramHud,
                                onCheckedChange = {
                                    ramHud = it
                                    settings.setFeatureEnabled(FeatureSwitches.DEBUG_RAM_HUD, it)
                                },
                                modifier = Modifier.testTag("settings_switch_ram_hud"),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Tombol Debug Melayang", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                Text("Tampilkan tombol akses cepat Debug Center yang bisa digeser di layar", color = t.palette.muted, fontSize = 11.5.sp)
                            }
                            Switch(
                                checked = floatingDebug,
                                onCheckedChange = {
                                    floatingDebug = it
                                    settings.setFeatureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON, it)
                                },
                                modifier = Modifier.testTag("settings_switch_floating_debug"),
                            )
                        }
                    }
                }
            }

            Section(
                "Manajemen Sesi Cloud",
                "Kontrol penyimpanan sesi terenkripsi global untuk Telegram, Google Drive, GitHub, WebDAV, FTP/SFTP, S3/R2, dan Dropbox.",
            )
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Cloud (Global)",
                        subtitle = if (saveSessionGlobal) "Aktif (Default) — sesi tersimpan terenkripsi per layanan."
                        else "Nonaktif — semua layanan hanya memakai memori RAM hingga app ditutup.",
                        checked = saveSessionGlobal,
                        testTag = "settings_save_session_global",
                        onCheckedChange = {
                            saveSessionGlobal = it
                            settings.setSaveSessionGlobal(it)
                        },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CloudStatusPill(connected = tgAuth.ready, label = "Telegram")
                        CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE), label = "Drive")
                        CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB), label = "GitHub")
                        CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV), label = "WebDAV")
                        CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_FTP), label = "FTP/SFTP")
                        CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_S3), label = "S3/R2")
                        CloudStatusPill(connected = settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX), label = "Dropbox")
                    }
                    PrimaryButton(
                        text = "Hapus Semua Sesi Cloud",
                        onClick = { confirmClearSessions = true },
                        tonal = true,
                        icon = Icons.AutoMirrored.Rounded.Logout,
                        modifier = Modifier.testTag("settings_clear_all_sessions_btn"),
                    )
                }
            }

            Section(
                "Data & Cadangan",
                "Cadangkan foto/video otomatis ke cloud dan ekspor konfigurasi aplikasi.",
            )
            Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSurface(
                    Modifier.weight(1f).height(64.dp),
                    shape = RoundedCornerShape(topStart = t.radius, bottomStart = t.radius, topEnd = 8.dp, bottomEnd = 8.dp),
                    onClick = { onRoute("backup") },
                ) {
                    Row(Modifier.padding(horizontal = 18.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(Icons.Rounded.Storage, null, tint = t.accent)
                        Text("Auto-Backup & Enkripsi", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                }
                Box(
                    Modifier.width(72.dp).height(64.dp)
                        .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = t.radius, bottomEnd = t.radius))
                        .background(t.accent)
                        .pressable { AutoBackup.runNow(ctx); Toast.makeText(ctx, "Auto-backup dimulai di latar belakang", Toast.LENGTH_SHORT).show() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.CloudUpload, "Jalankan Auto-Backup", tint = Color.White) }
            }

            Section(
                "Manajemen Data & Konfigurasi",
                "Simpan seluruh pengaturan, token cloud, dan indeks Aman ke JSON, atau hapus bersih seluruh sesi lokal.",
            )
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Simpan Konfigurasi",
                            onClick = { showExportDialog = true },
                            modifier = Modifier.weight(1f).testTag("settings_save_config"),
                            icon = Icons.Rounded.Save,
                        )
                        PrimaryButton(
                            text = "Pulihkan",
                            onClick = { restoreConfigLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.weight(0.75f).testTag("settings_restore_config"),
                            tonal = true,
                            icon = Icons.Rounded.Download,
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                            .pressable(enabled = !wiping) { confirmWipe = true }
                            .testTag("settings_wipe_data"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.DeleteForever, "Buang Data", tint = Color(0xFFEF4444), modifier = Modifier.size(20.dp))
                        Text(
                            if (wiping) "Membersihkan data…" else "Buang Data (Reset Lokal Total)",
                            color = Color(0xFFEF4444),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Text(
                        "Keterangan: 'Simpan Konfigurasi' membuat file cadangan JSON lokal. 'Buang Data' membersihkan cache, database TDLib/sesi Telegram, token OAuth, log debug, dan indeks Safe Registry tanpa menghapus media asli di server cloud Anda.",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
            }

            Section("Pengaturan", "Sesuaikan keamanan brankas, tampilan Cosmic Glass, dan perilaku aplikasi.")
            Group(PengaturanRows, 1, onRoute)
            Section("Cloud & Alat", "Kelola akun Telegram, Google Drive, GitHub, penyimpanan eksternal, dan diagnostik sistem.")
            Group(CloudRows, 7, onRoute)
            Section("Tentang & Pembaruan")
            Group(aboutRows, 15, onRoute)
        }
    }

    if (confirmClearSessions) {
        AlertDialog(
            onDismissRequest = { if (!wiping) confirmClearSessions = false },
            title = { Text("Hapus Semua Sesi Cloud?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "Seluruh sesi login, token, dan kredensial Telegram, Google Drive, GitHub, WebDAV, FTP/SFTP, S3/R2, dan Dropbox di perangkat ini akan dihapus tanpa menghapus file asli Anda di server cloud.",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !wiping,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444)),
                    onClick = {
                        wiping = true
                        scope.launch {
                            runCatching { Graph.td.logoutAndWipe { settings.clearTelegramAuthData() } }
                            runCatching { GoogleAuthManager.signOutProvider(ctx, settings, SettingsStore.PROVIDER_GDRIVE) }
                            runCatching { GitHubAuthManager.logout(settings) }
                            runCatching { DropboxAuthManager.logout(settings) }
                            settings.clearAllCloudSessions()
                            wiping = false
                            confirmClearSessions = false
                            Toast.makeText(ctx, "Semua sesi cloud berhasil diputuskan", Toast.LENGTH_LONG).show()
                        }
                    },
                ) { Text("Ya, Hapus Semua Sesi", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(enabled = !wiping, onClick = { confirmClearSessions = false }) { Text("Batal") }
            },
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { if (!wiping) confirmWipe = false },
            title = { Text("Buang Seluruh Data Lokal?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "Semua sesi login Telegram, token Google & GitHub, pengaturan aplikasi, log diagnostik, cache offline, dan brankas Aman lokal di perangkat ini akan dihapus bersih.\n\nDisarankan klik 'Simpan Konfigurasi' terlebih dahulu jika Anda masih memerlukan setelan saat ini.",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !wiping,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444)),
                    onClick = {
                        wiping = true
                        scope.launch {
                            BackupManager.wipeAllData(ctx, settings)
                            wiping = false
                            confirmWipe = false
                            Toast.makeText(ctx, "Semua data lokal berhasil dibuang", Toast.LENGTH_LONG).show()
                        }
                    },
                ) { Text("Ya, Buang Semua", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(enabled = !wiping, onClick = { confirmWipe = false }) { Text("Batal") }
            },
        )
    }

    if (showExportDialog) {
        BackupExportChoiceDialog(
            onDismiss = { showExportDialog = false },
            onExportEncrypted = { pass ->
                showExportDialog = false
                pendingExportPass = pass
                saveConfigLauncher.launch("nexora-konfigurasi-terenkripsi-${System.currentTimeMillis()}.json")
            },
            onExportPlain = {
                showExportDialog = false
                pendingExportPass = ""
                saveConfigLauncher.launch("nexora-konfigurasi-${System.currentTimeMillis()}.json")
            },
        )
    }

    pendingEncryptedImportRaw?.let { rawJson ->
        BackupDecryptPasswordDialog(
            errorText = importDecryptError,
            onDismiss = {
                pendingEncryptedImportRaw = null
                importDecryptError = null
            },
            onDecrypt = { pass ->
                scope.launch {
                    runCatching { applyBackupJson(rawJson, pass) }
                        .onSuccess {
                            pendingEncryptedImportRaw = null
                            importDecryptError = null
                        }
                        .onFailure {
                            importDecryptError = "Password salah atau file konfigurasi rusak."
                        }
                }
            },
        )
    }
}
