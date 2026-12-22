package com.nexoracloud.app.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.store.TrashEntry
import com.nexoracloud.app.data.tdlib.CloudFile
import com.nexoracloud.app.ui.components.FilePreviewDialog
import java.io.File
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.ui.components.CloudStatusPill
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SaveSessionSwitchRow
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private fun iconFor(mime: String): ImageVector = when {
    mime.startsWith("image/") -> Icons.Rounded.Image
    mime.startsWith("video/") -> Icons.Rounded.Videocam
    mime.startsWith("audio/") -> Icons.Rounded.MusicNote
    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

private fun queryName(ctx: android.content.Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment ?: "file"
    var size = 0L
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                size = c.getLong(1)
            }
        }
    }
    return name to size
}

@Composable
fun CloudScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onRoute: (String) -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()
    val tick by Graph.transfers.changeTick.collectAsState()
    val transfers by Graph.transfers.transfers.collectAsState()

    var files by remember { mutableStateOf<List<CloudFile>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<CloudFile?>(null) }
    var preview by remember { mutableStateOf<Pair<CloudFile, File>?>(null) }
    var previewLoading by remember { mutableStateOf<CloudFile?>(null) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var loggingOut by remember { mutableStateOf(false) }
    val trashed by Graph.trash.items.collectAsState()
    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val hidden = remember(trashed, settings.cloudChatId) { Graph.trash.hiddenIds(settings.cloudChatId) }
    val hiddenSafe = remember(safeEntries) { Graph.safeRegistry.hiddenCloudIds(GallerySource.TELEGRAM) }
    val shown = remember(files, hidden, hiddenSafe) {
        files.filter { it.messageId !in hidden && "${it.chatId}:${it.messageId}" !in hiddenSafe }
    }

    fun openPreview(f: CloudFile) {
        scope.launch {
            previewLoading = f
            try {
                val local = if (f.localPath.isNotEmpty() && File(f.localPath).isFile) File(f.localPath)
                else File(Graph.td.downloadFile(f.fileId, f.name, f.mime, false) { _, _ -> }.localPath)
                preview = f to local
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "Gagal memuat pratinjau", Toast.LENGTH_LONG).show()
            } finally { previewLoading = null }
        }
    }

    fun moveToTrash(f: CloudFile) {
        Graph.trash.add(TrashEntry(f.messageId, settings.cloudChatId, f.fileId, f.name, f.mime, f.sizeBytes, f.folder, System.currentTimeMillis()))
        Graph.log.warn("${f.name} dipindah ke sampah")
        Toast.makeText(ctx, "Dipindah ke Sampah", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(auth.ready, settings.cloudChatId, tick, reload) {
        if (!auth.ready) { files = emptyList(); return@LaunchedEffect }
        loading = true
        error = null
        try {
            files = Graph.td.getChatHistory(settings.cloudChatId, 400)
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val reqs = uris.map { u ->
                val (n, s) = queryName(ctx, u)
                UploadRequest(u, n, "", settings.cloudChatId, s)
            }
            Graph.transfers.enqueueUploads(reqs)
            Toast.makeText(ctx, "${reqs.size} berkas masuk antrean unggah", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("Telegram & Channel", onBack) }

        item {
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    var saveTgSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM)) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.CloudDone, null, tint = t.accent) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CloudStatusPill(connected = auth.ready, label = auth.displayName.ifEmpty { "Telegram" })
                            Text(
                                if (auth.ready) listOf(auth.username, auth.phone).filter { it.isNotEmpty() }.joinToString(" • ")
                                else "Masuk Telegram untuk mulai mengunggah",
                                color = t.palette.muted, fontSize = 13.sp,
                            )
                        }
                    }
                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Telegram",
                        subtitle = if (saveTgSession) "Aktif — sesi TDLib tersimpan terenkripsi."
                        else "Nonaktif — bersih total saat aplikasi ditutup.",
                        checked = saveTgSession,
                        testTag = "cloud_tg_save_session_switch",
                        onCheckedChange = {
                            saveTgSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM, it)
                        },
                    )
                    if (!auth.ready) {
                        PrimaryButton("Masuk Telegram", { onRoute("login") }, Modifier.testTag("tg_login_entry_button"))
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Tujuan unggahan Telegram", color = t.palette.muted, fontSize = 12.sp)
                                Text(settings.cloudChatTitle, color = t.palette.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(
                                Modifier.clip(CircleShape).background(t.accent.copy(alpha = 0.16f))
                                    .pressable { onRoute("channels") }.padding(horizontal = 16.dp, vertical = 10.dp),
                            ) { Text("Kelola Channel", color = t.accent, fontWeight = FontWeight.Bold) }
                        }
                        PrimaryButton("Unggah berkas ke Telegram", { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth())
                        PrimaryButton(
                            text = "Logout / Hapus Sesi (${auth.accountSummary()})",
                            onClick = { showLogoutConfirm = true },
                            modifier = Modifier.fillMaxWidth().testTag("tg_logout_button"),
                            loading = loggingOut,
                            tonal = true,
                        )
                    }
                    Text(
                        "Keterangan: Unggahan Telegram langsung tersimpan sebagai dokumen di channel tujuan pilihan Anda. Gunakan menu Kelola Channel untuk memilih channel mana saja yang dibaca oleh galeri Nexora.",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        if (auth.ready) {
            val active = transfers.count { it.active }
            if (active > 0) {
                item {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = { onRoute("transfers") }) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(22.dp), color = t.accent, strokeWidth = 2.5.dp)
                            Text("$active transfer berjalan — ketuk untuk melihat", color = t.palette.text, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            item {
                val indexedBytes = remember(shown) { shown.sumOf { it.sizeBytes } }
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Berkas di Cloud (${shown.size} • ${humanSize(indexedBytes)})",
                        color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.size(40.dp).clip(CircleShape).pressable { reload++ }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Refresh, "Muat ulang", tint = t.palette.muted)
                    }
                }
            }

            if (loading && files.isEmpty()) {
                item { Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
            }
            error?.let { msg ->
                item { Text(msg, color = Color(0xFFDC2626), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp)) }
            }
            if (!loading && error == null && shown.isEmpty()) {
                item {
                    Text(
                        "Belum ada berkas. Unggah dari sini, atau tekan lama foto di tab Foto lalu pilih Unggah.",
                        color = t.palette.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                    )
                }
            }
            itemsIndexed(shown, key = { _, f -> f.messageId }) { i, f ->
                GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(20.dp), onClick = { openPreview(f) }) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(t.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(iconFor(f.mime), null, tint = t.accent) }
                        Column(Modifier.weight(1f)) {
                            Text(f.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(humanSize(f.sizeBytes), DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(f.dateMs)), f.folder.ifEmpty { "/" }).joinToString(" • "),
                                color = t.palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).pressable {
                                Graph.transfers.enqueueDownload(f)
                                Toast.makeText(ctx, "Mengunduh ${f.name}", Toast.LENGTH_SHORT).show()
                            },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Download, "Unduh", tint = t.accent) }
                        Box(Modifier.size(44.dp).clip(CircleShape).pressable { if (settings.bool("confirm_delete", true)) pendingDelete = f else moveToTrash(f) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Delete, "Hapus", tint = t.palette.muted)
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Pindahkan ke Sampah?") },
            text = { Text("\"${f.name}\" disimpan di Sampah selama 30 hari lalu dihapus permanen dari channel Telegram. Anda bisa memulihkannya sebelum itu.") },
            confirmButton = { TextButton(onClick = { pendingDelete = null; moveToTrash(f) }) { Text("Pindahkan", color = Color(0xFFDC2626)) } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Batal") } },
        )
    }

    previewLoading?.let { f ->
        AlertDialog(
            onDismissRequest = { },
            confirmButton = { },
            title = { Text("Memuat pratinjau…") },
            text = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp); Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        )
    }

    preview?.let { (f, file) ->
        FilePreviewDialog(f.name, file, f.mime, onDismiss = { preview = null }) {
            PrimaryButton("Unduh", { Graph.transfers.enqueueDownload(f); Toast.makeText(ctx, "Mengunduh ${f.name}", Toast.LENGTH_SHORT).show() }, Modifier.size(width = 150.dp, height = 52.dp))
        }
    }

    if (showLogoutConfirm) {
        val summary = auth.accountSummary()
        AlertDialog(
            onDismissRequest = { if (!loggingOut) showLogoutConfirm = false },
            title = { Text("Konfirmasi Logout") },
            text = {
                Text(
                    "Yakin ingin keluar dari akun $summary? Sesi lokal akan dihapus dan Anda perlu memasukkan nomor telepon serta kode OTP untuk masuk kembali.",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !loggingOut,
                    onClick = {
                        showLogoutConfirm = false
                        loggingOut = true
                        scope.launch {
                            runCatching {
                                Graph.td.logoutAndWipe {
                                    settings.clearTelegramAuthData()
                                    CloudGalleryStore.clearSource(GallerySource.TELEGRAM)
                                }
                            }.onSuccess {
                                Toast.makeText(ctx, "Sesi & data Telegram lokal telah dibersihkan", Toast.LENGTH_SHORT).show()
                            }.onFailure { e ->
                                Toast.makeText(ctx, e.message ?: "Gagal logout", Toast.LENGTH_LONG).show()
                            }
                            loggingOut = false
                        }
                    },
                ) {
                    Text("Ya, Logout", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !loggingOut,
                    onClick = { showLogoutConfirm = false },
                ) { Text("Batal") }
            },
        )
    }
}
