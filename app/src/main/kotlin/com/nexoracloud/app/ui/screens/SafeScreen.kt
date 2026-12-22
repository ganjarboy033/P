@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nexoracloud.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.data.vault.PortableCryptoEngine
import com.nexoracloud.app.data.vault.PortableFormat
import com.nexoracloud.app.data.vault.SafeEntry
import com.nexoracloud.app.data.vault.SafePartition
import com.nexoracloud.app.ui.components.FilePreviewDialog
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SlideToDeleteSheet
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.authenticate
import com.nexoracloud.app.util.copyToDownloads
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

fun GallerySource.toSafePartition(): SafePartition = when (this) {
    GallerySource.LOCAL -> SafePartition.LOCAL
    GallerySource.GOOGLE_DRIVE -> SafePartition.GOOGLE_DRIVE
    GallerySource.GITHUB -> SafePartition.GITHUB
    GallerySource.TELEGRAM -> SafePartition.TELEGRAM
    GallerySource.WEBDAV -> SafePartition.WEBDAV
    GallerySource.FTP_SFTP -> SafePartition.FTP_SFTP
    GallerySource.S3 -> SafePartition.S3
    GallerySource.DROPBOX -> SafePartition.DROPBOX
}

@Composable
private fun SafeEntryThumb(
    entry: SafeEntry,
    settings: SettingsStore,
    selected: Boolean,
    selectionMode: Boolean,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    var bmp by remember(entry.id, entry.partition, entry.thumbUrl) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(entry.id, entry.partition, entry.thumbUrl) {
        bmp = when (entry.partition) {
            SafePartition.LOCAL, SafePartition.OTHER -> {
                if (entry.localEncryptedFile.isNotBlank()) {
                    Graph.safeRegistry.localThumbnail(entry, 320)?.asImageBitmap()
                } else null
            }
            else -> {
                val cm = entry.toCloudMediaItem()
                CloudGalleryStore.loadThumb(ctx, settings, cm, 320)?.asImageBitmap()
            }
        }
    }

    Box(
        modifier
            .background(t.palette.variant)
            .then(if (selected) Modifier.border(2.5.dp, t.accent, RoundedCornerShape(12.dp)) else Modifier),
    ) {
        if (bmp != null) {
            Image(bmp!!, entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        if (entry.isVideo) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.InsertDriveFile,
                        contentDescription = entry.name,
                        tint = t.accent,
                        modifier = Modifier.size(26.dp),
                    )
                    Text(
                        entry.name.substringAfterLast('.', entry.partition.title).uppercase().take(6),
                        color = t.palette.muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        if (entry.isVideo) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        if (entry.partition == SafePartition.LOCAL || entry.partition == SafePartition.OTHER) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(".${entry.localFormat.ext}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (selectionMode) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) t.accent else Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(Icons.Rounded.CheckCircle, "Dipilih", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun SafeScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    initialPartition: SafePartition = SafePartition.LOCAL,
    onOpenCloud: ((List<CloudMediaItem>, Int) -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val safe = Graph.safeRegistry

    val allEntries by safe.entries.collectAsState()
    val unlockedPartitions by safe.unlockedPartitions.collectAsState()

    var activePartition by rememberSaveable(initialPartition) { mutableStateOf(initialPartition) }
    var selectedIds by remember(activePartition) { mutableStateOf(emptySet<String>()) }
    var pinInput by remember(activePartition) { mutableStateOf("") }
    var pinConfirm by remember(activePartition) { mutableStateOf("") }
    var pinError by remember(activePartition) { mutableStateOf<String?>(null) }

    var busy by remember { mutableStateOf(false) }
    var openedPreview by remember { mutableStateOf<Pair<SafeEntry, File>?>(null) }
    var pendingPortableExport by remember { mutableStateOf<SafeEntry?>(null) }
    var showSecuritySheet by remember { mutableStateOf(false) }
    var showSlideDelete by remember { mutableStateOf(false) }

    // Reaktif terhadap sakelar keamanan
    var perPartitionPin by remember { mutableStateOf(safe.usePerPartitionPin) }
    var biometricOn by remember { mutableStateOf(safe.biometricUnlockEnabled) }
    var format by remember { mutableStateOf(safe.portableFormat) }

    val partitionEntries = remember(allEntries, activePartition) {
        allEntries.filter { it.partition == activePartition }
    }
    val selectedEntries = remember(partitionEntries, selectedIds) {
        partitionEntries.filter { it.id in selectedIds }
    }
    val isUnlocked = activePartition in unlockedPartitions
    val hasPin = safe.hasPinConfigured(activePartition)

    BackHandler(enabled = selectedIds.isNotEmpty()) { selectedIds = emptySet() }

    DisposableEffect(Unit) {
        onDispose {
            File(ctx.cacheDir, "safe_tmp").deleteRecursively()
        }
    }

    val importLocalPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            var ok = 0
            uris.forEach { u ->
                runCatching {
                    var n = u.lastPathSegment ?: "safe_${System.currentTimeMillis()}"
                    var sz = 0L
                    ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getString(0)?.let { n = it }
                            sz = c.getLong(1)
                        }
                    }
                    val mime = ctx.contentResolver.getType(u) ?: mimeFromName(n)
                    safe.protectLocalUri(u, n, mime, sz, format)
                    ok++
                }.onFailure { e ->
                    Toast.makeText(ctx, e.message ?: "Gagal mengenkripsi", Toast.LENGTH_SHORT).show()
                }
            }
            busy = false
            Toast.makeText(ctx, "$ok berkas dienkripsi (${format.ext})", Toast.LENGTH_SHORT).show()
        }
    }

    val exportPortableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { destUri ->
        val entry = pendingPortableExport
        pendingPortableExport = null
        if (destUri != null && entry != null) {
            scope.launch {
                busy = true
                runCatching {
                    val turboBuf = settings.int(SettingsStore.KEY_TURBO_BUFFER_KB, 256).coerceIn(64, 512) * 1024
                    val decFile = when (entry.partition) {
                        SafePartition.LOCAL, SafePartition.OTHER -> safe.decryptLocalToTemp(entry)
                        SafePartition.GOOGLE_DRIVE -> {
                            val tmp = File(ctx.cacheDir, "safe_tmp/exp_${entry.name}")
                            tmp.parentFile?.mkdirs()
                            DriveApi.download(
                                token = settings.str("gdrive_token"),
                                fileId = entry.remoteId,
                                mime = entry.mime,
                                dest = tmp,
                                onProgress = { _, _ -> },
                                ctx = ctx,
                                knownSize = entry.sizeBytes,
                            )
                            tmp
                        }
                        SafePartition.GITHUB -> {
                            val tmp = File(ctx.cacheDir, "safe_tmp/exp_${entry.name}")
                            tmp.parentFile?.mkdirs()
                            GitHubApi.download(
                                repo = settings.str("gh_repo"),
                                branch = settings.str("gh_branch", "main").ifEmpty { "main" },
                                token = settings.str("gh_token"),
                                path = entry.remoteId,
                                dest = tmp,
                                onProgress = { _, _ -> },
                                ctx = ctx,
                                knownSize = entry.sizeBytes,
                            )
                            tmp
                        }
                        SafePartition.TELEGRAM -> {
                            val tmp = File(ctx.cacheDir, "safe_tmp/exp_${entry.name}")
                            tmp.parentFile?.mkdirs()
                            val res = Graph.td.downloadFile(entry.fileId, entry.name, entry.mime, false) { _, _ -> }
                            File(res.localPath).copyTo(tmp, overwrite = true)
                            tmp
                        }
                        SafePartition.WEBDAV -> {
                            val tmp = File(ctx.cacheDir, "safe_tmp/exp_${entry.name}")
                            tmp.parentFile?.mkdirs()
                            WebDavApi.download(
                                baseUrl = settings.str("webdav_url"),
                                user = settings.str("webdav_user"),
                                pass = settings.str("webdav_pass"),
                                relPath = entry.remoteId,
                                dest = tmp,
                                onProgress = { _, _ -> },
                                ctx = ctx,
                                knownSize = entry.sizeBytes,
                            )
                            tmp
                        }
                        SafePartition.FTP_SFTP -> {
                            val tmp = File(ctx.cacheDir, "safe_tmp/exp_${entry.name}")
                            tmp.parentFile?.mkdirs()
                            NexoraNetBridge.download(
                                cfg = FtpConfig.fromSettings(settings),
                                remotePath = entry.remoteId,
                                dest = tmp,
                                onProgress = { _, _ -> },
                                bufferBytes = turboBuf,
                            )
                            tmp
                        }
                        SafePartition.S3 -> {
                            val tmp = File(ctx.cacheDir, "safe_tmp/exp_${entry.name}")
                            tmp.parentFile?.mkdirs()
                            S3Api.download(
                                cfg = S3Config.fromSettings(settings),
                                key = entry.remoteId,
                                dest = tmp,
                                onProgress = { _, _ -> },
                                ctx = ctx,
                                knownSize = entry.sizeBytes,
                            )
                            tmp
                        }
                        SafePartition.DROPBOX -> {
                            val tmp = File(ctx.cacheDir, "safe_tmp/exp_${entry.name}")
                            tmp.parentFile?.mkdirs()
                            DropboxAuthManager.withFreshToken(settings) { fresh ->
                                DropboxApi.download(
                                    token = fresh,
                                    path = entry.remoteId,
                                    dest = tmp,
                                    onProgress = { _, _ -> },
                                    ctx = ctx,
                                    knownSize = entry.sizeBytes,
                                )
                            }
                            tmp
                        }
                    }
                    val pin = safe.activePinFor(entry.partition)
                    withContext(Dispatchers.IO) {
                        if (format == PortableFormat.NXENC_XOR) {
                            ctx.contentResolver.openOutputStream(destUri)?.use { out ->
                                decFile.inputStream().use { inp -> PortableCryptoEngine.encryptXor1024(inp, out, pin) }
                            }
                        } else {
                            val tmpZip = File(ctx.cacheDir, "safe_tmp/out_${System.nanoTime()}.zip")
                            PortableCryptoEngine.encryptStoreZip(decFile, entry.name, tmpZip, pin)
                            ctx.contentResolver.openOutputStream(destUri)?.use { out ->
                                tmpZip.inputStream().use { inp -> inp.copyTo(out) }
                            }
                            tmpZip.delete()
                        }
                    }
                }.onSuccess {
                    Toast.makeText(ctx, "Ekspor portabel (.${format.ext}) berhasil", Toast.LENGTH_SHORT).show()
                }.onFailure { e ->
                    Toast.makeText(ctx, e.message ?: "Gagal mengekspor", Toast.LENGTH_LONG).show()
                }
                busy = false
            }
        }
    }

    val decryptExternalLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                runCatching {
                    var name = uri.lastPathSegment ?: "decrypted.bin"
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0)?.let { name = it }
                    }
                    val cleanName = name.removeSuffix(".nxenc").removeSuffix(".zip").ifBlank { "decrypted.bin" }
                    val tmpIn = File(ctx.cacheDir, "safe_tmp/ext_in_${System.nanoTime()}").apply { parentFile?.mkdirs() }
                    val tmpOut = File(ctx.cacheDir, "safe_tmp/$cleanName")
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openInputStream(uri)?.use { inp -> tmpIn.outputStream().use { inp.copyTo(it) } }
                        PortableCryptoEngine.decryptAuto(tmpIn, tmpOut, safe.activePinFor(activePartition))
                        tmpIn.delete()
                    }
                    val saved = copyToDownloads(ctx, tmpOut, cleanName, mimeFromName(cleanName))
                    Toast.makeText(ctx, "Berhasil didekripsi ke Download/Nexora Cloud ($saved)", Toast.LENGTH_LONG).show()
                }.onFailure { e ->
                    Toast.makeText(ctx, e.message ?: "Gagal mendekripsi berkas", Toast.LENGTH_LONG).show()
                }
                busy = false
            }
        }
    }

    fun restoreEntries(list: List<SafeEntry>) {
        if (list.isEmpty()) return
        scope.launch {
            busy = true
            var ok = 0
            val cloudIds = list.filter { it.partition != SafePartition.LOCAL && it.partition != SafePartition.OTHER }.map { it.id }.toSet()
            if (cloudIds.isNotEmpty()) {
                ok += safe.restoreCloudEntries(cloudIds)
            }
            list.filter { it.partition == SafePartition.LOCAL || it.partition == SafePartition.OTHER }.forEach { e ->
                runCatching {
                    safe.restoreLocalEntry(e)
                    ok++
                }.onFailure { err ->
                    Toast.makeText(ctx, "${e.name}: ${err.message}", Toast.LENGTH_SHORT).show()
                }
            }
            busy = false
            selectedIds = emptySet()
            Toast.makeText(ctx, "$ok item dikembalikan dari Aman ke galeri", Toast.LENGTH_SHORT).show()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // Bilah Partisi Aman Multi-Sumber
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = padding.calculateTopPadding(), start = 8.dp, end = 8.dp, bottom = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SafePartition.entries.forEach { part ->
                    val count = allEntries.count { it.partition == part }
                    val sel = part == activePartition
                    val partOpen = part in unlockedPartitions
                    Row(
                        Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(CircleShape)
                            .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.72f))
                            .pressable {
                                selectedIds = emptySet()
                                activePartition = part
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("safe_partition_${part.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(part.icon, null, tint = if (sel) Color.White else t.accent, modifier = Modifier.size(16.dp))
                        Text(
                            if (count > 0) "${part.title} ($count)" else part.title,
                            color = if (sel) Color.White else t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                        )
                        Icon(
                            if (partOpen) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (sel) Color.White.copy(alpha = 0.85f) else t.palette.muted,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            if (!isUnlocked) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .padding(bottom = padding.calculateBottomPadding()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), strong = true) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    Modifier.size(44.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Lock, null, tint = t.accent)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (!hasPin) "Atur Sandi Aman (${if (perPartitionPin) activePartition.title else "Master"})"
                                        else "Partisi ${activePartition.title} Terkunci",
                                        color = t.palette.text,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 17.sp,
                                    )
                                    Text(
                                        if (perPartitionPin) "Mode sandi terpisah per partisi aktif."
                                        else "Menggunakan 1 Master PIN/Sandi untuk seluruh partisi.",
                                        color = t.palette.muted,
                                        fontSize = 12.sp,
                                    )
                                }
                            }

                            GlassField(
                                value = pinInput,
                                onValueChange = { pinInput = it; pinError = null },
                                label = if (!hasPin) "Buat PIN / Sandi (min. 4 karakter)" else "Masukkan PIN / Sandi",
                                password = true,
                            )
                            if (!hasPin) {
                                GlassField(
                                    value = pinConfirm,
                                    onValueChange = { pinConfirm = it; pinError = null },
                                    label = "Konfirmasi PIN / Sandi",
                                    password = true,
                                )
                            }
                            pinError?.let {
                                Text(it, color = Color(0xFFEF4444), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }

                            PrimaryButton(
                                text = if (!hasPin) "Simpan & Buka Brankas" else "Buka Partisi",
                                onClick = {
                                    if (!hasPin) {
                                        if (pinInput.length < 4) {
                                            pinError = "PIN/sandi minimal 4 karakter."
                                        } else if (pinInput != pinConfirm) {
                                            pinError = "Konfirmasi PIN/sandi tidak cocok."
                                        } else {
                                            safe.setPin(if (perPartitionPin) activePartition else null, pinInput)
                                            pinInput = ""
                                            pinConfirm = ""
                                        }
                                    } else {
                                        if (safe.verifyAndUnlock(activePartition, pinInput)) {
                                            pinInput = ""
                                        } else {
                                            pinError = "PIN atau sandi salah."
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().testTag("safe_unlock_pin_btn"),
                            )

                            if (hasPin && biometricOn) {
                                PrimaryButton(
                                    text = "Buka dengan Biometrik",
                                    onClick = {
                                        (ctx as? FragmentActivity)?.let { act ->
                                            authenticate(act, "Buka Aman ${activePartition.title}") { ok, err ->
                                                if (ok) safe.unlockWithBiometric(activePartition)
                                                else if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    tonal = true,
                                    modifier = Modifier.fillMaxWidth().testTag("safe_unlock_biometric_btn"),
                                )
                            }
                        }
                    }

                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Arsitektur Isolasi & Enkripsi", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                "• File Cloud (${activePartition.title}): tidak diunduh ulang; ID tersimpan di indeks terenkripsi & langsung hilang dari galeri utama.\n" +
                                "• File Lokal: dienkripsi instan dengan ${format.label} agar tetap ringan untuk video besar dan dapat didekripsi manual.",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(
                        start = 8.dp,
                        end = 8.dp,
                        top = 4.dp,
                        bottom = padding.calculateBottomPadding() + 80.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (activePartition == SafePartition.LOCAL || activePartition == SafePartition.OTHER) {
                                    PrimaryButton(
                                        text = "Tambah Berkas",
                                        onClick = { importLocalPicker.launch(arrayOf("image/*", "video/*", "*/*")) },
                                        modifier = Modifier.weight(1f).testTag("safe_add_btn"),
                                        loading = busy,
                                    )
                                } else {
                                    GlassSurface(Modifier.weight(1f).height(48.dp), shape = CircleShape) {
                                        Row(
                                            Modifier.fillMaxSize().padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(Icons.Rounded.Security, null, tint = t.accent, modifier = Modifier.size(18.dp))
                                            Text(
                                                "${partitionEntries.size} file terisolasi",
                                                color = t.palette.text,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                GlassSurface(
                                    Modifier.size(48.dp).testTag("safe_security_settings_btn"),
                                    shape = CircleShape,
                                    strong = true,
                                    onClick = { showSecuritySheet = true },
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Tune, "Pengaturan Sandi & Dekripsi", tint = t.accent)
                                    }
                                }
                                PrimaryButton(
                                    text = "Kunci",
                                    onClick = { safe.lock(activePartition); selectedIds = emptySet() },
                                    modifier = Modifier.weight(0.55f).testTag("safe_lock_btn"),
                                    tonal = true,
                                )
                            }

                            if (partitionEntries.isEmpty()) {
                                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                                    Text(
                                        when (activePartition) {
                                            SafePartition.LOCAL -> "Partisi Aman Lokal kosong. Tekan \"Tambah Berkas\" atau pilih foto/video di tab Foto lalu tekan \"Aman\"."
                                            else -> "Belum ada item ${activePartition.title} di Aman. Item cloud yang dipindah ke Aman akan tetap utuh di server dengan nama asli, namun hilang dari tab Foto/Album/Cari dan hanya muncul di sini."
                                        },
                                        color = t.palette.muted,
                                        fontSize = 12.5.sp,
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }
                            }
                        }
                    }

                    itemsIndexed(partitionEntries, key = { _, e -> e.id }) { i, entry ->
                        val isSel = entry.id in selectedIds
                        SafeEntryThumb(
                            entry = entry,
                            settings = settings,
                            selected = isSel,
                            selectionMode = selectedIds.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .staggerIn(i)
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            selectedIds = if (isSel) selectedIds - entry.id else selectedIds + entry.id
                                        } else {
                                            scope.launch {
                                                when (entry.partition) {
                                                    SafePartition.LOCAL, SafePartition.OTHER -> {
                                                        runCatching { safe.decryptLocalToTemp(entry) }
                                                            .onSuccess { openedPreview = entry to it }
                                                            .onFailure { Toast.makeText(ctx, "Gagal dekripsi: ${it.message}", Toast.LENGTH_LONG).show() }
                                                    }
                                                    else -> {
                                                        val list = partitionEntries.map { it.toCloudMediaItem() }
                                                        val idx = partitionEntries.indexOfFirst { it.id == entry.id }.coerceAtLeast(0)
                                                        if (onOpenCloud != null) {
                                                            onOpenCloud(list, idx)
                                                        } else {
                                                            Toast.makeText(ctx, "Membuka ${entry.name}", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = selectedIds + entry.id
                                    },
                                ),
                        )
                    }
                }
            }
        }

        // Bilah Aksi Batch di halaman Aman (Pulihkan + Hapus Slide-to-Confirm)
        AnimatedVisibility(
            visible = selectedEntries.isNotEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            GlassSurface(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = padding.calculateBottomPadding() + 12.dp),
                shape = CircleShape,
                strong = true,
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).pressable { selectedIds = emptySet() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "Batal pilih", tint = t.palette.text)
                    }
                    Text("${selectedEntries.size} dipilih", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                    Row(
                        Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(t.accent.copy(alpha = 0.16f))
                            .pressable { restoreEntries(selectedEntries) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.Restore, "Pulihkan", tint = t.accent, modifier = Modifier.size(18.dp))
                        Text("Pulihkan", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                    Row(
                        Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEF4444))
                            .pressable { showSlideDelete = true }
                            .padding(horizontal = 14.dp)
                            .testTag("safe_batch_delete_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.Delete, "Hapus", tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Hapus", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }
        }
    }

    openedPreview?.let { (entry, file) ->
        FilePreviewDialog(entry.name, file, entry.mime, onDismiss = { openedPreview = null }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(
                    text = "Kembalikan",
                    onClick = {
                        openedPreview = null
                        restoreEntries(listOf(entry))
                    },
                    modifier = Modifier.height(48.dp),
                )
                PrimaryButton(
                    text = "Ekspor .${format.ext}",
                    onClick = {
                        pendingPortableExport = entry
                        exportPortableLauncher.launch("${entry.name}.${format.ext}")
                    },
                    tonal = true,
                    modifier = Modifier.height(48.dp),
                )
                PrimaryButton(
                    text = "Hapus",
                    onClick = {
                        openedPreview = null
                        selectedIds = setOf(entry.id)
                        showSlideDelete = true
                    },
                    tonal = true,
                    modifier = Modifier.height(48.dp),
                )
            }
        }
    }

    if (showSlideDelete && selectedEntries.isNotEmpty()) {
        val label = activePartition.title
        SlideToDeleteSheet(
            itemCount = selectedEntries.size,
            sourceLabel = "Aman • $label",
            detailNote = "Item akan dihapus secara permanen dari brankas $label.",
            onDismiss = { showSlideDelete = false },
            onConfirmDelete = {
                val targets = selectedEntries
                scope.launch {
                    busy = true
                    val n = safe.deleteEntries(targets, settings)
                    busy = false
                    selectedIds = emptySet()
                    val src = activePartition.source
                    if (src != null && activePartition != SafePartition.LOCAL) {
                        CloudGalleryStore.load(src, settings, force = true)
                    }
                    Toast.makeText(ctx, "$n item dihapus permanen", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (showSecuritySheet) {
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSecuritySheet = false },
            title = { Text("Keamanan & Enkripsi Portabel Aman") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Gunakan Sandi Berbeda per Partisi", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Text("Jika mati, 1 Sandi Utama membuka semua partisi.", color = t.palette.muted, fontSize = 11.5.sp)
                        }
                        Switch(
                            checked = perPartitionPin,
                            onCheckedChange = {
                                perPartitionPin = it
                                safe.usePerPartitionPin = it
                            },
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Pembuka Biometrik Opsional", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Text("Izinkan sidik jari/wajah selain PIN.", color = t.palette.muted, fontSize = 11.5.sp)
                        }
                        Switch(
                            checked = biometricOn,
                            onCheckedChange = {
                                biometricOn = it
                                safe.biometricUnlockEnabled = it
                            },
                        )
                    }
                    Text("Format Enkripsi Portabel Lokal", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    PortableFormat.entries.forEach { pf ->
                        val sel = format == pf
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) t.accent.copy(alpha = 0.16f) else t.palette.variant.copy(alpha = 0.5f))
                                .pressable {
                                    format = pf
                                    safe.portableFormat = pf
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(pf.label, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = t.palette.text)
                                Text(pf.hint, fontSize = 11.sp, color = t.palette.muted)
                            }
                            if (sel) Icon(Icons.Rounded.CheckCircle, null, tint = t.accent, modifier = Modifier.size(18.dp))
                        }
                    }

                    GlassField(
                        value = newPin,
                        onValueChange = { newPin = it },
                        label = if (perPartitionPin) "Ganti PIN ${activePartition.title}" else "Ganti Master PIN",
                        password = true,
                    )
                    PrimaryButton(
                        text = "Simpan PIN Baru",
                        enabled = newPin.length >= 4,
                        onClick = {
                            safe.setPin(if (perPartitionPin) activePartition else null, newPin)
                            newPin = ""
                            Toast.makeText(ctx, "PIN Aman diperbarui", Toast.LENGTH_SHORT).show()
                        },
                        tonal = true,
                    )
                    PrimaryButton(
                        text = "Dekripsi File Eksternal (.nxenc / .zip)",
                        onClick = { decryptExternalLauncher.launch(arrayOf("*/*")) },
                        tonal = true,
                    )
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Utilitas Dekripsi Manual (PC / MT Manager)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text(
                                PortableCryptoEngine.pythonDecryptSnippet(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = t.palette.muted,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                onClick = {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("nxenc_decrypt", PortableCryptoEngine.pythonDecryptSnippet()))
                                    Toast.makeText(ctx, "Skrip dekripsi Python disalin", Toast.LENGTH_SHORT).show()
                                },
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                                Text(" Salin Skrip Dekripsi", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSecuritySheet = false }) { Text("Tutup") }
            },
        )
    }
}
