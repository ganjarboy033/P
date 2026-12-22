package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.store.TrashEntry
import com.nexoracloud.app.data.store.TrashStore
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.launch

/** Menghapus permanen dari Telegram berkas yang sudah melewati masa simpan. */
suspend fun purgeTrash(entries: List<TrashEntry>) {
    entries.groupBy { it.chatId }.forEach { (chat, list) ->
        runCatching { Graph.td.deleteMessages(chat, list.map { it.messageId }) }
        Graph.trash.remove(list.map { it.messageId }.toSet())
    }
}

@Composable
fun TrashScreen(padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by Graph.trash.items.collectAsState()
    val auth by Graph.td.auth.collectAsState()

    LaunchedEffect(auth.ready) {
        if (auth.ready) Graph.trash.expired().takeIf { it.isNotEmpty() }?.let { purgeTrash(it); Graph.log.info("${it.size} berkas kedaluwarsa dihapus dari sampah") }
    }

    Column {
        ScreenHeader("Sampah", onBack)
        if (items.isEmpty()) {
            EmptyState(Icons.Rounded.Delete, "Sampah kosong", "Berkas cloud yang Anda hapus disimpan di sini selama 30 hari sebelum dihapus permanen dari Telegram.", modifier = Modifier.weight(1f))
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    PrimaryButton("Kosongkan sampah (${items.size})", {
                        scope.launch {
                            if (!auth.ready) { Toast.makeText(ctx, "Masuk Telegram dulu", Toast.LENGTH_SHORT).show(); return@launch }
                            purgeTrash(items); Graph.log.warn("Sampah dikosongkan"); Graph.transfers.notifyCloudChanged()
                        }
                    }, tonal = true)
                }
                itemsIndexed(items.sortedByDescending { it.deletedAt }, key = { _, e -> e.messageId }) { i, e ->
                    val daysLeft = ((TrashStore.RETENTION_MS - (System.currentTimeMillis() - e.deletedAt)) / 86_400_000L).coerceAtLeast(0)
                    GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(e.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${humanSize(e.sizeBytes)} • dihapus permanen dalam $daysLeft hari", color = t.palette.muted, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                PrimaryButton("Pulihkan", { Graph.trash.remove(setOf(e.messageId)); Graph.transfers.notifyCloudChanged(); Graph.log.ok("Dipulihkan: ${e.name}") }, Modifier.weight(1f), tonal = true)
                                PrimaryButton("Hapus permanen", { scope.launch { if (auth.ready) { purgeTrash(listOf(e)); Graph.transfers.notifyCloudChanged() } else Toast.makeText(ctx, "Masuk Telegram dulu", Toast.LENGTH_SHORT).show() } }, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}
