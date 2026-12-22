package com.nexoracloud.app.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.share.ClassifiedShareItem
import com.nexoracloud.app.share.QuickShareClassifier
import com.nexoracloud.app.share.QuickSharePayload
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.DownloadStorageManager
import com.nexoracloud.app.util.copyToDownloads
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class QuickTargetOption(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val connected: Boolean,
)

@Composable
fun QuickShareSheet(
    payload: QuickSharePayload,
    settings: SettingsStore,
    onRequestTelegramLogin: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()

    var editableItems by remember(payload.id) { mutableStateOf(payload.items) }
    var targetId by remember(payload.id) {
        mutableStateOf(
            when {
                auth.ready -> "telegram"
                settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE) -> "gdrive"
                settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV) -> "webdav"
                settings.isProviderConnected(SettingsStore.PROVIDER_FTP) -> "ftp"
                settings.isProviderConnected(SettingsStore.PROVIDER_S3) -> "s3"
                settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX) -> "dropbox"
                settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB) -> "github"
                else -> "local_save"
            },
        )
    }
    var customTreeUri by remember { mutableStateOf<String?>(settings.downloadTreeUri.takeIf { it.isNotBlank() }) }
    var customTreeLabel by remember { mutableStateOf(DownloadStorageManager.currentLocationLabel(settings)) }
    var folderInput by remember { mutableStateOf("QuickShare") }
    var saving by remember { mutableStateOf(false) }

    val pickLocalTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val lbl = DownloadStorageManager.persistTreePermission(ctx, uri)
            customTreeUri = uri.toString()
            customTreeLabel = lbl
            targetId = "local_save"
        }
    }

    val targetOptions = remember(auth.ready, settings.kvCount()) {
        listOf(
            QuickTargetOption("telegram", "Telegram", Icons.AutoMirrored.Rounded.Send, auth.ready),
            QuickTargetOption("gdrive", "Google Drive", Icons.Rounded.Workspaces, settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE)),
            QuickTargetOption("webdav", "WebDAV", Icons.Rounded.Language, settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)),
            QuickTargetOption("ftp", "FTP / SFTP", Icons.Rounded.Dns, settings.isProviderConnected(SettingsStore.PROVIDER_FTP)),
            QuickTargetOption("s3", "S3 / R2", Icons.Rounded.Storage, settings.isProviderConnected(SettingsStore.PROVIDER_S3)),
            QuickTargetOption("dropbox", "Dropbox", Icons.Rounded.Inventory2, settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)),
            QuickTargetOption("github", "GitHub", Icons.Rounded.Code, settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB)),
            QuickTargetOption("local_save", "Lokal / SD / OTG", Icons.Rounded.SdStorage, true),
        )
    }

    val chosenOption = targetOptions.firstOrNull { it.id == targetId }
    val selectedChatId by remember { mutableLongStateOf(settings.cloudChatId) }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .testTag("quick_share_sheet"),
            strong = true,
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Share, "Quick NexoraCloud", tint = t.accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Quick NexoraCloud", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        Text(
                            "${editableItems.size} item diterima • Konfirmasi nama, ekstensi & tujuan",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                        )
                    }
                }

                editableItems.forEachIndexed { idx, item ->
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (item.isDisguisedArchive) {
                                    Icon(Icons.Rounded.WarningAmber, "Arsip tersamar", tint = Color(0xFFF59E0B), modifier = Modifier.size(20.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(item.detectedKindLabel, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                    Text(item.algorithmReason, color = t.palette.muted, fontSize = 11.5.sp)
                                }
                                if (item.sizeBytes > 0L) {
                                    Text(humanSize(item.sizeBytes), color = t.palette.muted, fontSize = 11.5.sp)
                                }
                            }

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = item.stemName,
                                    onValueChange = { nextStem ->
                                        editableItems = editableItems.toMutableList().apply {
                                            this[idx] = item.copy(stemName = nextStem)
                                        }
                                    },
                                    label = { Text("Nama berkas") },
                                    singleLine = true,
                                    modifier = Modifier.weight(2.2f).testTag("quick_share_name_$idx"),
                                )
                                OutlinedTextField(
                                    value = item.extension,
                                    onValueChange = { nextExt ->
                                        editableItems = editableItems.toMutableList().apply {
                                            this[idx] = item.copy(
                                                extension = nextExt.trimStart('.'),
                                                mime = mimeFromName("file.${nextExt.trimStart('.')}"),
                                            )
                                        }
                                    },
                                    label = { Text("Ekstensi") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).testTag("quick_share_ext_$idx"),
                                )
                            }

                            if (item.suggestedExtensions.isNotEmpty()) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    item.suggestedExtensions.forEach { extOpt ->
                                        val selectedExt = item.extension.equals(extOpt, ignoreCase = true)
                                        Box(
                                            Modifier
                                                .clip(CircleShape)
                                                .background(if (selectedExt) t.accent else t.accent.copy(alpha = 0.14f))
                                                .pressable {
                                                    editableItems = editableItems.toMutableList().apply {
                                                        this[idx] = item.copy(
                                                            extension = extOpt,
                                                            mime = mimeFromName("file.$extOpt"),
                                                        )
                                                    }
                                                }
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text(
                                                ".$extOpt",
                                                color = if (selectedExt) Color.White else t.accent,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                            )
                                        }
                                    }
                                }
                            }

                            if (!item.rawText.isNullOrBlank()) {
                                Text(
                                    item.rawText.take(160).replace('\n', ' '),
                                    color = t.palette.muted,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Text("Pilih Tujuan Upload atau Simpan", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    targetOptions.forEach { opt ->
                        val sel = opt.id == targetId
                        Row(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (sel) t.accent.copy(alpha = 0.2f) else t.palette.surface.copy(alpha = 0.5f))
                                .border(1.dp, if (sel) t.accent else t.palette.muted.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                                .pressable { targetId = opt.id }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("quick_share_target_${opt.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(opt.icon, opt.label, tint = if (sel) t.accent else t.palette.muted, modifier = Modifier.size(18.dp))
                            Text(opt.label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                        }
                    }
                }

                if (targetId == "local_save") {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, tint = t.accent, modifier = Modifier.size(18.dp))
                        Text("Tujuan: $customTreeLabel", color = t.palette.text, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                        PrimaryButton("Pilih SD/OTG", { pickLocalTree.launch(null) }, tonal = true)
                    }
                } else {
                    OutlinedTextField(
                        value = folderInput,
                        onValueChange = { folderInput = it },
                        label = { Text("Folder tujuan di cloud") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("quick_share_folder_input"),
                    )
                    if (targetId == "telegram" && !auth.ready) {
                        PrimaryButton("Login Telegram Dulu", onRequestTelegramLogin, Modifier.fillMaxWidth(), tonal = true)
                    } else if (chosenOption != null && !chosenOption.connected) {
                        Text(
                            "${chosenOption.label} belum terhubung. Silakan atur kredensial di Pengaturan atau pilih Lokal / cloud lain.",
                            color = Color(0xFFF59E0B),
                            fontSize = 12.sp,
                        )
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Batal", onDismiss, Modifier.weight(1f), enabled = !saving, tonal = true)
                    PrimaryButton(
                        text = if (targetId == "local_save") "Simpan Sekarang" else "Konfirmasi & Upload",
                        enabled = !saving && (targetId == "local_save" || (chosenOption?.connected == true)),
                        loading = saving,
                        onClick = {
                            saving = true
                            scope.launch {
                                runCatching {
                                    if (targetId == "local_save") {
                                        withContext(Dispatchers.IO) {
                                            editableItems.forEach { it ->
                                                val file = materializeToFile(ctx, it)
                                                copyToDownloads(
                                                    ctx = ctx,
                                                    src = file,
                                                    fileName = it.fullFileName,
                                                    mimeType = it.mime,
                                                    overrideTreeUri = customTreeUri,
                                                    notifyDisguisedArchive = false,
                                                )
                                                if (it.rawText != null) file.delete()
                                            }
                                        }
                                        Toast.makeText(ctx, "${editableItems.size} berkas disimpan ke $customTreeLabel", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val reqs = editableItems.map { item ->
                                            val uri = if (item.rawText != null) {
                                                QuickShareClassifier.materializeTextItem(ctx, item)
                                            } else {
                                                item.sourceUri ?: error("Sumber URI tidak tersedia")
                                            }
                                            UploadRequest(
                                                uri = uri,
                                                name = item.fullFileName,
                                                folder = folderInput.ifBlank { "QuickShare" },
                                                chatId = selectedChatId,
                                                size = item.sizeBytes,
                                                target = targetId,
                                                mime = item.mime,
                                            )
                                        }
                                        Graph.transfers.enqueueUploads(reqs)
                                        Toast.makeText(
                                            ctx,
                                            "${reqs.size} berkas masuk antrean unggah ke ${chosenOption?.label ?: targetId}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }.onFailure { e ->
                                    Toast.makeText(ctx, e.message ?: "Gagal memproses share", Toast.LENGTH_LONG).show()
                                }
                                saving = false
                                onDismiss()
                            }
                        },
                        modifier = Modifier.weight(1.4f).testTag("quick_share_confirm"),
                    )
                }
            }
        }
    }
}

private fun materializeToFile(ctx: android.content.Context, item: ClassifiedShareItem): File {
    val stage = File(ctx.cacheDir, "quick_share_local").apply { mkdirs() }
    val out = File(stage, "${System.nanoTime()}_${item.fullFileName}")
    if (item.rawText != null) {
        out.writeText(item.rawText, Charsets.UTF_8)
        return out
    }
    val uri = item.sourceUri ?: error("URI tidak tersedia")
    ctx.contentResolver.openInputStream(uri)?.use { inp ->
        out.outputStream().use { inp.copyTo(it) }
    } ?: error("Gagal membaca berkas bagikan")
    return out
}
