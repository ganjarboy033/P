package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.ThumbCache
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import java.io.File

private fun folderBytes(f: File): Long =
    if (!f.exists()) 0L else if (f.isFile) f.length() else f.listFiles()?.sumOf { folderBytes(it) } ?: 0L

@Composable
fun IndexedDbScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    var tick by remember { mutableLongStateOf(0L) }
    val trashed by Graph.trash.items.collectAsState()
    val vaultItems by Graph.vault.items.collectAsState()
    val logs by Graph.log.entries.collectAsState()
    val indexTick by Graph.indexDb.indexTick.collectAsState()

    val cacheBytes = remember(tick) { folderBytes(ctx.cacheDir) }
    val tdBytes = remember(tick) { folderBytes(File(ctx.filesDir, "tdlib")) }
    val vaultBytes = remember(tick) { folderBytes(File(ctx.filesDir, "vault")) }
    val faceBytes = remember(tick, indexTick) { folderBytes(File(ctx.filesDir, "smart_faces")) }
    val indexStats = remember(tick, indexTick) { runCatching { Graph.indexDb.stats() }.getOrDefault(com.nexoracloud.app.data.index.IndexStats()) }
    val totalLocalAppBytes = cacheBytes + tdBytes + vaultBytes + faceBytes + indexStats.dbSizeBytes

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("IndexedDB & Cache Lokal", onBack)
        Column(
            Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF34D399).copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Storage, null, tint = Color(0xFF34D399)) }
                        Column {
                            Text("Total Penyimpanan Lokal App", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            Text(humanSize(totalLocalAppBytes), color = t.accent, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                        }
                    }
                }
            }

            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Rincian Cache & Database", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    DetailRow("Cache sementara & thumbnail", humanSize(cacheBytes))
                    DetailRow("Database & cache TDLib", humanSize(tdBytes))
                    DetailRow("Indeks SQLite Hybrid (${indexStats.totalIndexed} berkas)", humanSize(indexStats.dbSizeBytes))
                    DetailRow("Indeks AI Lokal & Wajah (${indexStats.faceClusterCount} wajah • ${indexStats.locationCount} kota)", humanSize(faceBytes))
                    DetailRow("Brankas Aman AES-256 (${vaultItems.size} item)", humanSize(vaultBytes))
                    DetailRow("Indeks Sampah (30 hari)", "${trashed.size} entri")
                    DetailRow("Log aktivitas lokal", "${logs.size} entri")
                    DetailRow("Metadata & token prefs (KV)", "${settings.kvCount()} kunci tersimpan")
                }
            }

            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CleaningServices, null, tint = t.accent)
                        Text("Pembersihan Cache", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    }
                    Text(
                        "Membersihkan cache sementara dan thumbnail tidak menghapus berkas di cloud atau brankas terenkripsi.",
                        color = t.palette.muted,
                        fontSize = 12.5.sp,
                    )
                    PrimaryButton(
                        "Bersihkan Cache & Thumbnail",
                        {
                            ThumbCache.clear()
                            Graph.vault.clearCache()
                            ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                            tick++
                            Graph.log.info("Cache & thumbnail dibersihkan")
                            Toast.makeText(ctx, "Cache dibersihkan", Toast.LENGTH_SHORT).show()
                        },
                    )
                    PrimaryButton(
                        "Bersihkan Cache Log Aktivitas",
                        {
                            Graph.log.clear()
                            tick++
                            Toast.makeText(ctx, "Log aktivitas dibersihkan", Toast.LENGTH_SHORT).show()
                        },
                        tonal = true,
                    )
                    PrimaryButton(
                        "Reset & Indeks Ulang Galeri Pintar AI",
                        {
                            Graph.indexDb.clearAiIndex()
                            com.nexoracloud.app.data.index.SmartGalleryIndexer.schedule(ctx, settings, immediate = true)
                            tick++
                            Toast.makeText(ctx, "Indeks AI direset dan dijadwalkan ulang", Toast.LENGTH_SHORT).show()
                        },
                        tonal = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val t = Nx.tokens
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = t.palette.muted, fontSize = 13.sp)
        Text(value, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}
