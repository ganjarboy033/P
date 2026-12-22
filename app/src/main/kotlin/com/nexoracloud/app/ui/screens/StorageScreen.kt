package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Switch
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.ThumbCache
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.data.sync.CrossCloudSyncEngine
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.categoryOf
import com.nexoracloud.app.util.humanSize
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val CatColors = mapOf(
    "Foto" to Color(0xFF4F6BED),
    "Video" to Color(0xFFEA580C),
    "Audio" to Color(0xFF059669),
    "Dokumen" to Color(0xFFDB2777),
    "Arsip" to Color(0xFF7C3AED),
    "Lainnya" to Color(0xFF94A3B8),
)

private fun dirBytes(f: File): Long =
    if (!f.exists()) 0L else if (f.isFile) f.length() else f.listFiles()?.sumOf { dirBytes(it) } ?: 0L

@Composable
fun StorageScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenSyncScan: () -> Unit = {},
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val trashed by Graph.trash.items.collectAsState()
    var localMedia by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var cacheTick by remember { mutableLongStateOf(0L) }
    val volumes = remember(cacheTick) { com.nexoracloud.app.util.DownloadStorageManager.detectStorageVolumes(ctx) }
    var downloadLabel by remember { mutableStateOf(com.nexoracloud.app.util.DownloadStorageManager.currentLocationLabel(settings)) }
    var askLocation by remember { mutableStateOf(settings.askDownloadLocation) }
    val pickTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val lbl = com.nexoracloud.app.util.DownloadStorageManager.persistTreePermission(ctx, uri)
            settings.setCustomDownloadTree(uri.toString(), lbl)
            downloadLabel = lbl
            Toast.makeText(ctx, "Tujuan unduhan diatur ke $lbl", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        CrossCloudSyncEngine.triggerMissingCloudLoads(settings)
        if (hasMediaAccess(ctx)) {
            runCatching { MediaRepository.load(ctx) }.onSuccess { localMedia = it }
        }
    }

    val cloudStates = GallerySource.entries
        .filter { it != GallerySource.LOCAL }
        .associateWith { CloudGalleryStore.stateOf(it) }

    val allCloudItems = cloudStates.values.flatMap { it.items }
    val cloudTotalBytes = allCloudItems.sumOf { it.sizeBytes }
    val localBytes = remember(localMedia) { localMedia.sumOf { it.size } }

    // Kategori gabungan (menghormati Magic Bytes Arsip seperti .zip.mp4!)
    val combinedByCategory = remember(localMedia, allCloudItems) {
        val map = LinkedHashMap<String, Long>()
        localMedia.forEach { m ->
            val magic = MagicBytesInspector.getCachedLocal(m.id, m.size) ?: MagicBytesInspector.quickFilenameCheck(m.name)
            val cat = categoryOf(m.mime, m.name, magic)
            map[cat] = (map[cat] ?: 0L) + m.size
        }
        allCloudItems.forEach { c ->
            val cat = categoryOf(c.mime, c.name, c.magic)
            map[cat] = (map[cat] ?: 0L) + c.sizeBytes
        }
        map
    }
    val grandTotal = combinedByCategory.values.sum()

    // Rincian cache per kategori
    val thumbCacheBytes = remember(cacheTick) { dirBytes(ctx.cacheDir) }
    val offlineCacheBytes = remember(cacheTick) { dirBytes(File(ctx.filesDir, "cloud_offline_cache")) }
    val tdlibCacheBytes = remember(cacheTick) { dirBytes(File(ctx.filesDir, "tdlib")) }
    val aiFaceBytes = remember(cacheTick) { dirBytes(File(ctx.filesDir, "smart_faces")) + ctx.getDatabasePath("nexora_unified_index.db").let { if (it.isFile) it.length() else 0L } }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("Storage & Analitik", onBack)
        Column(
            Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding() + 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Kartu utama Scan Sinkronisasi & Aman Dihapus
            GlassSurface(
                Modifier.fillMaxWidth().testTag("storage_open_sync_scan"),
                shape = RoundedCornerShape(24.dp),
                strong = true,
                onClick = onOpenSyncScan,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF10B981).copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Shield, null, tint = Color(0xFF10B981), modifier = Modifier.size(26.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Scan Sinkronisasi & Aman Dihapus",
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                        )
                        Text(
                            "Temukan file yang sudah aman di Cloud (hapus lokal bebas risiko) atau file yang belum ter-backup.",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = t.palette.muted)
                }
            }

            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Ringkasan Lintas Cloud & Lokal", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("Di semua Cloud", allCloudItems.size.toString(), humanSize(cloudTotalBytes))
                        Stat("Di perangkat", localMedia.size.toString(), humanSize(localBytes))
                        Stat("Sampah", trashed.size.toString(), humanSize(trashed.sumOf { it.sizeBytes }))
                    }
                }
            }

            // Rincian per Penyedia Penyimpanan
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Distribusi Sumber Penyimpanan", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    SourceStorageRow("Penyimpanan Lokal", localMedia.size, localBytes, true)
                    cloudStates.forEach { (src, st) ->
                        if (st.connected || st.items.isNotEmpty()) {
                            SourceStorageRow(src.displayName, st.items.size, st.items.sumOf { it.sizeBytes }, st.connected)
                        }
                    }
                }
            }

            // Volume Fisik (Internal, SD Card, USB OTG) & Tujuan Unduhan Kustom SAF
            GlassSurface(Modifier.fillMaxWidth().testTag("storage_external_volumes_card"), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Memori Perangkat, SD Card & USB OTG", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    volumes.forEach { vol ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = when {
                                        vol.isUsb -> Icons.Rounded.Usb
                                        vol.isRemovable -> Icons.Rounded.SdStorage
                                        else -> Icons.Rounded.FolderOpen
                                    },
                                    contentDescription = vol.description,
                                    tint = t.accent,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(vol.description, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                val cap = if (vol.totalBytes > 0L) "Bebas ${humanSize(vol.freeBytes)} dari ${humanSize(vol.totalBytes)}" else vol.state
                                Text(cap, color = t.palette.muted, fontSize = 11.5.sp)
                            }
                        }
                    }
                    Text("Lokasi Unduhan: $downloadLabel", color = t.accent, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Pilih Folder (SD / OTG)",
                            onClick = { pickTreeLauncher.launch(null) },
                            modifier = Modifier.weight(1.3f).testTag("storage_pick_download_folder"),
                        )
                        if (settings.downloadTreeUri.isNotBlank()) {
                            PrimaryButton(
                                text = "Default",
                                onClick = {
                                    settings.clearCustomDownloadTree()
                                    downloadLabel = com.nexoracloud.app.util.DownloadStorageManager.currentLocationLabel(settings)
                                },
                                tonal = true,
                                modifier = Modifier.weight(0.9f).testTag("storage_reset_download_folder"),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Selalu Tanya Lokasi Unduhan", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text("Pilih Internal, SD Card, atau USB OTG sebelum mengunduh", color = t.palette.muted, fontSize = 11.5.sp)
                        }
                        Switch(
                            checked = askLocation,
                            onCheckedChange = {
                                askLocation = it
                                settings.setAskDownloadLocation(it)
                            },
                            modifier = Modifier.testTag("storage_ask_download_switch"),
                        )
                    }
                }
            }

            if (grandTotal > 0L) {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Berdasarkan jenis (termasuk Magic Bytes Arsip)", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                        Canvas(Modifier.fillMaxWidth().height(18.dp).clip(CircleShape)) {
                            var x = 0f
                            combinedByCategory.entries.sortedByDescending { it.value }.forEach { (k, v) ->
                                val w = size.width * (v.toFloat() / grandTotal)
                                drawRect(CatColors[k] ?: Color.Gray, Offset(x, 0f), Size(w, size.height))
                                x += w
                            }
                        }
                        combinedByCategory.entries.sortedByDescending { it.value }.forEach { (k, v) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(12.dp).clip(CircleShape).background(CatColors[k] ?: Color.Gray))
                                Text("  $k", color = t.palette.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text("${humanSize(v)}  (${(v * 100f / grandTotal).toInt()}%)", color = t.palette.muted, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            if (allCloudItems.isNotEmpty()) {
                val months = remember(allCloudItems) {
                    val fmt = SimpleDateFormat("MMM", Locale("id"))
                    val cal = Calendar.getInstance()
                    (5 downTo 0).map { back ->
                        val c = (cal.clone() as Calendar).apply {
                            add(Calendar.MONTH, -back)
                            set(Calendar.DAY_OF_MONTH, 1)
                            set(Calendar.HOUR_OF_DAY, 0)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                        }
                        val start = c.timeInMillis
                        val end = (c.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis
                        fmt.format(c.time) to allCloudItems.count { it.dateMs in start until end }
                    }
                }
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Unggahan Cloud 6 bulan terakhir", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        val maxV = (months.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
                        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                            val bw = size.width / (months.size * 2f)
                            months.forEachIndexed { i, (_, v) ->
                                val h = size.height * (v.toFloat() / maxV)
                                drawRoundRect(t.accent, Offset(bw * (i * 2 + 0.5f), size.height - h), Size(bw, h.coerceAtLeast(3f)), CornerRadius(10f))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            months.forEach { (m, v) ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("$v", color = t.palette.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text(m, color = t.palette.muted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }

                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("10 berkas cloud terbesar", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        allCloudItems.sortedByDescending { it.sizeBytes }.take(10).forEach { f ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${f.name} (${f.source.displayName})", color = t.palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontSize = 13.5.sp)
                                Text(humanSize(f.sizeBytes), color = t.palette.muted, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            }

            // Pembersih Cache per Kategori
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CleaningServices, null, tint = t.accent)
                        Text("Pembersih Cache per Kategori", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    }
                    CacheRow("Cache Thumbnail & Sementara", thumbCacheBytes) {
                        ThumbCache.clear()
                        CloudGalleryStore.trimMemoryCaches()
                        ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                        cacheTick++
                        Toast.makeText(ctx, "Cache thumbnail dibersihkan", Toast.LENGTH_SHORT).show()
                    }
                    CacheRow("Cache Preview Cloud Offline", offlineCacheBytes) {
                        File(ctx.filesDir, "cloud_offline_cache").deleteRecursively()
                        cacheTick++
                        Toast.makeText(ctx, "Cache offline cloud dibersihkan", Toast.LENGTH_SHORT).show()
                    }
                    CacheRow("Cache Wajah & Indeks AI Lokal", aiFaceBytes) {
                        Graph.indexDb.clearAiIndex()
                        cacheTick++
                        Toast.makeText(ctx, "Indeks AI & wajah dibersihkan", Toast.LENGTH_SHORT).show()
                    }
                    CacheRow("Cache Media TDLib", tdlibCacheBytes) {
                        File(ctx.filesDir, "tdlib/temp").deleteRecursively()
                        File(ctx.filesDir, "tdlib/thumbnails").deleteRecursively()
                        cacheTick++
                        Toast.makeText(ctx, "Cache media sementara TDLib dibersihkan", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceStorageRow(label: String, count: Int, bytes: Long, active: Boolean) {
    val t = Nx.tokens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(9.dp).clip(CircleShape).background(if (active) Color(0xFF10B981) else t.palette.muted),
        )
        Text("  $label ($count item)", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        Text(humanSize(bytes), color = t.palette.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CacheRow(label: String, bytes: Long, onClean: () -> Unit) {
    val t = Nx.tokens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(humanSize(bytes), color = t.palette.muted, fontSize = 11.5.sp)
        }
        PrimaryButton("Bersihkan", onClean, tonal = true)
    }
}

@Composable
private fun Stat(label: String, count: String, size: String) {
    val t = Nx.tokens
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(count, color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
        Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
        Text(size, color = t.palette.muted, fontSize = 11.5.sp)
    }
}
