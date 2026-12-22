package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.theme.Nx

@Composable
fun TurboDownloadCard(settings: SettingsStore, modifier: Modifier = Modifier) {
    val t = Nx.tokens
    var enabled by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_ENABLED, true)) }
    var connections by remember { mutableIntStateOf(settings.int(SettingsStore.KEY_TURBO_CONNECTIONS, 6)) }
    var bufferKb by remember { mutableIntStateOf(settings.int(SettingsStore.KEY_TURBO_BUFFER_KB, 256)) }
    var minSizeKb by remember { mutableIntStateOf(settings.int(SettingsStore.KEY_TURBO_MIN_SIZE_KB, 2048)) }

    var fastSmallBatch by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_FAST_SMALL_BATCH, true)) }
    var singlePassProbe by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_SINGLE_PASS_PROBE, true)) }
    var workStealing by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_WORK_STEALING, true)) }
    var resumeNxpart by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_RESUME_NXPART, true)) }
    var autoFallback by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_AUTO_FALLBACK_429, true)) }
    var verifyIntegrity by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_VERIFY_INTEGRITY, true)) }
    var preflightStatfs by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_PREFLIGHT_STATFS, true)) }
    var wifiOnly by remember { mutableStateOf(settings.bool(SettingsStore.KEY_TURBO_WIFI_ONLY, false)) }

    GlassSurface(modifier.fillMaxWidth().testTag("turbo_download_card"), shape = RoundedCornerShape(24.dp), strong = true) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Bolt, "Mode Download Turbo", tint = t.accent, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Mode Download Turbo & Streaming (Anti-Batas RAM)", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text("Dual-Lane: cepat untuk file kecil & paralel ala IDM untuk file besar", color = t.palette.muted, fontSize = 11.5.sp)
                }
            }

            // Checkbox utama persis sesuai spesifikasi
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(t.accent.copy(alpha = if (enabled) 0.12f else 0.04f))
                    .pressable {
                        enabled = !enabled
                        settings.put(SettingsStore.KEY_TURBO_ENABLED, enabled)
                    }
                    .padding(end = 8.dp)
                    .testTag("turbo_checkbox_enabled"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        settings.put(SettingsStore.KEY_TURBO_ENABLED, it)
                    },
                )
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text("Aktifkan Download Turbo Paralel (Zero-RAM Buffer)", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "Gunakan multi-koneksi HTTP Range otomatis untuk berkas besar (>= ${if (minSizeKb >= 1024) "${minSizeKb / 1024} MB" else "$minSizeKb KB"}) dan fallback aman ke streaming 1 jalur jika server tidak mendukung Range.",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                    )
                }
            }

            TurboChipSelector(
                label = "Jumlah Koneksi Paralel (File Besar & Batch File Kecil)",
                options = listOf(2 to "2x", 4 to "4x", 6 to "6x", 8 to "8x"),
                selected = connections,
                tagPrefix = "turbo_conn_",
                onSelect = {
                    connections = it
                    settings.put(SettingsStore.KEY_TURBO_CONNECTIONS, it)
                },
            )

            TurboChipSelector(
                label = "Ukuran Buffer Streaming Disk (Hampir 0 MB RAM)",
                options = listOf(64 to "64 KB", 128 to "128 KB", 256 to "256 KB", 512 to "512 KB"),
                selected = bufferKb,
                tagPrefix = "turbo_buf_",
                onSelect = {
                    bufferKb = it
                    settings.put(SettingsStore.KEY_TURBO_BUFFER_KB, it)
                },
            )

            TurboChipSelector(
                label = "Ambang Batas File Paralel Range",
                options = listOf(512 to "512 KB", 1024 to "1 MB", 2048 to "2 MB", 5120 to "5 MB", 10240 to "10 MB", 14336 to "14 MB"),
                selected = minSizeKb,
                tagPrefix = "turbo_min_",
                onSelect = {
                    minSizeKb = it
                    settings.put(SettingsStore.KEY_TURBO_MIN_SIZE_KB, it)
                },
            )

            TurboCheckRow(
                label = "Akselerasi File Kecil (Fast Batch + HTTP/2 Keep-Alive)",
                hint = "Unduh banyak file kecil paralel melalui koneksi hangat tanpa extra HEAD probe",
                checked = fastSmallBatch,
                tag = "turbo_chk_small_batch",
            ) {
                fastSmallBatch = it
                settings.put(SettingsStore.KEY_TURBO_FAST_SMALL_BATCH, it)
            }
            TurboCheckRow(
                label = "Single-Pass Range Probe",
                hint = "Langsung tarik potongan pertama tanpa round-trip HEAD terpisah",
                checked = singlePassProbe,
                tag = "turbo_chk_single_probe",
            ) {
                singlePassProbe = it
                settings.put(SettingsStore.KEY_TURBO_SINGLE_PASS_PROBE, it)
            }
            TurboCheckRow(
                label = "Cek Sisa Ruang Disk Sebelum Unduh (StatFs)",
                hint = "Cegah kegagalan di tengah unduhan berkas besar",
                checked = preflightStatfs,
                tag = "turbo_chk_statfs",
            ) {
                preflightStatfs = it
                settings.put(SettingsStore.KEY_TURBO_PREFLIGHT_STATFS, it)
            }

            TurboSwitchRow(
                label = "Work-Stealing Dinamis (ala IDM)",
                hint = "Koneksi yang selesai lebih dulu membantu membelah sisa segmen paling lambat",
                checked = workStealing,
                tag = "turbo_sw_work_steal",
            ) {
                workStealing = it
                settings.put(SettingsStore.KEY_TURBO_WORK_STEALING, it)
            }
            TurboSwitchRow(
                label = "Resume Anti-Putus (.nxpart di Disk)",
                hint = "Simpan peta segmen agar unduhan lanjut dari byte terakhir bila terputus",
                checked = resumeNxpart,
                tag = "turbo_sw_nxpart",
            ) {
                resumeNxpart = it
                settings.put(SettingsStore.KEY_TURBO_RESUME_NXPART, it)
            }
            TurboSwitchRow(
                label = "Auto-Fallback & Backoff Anti-429",
                hint = "Turun otomatis ke streaming 1 jalur jika server menolak multi-koneksi",
                checked = autoFallback,
                tag = "turbo_sw_fallback",
            ) {
                autoFallback = it
                settings.put(SettingsStore.KEY_TURBO_AUTO_FALLBACK_429, it)
            }
            TurboSwitchRow(
                label = "Verifikasi Integritas (Ukuran & ETag)",
                hint = "Pastikan berkas utuh sebelum dipindahkan ke Internal / SD Card / USB OTG",
                checked = verifyIntegrity,
                tag = "turbo_sw_verify",
            ) {
                verifyIntegrity = it
                settings.put(SettingsStore.KEY_TURBO_VERIFY_INTEGRITY, it)
            }
            TurboSwitchRow(
                label = "Turbo Khusus Wi-Fi",
                hint = "Batasi ke 2x koneksi saat menggunakan data seluler agar kuota & baterai hemat",
                checked = wifiOnly,
                tag = "turbo_sw_wifi_only",
            ) {
                wifiOnly = it
                settings.put(SettingsStore.KEY_TURBO_WIFI_ONLY, it)
            }
        }
    }
}

@Composable
private fun TurboChipSelector(
    label: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    tagPrefix: String,
    onSelect: (Int) -> Unit,
) {
    val t = Nx.tokens
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (value, text) ->
                val active = value == selected
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(if (active) t.accent else t.palette.surface.copy(alpha = 0.5f))
                        .border(1.dp, if (active) t.accent else t.palette.muted.copy(alpha = 0.25f), CircleShape)
                        .pressable { onSelect(value) }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("$tagPrefix$value"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (active) "$text (aktif)" else text,
                        color = if (active) Color.White else t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TurboCheckRow(label: String, hint: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val t = Nx.tokens
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable { onChange(!checked) }.testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(hint, color = t.palette.muted, fontSize = 11.sp, lineHeight = 14.5.sp)
        }
    }
}

@Composable
private fun TurboSwitchRow(label: String, hint: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val t = Nx.tokens
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(hint, color = t.palette.muted, fontSize = 11.sp, lineHeight = 14.5.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}
