package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.LocalDeviceFile
import com.nexoracloud.app.data.LocalFilesRepository
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.ui.components.CosmicDestinationSheet
import com.nexoracloud.app.ui.components.CosmicTransferMode
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.FilePreviewDialog
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun localIcon(mime: String): ImageVector = when {
    mime.startsWith("image/") -> Icons.Rounded.Image
    mime.startsWith("video/") -> Icons.Rounded.Videocam
    mime.startsWith("audio/") -> Icons.Rounded.MusicNote
    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

@Composable
fun LocalStorageScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onRequestAccess: () -> Unit,
    onOpenLogin: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasAccess = hasMediaAccess(ctx)

    var selectedCategory by remember { mutableStateOf("Semua") }
    var files by remember { mutableStateOf<List<LocalDeviceFile>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Pair<LocalDeviceFile, File>?>(null) }
    var pendingUploadFile by remember { mutableStateOf<LocalDeviceFile?>(null) }
    var pendingSafUploads by remember { mutableStateOf<List<com.nexoracloud.app.util.PickedSafFile>>(emptyList()) }
    val stats = remember { LocalFilesRepository.deviceStats() }
    val volumes = remember { com.nexoracloud.app.util.DownloadStorageManager.detectStorageVolumes(ctx) }
    val safeEntries by Graph.safeRegistry.entries.collectAsState()

    val pickAnyFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val picked = uris.mapNotNull { com.nexoracloud.app.util.readSafFileMeta(ctx, it) }
            if (picked.isNotEmpty()) {
                pendingSafUploads = picked
            } else {
                Toast.makeText(ctx, "Tidak ada berkas valid terpilih", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(hasAccess) {
        if (hasAccess) {
            loading = true
            files = LocalFilesRepository.loadFiles(ctx)
            loading = false
        }
    }

    val filtered = remember(files, selectedCategory, safeEntries) {
        val hidden = Graph.safeRegistry.hiddenLocalIds()
        files.filter { f ->
            f.id !in hidden && (selectedCategory == "Semua" || f.category == selectedCategory)
        }
    }

    fun openLocalPreview(item: LocalDeviceFile) {
        scope.launch {
            val staged = withContext(Dispatchers.IO) {
                val ext = item.name.substringAfterLast('.', "")
                val tmp = File(ctx.cacheDir, "local_prev_${item.id}.${ext.ifEmpty { "bin" }}")
                ctx.contentResolver.openInputStream(item.uri)?.use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                }
                tmp
            }
            preview = item to staged
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("Penyimpanan Lokal", onBack) }

        item {
            val ratio = if (stats.totalBytes > 0) (stats.usedBytes.toFloat() / stats.totalBytes).coerceIn(0f, 1f) else 0f
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.PhoneAndroid, null, tint = t.accent) }
                        Column(Modifier.weight(1f)) {
                            Text("Internal, SD Card & USB OTG", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            Text("${humanSize(stats.usedBytes)} terpakai • ${humanSize(stats.freeBytes)} tersedia", color = t.palette.muted, fontSize = 12.5.sp)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                        color = t.accent,
                        trackColor = t.palette.variant,
                    )
                    volumes.filter { !it.isPrimary }.forEach { vol ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                if (vol.isUsb) Icons.Rounded.Usb else Icons.Rounded.SdStorage,
                                contentDescription = vol.description,
                                tint = t.accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                vol.description,
                                color = t.palette.text,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (vol.totalBytes > 0L) "Bebas ${humanSize(vol.freeBytes)}" else vol.state,
                                color = t.palette.muted,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                    PrimaryButton(
                        text = "Pilih Berkas / SD Card / OTG untuk Diunggah",
                        onClick = { pickAnyFilesLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth().testTag("local_pick_saf_upload"),
                    )
                }
            }
        }

        item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LocalFilesRepository.Categories.forEach { cat ->
                    val count = if (cat == "Semua") files.size else files.count { it.category == cat }
                    val sel = selectedCategory == cat
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.65f))
                            .pressable { selectedCategory = cat }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        Text(
                            "$cat ($count)",
                            color = if (sel) Color.White else t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }
        }

        if (!hasAccess) {
            item {
                EmptyState(
                    Icons.Rounded.Folder,
                    "Izin penyimpanan diperlukan",
                    "Berikan akses media perangkat untuk menelusuri Pictures, DCIM, Downloads, Movies, Music, Documents, dan Screenshots.",
                    "Izinkan akses",
                    onAction = onRequestAccess,
                )
            }
        } else if (loading && files.isEmpty()) {
            item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
        } else if (filtered.isEmpty()) {
            item {
                Text("Tidak ada berkas di folder $selectedCategory.", color = t.palette.muted, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
        } else {
            itemsIndexed(filtered, key = { _, f -> f.id }) { i, f ->
                GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(18.dp), onClick = { openLocalPreview(f) }) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(t.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(localIcon(f.mime), null, tint = t.accent) }
                        Column(Modifier.weight(1f)) {
                            Text(f.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${humanSize(f.sizeBytes)} • ${f.category} • ${f.relativePath.ifEmpty { f.bucket }}",
                                color = t.palette.muted,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).pressable {
                                scope.launch {
                                    val m = MediaItem(
                                        id = f.id,
                                        uri = f.uri,
                                        name = f.name,
                                        mime = f.mime,
                                        dateMs = f.dateMs,
                                        size = f.sizeBytes,
                                        isVideo = f.mime.startsWith("video/"),
                                        bucket = f.bucket,
                                    )
                                    runCatching { Graph.safeRegistry.protectLocalMedia(m) }
                                        .onSuccess {
                                            Graph.log.ok("${f.name} dipindah ke Aman Lokal")
                                            Toast.makeText(ctx, "${f.name} diamankan & disembunyikan", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { Toast.makeText(ctx, it.message ?: "Gagal", Toast.LENGTH_SHORT).show() }
                                }
                            },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Lock, "Ke Aman", tint = t.palette.muted) }
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).pressable { pendingUploadFile = f },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.CloudUpload, "Unggah ke Cloud", tint = t.accent) }
                    }
                }
            }
        }
    }

    preview?.let { (item, file) ->
        FilePreviewDialog(item.name, file, item.mime, onDismiss = { preview = null }) {
            PrimaryButton(
                "Unggah ke Cloud",
                {
                    pendingUploadFile = item
                    preview = null
                },
                Modifier.size(width = 180.dp, height = 52.dp),
            )
        }
    }

    pendingUploadFile?.let { item ->
        CosmicDestinationSheet(
            title = "Pilih Tujuan Unggahan",
            itemCount = 1,
            mode = CosmicTransferMode.UPLOAD,
            settings = settings,
            defaultFolder = "Lokal/${item.category}",
            onRequestTelegramLogin = onOpenLogin,
            onDismiss = { pendingUploadFile = null },
            onConfirm = { dest ->
                pendingUploadFile = null
                Graph.transfers.enqueueUploads(
                    listOf(UploadRequest(item.uri, item.name, dest.folder.ifBlank { "Lokal/${item.category}" }, dest.chatId, item.sizeBytes, dest.provider, item.mime)),
                )
                Toast.makeText(ctx, "Mengunggah ${item.name}", Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (pendingSafUploads.isNotEmpty()) {
        val batch = pendingSafUploads
        CosmicDestinationSheet(
            title = "Unggah ${batch.size} Berkas (SD/OTG/Dokumen)",
            itemCount = batch.size,
            mode = CosmicTransferMode.UPLOAD,
            settings = settings,
            defaultFolder = "Dokumen",
            onRequestTelegramLogin = onOpenLogin,
            onDismiss = { pendingSafUploads = emptyList() },
            onConfirm = { dest ->
                pendingSafUploads = emptyList()
                Graph.transfers.enqueueUploads(
                    batch.map { f ->
                        UploadRequest(
                            uri = f.uri,
                            name = f.name,
                            folder = dest.folder.ifBlank { "Dokumen" },
                            chatId = dest.chatId,
                            size = f.sizeBytes,
                            target = dest.provider,
                            mime = f.mime,
                        )
                    },
                )
                Toast.makeText(ctx, "${batch.size} berkas masuk antrean unggah ke ${dest.provider}", Toast.LENGTH_SHORT).show()
            },
        )
    }
}
