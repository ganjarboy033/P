package com.nexoracloud.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.transfer.ArchiveGroupCandidate
import com.nexoracloud.app.transfer.ArchiveMergeExtractResult
import com.nexoracloud.app.transfer.SmartArchiveManager
import com.nexoracloud.app.transfer.Transfer
import com.nexoracloud.app.transfer.TransferStatus
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.TurboDownloadCard
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.BatteryOptimizationHelper
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.launch

@Composable
fun TransfersScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val list by Graph.transfers.transfers.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    var antiKill by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL)) }
    var notifControls by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.TRANSFER_NOTIF_CONTROLS)) }
    var showBatteryBanner by remember { mutableStateOf(settings.featureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED)) }
    val smoothAnim = settings.featureEnabled(FeatureSwitches.SMOOTH_GLASS_ANIMATIONS)
    var showSwitchPanel by remember { mutableStateOf(false) }

    var batteryIgnored by remember { mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)) }
    val isMiui = remember { BatteryOptimizationHelper.isMiuiOrHyperOs(ctx) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                batteryIgnored = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val scope = rememberCoroutineScope()
    var archiveGroups by remember { mutableStateOf<List<ArchiveGroupCandidate>>(emptyList()) }
    var scanningArchives by remember { mutableStateOf(false) }
    var workingArchiveId by remember { mutableStateOf<String?>(null) }
    var archiveProgressText by remember { mutableStateOf("") }
    var archiveProgressVal by remember { mutableFloatStateOf(0f) }
    var lastArchiveResult by remember { mutableStateOf<ArchiveMergeExtractResult?>(null) }

    fun refreshArchives() {
        scope.launch {
            scanningArchives = true
            archiveGroups = runCatching { SmartArchiveManager.scanDownloadArchives(ctx) }.getOrDefault(emptyList())
            scanningArchives = false
        }
    }

    LaunchedEffect(list.count { it.status == TransferStatus.DONE }) {
        refreshArchives()
    }

    val hasRunning = list.any { it.runningOrQueued }
    val hasPaused = list.any { it.status == TransferStatus.PAUSED }
    val hasFinished = list.any { !it.active }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ScreenHeader("Transfer & Antrean", onBack) }
            Box(
                Modifier
                    .padding(end = 6.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .pressable { showSwitchPanel = !showSwitchPanel }
                    .testTag("transfers_toggle_panel_btn"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Tune, "Sakelar transfer", tint = if (showSwitchPanel) t.accent else t.palette.text)
            }
            if (hasFinished) {
                Box(
                    Modifier
                        .padding(end = 10.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable { Graph.transfers.clearFinished() }
                        .testTag("transfers_clear_finished"),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.DeleteSweep, "Bersihkan selesai", tint = t.palette.text) }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding() + 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                AnimatedVisibility(visible = showSwitchPanel) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TurboDownloadCard(settings)
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Kontrol Sakelar Transfer", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                TransferSwitchRow(
                                    label = "Transfer Latar Belakang Anti-Kill",
                                    hint = "Foreground Service, WakeLock, antrean disk & pemulihan WorkManager saat swipe Recent Apps",
                                    checked = antiKill,
                                    tag = "switch_bg_antikill",
                                ) {
                                    antiKill = it
                                    settings.setFeatureEnabled(FeatureSwitches.BG_TRANSFER_ANTIKILL, it)
                                }
                                TransferSwitchRow(
                                    label = "Notifikasi Progres & Jeda/Batal",
                                    hint = "Tampilkan kecepatan langsung serta tombol Jeda, Lanjutkan, dan Batal di notifikasi",
                                    checked = notifControls,
                                    tag = "switch_notif_controls",
                                ) {
                                    notifControls = it
                                    settings.setFeatureEnabled(FeatureSwitches.TRANSFER_NOTIF_CONTROLS, it)
                                }
                                TransferSwitchRow(
                                    label = "Banner Optimasi Baterai & MIUI",
                                    hint = "Tampilkan pengingat pengecualian baterai & Autostart MIUI/HyperOS",
                                    checked = showBatteryBanner,
                                    tag = "switch_battery_banner",
                                ) {
                                    showBatteryBanner = it
                                    settings.setFeatureEnabled(FeatureSwitches.BATTERY_BANNER_ENABLED, it)
                                }
                            }
                        }
                    }
                }
            }

            if (showBatteryBanner) {
                item {
                    val accentColor = if (batteryIgnored) Color(0xFF10B981) else Color(0xFFF59E0B)
                    GlassSurface(
                        Modifier
                            .fillMaxWidth()
                            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                            .testTag("transfers_battery_banner"),
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                        if (batteryIgnored) "Baterai Tidak Dibatasi (Anti-Kill Siap)"
                                        else "Izinkan Latar Belakang & Abaikan Optimasi Baterai",
                                        color = t.palette.text,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 14.sp,
                                    )
                                    Text(
                                        if (batteryIgnored) "Unggahan & unduhan tetap berjalan saat layar mati atau aplikasi disapu."
                                        else "Agar unggah/unduh besar tidak diputus sistem saat layar mati atau swipe Recent Apps.",
                                        color = t.palette.muted,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!batteryIgnored) {
                                    PrimaryButton(
                                        text = "Abaikan Baterai",
                                        onClick = {
                                            if (!BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(ctx)) {
                                                Toast.makeText(ctx, "Buka Setelan Aplikasi untuk menonaktifkan pembatasan baterai", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f).testTag("transfers_ignore_battery_btn"),
                                    )
                                }
                                if (isMiui || !batteryIgnored) {
                                    PrimaryButton(
                                        text = if (isMiui) "Autostart MIUI/HyperOS" else "Setelan Aplikasi",
                                        onClick = {
                                            if (!BatteryOptimizationHelper.openMiuiAutostartSettings(ctx)) {
                                                Toast.makeText(ctx, "Tidak dapat membuka menu Autostart", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        tonal = true,
                                        modifier = Modifier.weight(1f).testTag("transfers_miui_autostart_btn"),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (list.any { it.active }) {
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (hasRunning) {
                            ActionPill("Jeda Semua", Icons.Rounded.Pause, t.accent, "transfers_pause_all") {
                                Graph.transfers.pauseAll()
                            }
                        }
                        if (hasPaused) {
                            ActionPill("Lanjutkan Semua", Icons.Rounded.PlayArrow, Color(0xFF10B981), "transfers_resume_all") {
                                Graph.transfers.resumeAll()
                            }
                        }
                        ActionPill("Batalkan Semua", Icons.Rounded.Cancel, Color(0xFFEF4444), "transfers_cancel_all") {
                            Graph.transfers.cancelAll()
                        }
                    }
                }
            }

            // Smart Archive Manager: Gabung & Ekstrak Arsip Terpecah (.001, .zip.001, .zip.mp4, dll)
            item {
                GlassSurface(
                    Modifier.fillMaxWidth().testTag("transfers_smart_archive_card"),
                    shape = RoundedCornerShape(22.dp),
                    strong = true,
                ) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.FolderZip, null, tint = t.accent)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Pengelola Arsip Pintar (Gabung & Ekstrak)",
                                    color = t.palette.text,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.5.sp,
                                )
                                Text(
                                    if (archiveGroups.isEmpty()) "Deteksi otomatis berkas split .001, .zip.001.mp4, .7z.001, dan .zip di Download/Nexora Cloud"
                                    else "${archiveGroups.size} paket arsip siap digabung/ekstrak otomatis",
                                    color = t.palette.muted,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.5.sp,
                                )
                            }
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .pressable(enabled = !scanningArchives) { refreshArchives() }
                                    .testTag("smart_archive_rescan"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Refresh, "Pindai ulang arsip", tint = t.accent)
                            }
                        }

                        lastArchiveResult?.let { res ->
                            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                                Row(
                                    Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Rounded.Unarchive, null, tint = Color(0xFF10B981))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            if (res.isZipExtracted) "${res.archiveName} diekstrak (${res.extractedFileCount} berkas)"
                                            else "${res.archiveName} digabung",
                                            color = t.palette.text,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp,
                                        )
                                        Text(
                                            "Disimpan ke ${res.extractedFolderLabel}",
                                            color = t.palette.muted,
                                            fontSize = 11.sp,
                                        )
                                    }
                                    if (res.needsExternalApp) {
                                        PrimaryButton(
                                            text = "Buka .${res.ext}",
                                            onClick = {
                                                runCatching {
                                                    ctx.startActivity(
                                                        Intent(Intent.ACTION_VIEW)
                                                            .setDataAndType(Uri.parse(res.mergedUri), mimeFromName(res.archiveName))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                                    )
                                                }.onFailure {
                                                    Toast.makeText(ctx, "Gunakan ZArchiver / File Manager untuk membuka .${res.ext}", Toast.LENGTH_LONG).show()
                                                }
                                            },
                                            modifier = Modifier.testTag("smart_archive_open_ext"),
                                        )
                                    }
                                }
                            }
                        }

                        archiveGroups.forEach { grp ->
                            val isBusy = workingArchiveId == grp.id
                            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "${grp.baseName}.${grp.detectedExt}",
                                                color = t.palette.text,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                if (grp.isSplit) "${grp.parts.size} bagian terpecah • Total ${humanSize(grp.totalBytes)}"
                                                else "Arsip tunggal • ${humanSize(grp.totalBytes)}",
                                                color = t.palette.muted,
                                                fontSize = 11.5.sp,
                                            )
                                        }
                                        PrimaryButton(
                                            text = when {
                                                isBusy -> "Memproses…"
                                                grp.isSplit && grp.detectedExt == "zip" -> "Gabung & Ekstrak"
                                                grp.isSplit -> "Gabung .${grp.detectedExt}"
                                                else -> "Ekstrak"
                                            },
                                            enabled = workingArchiveId == null,
                                            loading = isBusy,
                                            onClick = {
                                                workingArchiveId = grp.id
                                                archiveProgressVal = 0f
                                                archiveProgressText = "Memulai…"
                                                scope.launch {
                                                    runCatching {
                                                        SmartArchiveManager.mergeAndExtract(ctx, grp) { msg, frac ->
                                                            archiveProgressText = msg
                                                            archiveProgressVal = frac
                                                        }
                                                    }.onSuccess { res ->
                                                        lastArchiveResult = res
                                                        Graph.log.ok("Arsip ${res.archiveName} diproses ke ${res.extractedFolderLabel}")
                                                        Toast.makeText(
                                                            ctx,
                                                            if (res.isZipExtracted) "Berhasil diekstrak (${res.extractedFileCount} berkas)"
                                                            else "Berhasil digabung ke Downloads",
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                        refreshArchives()
                                                    }.onFailure { e ->
                                                        Toast.makeText(ctx, e.message ?: "Gagal memproses arsip", Toast.LENGTH_LONG).show()
                                                    }
                                                    workingArchiveId = null
                                                }
                                            },
                                            modifier = Modifier.testTag("smart_archive_action_${grp.baseName}"),
                                        )
                                    }
                                    if (isBusy) {
                                        LinearProgressIndicator(
                                            progress = { archiveProgressVal.coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth(),
                                            color = t.accent,
                                            trackColor = t.accent.copy(alpha = 0.16f),
                                        )
                                        Text(archiveProgressText, color = t.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (list.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.Upload,
                        "Belum ada transfer",
                        "Unggahan, unduhan, dan pindah lintas-cloud akan tampil di sini dan tetap berjalan di latar belakang.",
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    )
                }
            } else {
                itemsIndexed(list.asReversed(), key = { _, tr -> tr.id }) { i, tr ->
                    TransferRow(tr, i, smoothAnim) { uri, mime ->
                        runCatching {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(Uri.parse(uri), mime.ifEmpty { "*/*" })
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                            )
                        }.onFailure {
                            Toast.makeText(ctx, "Tidak ada aplikasi untuk membuka berkas ini", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferSwitchRow(label: String, hint: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val t = Nx.tokens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(hint, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.5.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .pressable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, label, tint = color, modifier = Modifier.size(18.dp))
        Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
    }
}

@Composable
private fun TransferRow(tr: Transfer, index: Int, smoothAnim: Boolean, onOpen: (String, String) -> Unit) {
    val t = Nx.tokens
    val frac by animateFloatAsState(
        targetValue = tr.fraction,
        animationSpec = if (smoothAnim) spring() else androidx.compose.animation.core.snap(),
        label = "frac",
    )
    val speedLabel = if (tr.speedBps > 0L) "  •  ${humanSize(tr.speedBps)}/s" else ""
    val etaLabel = if (tr.status == TransferStatus.RUNNING && tr.speedBps > 0L && tr.total > tr.done) {
        val sec = ((tr.total - tr.done) / tr.speedBps).coerceAtLeast(1L)
        if (sec >= 60L) "  •  ETA ${sec / 60}m ${sec % 60}d" else "  •  ETA ${sec}d"
    } else ""
    val statusText = when (tr.status) {
        TransferStatus.QUEUED -> "Menunggu antrean"
        TransferStatus.RUNNING -> "${humanSize(tr.done)} / ${humanSize(tr.total)}  •  ${(tr.fraction * 100).toInt()}%$speedLabel$etaLabel"
        TransferStatus.PAUSED -> "Dijeda • ${humanSize(tr.done)} / ${humanSize(tr.total)}"
        TransferStatus.DONE -> "Selesai • ${humanSize(tr.total)}"
        TransferStatus.FAILED -> tr.error ?: "Gagal"
        TransferStatus.CANCELED -> "Dibatalkan"
    }
    val modeColor = when {
        tr.modeLabel.startsWith("Turbo") -> Color(0xFF10B981)
        tr.modeLabel.startsWith("Batch") -> Color(0xFF3B82F6)
        else -> t.accent
    }
    GlassSurface(Modifier.fillMaxWidth().staggerIn(index), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(t.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(if (tr.upload) Icons.Rounded.Upload else Icons.Rounded.Download, null, tint = t.accent) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            tr.name,
                            color = t.palette.text,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (tr.modeLabel.isNotBlank()) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(modeColor.copy(alpha = 0.15f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(tr.modeLabel, color = modeColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text(
                        statusText,
                        color = when (tr.status) {
                            TransferStatus.FAILED -> Color(0xFFDC2626)
                            TransferStatus.PAUSED -> Color(0xFFF59E0B)
                            else -> t.palette.muted
                        },
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when (tr.status) {
                    TransferStatus.RUNNING, TransferStatus.QUEUED -> {
                        IconAction(Icons.Rounded.Pause, "Jeda", "transfer_pause_${tr.id}") { Graph.transfers.pause(tr.id) }
                        IconAction(Icons.Rounded.Cancel, "Batal", "transfer_cancel_${tr.id}") { Graph.transfers.cancel(tr.id) }
                    }
                    TransferStatus.PAUSED -> {
                        IconAction(Icons.Rounded.PlayArrow, "Lanjutkan", "transfer_resume_${tr.id}") { Graph.transfers.resume(tr.id) }
                        IconAction(Icons.Rounded.Cancel, "Batal", "transfer_cancel_${tr.id}") { Graph.transfers.cancel(tr.id) }
                    }
                    TransferStatus.FAILED, TransferStatus.CANCELED -> {
                        IconAction(Icons.Rounded.Replay, "Ulangi", "transfer_retry_${tr.id}") { Graph.transfers.retry(tr.id) }
                    }
                    TransferStatus.DONE -> {
                        if (!tr.upload && tr.savedUri != null) {
                            IconAction(Icons.AutoMirrored.Rounded.OpenInNew, "Buka", "transfer_open_${tr.id}") {
                                onOpen(tr.savedUri, tr.mime)
                            }
                        }
                    }
                }
            }
            if (tr.active) {
                val trackColor = t.accent.copy(alpha = 0.16f)
                val barColor = if (tr.status == TransferStatus.PAUSED) Color(0xFFF59E0B) else t.accent
                if ((tr.status == TransferStatus.RUNNING || tr.status == TransferStatus.PAUSED) && tr.total > 0) {
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(), color = barColor, trackColor = trackColor)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = barColor, trackColor = trackColor)
                }
                if (tr.segmentFracs.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        tr.segmentFracs.forEach { sf ->
                            val clamped = sf.coerceIn(0f, 1f)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(modeColor.copy(alpha = 0.16f)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(clamped)
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(modeColor),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    tag: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).pressable(onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = Nx.tokens.accent)
    }
}
