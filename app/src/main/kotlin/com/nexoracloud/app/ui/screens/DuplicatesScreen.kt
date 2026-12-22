package com.nexoracloud.app.ui.screens

import android.app.Activity
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.MediaRepository
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.data.store.TrashEntry
import com.nexoracloud.app.data.tdlib.CloudFile
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.MediaThumb
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

private fun sha256(ctx: android.content.Context, m: MediaItem): String? = runCatching {
    val md = MessageDigest.getInstance("SHA-256")
    ctx.contentResolver.openInputStream(m.uri)?.use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n <= 0) break; md.update(b, 0, n) } }
    md.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

@Composable
fun DuplicatesScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()
    var tab by remember { mutableStateOf("cloud") }

    // ---- Cloud (Telegram) ----
    var cloudGroups by remember { mutableStateOf<List<List<CloudFile>>>(emptyList()) }
    var cloudLoading by remember { mutableStateOf(false) }
    var cloudError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val tick by Graph.transfers.changeTick.collectAsState()

    LaunchedEffect(tab, auth.ready, reload, tick) {
        if (tab != "cloud" || !auth.ready) return@LaunchedEffect
        cloudLoading = true; cloudError = null
        try {
            val hidden = Graph.trash.hiddenIds(settings.cloudChatId)
            val all = Graph.td.getChatHistory(settings.cloudChatId, 1000).filter { it.messageId !in hidden && it.sha256.isNotEmpty() }
            cloudGroups = all.groupBy { it.sha256 }.values.filter { it.size > 1 }.map { g -> g.sortedBy { it.dateMs } }
        } catch (e: Exception) { cloudError = e.message } finally { cloudLoading = false }
    }

    // ---- Lokal ----
    var localGroups by remember { mutableStateOf<List<List<MediaItem>>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) { localGroups = emptyList(); Graph.log.ok("Duplikat lokal dihapus"); Toast.makeText(ctx, "Duplikat dihapus", Toast.LENGTH_SHORT).show() }
    }

    fun scan() {
        scope.launch {
            scanning = true
            try {
                val media = MediaRepository.load(ctx)
                val sameSize = media.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }.flatten().take(600)
                val byHash = HashMap<String, MutableList<MediaItem>>()
                withContext(Dispatchers.IO) {
                    sameSize.forEachIndexed { i, m ->
                        progress = "Memeriksa ${i + 1}/${sameSize.size}"
                        sha256(ctx, m)?.let { byHash.getOrPut(it) { ArrayList() }.add(m) }
                    }
                }
                localGroups = byHash.values.filter { it.size > 1 }.map { g -> g.sortedBy { it.dateMs } }
                Graph.log.info("Pemindaian duplikat lokal: ${localGroups.size} grup")
            } finally { scanning = false; progress = "" }
        }
    }

    Column {
        ScreenHeader("Deteksi Duplikat", onBack)
        Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("cloud" to "Cloud Telegram", "local" to "Di perangkat").forEach { (id, label) ->
                val sel = tab == id
                Box(Modifier.weight(1f).height(42.dp).clip(CircleShape).background(if (sel) t.accent else t.accent.copy(alpha = 0.12f)).pressable { tab = id }, contentAlignment = Alignment.Center) {
                    Text(label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (tab == "cloud") {
                if (!auth.ready) item { Text("Masuk Telegram untuk memeriksa duplikat di cloud.", color = t.palette.muted, modifier = Modifier.padding(8.dp)) }
                if (cloudLoading) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
                cloudError?.let { item { Text(it, color = Color(0xFFDC2626), fontSize = 13.sp) } }
                if (auth.ready && !cloudLoading && cloudGroups.isEmpty() && cloudError == null) item { Text("Tidak ada duplikat (berdasarkan SHA-256). 🎉", color = t.palette.muted, modifier = Modifier.padding(8.dp)) }
                if (cloudGroups.isNotEmpty()) {
                    val extras = cloudGroups.sumOf { it.size - 1 }
                    val saved = cloudGroups.sumOf { g -> g.drop(1).sumOf { it.sizeBytes } }
                    item {
                        PrimaryButton("Pindahkan $extras duplikat ke sampah (hemat ${humanSize(saved)})", {
                            cloudGroups.forEach { g -> g.drop(1).forEach { f -> Graph.trash.add(TrashEntry(f.messageId, settings.cloudChatId, f.fileId, f.name, f.mime, f.sizeBytes, f.folder, System.currentTimeMillis())) } }
                            Graph.log.warn("$extras duplikat cloud dipindah ke sampah"); Graph.transfers.notifyCloudChanged(); reload++
                        })
                    }
                    items(cloudGroups, key = { it.first().sha256 }) { g ->
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${g.size}× ${g.first().name}", color = t.palette.text, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                g.forEachIndexed { i, f ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            (if (i == 0) "Simpan • " else "Duplikat • ") + "${f.folder.ifEmpty { "/" }}  ${humanSize(f.sizeBytes)}",
                                            color = if (i == 0) t.accent else t.palette.muted, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                        if (i > 0) Box(Modifier.clip(CircleShape).background(t.accent.copy(alpha = 0.14f)).pressable {
                                            Graph.trash.add(TrashEntry(f.messageId, settings.cloudChatId, f.fileId, f.name, f.mime, f.sizeBytes, f.folder, System.currentTimeMillis()))
                                            Graph.transfers.notifyCloudChanged(); reload++
                                        }.padding(horizontal = 12.dp, vertical = 6.dp)) { Text("Sampah", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    if (!hasMediaAccess(ctx)) Text("Beri izin media di tab Foto terlebih dahulu.", color = t.palette.muted, modifier = Modifier.padding(8.dp))
                    else PrimaryButton(if (scanning) progress.ifEmpty { "Memindai…" } else "Pindai duplikat di perangkat", { scan() }, loading = scanning && progress.isEmpty(), enabled = !scanning)
                }
                if (localGroups.isNotEmpty()) {
                    val toDelete = localGroups.flatMap { it.drop(1) }
                    item {
                        PrimaryButton("Hapus ${toDelete.size} duplikat (hemat ${humanSize(toDelete.sumOf { it.size })})", {
                            val uris = toDelete.map { it.uri }
                            try {
                                if (Build.VERSION.SDK_INT >= 30) {
                                    val sender: IntentSender = MediaStore.createDeleteRequest(ctx.contentResolver, uris).intentSender
                                    deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                } else {
                                    uris.forEach { ctx.contentResolver.delete(it, null, null) }
                                    localGroups = emptyList(); Toast.makeText(ctx, "Duplikat dihapus", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) { Toast.makeText(ctx, e.message ?: "Gagal menghapus", Toast.LENGTH_LONG).show() }
                        })
                    }
                    items(localGroups, key = { it.first().id }) { g ->
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("${g.size}× ${g.first().name} • ${humanSize(g.first().size)}", color = t.palette.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    g.take(4).forEachIndexed { i, m ->
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            MediaThumb(m, 200, Modifier.size(70.dp).clip(RoundedCornerShape(12.dp)))
                                            Text(if (i == 0) "simpan" else "hapus", color = if (i == 0) t.accent else t.palette.muted, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (!scanning) {
                    item { EmptyHint("Cari berkas dengan isi persis sama (ukuran lalu SHA-256). Berkas terlama dipertahankan.") }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) = Text(text, color = Nx.tokens.palette.muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
