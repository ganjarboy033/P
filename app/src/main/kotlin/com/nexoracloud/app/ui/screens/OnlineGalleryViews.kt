package com.nexoracloud.app.ui.screens

import android.app.Activity
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.GitHubAuthManager
import com.nexoracloud.app.data.cloud.GoogleAuthManager
import com.nexoracloud.app.data.vault.SafePartition
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.data.sync.CrossCloudSyncEngine
import com.nexoracloud.app.data.sync.SyncedFileEntry
import com.nexoracloud.app.ui.components.CosmicDestinationSheet
import com.nexoracloud.app.ui.components.CosmicTransferMode
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.NexoraShimmerGrid
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SafeDeleteSheet
import com.nexoracloud.app.ui.components.TelegramChannelChecklistSheet
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.authenticate
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class OnlineMediaFilter(val label: String) {
    ALL("Semua"),
    MEDIA("Foto & Video"),
    DOCS("Dokumen & Audio"),
    DISGUISED("Samaran"),
}

internal enum class OnlineSearchFilter(val label: String) {
    ALL("Semua"),
    PHOTO("Foto"),
    VIDEO("Video"),
    AUDIO("Audio"),
    DOCS("Dokumen"),
    ARCHIVE("Arsip"),
    DISGUISED("Samaran"),
}

@Composable
internal fun CloudSelectionToolbar(
    selectedItems: List<CloudMediaItem>,
    source: GallerySource,
    settings: SettingsStore,
    onClear: () -> Unit,
    onOpenTelegramLogin: () -> Unit,
    modifier: Modifier = Modifier,
    sourceLabel: String = source.displayName,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var transferMode by remember { mutableStateOf<CosmicTransferMode?>(null) }
    var safeDeleteEntries by remember { mutableStateOf<List<SyncedFileEntry>?>(null) }
    var pendingLocalDeleteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val localDeleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK && pendingLocalDeleteIds.isNotEmpty()) {
            val keys = pendingLocalDeleteIds.map { com.nexoracloud.app.data.index.NexoraIndexDb.localItemKey(it) }
            runCatching { Graph.indexDb.removeItems(keys) }
            Toast.makeText(ctx, "${pendingLocalDeleteIds.size} berkas lokal dihapus aman", Toast.LENGTH_SHORT).show()
        }
        pendingLocalDeleteIds = emptySet()
    }

    AnimatedVisibility(
        visible = selectedItems.isNotEmpty(),
        modifier = modifier,
        enter = fadeIn() + slideInVertically { it },
        exit = fadeOut() + slideOutVertically { it },
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 88.dp),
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
                    Modifier.size(48.dp).clip(CircleShape).pressable { onClear() }.testTag("cloud_batch_cancel"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "Batal pilih", tint = t.palette.text)
                }
                Text(
                    "${selectedItems.size} dipilih",
                    color = t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.5.sp,
                )
                Row(
                    Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.16f))
                        .pressable {
                            val added = Graph.safeRegistry.protectCloudItems(selectedItems)
                            Toast.makeText(
                                ctx,
                                if (added > 0) "$added item dipindah ke Aman ${source.displayName} (tanpa unduh)"
                                else "Semua item terpilih sudah berada di Aman",
                                Toast.LENGTH_SHORT,
                            ).show()
                            onClear()
                        }
                        .padding(horizontal = 14.dp)
                        .testTag("cloud_batch_safe"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Lock, "Aman", tint = t.accent, modifier = Modifier.size(18.dp))
                    Text("Aman", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
                Row(
                    Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.16f))
                        .pressable {
                            val snap = selectedItems.toList()
                            com.nexoracloud.app.util.DownloadLocationBus.dispatchOrAsk(
                                settings = settings,
                                title = "Unduh ${snap.size} berkas ke perangkat",
                                itemCount = snap.size,
                            ) { treeOverride ->
                                Graph.transfers.enqueueCloudDownloads(snap, settings, treeOverride)
                                Toast.makeText(ctx, "${snap.size} berkas masuk antrean unduh", Toast.LENGTH_SHORT).show()
                                onClear()
                            }
                        }
                        .padding(horizontal = 14.dp)
                        .testTag("cloud_batch_download"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Download, "Unduh", tint = t.accent, modifier = Modifier.size(18.dp))
                    Text("Unduh", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
                Row(
                    Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.16f))
                        .pressable { transferMode = CosmicTransferMode.COPY }
                        .padding(horizontal = 14.dp)
                        .testTag("cloud_batch_copy"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, "Salin", tint = t.accent, modifier = Modifier.size(18.dp))
                    Text("Salin", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
                Row(
                    Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(t.accent)
                        .pressable { transferMode = CosmicTransferMode.MOVE }
                        .padding(horizontal = 14.dp)
                        .testTag("cloud_batch_move"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.DriveFileMove, "Pindah", tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("Pindah", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
                Row(
                    Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444))
                        .pressable {
                            val snap = selectedItems.toList()
                            if (snap.isNotEmpty()) {
                                scope.launch {
                                    safeDeleteEntries = CrossCloudSyncEngine.resolveForCloudItems(ctx, emptyList(), snap)
                                }
                            }
                        }
                        .padding(horizontal = 14.dp)
                        .testTag("cloud_batch_delete"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Delete, "Hapus", tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("Hapus", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }

    safeDeleteEntries?.let { entries ->
        SafeDeleteSheet(
            entries = entries,
            settings = settings,
            onDismiss = { safeDeleteEntries = null },
            onExecute = { target ->
                val snapshot = entries.toList()
                safeDeleteEntries = null
                onClear()
                scope.launch {
                    val res = CrossCloudSyncEngine.executeCloudAndPrepareLocal(ctx, settings, snapshot, target)
                    if (res.cloudDeletedCount > 0) {
                        Graph.log.ok("Aman Dihapus batch ${res.cloudDeletedCount} berkas dari ${source.displayName}")
                    }
                    if (res.pendingLocalItems.isNotEmpty()) {
                        val ids = res.pendingLocalItems.map { it.id }.toSet()
                        if (Build.VERSION.SDK_INT >= 30) {
                            pendingLocalDeleteIds = ids
                            runCatching {
                                val sender = MediaStore.createDeleteRequest(
                                    ctx.contentResolver,
                                    res.pendingLocalItems.map { it.uri },
                                ).intentSender
                                localDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                            }.onFailure {
                                Toast.makeText(ctx, "Gagal meminta izin hapus lokal: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                        } else {
                            withContext(Dispatchers.IO) {
                                res.pendingLocalItems.forEach { m -> runCatching { ctx.contentResolver.delete(m.uri, null, null) } }
                                Graph.indexDb.removeItems(ids.map { com.nexoracloud.app.data.index.NexoraIndexDb.localItemKey(it) })
                            }
                            Toast.makeText(ctx, "Salinan lokal dihapus aman", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val msg = if (res.cloudFailedCount == 0) {
                            "${res.cloudDeletedCount} berkas dihapus aman"
                        } else {
                            "${res.cloudDeletedCount} dihapus, ${res.cloudFailedCount} gagal"
                        }
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    transferMode?.let { mode ->
        CosmicDestinationSheet(
            title = if (mode == CosmicTransferMode.MOVE) "Pindahkan ke Cloud Lain" else "Salin ke Cloud Lain",
            itemCount = selectedItems.size,
            mode = mode,
            settings = settings,
            defaultFolder = selectedItems.firstOrNull()?.folder.orEmpty(),
            excludeProvider = null,
            onRequestTelegramLogin = onOpenTelegramLogin,
            onDismiss = { transferMode = null },
            onConfirm = { dest ->
                transferMode = null
                Graph.transfers.enqueueCrossCloudTransfer(
                    items = selectedItems,
                    targetProvider = dest.provider,
                    targetChatId = dest.chatId,
                    targetFolder = dest.folder,
                    move = mode == CosmicTransferMode.MOVE,
                    settings = settings,
                )
                Toast.makeText(
                    ctx,
                    "${selectedItems.size} berkas dari $sourceLabel masuk antrean transfer",
                    Toast.LENGTH_SHORT,
                ).show()
                onClear()
            },
        )
    }
}

@Composable
fun OnlinePhotosView(
    source: GallerySource,
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    gridState: LazyGridState = rememberLazyGridState(),
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onOpenProviderSettings: ((GallerySource) -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = CloudGalleryStore.stateOf(source)
    val auth by Graph.td.auth.collectAsState()
    val tick by Graph.transfers.changeTick.collectAsState()
    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val baseItems = remember(state.items, safeEntries, source) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(source)
        state.items.filter { it.id !in hidden }
    }
    var filter by rememberSaveable(source) { mutableStateOf(OnlineMediaFilter.ALL) }
    var selectedIds by remember(source) { mutableStateOf(emptySet<String>()) }
    var showChannelChecklist by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var loggingOut by remember { mutableStateOf(false) }

    LaunchedEffect(tick) {
        if (tick > 0) CloudGalleryStore.load(source, settings, force = true)
    }

    BackHandler(enabled = selectedIds.isNotEmpty()) { selectedIds = emptySet() }

    val disguisedCount = remember(baseItems) {
        baseItems.count { it.magic.status == MagicStatus.DISGUISED_FILE }
    }
    val docsCount = remember(baseItems) {
        baseItems.count { (it.isDocument || it.isAudio) && it.magic.status != MagicStatus.DISGUISED_FILE }
    }
    val visibleItems = remember(baseItems, filter) {
        when (filter) {
            OnlineMediaFilter.ALL -> baseItems
            OnlineMediaFilter.MEDIA -> baseItems.filter { !it.isDocument && !it.isAudio && it.magic.status != MagicStatus.DISGUISED_FILE }
            OnlineMediaFilter.DOCS -> baseItems.filter { (it.isDocument || it.isAudio) && it.magic.status != MagicStatus.DISGUISED_FILE }
            OnlineMediaFilter.DISGUISED -> baseItems.filter { it.magic.status == MagicStatus.DISGUISED_FILE }
        }
    }
    val selectedItems = remember(visibleItems, selectedIds) {
        visibleItems.filter { it.id in selectedIds }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            state.loading && state.items.isEmpty() -> NexoraShimmerGrid(columns = columns, contentPadding = padding)
            !state.connected -> OnlineConnectEmptyState(source, state, settings, onOpenTelegramLogin, onOpenProviderSettings)
            baseItems.isEmpty() -> Column(Modifier.fillMaxSize().padding(padding)) {
                if (source != GallerySource.LOCAL && (source != GallerySource.TELEGRAM || auth.ready)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (source == GallerySource.TELEGRAM && auth.ready) {
                            val readCount = settings.readChatIds.ifEmpty { setOf(settings.cloudChatId) }.size
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(t.accent.copy(alpha = 0.16f))
                                    .pressable { showChannelChecklist = true }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.FilterList, "Pilih channel", tint = t.accent, modifier = Modifier.size(16.dp))
                                Text("Channel ($readCount)", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                        val logoutLabel = when (source) {
                            GallerySource.TELEGRAM -> "Logout Akun ${auth.accountSummary()}"
                            GallerySource.GOOGLE_DRIVE -> "Logout ${settings.str("gdrive_email").ifBlank { "Google Drive" }}"
                            GallerySource.GITHUB -> "Logout ${settings.str("gh_user").ifBlank { "GitHub" }}"
                            GallerySource.WEBDAV -> "Logout WebDAV"
                            GallerySource.FTP_SFTP -> "Logout ${settings.str("ftp_protocol", "SFTP")}"
                            GallerySource.S3 -> "Logout S3 / R2"
                            GallerySource.DROPBOX -> "Logout ${settings.str("dropbox_email").ifBlank { "Dropbox" }}"
                            GallerySource.LOCAL -> ""
                        }
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Color(0xFFDC2626).copy(alpha = 0.14f))
                                .pressable { showLogoutConfirm = true }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("online_empty_logout_chip_${source.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, "Logout", tint = Color(0xFFDC2626), modifier = Modifier.size(16.dp))
                            Text(logoutLabel, color = Color(0xFFDC2626), fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
                EmptyState(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "Belum ada berkas di ${source.displayName}",
                    message = "Foto, video, audio, dan dokumen yang tersimpan di ${source.displayName} akan muncul di sini.",
                    actionLabel = "Muat ulang",
                    onAction = { CloudGalleryStore.load(source, settings, force = true) },
                )
            }
            else -> CloudMediaGrid(
                items = visibleItems,
                settings = settings,
                columns = columns,
                contentPadding = padding,
                onOpen = onOpen,
                state = gridState,
                groupByDay = true,
                selectedIds = selectedIds,
                onLongPress = { item -> selectedIds = selectedIds + item.id },
                onToggle = { item ->
                    selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                },
                headerContent = {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (source == GallerySource.TELEGRAM && auth.ready) {
                                val readCount = settings.readChatIds.ifEmpty { setOf(settings.cloudChatId) }.size
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(t.accent.copy(alpha = 0.18f))
                                        .pressable { showChannelChecklist = true }
                                        .padding(horizontal = 13.dp, vertical = 7.dp)
                                        .testTag("tg_channel_checklist_chip"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(Icons.Rounded.FilterList, "Channel Telegram", tint = t.accent, modifier = Modifier.size(15.dp))
                                    Text(
                                        if (readCount > 1) "Channel ($readCount)" else "Channel",
                                        color = t.accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                    )
                                }
                            }
                            OnlineMediaFilter.entries.forEach { f ->
                                val sel = f == filter
                                val label = when {
                                    f == OnlineMediaFilter.DISGUISED && disguisedCount > 0 -> "${f.label} ($disguisedCount)"
                                    f == OnlineMediaFilter.DOCS && docsCount > 0 -> "${f.label} ($docsCount)"
                                    else -> f.label
                                }
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.72f))
                                        .pressable { filter = f }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        label,
                                        color = if (sel) Color.White else t.palette.text,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                    )
                                }
                            }
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(t.palette.surface.copy(alpha = 0.72f))
                                    .pressable { CloudGalleryStore.load(source, settings, force = true) }
                                    .testTag("online_refresh_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Refresh, "Muat ulang ${source.displayName}", tint = t.palette.text, modifier = Modifier.size(18.dp))
                            }
                            if (source != GallerySource.LOCAL && (source != GallerySource.TELEGRAM || auth.ready)) {
                                val logoutLabel = when (source) {
                                    GallerySource.TELEGRAM -> "Logout Akun ${auth.accountSummary()}"
                                    GallerySource.GOOGLE_DRIVE -> "Logout ${settings.str("gdrive_email").ifBlank { "Drive" }}"
                                    GallerySource.GITHUB -> "Logout ${settings.str("gh_user").ifBlank { "GitHub" }}"
                                    GallerySource.WEBDAV -> "Logout WebDAV"
                                    GallerySource.FTP_SFTP -> "Logout ${settings.str("ftp_protocol", "SFTP")}"
                                    GallerySource.S3 -> "Logout S3/R2"
                                    GallerySource.DROPBOX -> "Logout Dropbox"
                                    GallerySource.LOCAL -> ""
                                }
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Color(0xFFDC2626).copy(alpha = 0.14f))
                                        .pressable { showLogoutConfirm = true }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                        .testTag("online_logout_chip_${source.name.lowercase()}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Logout, "Logout", tint = Color(0xFFDC2626), modifier = Modifier.size(15.dp))
                                    Text(
                                        logoutLabel,
                                        color = Color(0xFFDC2626),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                },
            )
        }

        CloudSelectionToolbar(
            selectedItems = selectedItems,
            source = source,
            settings = settings,
            onClear = { selectedIds = emptySet() },
            onOpenTelegramLogin = onOpenTelegramLogin,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (showChannelChecklist) {
        TelegramChannelChecklistSheet(
            settings = settings,
            onDismiss = { showChannelChecklist = false },
        )
    }

    if (showLogoutConfirm) {
        val summary = when (source) {
            GallerySource.TELEGRAM -> auth.accountSummary()
            GallerySource.GOOGLE_DRIVE -> settings.str("gdrive_email").ifBlank { "Google Drive" }
            GallerySource.GITHUB -> settings.str("gh_user").ifBlank { "GitHub" }
            GallerySource.WEBDAV -> settings.str("webdav_url").ifBlank { "WebDAV" }
            GallerySource.FTP_SFTP -> settings.str("ftp_host").ifBlank { "FTP/SFTP" }
            GallerySource.S3 -> settings.str("s3_bucket").ifBlank { "S3/R2" }
            GallerySource.DROPBOX -> settings.str("dropbox_email").ifBlank { "Dropbox" }
            GallerySource.LOCAL -> ""
        }
        val confirmBody = when (source) {
            GallerySource.TELEGRAM -> "Yakin ingin keluar dari akun $summary? Sesi lokal akan dihapus dan Anda perlu memasukkan nomor telepon serta kode OTP untuk masuk kembali."
            GallerySource.GOOGLE_DRIVE -> "Yakin ingin logout dari $summary? Token & cache lokal Google Drive akan dihapus tanpa menghapus file asli di Google Drive."
            GallerySource.GITHUB -> "Yakin ingin logout dari $summary? Token OAuth/PAT & cache repositori GitHub di perangkat akan dihapus."
            GallerySource.WEBDAV -> "Yakin ingin logout dari $summary? Kredensial & cache lokal WebDAV akan dihapus tanpa menghapus berkas di server."
            GallerySource.FTP_SFTP -> "Yakin ingin memutuskan koneksi $summary? Kredensial FTP/SFTP lokal akan dihapus."
            GallerySource.S3 -> "Yakin ingin memutuskan koneksi bucket $summary? Access Key & Secret Key lokal akan dihapus."
            GallerySource.DROPBOX -> "Yakin ingin logout dari $summary? Token OAuth Dropbox lokal akan dihapus."
            GallerySource.LOCAL -> ""
        }
        AlertDialog(
            onDismissRequest = { if (!loggingOut) showLogoutConfirm = false },
            title = { Text("Konfirmasi Logout ${source.displayName}") },
            text = { Text(confirmBody) },
            confirmButton = {
                TextButton(
                    enabled = !loggingOut,
                    onClick = {
                        showLogoutConfirm = false
                        loggingOut = true
                        scope.launch {
                            runCatching {
                                when (source) {
                                    GallerySource.TELEGRAM -> Graph.td.logoutAndWipe {
                                        settings.clearTelegramAuthData()
                                        CloudGalleryStore.clearSource(GallerySource.TELEGRAM)
                                    }
                                    GallerySource.GOOGLE_DRIVE -> GoogleAuthManager.signOutProvider(ctx, settings, SettingsStore.PROVIDER_GDRIVE)
                                    GallerySource.GITHUB -> GitHubAuthManager.logout(settings)
                                    GallerySource.WEBDAV -> settings.clearProviderSession(SettingsStore.PROVIDER_WEBDAV)
                                    GallerySource.FTP_SFTP -> settings.clearProviderSession(SettingsStore.PROVIDER_FTP)
                                    GallerySource.S3 -> settings.clearProviderSession(SettingsStore.PROVIDER_S3)
                                    GallerySource.DROPBOX -> DropboxAuthManager.logout(settings)
                                    GallerySource.LOCAL -> Unit
                                }
                            }.onSuccess {
                                Toast.makeText(ctx, "Sesi ${source.displayName} telah dibersihkan", Toast.LENGTH_SHORT).show()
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
                TextButton(enabled = !loggingOut, onClick = { showLogoutConfirm = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
fun OnlineSafeView(
    source: GallerySource,
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenTelegramLogin: () -> Unit,
) {
    val initialPart = when (source) {
        GallerySource.GOOGLE_DRIVE -> SafePartition.GOOGLE_DRIVE
        GallerySource.GITHUB -> SafePartition.GITHUB
        GallerySource.TELEGRAM -> SafePartition.TELEGRAM
        GallerySource.WEBDAV -> SafePartition.WEBDAV
        GallerySource.FTP_SFTP -> SafePartition.FTP_SFTP
        GallerySource.S3 -> SafePartition.S3
        GallerySource.DROPBOX -> SafePartition.DROPBOX
        GallerySource.LOCAL -> SafePartition.LOCAL
    }
    SafeScreen(
        settings = settings,
        padding = padding,
        initialPartition = initialPart,
        onOpenCloud = onOpen,
    )
}

@Composable
fun OnlineAlbumsView(
    source: GallerySource,
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onOpenProviderSettings: ((GallerySource) -> Unit)? = null,
) {
    val t = Nx.tokens
    val state = CloudGalleryStore.stateOf(source)
    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val baseItems = remember(state.items, safeEntries, source) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(source)
        state.items.filter { it.id !in hidden }
    }
    var selectedAlbum by rememberSaveable(source) { mutableStateOf<String?>(null) }
    var selectedIds by remember(source, selectedAlbum) { mutableStateOf(emptySet<String>()) }

    val albums = remember(baseItems, state.albumNames) {
        val grouped = baseItems.groupBy { it.folder }.toMutableMap()
        if (source == GallerySource.TELEGRAM) {
            state.albumNames.forEach { name ->
                if (name.isNotBlank() && !grouped.containsKey(name)) grouped[name] = emptyList()
            }
        }
        grouped.entries.sortedByDescending { it.value.size }
    }

    BackHandler(enabled = selectedIds.isNotEmpty()) { selectedIds = emptySet() }
    BackHandler(enabled = selectedAlbum != null && selectedIds.isEmpty()) { selectedAlbum = null }

    when {
        state.loading && state.items.isEmpty() -> NexoraShimmerGrid(columns = columns, contentPadding = padding)
        !state.connected -> OnlineConnectEmptyState(source, state, settings, onOpenTelegramLogin, onOpenProviderSettings)
        selectedAlbum != null -> {
            val current = selectedAlbum!!
            val albumItems = remember(baseItems, current) { baseItems.filter { it.folder == current } }
            val selectedItems = remember(albumItems, selectedIds) { albumItems.filter { it.id in selectedIds } }
            Box(Modifier.fillMaxSize()) {
                CloudMediaGrid(
                    items = albumItems,
                    settings = settings,
                    columns = columns,
                    contentPadding = padding,
                    onOpen = onOpen,
                    groupByDay = true,
                    selectedIds = selectedIds,
                    onLongPress = { item -> selectedIds = selectedIds + item.id },
                    onToggle = { item ->
                        selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                    },
                    headerContent = {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            GlassSurface(
                                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(16.dp),
                                onClick = { selectedAlbum = null },
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali ke album", tint = t.accent, modifier = Modifier.size(20.dp))
                                    Text(current, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("${albumItems.size} item", color = t.palette.muted, fontSize = 12.sp)
                                }
                            }
                        }
                    },
                )
                CloudSelectionToolbar(
                    selectedItems = selectedItems,
                    source = source,
                    settings = settings,
                    onClear = { selectedIds = emptySet() },
                    onOpenTelegramLogin = onOpenTelegramLogin,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        albums.isEmpty() -> EmptyState(
            icon = Icons.Rounded.Collections,
            title = "Belum ada folder di ${source.displayName}",
            message = "Folder, repositori, atau channel media dari ${source.displayName} akan dikelompokkan otomatis di sini.",
        )
        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.testTag("online_albums_grid"),
        ) {
            itemsIndexed(albums, key = { _, e -> e.key }) { i, entry ->
                val cover = entry.value.firstOrNull { it.magic.status != MagicStatus.DISGUISED_FILE } ?: entry.value.firstOrNull()
                Column(Modifier.staggerIn(i)) {
                    GlassSurface(
                        Modifier.fillMaxWidth().aspectRatio(1f),
                        shape = RoundedCornerShape(t.radius),
                        onClick = { selectedAlbum = entry.key },
                    ) {
                        if (cover != null) {
                            CloudThumb(cover, settings, 360, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(t.radius)))
                        } else {
                            Box(Modifier.fillMaxSize().background(t.palette.variant), contentAlignment = Alignment.Center) {
                                Icon(source.icon, entry.key, tint = t.accent.copy(alpha = 0.7f), modifier = Modifier.size(38.dp))
                            }
                        }
                    }
                    Text(
                        entry.key,
                        color = t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                    )
                    Text(
                        "${entry.value.size} item",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}

internal fun cloudMatchesQuery(item: CloudMediaItem, query: String): Boolean {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return true
    val (hms, compact, dateLbl) = com.nexoracloud.app.data.index.NexoraIndexDb.formatTimeTokens(item.dateMs)
    val norm = com.nexoracloud.app.data.index.NexoraIndexDb.normalizeForSearch(item.name)
    val hay = buildString {
        append(norm).append(' ')
        append(item.folder.lowercase()).append(' ')
        append(item.originChatTitle.lowercase()).append(' ')
        append(item.caption.lowercase()).append(' ')
        append(item.labels.joinToString(" ").lowercase()).append(' ')
        append(hms).append(' ').append(compact).append(' ').append(dateLbl)
    }
    return tokens.all { tok ->
        val clean = tok.replace(":", "").replace("-", "")
        tok in hay || (clean.isNotEmpty() && clean in hay)
    }
}

@Composable
fun OnlineSearchView(
    source: GallerySource,
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenOrbit: () -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onOpenProviderSettings: ((GallerySource) -> Unit)? = null,
) {
    val t = Nx.tokens
    val state = CloudGalleryStore.stateOf(source)
    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val indexTick by Graph.indexDb.indexTick.collectAsState()
    var query by rememberSaveable(source) { mutableStateOf("") }
    var filter by rememberSaveable(source) { mutableStateOf(OnlineSearchFilter.ALL) }
    var selectedIds by remember(source) { mutableStateOf(emptySet<String>()) }
    var serverHits by remember(source, query) { mutableStateOf<List<CloudMediaItem>>(emptyList()) }
    var serverSearching by remember(source, query) { mutableStateOf(false) }

    LaunchedEffect(source, query, state.connected) {
        val q = query.trim()
        if (source != GallerySource.TELEGRAM || !state.connected || q.length < 2) {
            serverHits = emptyList()
            serverSearching = false
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(350L)
        serverSearching = true
        serverHits = runCatching { CloudGalleryStore.searchTelegramServer(settings, q) }.getOrDefault(emptyList())
        serverSearching = false
    }

    val matchedKeys = remember(source, query, indexTick, serverHits) {
        if (query.isBlank()) emptySet()
        else runCatching { Graph.indexDb.matchingKeysForQuery(query, source) }.getOrDefault(emptySet())
    }

    BackHandler(enabled = selectedIds.isNotEmpty()) { selectedIds = emptySet() }

    val results = remember(state.items, serverHits, safeEntries, source, query, filter, matchedKeys) {
        val hidden = Graph.safeRegistry.hiddenCloudIds(source)
        val combined = LinkedHashMap<String, CloudMediaItem>()
        state.items.forEach { if (it.id !in hidden) combined[it.id] = it }
        serverHits.forEach { if (it.id !in hidden && !combined.containsKey(it.id)) combined[it.id] = it }

        combined.values.filter { item ->
            val key = com.nexoracloud.app.data.index.NexoraIndexDb.cloudItemKey(source, item.id)
            val matchQuery = query.isBlank() || key in matchedKeys || cloudMatchesQuery(item, query)
            val isArch = com.nexoracloud.app.data.MagicBytesInspector.isArchiveNameOrLabel(item.name, item.magic)
            val matchFilter = when (filter) {
                OnlineSearchFilter.ALL -> true
                OnlineSearchFilter.PHOTO -> !item.isVideo && !item.isAudio && !item.isDocument && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.VIDEO -> item.isVideo && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.AUDIO -> item.isAudio && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.DOCS -> item.isDocument && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.ARCHIVE -> isArch
                OnlineSearchFilter.DISGUISED -> item.magic.status == MagicStatus.DISGUISED_FILE
            }
            matchQuery && matchFilter
        }.sortedByDescending { it.dateMs }
    }
    val selectedItems = remember(results, selectedIds) { results.filter { it.id in selectedIds } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().fillMaxSize()) {
            GlassSurface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                shape = CircleShape,
                strong = true,
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(source.searchPlaceholder, color = t.palette.muted) },
                    leadingIcon = { Icon(Icons.Rounded.Search, "Cari", tint = t.palette.muted) },
                    trailingIcon = {
                        IconButton(onClick = onOpenOrbit) {
                            Icon(source.icon, "Ganti sumber: ${source.displayName}", tint = t.accent)
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = t.accent,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("online_search_input"),
                )
            }
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 4.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OnlineSearchFilter.entries.forEach { f ->
                    val sel = f == filter
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.7f))
                            .pressable { filter = f }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(f.label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }

            if (source == GallerySource.TELEGRAM && (serverSearching || serverHits.isNotEmpty())) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (serverSearching) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = t.accent,
                            strokeWidth = 2.dp,
                        )
                        Text(
                            "Mencari di seluruh channel Telegram…",
                            color = t.palette.muted,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    } else if (serverHits.isNotEmpty()) {
                        Text(
                            "Pencarian hybrid Telegram: ${serverHits.size} berkas ditemukan dari server",
                            color = t.accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            when {
                state.loading && state.items.isEmpty() -> NexoraShimmerGrid(columns = columns, contentPadding = padding)
                !state.connected -> OnlineConnectEmptyState(source, state, settings, onOpenTelegramLogin, onOpenProviderSettings)
                results.isEmpty() && !serverSearching -> EmptyState(
                    Icons.Rounded.Search,
                    "Tidak ada hasil",
                    "Coba kata kunci lain (nama, jam 1950, -lbl-, kota, atau objek) di ${source.displayName}.",
                )
                else -> CloudMediaGrid(
                    items = results,
                    settings = settings,
                    columns = columns,
                    contentPadding = padding,
                    onOpen = onOpen,
                    selectedIds = selectedIds,
                    onLongPress = { item -> selectedIds = selectedIds + item.id },
                    onToggle = { item ->
                        selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                    },
                )
            }
        }

        CloudSelectionToolbar(
            selectedItems = selectedItems,
            source = source,
            settings = settings,
            onClear = { selectedIds = emptySet() },
            onOpenTelegramLogin = onOpenTelegramLogin,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
