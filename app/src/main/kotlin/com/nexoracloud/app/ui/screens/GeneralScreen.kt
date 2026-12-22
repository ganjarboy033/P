package com.nexoracloud.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.ThumbCache
import com.nexoracloud.app.data.vault.PortableCryptoEngine
import com.nexoracloud.app.data.vault.PortableFormat
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.TurboDownloadCard
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.authenticate
import com.nexoracloud.app.util.humanSize
import java.io.File

private fun dirSize(f: File): Long = if (!f.exists()) 0L else if (f.isFile) f.length() else f.listFiles()?.sumOf { dirSize(it) } ?: 0L

@Composable
private fun Card(title: String, hint: String? = null, content: @Composable () -> Unit) {
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Nx.tokens.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                if (!hint.isNullOrBlank()) {
                    Text(hint, color = Nx.tokens.palette.muted, fontSize = 12.sp, lineHeight = 16.5.sp)
                }
            }
            content()
        }
    }
}

@Composable
private fun Toggle(label: String, hint: String, checked: Boolean, tag: String = "", onChange: (Boolean) -> Unit) {
    val t = Nx.tokens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold)
            Text(hint, color = t.palette.muted, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier,
        )
    }
}

/** kind: general | behavior | privacy | memory */
@Composable
fun GeneralScreen(kind: String, settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val title = when (kind) {
        "general" -> "Umum"
        "behavior" -> "Perilaku"
        "privacy" -> "Privasi & Keamanan"
        "memory" -> "Memori & Penyimpanan"
        else -> "Pengaturan"
    }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader(title, onBack)
        Column(
            Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding() + 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (kind) {
                "general" -> {
                    var prefix by remember { mutableStateOf(settings.str("upload_prefix", "Cadangan")) }
                    var dlLabel by remember { mutableStateOf(com.nexoracloud.app.util.DownloadStorageManager.currentLocationLabel(settings)) }
                    var askDl by remember { mutableStateOf(settings.askDownloadLocation) }
                    val pickDownloadTree = androidx.activity.compose.rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
                    ) { treeUri ->
                        if (treeUri != null) {
                            val label = com.nexoracloud.app.util.DownloadStorageManager.persistTreePermission(ctx, treeUri)
                            settings.setCustomDownloadTree(treeUri.toString(), label)
                            dlLabel = label
                            Toast.makeText(ctx, "Folder unduhan diatur ke $label", Toast.LENGTH_SHORT).show()
                        }
                    }

                    Card(
                        "Folder Unduhan Kustom (SD Card / USB OTG / Internal)",
                        "Keterangan: Pilih folder tempat hasil unduhan dari seluruh cloud disimpan, termasuk Kartu SD atau USB OTG melalui Storage Access Framework (SAF).",
                    ) {
                        Text("Lokasi saat ini: $dlLabel", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = "Pilih Folder (SD/OTG)",
                                onClick = { pickDownloadTree.launch(null) },
                                modifier = Modifier.weight(1.3f).testTag("general_pick_download_tree"),
                            )
                            if (settings.downloadTreeUri.isNotBlank()) {
                                PrimaryButton(
                                    text = "Reset Default",
                                    onClick = {
                                        settings.clearCustomDownloadTree()
                                        dlLabel = com.nexoracloud.app.util.DownloadStorageManager.currentLocationLabel(settings)
                                    },
                                    tonal = true,
                                    modifier = Modifier.weight(1f).testTag("general_reset_download_tree"),
                                )
                            }
                        }
                        Toggle(
                            label = "Selalu Tanya Lokasi Unduhan",
                            hint = "Tampilkan pilihan folder (Internal, SD Card, USB OTG) setiap kali mengunduh dari cloud",
                            checked = askDl,
                            tag = "general_ask_download_switch",
                        ) { enabled ->
                            askDl = enabled
                            settings.setAskDownloadLocation(enabled)
                        }
                    }

                    Card(
                        "Folder unggahan",
                        "Keterangan: Mengatur awalan folder otomatis saat foto atau video lokal dicadangkan ke Google Drive, GitHub, atau Telegram.",
                    ) {
                        Text("Foto yang diunggah dari galeri diletakkan di <awalan>/<nama album>.", color = t.palette.muted, fontSize = 12.5.sp)
                        GlassField(prefix, { prefix = it; settings.put("upload_prefix", it.trim().ifEmpty { "Cadangan" }) }, "Awalan folder")
                    }
                    Card(
                        "Tujuan Telegram",
                        "Keterangan: Channel/Chat aktif yang menerima berkas unggahan baru dari Nexora Cloud.",
                    ) {
                        Text(settings.cloudChatTitle, color = t.palette.text, fontWeight = FontWeight.SemiBold)
                        Text("Ubah di Pengaturan → Telegram & Channel.", color = t.palette.muted, fontSize = 12.sp)
                    }
                }

                "behavior" -> {
                    Card(
                        "Perilaku aplikasi",
                        "Keterangan: Mengatur perlindungan tambahan saat menghapus file maupun memindahkan media ke brankas Aman.",
                    ) {
                        var confirm by remember { mutableStateOf(settings.bool("confirm_delete", true)) }
                        var delOrig by remember { mutableStateOf(settings.bool("vault_delete_original")) }
                        Toggle(
                            "Konfirmasi sebelum hapus",
                            "Selalu tampilkan dialog/konfirmasi geser Slide-to-Delete agar file tidak terhapus tidak sengaja",
                            confirm,
                        ) { confirm = it; settings.put("confirm_delete", it) }
                        Toggle(
                            "Hapus asli setelah ke Aman",
                            "Minta izin menghapus foto/video asli di galeri publik setelah diamankan di partisi Aman Lokal",
                            delOrig,
                        ) { delOrig = it; settings.put("vault_delete_original", it) }
                    }

                    TurboDownloadCard(settings)

                    Card(
                        "Panel Kontrol Fitur (Switch ON/OFF)",
                        "Keterangan: Hidupkan atau matikan seluruh fitur latar belakang, jaringan, OAuth, optimasi baterai, pemantau RAM, dan animasi antarmuka secara independen.",
                    ) {
                        var bgAntiKill by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.BG_TRANSFER_ANTIKILL)) }
                        var notifControls by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.TRANSFER_NOTIF_CONTROLS)) }
                        var httpRetry by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.HTTP_AUTO_RETRY)) }
                        var oauthRefresh by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.OAUTH_AUTO_REFRESH)) }
                        var batteryBanner by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.BATTERY_BANNER_ENABLED)) }
                        var ramMonitor by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.DEBUG_RAM_MONITOR_ENABLED)) }
                        var ramHud by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.DEBUG_RAM_HUD)) }
                        var floatingDebug by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.FLOATING_DEBUG_BUTTON)) }
                        var smoothGlass by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.SMOOTH_GLASS_ANIMATIONS)) }
                        var smartAi by remember { mutableStateOf(settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.SMART_GALLERY_AI_INDEXING)) }

                        Toggle(
                            "Transfer Latar Belakang Anti-Kill",
                            "Foreground Service + WakeLock + antrean disk + WorkManager agar tetap jalan saat layar mati atau swipe Recent Apps",
                            bgAntiKill,
                            tag = "behavior_switch_bg_antikill",
                        ) {
                            bgAntiKill = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.BG_TRANSFER_ANTIKILL, it)
                        }
                        Toggle(
                            "Notifikasi Progres & Kontrol Jeda/Batal",
                            "Tampilkan persentase, kecepatan transfer, serta tombol Jeda, Lanjutkan, dan Batal di notifikasi sistem",
                            notifControls,
                            tag = "behavior_switch_notif_controls",
                        ) {
                            notifControls = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.TRANSFER_NOTIF_CONTROLS, it)
                        }
                        Toggle(
                            "Auto-Retry 3x Jaringan",
                            "Coba ulang otomatis dengan jeda bertingkat jika koneksi terputus atau server mengembalikan HTTP 429/5xx",
                            httpRetry,
                            tag = "behavior_switch_http_retry",
                        ) {
                            httpRetry = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.HTTP_AUTO_RETRY, it)
                        }
                        Toggle(
                            "Auto-Refresh Token Google OAuth",
                            "Segarkan Access Token Google otomatis sebelum kedaluwarsa atau ketika terjadi HTTP 401",
                            oauthRefresh,
                            tag = "behavior_switch_oauth_refresh",
                        ) {
                            oauthRefresh = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.OAUTH_AUTO_REFRESH, it)
                        }
                        Toggle(
                            "Banner Optimasi Baterai & MIUI/HyperOS",
                            "Tampilkan status pembatasan baterai & tombol Autostart MIUI/HyperOS di Transfer dan Pengaturan",
                            batteryBanner,
                            tag = "behavior_switch_battery_banner",
                        ) {
                            batteryBanner = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.BATTERY_BANNER_ENABLED, it)
                        }
                        Toggle(
                            "Debug Monitor Memori RAM Real-Time",
                            "Aktifkan pembacaan langsung RAM sistem, App PSS, Native Heap, dan JVM Heap di Debug Center",
                            ramMonitor,
                            tag = "behavior_switch_ram_monitor",
                        ) {
                            ramMonitor = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.DEBUG_RAM_MONITOR_ENABLED, it)
                        }
                        Toggle(
                            "Mini HUD RAM Melayang",
                            "Tampilkan kapsul pemakaian RAM real-time di sudut atas layar saat menjelajahi galeri",
                            ramHud,
                            tag = "behavior_switch_ram_hud",
                        ) {
                            ramHud = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.DEBUG_RAM_HUD, it)
                        }
                        Toggle(
                            "Tombol Debug Melayang (Draggable)",
                            "Tampilkan tombol akses cepat Debug Center yang dapat digeser bebas di layar",
                            floatingDebug,
                            tag = "behavior_switch_floating_debug",
                        ) {
                            floatingDebug = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.FLOATING_DEBUG_BUTTON, it)
                        }
                        Toggle(
                            "Animasi Kartu & Efek Glass Halus",
                            "Aktifkan animasi spring progres transfer dan kilau bingkai emas kartu developer GANDZAR",
                            smoothGlass,
                            tag = "behavior_switch_smooth_glass",
                        ) {
                            smoothGlass = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.SMOOTH_GLASS_ANIMATIONS, it)
                        }
                        Toggle(
                            "Galeri Pintar AI Lokal (ML Kit)",
                            "Indeksasi otomatis objek bilingual (ID/EN), klaster wajah, dan kota GPS secara offline di latar belakang",
                            smartAi,
                            tag = "behavior_switch_smart_ai",
                        ) {
                            smartAi = it
                            settings.setFeatureEnabled(com.nexoracloud.app.data.FeatureSwitches.SMART_GALLERY_AI_INDEXING, it)
                            com.nexoracloud.app.data.index.SmartGalleryIndexer.schedule(ctx, settings, immediate = it)
                        }
                    }
                }

                "privacy" -> {
                    val safeEntries by Graph.safeRegistry.entries.collectAsState()
                    var lock by remember { mutableStateOf(settings.bool("app_lock")) }
                    var perPartition by remember { mutableStateOf(Graph.safeRegistry.usePerPartitionPin) }
                    var bioSafe by remember { mutableStateOf(Graph.safeRegistry.biometricUnlockEnabled) }
                    var format by remember { mutableStateOf(Graph.safeRegistry.portableFormat) }

                    Card(
                        "Kunci aplikasi",
                        "Keterangan: Mengunci seluruh layar aplikasi dengan biometrik atau kunci layar Android setiap kali app dibuka kembali.",
                    ) {
                        Toggle("Kunci saat dibuka", "Minta sidik jari / wajah / kunci layar setiap membuka atau kembali ke aplikasi", lock) { want ->
                            if (!want) { lock = false; settings.put("app_lock", false) }
                            else (ctx as? FragmentActivity)?.let { act ->
                                authenticate(act, "Aktifkan kunci aplikasi") { ok, err ->
                                    if (ok) { lock = true; settings.put("app_lock", true) } else Toast.makeText(ctx, err ?: "Dibatalkan", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }

                    Card(
                        "Keamanan Brankas Aman Multi-Partisi",
                        "Keterangan: Default memakai 1 Master PIN/Password untuk seluruh partisi (Lokal, Drive, GitHub, Telegram, WebDAV, FTP/SFTP, S3, Dropbox). Aktifkan opsi di bawah jika ingin memisahkan sandi per partisi.",
                    ) {
                        Toggle(
                            "Gunakan Sandi Berbeda per Partisi",
                            "Atur PIN/sandi terpisah khusus untuk masing-masing sumber di halaman Aman",
                            perPartition,
                            tag = "privacy_per_partition_switch",
                        ) { enabled ->
                            perPartition = enabled
                            Graph.safeRegistry.usePerPartitionPin = enabled
                            Graph.safeRegistry.lock(null)
                        }
                        Toggle(
                            "Buka Brankas dengan Biometrik",
                            "Izinkan membuka partisi Aman dengan sidik jari/wajah (setelah sandi dibuat)",
                            bioSafe,
                            tag = "privacy_biometric_safe_switch",
                        ) { enabled ->
                            bioSafe = enabled
                            Graph.safeRegistry.biometricUnlockEnabled = enabled
                        }
                    }

                    Card(
                        "Format Enkripsi Portabel (Aman Lokal)",
                        "Keterangan: Pilih metode enkripsi ringan untuk file lokal agar super cepat pada video besar sekaligus mudah didekripsi di PC, MT Manager, atau skrip Python tanpa bergantung pada aplikasi.",
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PortableFormat.entries.forEach { pf ->
                                val sel = format == pf
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (sel) t.accent else t.accent.copy(alpha = 0.14f))
                                        .pressable {
                                            format = pf
                                            Graph.safeRegistry.portableFormat = pf
                                        }
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        if (pf == PortableFormat.NXENC_XOR) "XOR (.nxenc)" else "ZIP Store (.zip)",
                                        color = if (sel) Color.White else t.accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                    )
                                }
                            }
                        }
                        Text(format.hint, color = t.palette.muted, fontSize = 12.sp)
                        PrimaryButton(
                            text = "Salin Skrip Dekripsi Python (.nxenc)",
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Nexora Python Decrypt", PortableCryptoEngine.pythonDecryptSnippet()))
                                Toast.makeText(ctx, "Skrip dekripsi Python 3 disalin", Toast.LENGTH_SHORT).show()
                            },
                            tonal = true,
                            icon = Icons.Rounded.Code,
                        )
                    }

                    Card(
                        "Isolasi Cloud Tanpa Unduh Ulang",
                        "Keterangan: Media dari Google Drive, GitHub, Telegram, WebDAV, FTP/SFTP, S3, dan Dropbox yang dipindah ke Aman tetap utuh di server cloud, namun ID-nya disembunyikan total dari Foto, Video, Album, dan Pencarian melalui Safe Registry lokal terenkripsi.",
                    ) {
                        Text(
                            "• Terproteksi di Safe Registry saat ini: ${safeEntries.size} item.\n• Database TDLib tetap dienkripsi dengan kunci acak per-instalasi.",
                            color = t.palette.muted,
                            fontSize = 12.5.sp,
                        )
                    }
                }

                "memory" -> {
                    var tick by remember { mutableLongStateOf(0L) }
                    val cache = remember(tick) { dirSize(ctx.cacheDir) }
                    val td = remember(tick) { dirSize(File(ctx.filesDir, "tdlib")) }
                    val safeLocal = remember(tick) { dirSize(File(ctx.filesDir, "safe_local")) }
                    val offline = remember(tick) { dirSize(File(ctx.filesDir, "cloud_offline_cache")) }
                    val vault = remember(tick) { dirSize(File(ctx.filesDir, "vault")) }
                    Card(
                        "Pemakaian penyimpanan app",
                        "Keterangan: Membersihkan cache sementara tidak menghapus media cloud maupun file terenkripsi di brankas Aman.",
                    ) {
                        Text(
                            "• Cache sementara & pratinjau: ${humanSize(cache)}\n" +
                                "• Cache offline cloud: ${humanSize(offline)}\n" +
                                "• Data TDLib (sesi + berkas): ${humanSize(td)}\n" +
                                "• Brankas Aman Lokal: ${humanSize(safeLocal + vault)}",
                            color = t.palette.text,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                        )
                        PrimaryButton("Bersihkan cache & thumbnail", {
                            ThumbCache.clear()
                            com.nexoracloud.app.util.ImageQualityManager.clearCache()
                            Graph.vault.clearCache()
                            ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                            tick++
                            Toast.makeText(ctx, "Cache dibersihkan", Toast.LENGTH_SHORT).show()
                        }, tonal = true)
                    }
                }
            }
        }
    }
}
