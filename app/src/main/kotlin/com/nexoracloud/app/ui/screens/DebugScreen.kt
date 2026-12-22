package com.nexoracloud.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.data.cloud.TokenInfoResult
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.DebugCategory
import com.nexoracloud.app.util.DebugLogEntry
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.RamMonitor
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun dirBytes(f: File): Long = if (!f.exists()) 0L else if (f.isFile) f.length() else f.listFiles()?.sumOf { dirBytes(it) } ?: 0L

@Composable
fun DebugScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val entries by DebugLogger.entries.collectAsState()
    val auth by Graph.td.auth.collectAsState()
    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val unlockedSafe by Graph.safeRegistry.unlockedPartitions.collectAsState()
    val signing = remember { DebugLogger.getApkSigningInfo(ctx) }
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf<DebugCategory?>(null) }

    var ramMonitorEnabled by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.DEBUG_RAM_MONITOR_ENABLED)) }
    var ramHudEnabled by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.DEBUG_RAM_HUD)) }
    var floatingDebugEnabled by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON)) }
    var ramSnapshot by remember { mutableStateOf(RamMonitor.capture(ctx)) }

    var inspectingTokens by remember { mutableStateOf(false) }
    var driveTokenInfo by remember { mutableStateOf<TokenInfoResult?>(null) }
    var ghVerifyText by remember { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(ramMonitorEnabled) {
        if (ramMonitorEnabled) {
            while (true) {
                ramSnapshot = RamMonitor.capture(ctx)
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
    val filtered = remember(entries, filter) {
        if (filter == null) entries else entries.filter { it.category == filter }
    }

    fun copyText(label: String, value: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(ctx, "$label disalin ke clipboard", Toast.LENGTH_SHORT).show()
    }

    fun inspectLiveTokens() {
        scope.launch {
            inspectingTokens = true
            val dt = settings.str("gdrive_token")
            val gt = settings.str("gh_token")
            driveTokenInfo = if (dt.isNotBlank()) GoogleAuthManager.fetchTokenInfo(dt) else TokenInfoResult(false, error = "Token kosong")
            ghVerifyText = if (gt.isNotBlank()) {
                runCatching { "Valid (@${GitHubApi.verifyUser(gt)})" }.getOrElse { "Gagal: ${it.message}" }
            } else {
                "Token kosong"
            }
            inspectingTokens = false
        }
    }

    fun buildExportText(): String = buildString {
        appendLine("=== NEXORA CLOUD DEBUG DIAGNOSTICS ===")
        appendLine("App: v${settings.appVersionName} (Build ${settings.appVersionCode})")
        appendLine("Package: ${signing.packageName}")
        appendLine("SHA-1: ${signing.sha1}")
        appendLine("SHA-256: ${signing.sha256}")
        appendLine("Redirect URI: ${settings.str("google_redirect_uri", GoogleAuthManager.DEFAULT_REDIRECT_URI)}")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("RAM Sistem: ${humanSize(ramSnapshot.systemUsedBytes)} / ${humanSize(ramSnapshot.systemTotalBytes)} (LowMem=${ramSnapshot.lowMemory})")
        appendLine("RAM App PSS: ${humanSize(ramSnapshot.appPssBytes)} | Native: ${humanSize(ramSnapshot.nativeHeapAllocatedBytes)} | JVM: ${humanSize(ramSnapshot.jvmUsedBytes)} / ${humanSize(ramSnapshot.jvmMaxBytes)} | Graphics: ${humanSize(ramSnapshot.graphicsBytes)}")
        appendLine("Simpan Sesi: global=${settings.isSaveSessionGlobal()}, gdrive=${settings.isSaveSessionProvider(SettingsStore.PROVIDER_GDRIVE)}, github=${settings.isSaveSessionProvider(SettingsStore.PROVIDER_GITHUB)}, tg=${settings.isSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM)}, webdav=${settings.isSaveSessionProvider(SettingsStore.PROVIDER_WEBDAV)}, ftp=${settings.isSaveSessionProvider(SettingsStore.PROVIDER_FTP)}, s3=${settings.isSaveSessionProvider(SettingsStore.PROVIDER_S3)}, dropbox=${settings.isSaveSessionProvider(SettingsStore.PROVIDER_DROPBOX)}")
        appendLine("Telegram: step=${auth.step}, linked=${auth.linked}, sessionVerified=${settings.tgSessionVerified}")
        appendLine("Google Drive: email=${settings.str("gdrive_email")}, token=${settings.str("gdrive_token").isNotBlank()}, expiryMs=${settings.long("gdrive_expiry_ms")}, scopes=${settings.str("gdrive_granted_scopes")}")
        appendLine("Checked Scopes Drive: ${settings.activeDriveScopes().joinToString()}")
        appendLine("GitHub: user=${settings.str("gh_user")}, repo=${settings.str("gh_repo")}, token=${settings.str("gh_token").isNotBlank()}")
        appendLine("WebDAV: connected=${settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)}, url=${settings.str("webdav_url")}")
        appendLine("FTP/SFTP: connected=${settings.isProviderConnected(SettingsStore.PROVIDER_FTP)}, proto=${settings.str("ftp_protocol", "SFTP")}, host=${settings.str("ftp_host")}")
        appendLine("S3/R2: connected=${settings.isProviderConnected(SettingsStore.PROVIDER_S3)}, bucket=${settings.str("s3_bucket")}")
        appendLine("Dropbox: connected=${settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)}, email=${settings.str("dropbox_email")}")
        appendLine("Safe Vault: entries=${safeEntries.size}, perPartition=${Graph.safeRegistry.usePerPartitionPin}, format=${Graph.safeRegistry.portableFormat.name}")
        appendLine()
        appendLine("=== LOG ENTRIES (${filtered.size}) ===")
        filtered.forEach { e ->
            appendLine("[${timeFmt.format(Date(e.ts))}] [${e.category.label}/${e.level}] ${e.message}")
            if (e.detail.isNotBlank()) appendLine("   -> ${e.detail}")
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(buildExportText().toByteArray(Charsets.UTF_8)) }
            }.onSuccess {
                Toast.makeText(ctx, "Log diagnostik tersimpan", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(ctx, "Gagal ekspor: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val cacheBytes = remember { dirBytes(ctx.cacheDir) }
    val tdBytes = remember { dirBytes(File(ctx.filesDir, "tdlib")) }
    val safeBytes = remember { dirBytes(File(ctx.filesDir, "safe_local")) }
    val offlineBytes = remember { dirBytes(File(ctx.filesDir, "cloud_offline_cache")) }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("Debug & Diagnostik", onBack) }

        // Pemantau Memori RAM Real-Time + Switch ON/OFF
        item {
            GlassSurface(Modifier.fillMaxWidth().testTag("debug_ram_monitor_card"), shape = RoundedCornerShape(22.dp), strong = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Memory, contentDescription = null, tint = t.accent, modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text("Monitor Memori RAM Real-Time", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                            Text("Pantau RAM perangkat, App PSS, Native Heap & JVM Heap per detik", color = t.palette.muted, fontSize = 11.5.sp)
                        }
                        Switch(
                            checked = ramMonitorEnabled,
                            onCheckedChange = {
                                ramMonitorEnabled = it
                                settings.setFeatureEnabled(FeatureSwitches.DEBUG_RAM_MONITOR_ENABLED, it)
                                if (it) ramSnapshot = RamMonitor.capture(ctx)
                            },
                            modifier = Modifier.testTag("switch_debug_ram_monitor"),
                        )
                    }

                    if (ramMonitorEnabled) {
                        val ramColor = when {
                            ramSnapshot.lowMemory || ramSnapshot.systemUsedFraction > 0.88f -> Color(0xFFEF4444)
                            ramSnapshot.systemUsedFraction > 0.72f -> Color(0xFFF59E0B)
                            else -> Color(0xFF10B981)
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(t.palette.surface.copy(alpha = 0.55f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "RAM Perangkat: ${humanSize(ramSnapshot.systemUsedBytes)} / ${humanSize(ramSnapshot.systemTotalBytes)}",
                                    color = t.palette.text,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                )
                                Text(
                                    if (ramSnapshot.lowMemory) "LOW MEM" else "${(ramSnapshot.systemUsedFraction * 100).toInt()}%",
                                    color = ramColor,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { ramSnapshot.systemUsedFraction },
                                modifier = Modifier.fillMaxWidth(),
                                color = ramColor,
                                trackColor = ramColor.copy(alpha = 0.18f),
                            )
                            Text(
                                "• Total App PSS: ${humanSize(ramSnapshot.appPssBytes)} (Private Dirty ${ramSnapshot.privateDirtyKb / 1024} MB)\n" +
                                    "• Native Heap (TDLib & Video): ${humanSize(ramSnapshot.nativeHeapAllocatedBytes)} / ${humanSize(ramSnapshot.nativeHeapSizeBytes)}\n" +
                                    "• JVM Heap: ${humanSize(ramSnapshot.jvmUsedBytes)} / ${humanSize(ramSnapshot.jvmMaxBytes)} (${(ramSnapshot.jvmUsedFraction * 100).toInt()}%)\n" +
                                    "• Graphics Buffer: ${humanSize(ramSnapshot.graphicsBytes)} • Tersedia: ${humanSize(ramSnapshot.systemAvailBytes)}",
                                color = t.palette.muted,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 17.sp,
                            )
                        }

                        PrimaryButton(
                            text = "Trim Cache & Uji GC",
                            onClick = {
                                ramSnapshot = RamMonitor.trimAndGc(ctx)
                                Toast.makeText(ctx, "Cache dipangkas • PSS ${ramSnapshot.appPssKb / 1024} MB", Toast.LENGTH_SHORT).show()
                            },
                            tonal = true,
                            icon = Icons.Rounded.CleaningServices,
                            modifier = Modifier.testTag("debug_trim_gc_btn"),
                        )
                    } else {
                        Text(
                            "Pemantau RAM real-time sedang dimatikan. Geser sakelar di atas ke ON untuk melihat metrik memori langsung.",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                        )
                    }

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Mini HUD RAM Melayang", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text("Tampilkan kapsul pemakaian RAM App PSS & JVM di sudut atas layar", color = t.palette.muted, fontSize = 11.5.sp)
                        }
                        Switch(
                            checked = ramHudEnabled,
                            onCheckedChange = {
                                ramHudEnabled = it
                                settings.setFeatureEnabled(FeatureSwitches.DEBUG_RAM_HUD, it)
                            },
                            modifier = Modifier.testTag("switch_debug_ram_hud"),
                        )
                    }

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Tombol Debug Melayang (Draggable)", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text("Tampilkan tombol kapsul Debug yang bisa digeser bebas ke seluruh tepi layar", color = t.palette.muted, fontSize = 11.5.sp)
                        }
                        Switch(
                            checked = floatingDebugEnabled,
                            onCheckedChange = {
                                floatingDebugEnabled = it
                                settings.setFeatureEnabled(FeatureSwitches.FLOATING_DEBUG_BUTTON, it)
                            },
                            modifier = Modifier.testTag("switch_debug_floating_btn"),
                        )
                    }
                }
            }
        }

        // Pemeriksa Tokeninfo & Sesi Cloud Live
        item {
            GlassSurface(Modifier.fillMaxWidth().testTag("debug_tokeninfo_card"), shape = RoundedCornerShape(22.dp), strong = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = t.accent, modifier = Modifier.size(20.dp))
                        Text("Pemeriksa Tokeninfo & Sesi Cloud Live", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    }
                    Text(
                        "Periksa validitas token, sisa masa berlaku (expires_in), perbandingan granted_scopes vs scope yang dicentang, serta status Simpan Sesi tiap layanan.",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                    )
                    val dExp = settings.long("gdrive_expiry_ms", 0L)
                    val dRem = if (dExp > nowMs) "${(dExp - nowMs) / 1000}s" else if (settings.str("gdrive_token").isNotBlank()) "kedaluwarsa/manual" else "-"
                    val dMissing = GoogleAuthManager.missingScopesFor(
                        settings.str("gdrive_granted_scopes").split(' ').filter { it.isNotBlank() }.toSet(),
                        settings.activeDriveScopes(),
                    )

                    Text(
                        "• Simpan Sesi Global: ${if (settings.isSaveSessionGlobal()) "ON" else "OFF"} " +
                            "(Drive=${if (settings.isSaveSessionProvider(SettingsStore.PROVIDER_GDRIVE)) "ON" else "OFF"}, " +
                            "GitHub=${if (settings.isSaveSessionProvider(SettingsStore.PROVIDER_GITHUB)) "ON" else "OFF"}, " +
                            "TG=${if (settings.isSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM)) "ON" else "OFF"}, " +
                            "WebDAV=${if (settings.isSaveSessionProvider(SettingsStore.PROVIDER_WEBDAV)) "ON" else "OFF"}, " +
                            "FTP=${if (settings.isSaveSessionProvider(SettingsStore.PROVIDER_FTP)) "ON" else "OFF"}, " +
                            "S3=${if (settings.isSaveSessionProvider(SettingsStore.PROVIDER_S3)) "ON" else "OFF"}, " +
                            "Dropbox=${if (settings.isSaveSessionProvider(SettingsStore.PROVIDER_DROPBOX)) "ON" else "OFF"})\n" +
                            "• Google Drive: ${settings.str("gdrive_email").ifBlank { "belum login" }} | sisa=$dRem | scope kurang=${dMissing.size}\n" +
                            "• GitHub: ${settings.str("gh_user").ifBlank { "belum login" }} (${ghVerifyText ?: "belum dicek"}) | repo=${settings.str("gh_repo").ifBlank { "-" }}\n" +
                            "• WebDAV: ${if (settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)) "AKTIF (${settings.str("webdav_preset", "custom")})" else "belum diatur"}\n" +
                            "• FTP/SFTP: ${if (settings.isProviderConnected(SettingsStore.PROVIDER_FTP)) "AKTIF (${settings.str("ftp_protocol", "SFTP")})" else "belum diatur"}\n" +
                            "• S3 / R2: ${if (settings.isProviderConnected(SettingsStore.PROVIDER_S3)) "AKTIF (${settings.str("s3_bucket")})" else "belum diatur"}\n" +
                            "• Dropbox: ${if (settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)) settings.str("dropbox_email", "AKTIF") else "belum login"}\n" +
                            "• Telegram TDLib: step=${auth.step}, ready=${auth.ready}",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp,
                    )

                    driveTokenInfo?.let { info ->
                        val missing = GoogleAuthManager.missingScopesFor(info.grantedScopes, settings.activeDriveScopes())
                        val boxCol = if (info.valid && missing.isEmpty()) Color(0xFF10B981) else Color(0xFFF59E0B)
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(boxCol.copy(alpha = 0.12f)).padding(10.dp),
                        ) {
                            Text(
                                if (info.valid) "Live Drive tokeninfo: VALID (${info.email}, expires_in=${info.expiresInSec}s)"
                                else "Live Drive tokeninfo: INVALID (${info.error})",
                                color = boxCol, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                            )
                            if (info.valid) {
                                Text(
                                    "Granted: ${info.grantedScopes.joinToString { it.substringAfterLast('/') }}" +
                                        if (missing.isNotEmpty()) "\nKURANG: ${missing.joinToString { it.substringAfterLast('/') }}" else "",
                                    color = t.palette.text, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                    }

                    PrimaryButton(
                        text = "Periksa Tokeninfo",
                        onClick = ::inspectLiveTokens,
                        loading = inspectingTokens,
                        icon = Icons.Rounded.Refresh,
                        modifier = Modifier.testTag("debug_inspect_tokeninfo_btn"),
                    )
                }
            }
        }

        item {
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.BugReport, contentDescription = null, tint = t.accent)
                        Text("Sistem & Penyimpanan Disk", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    }
                    Text(
                        "Versi: v${settings.appVersionName} (Build ${settings.appVersionCode})\n" +
                            "Perangkat: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                            "ABI: ${Build.SUPPORTED_ABIS.joinToString()}\n" +
                            "Cache: ${humanSize(cacheBytes)} • TDLib: ${humanSize(tdBytes)}\n" +
                            "Aman Lokal: ${humanSize(safeBytes)} • Offline Cloud: ${humanSize(offlineBytes)}",
                        color = t.palette.muted,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
        }

        item {
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("APK Signing & OAuth Fingerprint", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    Text(
                        "Gunakan Package Name & SHA-1 ini saat mendaftarkan Android OAuth Client di Google Cloud Console.",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                    )
                    FingerprintRow("Package Name", signing.packageName, "debug_copy_pkg") { copyText("Package Name", signing.packageName) }
                    FingerprintRow("SHA-1", signing.sha1, "debug_copy_sha1") { copyText("SHA-1", signing.sha1) }
                    FingerprintRow("SHA-256", signing.sha256, "debug_copy_sha256") { copyText("SHA-256", signing.sha256) }
                    val redirect = settings.str("google_redirect_uri", GoogleAuthManager.DEFAULT_REDIRECT_URI)
                    FingerprintRow("OAuth Redirect URI", redirect, "debug_copy_redirect") { copyText("Redirect URI", redirect) }
                }
            }
        }

        item {
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Inspeksi Koneksi & Autentikasi", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    val redirect = settings.str("google_redirect_uri", GoogleAuthManager.DEFAULT_REDIRECT_URI)
                    Text(
                        "• Telegram: step=${auth.step}, linked=${auth.linked}, verified=${settings.tgSessionVerified}, akun=${auth.displayName.ifBlank { "-" }}\n" +
                            "• Google Drive: email=${settings.str("gdrive_email").ifBlank { "-" }}, token=${if (settings.str("gdrive_token").isNotBlank()) "AKTIF" else "kosong"}, refresh=${if (settings.str("gdrive_refresh_token").isNotBlank()) "YA" else "tidak"}\n" +
                            "• OAuth Custom: clientId=${settings.str("google_client_id").take(14).ifBlank { "-" }}, redirect=$redirect\n" +
                            "• GitHub: user=${settings.str("gh_user").ifBlank { "-" }}, repo=${settings.str("gh_repo").ifBlank { "-" }}, token=${if (settings.str("gh_token").isNotBlank()) "TERISI" else "kosong"}\n" +
                            "• WebDAV: ${if (settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)) settings.str("webdav_url") else "kosong"}\n" +
                            "• FTP/SFTP: ${if (settings.isProviderConnected(SettingsStore.PROVIDER_FTP)) "${settings.str("ftp_protocol", "SFTP")}://${settings.str("ftp_host")}" else "kosong"}\n" +
                            "• S3 / R2: ${if (settings.isProviderConnected(SettingsStore.PROVIDER_S3)) settings.str("s3_bucket") else "kosong"}\n" +
                            "• Dropbox: ${if (settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)) settings.str("dropbox_email", "AKTIF") else "kosong"}\n" +
                            "• Brankas Aman: ${safeEntries.size} item terlindungi • partisi terbuka=${unlockedSafe.size} • mode=${if (Graph.safeRegistry.usePerPartitionPin) "Per-Partisi" else "Master"} • format=${Graph.safeRegistry.portableFormat.label}",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Log Real-Time (${filtered.size})", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier.heightIn(min = 48.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f))
                                .pressable { copyText("Log Debug Nexora", buildExportText()) }.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.ContentCopy, "Salin log", tint = t.accent, modifier = Modifier.size(16.dp))
                                Text("Salin", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        Box(
                            Modifier.heightIn(min = 48.dp).clip(CircleShape).background(Color(0xFFEF4444).copy(alpha = 0.14f))
                                .pressable { DebugLogger.clear(); Toast.makeText(ctx, "Log debug dibersihkan", Toast.LENGTH_SHORT).show() }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.DeleteSweep, "Bersihkan log", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                                Text("Hapus", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
                PrimaryButton(
                    text = "Ekspor Laporan Debug (.txt)",
                    onClick = { exportLauncher.launch("nexora-debug-${System.currentTimeMillis()}.txt") },
                    tonal = true,
                    icon = Icons.Rounded.Download,
                    modifier = Modifier.testTag("debug_export_txt"),
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip("Semua", filter == null) { filter = null }
                    DebugCategory.entries.forEach { cat ->
                        FilterChip(cat.label, filter == cat) { filter = cat }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Text(
                        "Belum ada catatan diagnostik untuk filter ini.",
                        color = t.palette.muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        } else {
            items(filtered.take(200), key = { "${it.ts}_${it.category.name}_${it.message.hashCode()}" }) { entry ->
                DebugLogCard(entry, timeFmt)
            }
        }
    }
}

@Composable
private fun FingerprintRow(label: String, value: String, tag: String, onCopy: () -> Unit) {
    val t = Nx.tokens
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(t.palette.surface.copy(alpha = 0.45f))
            .pressable(onClick = onCopy)
            .testTag(tag)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            Text(value, color = t.palette.text, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ContentCopy, "Salin $label", tint = t.accent, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val t = Nx.tokens
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(if (selected) t.accent else t.palette.surface.copy(alpha = 0.65f))
            .pressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun DebugLogCard(entry: DebugLogEntry, timeFmt: SimpleDateFormat) {
    val t = Nx.tokens
    val badgeColor = when (entry.level) {
        "OK" -> Color(0xFF10B981)
        "WARN" -> Color(0xFFF59E0B)
        "ERROR" -> Color(0xFFEF4444)
        else -> t.accent
    }
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.clip(CircleShape).background(badgeColor.copy(alpha = 0.18f)).padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("${entry.category.label} • ${entry.level}", color = badgeColor, fontWeight = FontWeight.Bold, fontSize = 10.5.sp)
                }
                Text(timeFmt.format(Date(entry.ts)), color = t.palette.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
            Text(entry.message, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
            if (entry.detail.isNotBlank()) {
                Text(entry.detail, color = t.palette.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
