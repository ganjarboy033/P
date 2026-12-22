package com.nexoracloud.app.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.RemoteFile
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.ui.components.CloudStatusPill
import com.nexoracloud.app.ui.components.ExpandableAdvancedDrawer
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SaveSessionSwitchRow
import com.nexoracloud.app.ui.components.SlideToDeleteSheet
import com.nexoracloud.app.ui.components.formatTimeHms
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.launch

@Composable
fun S3StorageScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenGallery: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var presetId by remember { mutableStateOf(settings.str("s3_preset", "r2").ifBlank { "r2" }) }
    var endpoint by remember { mutableStateOf(settings.str("s3_endpoint")) }
    var bucket by remember { mutableStateOf(settings.str("s3_bucket")) }
    var region by remember { mutableStateOf(settings.str("s3_region", "auto").ifBlank { "auto" }) }
    var accessKey by remember { mutableStateOf(settings.str("s3_access_key")) }
    var secretKey by remember { mutableStateOf(settings.str("s3_secret_key")) }
    var prefix by remember { mutableStateOf(settings.str("s3_prefix", "NexoraCloud")) }
    var publicDomain by remember { mutableStateOf(settings.str("s3_public_domain")) }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_S3)) }
    var showAdvanced by remember { mutableStateOf(false) }

    var files by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var statusLog by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RemoteFile?>(null) }

    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val currentPreset = remember(presetId) { S3Api.presets.firstOrNull { it.id == presetId } ?: S3Api.presets.first() }

    fun currentConfig() = S3Config(
        preset = presetId,
        endpoint = endpoint.trim().trimEnd('/'),
        bucket = bucket.trim(),
        region = region.trim().ifBlank { "auto" },
        accessKey = accessKey.trim(),
        secretKey = secretKey.trim(),
        prefix = prefix.trim().trim('/'),
        publicDomain = publicDomain.trim().trimEnd('/'),
    )

    fun saveConfig() {
        settings.put("s3_preset", presetId)
        settings.put("s3_endpoint", endpoint.trim().trimEnd('/'))
        settings.put("s3_bucket", bucket.trim())
        settings.put("s3_region", region.trim().ifBlank { "auto" })
        settings.put("s3_access_key", accessKey.trim())
        settings.put("s3_secret_key", secretKey.trim())
        settings.put("s3_prefix", prefix.trim().trim('/'))
        settings.put("s3_public_domain", publicDomain.trim().trimEnd('/'))
    }

    val connected = currentConfig().isConfigured

    fun testAndLoad() {
        saveConfig()
        val cfg = currentConfig()
        scope.launch {
            busy = true
            isError = false
            runCatching {
                val msg = S3Api.testConnection(cfg)
                val list = S3Api.listFiles(cfg)
                msg to list
            }.onSuccess { (msg, list) ->
                statusLog = msg
                files = list
                CloudGalleryStore.load(GallerySource.S3, settings, force = true)
            }.onFailure { e ->
                isError = true
                statusLog = e.message ?: "Gagal terhubung ke Bucket S3"
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        val cfg = currentConfig()
        if (cfg.isConfigured) {
            scope.launch {
                runCatching { S3Api.listFiles(cfg) }.onSuccess { files = it }
            }
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            saveConfig()
            val reqs = uris.map { u: Uri ->
                var n = u.lastPathSegment ?: "file"
                var sz = 0L
                runCatching {
                    ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getString(0)?.let { n = it }
                            sz = c.getLong(1)
                        }
                    }
                }
                UploadRequest(u, n, prefix.trim('/').ifBlank { "NexoraCloud" }, 0L, sz, SettingsStore.PROVIDER_S3, mimeFromName(n))
            }
            Graph.transfers.enqueueUploads(reqs)
            Toast.makeText(ctx, "${reqs.size} berkas masuk antrean S3/R2", Toast.LENGTH_SHORT).show()
        }
    }

    val unhiddenFiles = remember(files, safeEntries) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(GallerySource.S3)
        files.filter { it.id !in hidden }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader("S3 / Cloudflare R2", onBack) }

        item {
            GlassSurface(Modifier.fillMaxWidth().staggerIn(0), strong = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color(0xFFFACC15).copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Storage, contentDescription = null, tint = Color(0xFFFACC15))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CloudStatusPill(connected = connected, label = "${currentPreset.label} ${bucket.ifBlank { "" }}")
                            Text(
                                currentPreset.subtitle,
                                color = t.palette.muted,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Text("Preset Cepat (AWS Signature V4 Native)", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        S3Api.presets.forEach { preset ->
                            val sel = presetId == preset.id
                            Row(
                                Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.72f))
                                    .pressable {
                                        presetId = preset.id
                                        region = preset.defaultRegion
                                        if (endpoint.isBlank() || endpoint.contains("cloudflarestorage") || endpoint.contains("backblazeb2")) {
                                            if (preset.id == "b2" && endpoint.isBlank()) endpoint = preset.sampleEndpoint
                                        }
                                        saveConfig()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("s3_preset_${preset.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (sel) Icon(Icons.Rounded.CheckCircle, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Text(
                                    preset.label,
                                    color = if (sel) Color.White else t.palette.text,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                )
                            }
                        }
                    }

                    GlassField(
                        value = endpoint,
                        onValueChange = { endpoint = it },
                        label = "Endpoint URL (${currentPreset.sampleEndpoint})",
                        modifier = Modifier.testTag("s3_endpoint_input"),
                    )
                    GlassField(
                        value = bucket,
                        onValueChange = { bucket = it },
                        label = "Bucket Name",
                        modifier = Modifier.testTag("s3_bucket_input"),
                    )
                    GlassField(
                        value = accessKey,
                        onValueChange = { accessKey = it },
                        label = "Access Key ID",
                        modifier = Modifier.testTag("s3_access_key_input"),
                    )
                    GlassField(
                        value = secretKey,
                        onValueChange = { secretKey = it },
                        label = "Secret Access Key",
                        password = true,
                        modifier = Modifier.testTag("s3_secret_key_input"),
                    )

                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Terenkripsi",
                        subtitle = if (saveSession) "Aktif (Default) — Access Key & Secret Key terenkripsi aman."
                        else "Nonaktif — hanya di RAM sementara sesi berjalan.",
                        checked = saveSession,
                        testTag = "s3_save_session_switch",
                        onCheckedChange = {
                            saveSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_S3, it)
                        },
                    )

                    ExpandableAdvancedDrawer(
                        title = "Kustomisasi Lanjutan (Region, Prefix & CDN Domain)",
                        expanded = showAdvanced,
                        testTag = "s3_advanced_drawer",
                        onToggle = { showAdvanced = !showAdvanced },
                    ) {
                        GlassField(
                            value = region,
                            onValueChange = { region = it },
                            label = "Region (default: ${currentPreset.defaultRegion})",
                            modifier = Modifier.testTag("s3_region_input"),
                        )
                        GlassField(
                            value = prefix,
                            onValueChange = { prefix = it },
                            label = "Folder Prefix (default: NexoraCloud)",
                            modifier = Modifier.testTag("s3_prefix_input"),
                        )
                        GlassField(
                            value = publicDomain,
                            onValueChange = { publicDomain = it },
                            label = "Custom Public / CDN Domain (Opsional, https://...)",
                            modifier = Modifier.testTag("s3_public_domain_input"),
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Tes Koneksi",
                            onClick = ::testAndLoad,
                            loading = busy,
                            icon = Icons.Rounded.Refresh,
                            modifier = Modifier.weight(1.1f).testTag("s3_test_btn"),
                        )
                        PrimaryButton(
                            text = "Unggah",
                            onClick = {
                                if (!connected) Toast.makeText(ctx, "Lengkapi Endpoint, Bucket & Key dulu", Toast.LENGTH_SHORT).show()
                                else uploadPicker.launch(arrayOf("*/*"))
                            },
                            enabled = connected && !busy,
                            tonal = true,
                            icon = Icons.Rounded.Upload,
                            modifier = Modifier.weight(0.9f).testTag("s3_upload_btn"),
                        )
                    }

                    if (connected && onOpenGallery != null) {
                        PrimaryButton(
                            text = "Buka Galeri Native S3 / R2",
                            onClick = { saveConfig(); onOpenGallery() },
                            icon = Icons.Rounded.CloudQueue,
                            modifier = Modifier.testTag("s3_open_gallery_btn"),
                        )
                    }

                    if (connected || settings.str("s3_access_key").isNotBlank()) {
                        PrimaryButton(
                            text = "Logout / Hapus Sesi S3/R2",
                            onClick = {
                                settings.clearProviderSession(SettingsStore.PROVIDER_S3)
                                endpoint = ""; bucket = ""; accessKey = ""; secretKey = ""; publicDomain = ""; files = emptyList()
                                CloudGalleryStore.clearSource(GallerySource.S3)
                                statusLog = "Sesi S3/R2 berhasil dihapus"
                                isError = false
                                Toast.makeText(ctx, "Sesi S3/R2 dihapus", Toast.LENGTH_SHORT).show()
                            },
                            tonal = true,
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            modifier = Modifier.testTag("s3_logout_btn"),
                        )
                    }

                    statusLog?.let { msg ->
                        val logColor = if (isError) Color(0xFFEF4444) else Color(0xFF10B981)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(logColor.copy(alpha = 0.14f))
                                .padding(12.dp),
                        ) {
                            Text(msg, color = logColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }

        if (busy && unhiddenFiles.isEmpty()) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
        }

        itemsIndexed(unhiddenFiles, key = { _, f -> f.id }) { i, f ->
            GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${humanSize(f.sizeBytes)} • ${formatTimeHms(f.dateMs)} • ${f.folder.ifEmpty { bucket }}",
                            color = t.palette.muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        val cm = CloudMediaItem(
                            source = GallerySource.S3,
                            id = f.id,
                            name = f.name,
                            folder = f.folder.ifEmpty { bucket },
                            mime = f.mime,
                            sizeBytes = f.sizeBytes,
                            dateMs = f.dateMs,
                            isVideo = f.mime.startsWith("video/"),
                            isAudio = f.mime.startsWith("audio/"),
                            isDocument = !f.mime.startsWith("image/") && !f.mime.startsWith("video/") && !f.mime.startsWith("audio/"),
                            isVault = false,
                        )
                        Graph.safeRegistry.protectCloudItems(listOf(cm))
                        Toast.makeText(ctx, "${f.name} dipindah ke Aman S3/R2", Toast.LENGTH_SHORT).show()
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Lock, "Ke Aman", tint = t.accent) }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        Graph.transfers.enqueueRemoteDownload(f)
                        Toast.makeText(ctx, "Mengunduh ${f.name}", Toast.LENGTH_SHORT).show()
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, "Unduh", tint = t.accent) }
                    Box(Modifier.size(48.dp).clip(CircleShape).pressable {
                        pendingDelete = f
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Delete, "Hapus", tint = t.palette.muted) }
                }
            }
        }
    }

    pendingDelete?.let { f ->
        SlideToDeleteSheet(
            itemCount = 1,
            sourceLabel = "S3 / R2",
            detailNote = "Objek \"${f.name}\" akan dihapus permanen dari bucket $bucket.",
            onDismiss = { pendingDelete = null },
            onConfirmDelete = {
                pendingDelete = null
                scope.launch {
                    runCatching { S3Api.delete(currentConfig(), f.id) }
                        .onSuccess {
                            files = files.filterNot { it.id == f.id }
                            Toast.makeText(ctx, "${f.name} dihapus", Toast.LENGTH_SHORT).show()
                        }.onFailure { Toast.makeText(ctx, it.message ?: "Gagal hapus", Toast.LENGTH_SHORT).show() }
                }
            },
        )
    }
}
