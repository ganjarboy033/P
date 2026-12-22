package com.nexoracloud.app.ui.screens

import android.app.Activity
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.data.formatDurationMs
import com.nexoracloud.app.data.sync.CrossCloudSyncEngine
import com.nexoracloud.app.data.sync.SafeDeleteTarget
import com.nexoracloud.app.data.sync.SyncedFileEntry
import com.nexoracloud.app.ui.components.CosmicDestinationSheet
import com.nexoracloud.app.ui.components.CosmicTransferMode
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.NexoraPlayerControlBar
import com.nexoracloud.app.ui.components.NexoraPlayerState
import com.nexoracloud.app.ui.components.NexoraVideoPlayer
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SafeDeleteSheet
import com.nexoracloud.app.ui.components.nxSpring
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.DownloadLocationBus
import com.nexoracloud.app.util.ImageQualityManager
import com.nexoracloud.app.util.PhotoQualityMode
import com.nexoracloud.app.util.copyToDownloads
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun DocumentPreviewCard(
    item: CloudMediaItem,
    onTap: () -> Unit,
    onDownload: () -> Unit,
) {
    val t = Nx.tokens
    val disguised = item.magic.status == MagicStatus.DISGUISED_FILE
    val icon = when {
        disguised -> Icons.Rounded.WarningAmber
        com.nexoracloud.app.data.MagicBytesInspector.isArchiveNameOrLabel(item.name, item.magic) -> Icons.Rounded.FolderZip
        item.mime.contains("pdf", true) || item.name.endsWith(".pdf", true) -> Icons.Rounded.PictureAsPdf
        item.name.substringAfterLast('.', "").lowercase() in setOf("zip", "rar", "7z", "tar", "gz", "apk") -> Icons.Rounded.FolderZip
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassSurface(strong = true, shape = RoundedCornerShape(28.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (disguised) Color(0xFFF59E0B).copy(alpha = 0.2f) else t.accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, item.name, tint = if (disguised) Color(0xFFF59E0B) else t.accent, modifier = Modifier.size(38.dp))
                }
                Text(
                    item.name,
                    color = t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    "${humanSize(item.sizeBytes)} • ${item.mime}",
                    color = t.palette.muted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                if (item.magic.detectedLabel.isNotBlank()) {
                    Text(
                        item.magic.detectedLabel,
                        color = if (disguised) Color(0xFFF59E0B) else t.accent,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                PrimaryButton("Unduh ke Perangkat", onDownload, Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun ZoomableCloudImage(
    item: CloudMediaItem,
    settings: SettingsStore,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    onQualityLabel: (String) -> Unit,
) {
    val ctx = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var zoomUpgraded by remember(item.id) { mutableStateOf(false) }
    var manualLoadFull by remember(item.id) { mutableStateOf(false) }
    var retryTick by remember(item.id) { mutableStateOf(0) }
    var downloadFailed by remember(item.id) { mutableStateOf(false) }
    var loadingFull by remember(item.id) { mutableStateOf(false) }
    val off = Nx.tokens.motion == MotionLevel.OFF
    val animScale by animateFloatAsState(scale, nxSpring(off, 0.85f, 400f), label = "czoom")

    val baseMode = remember(settings) { ImageQualityManager.currentMode(settings) }
    val autoRotate = remember(settings) { ImageQualityManager.exifAutoRotate(settings) }
    val filterQ = remember(settings) { ImageQualityManager.filterQuality(settings) }
    val canZoomUpgrade = remember(settings) { ImageQualityManager.zoomUpgradeFull(settings) }
    val autoDownloadFull = remember(settings) { ImageQualityManager.cloudFullAuto(settings) }
    val activeMode = if (zoomUpgraded && canZoomUpgrade && (baseMode == PhotoQualityMode.SAVER || baseMode == PhotoQualityMode.STANDARD)) {
        PhotoQualityMode.SHARP
    } else {
        baseMode
    }
    val hasLocalFile = remember(item.id, item.cachedOffline) {
        CloudGalleryStore.offlineCacheFile(ctx, item).let { it.isFile && it.length() > 0L }
    }
    val shouldLoadFull = autoDownloadFull || hasLocalFile || manualLoadFull || zoomUpgraded

    var fullBitmap by remember(item.id, item.cachedOffline) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(item.id, item.cachedOffline, activeMode, autoRotate, shouldLoadFull, retryTick) {
        if (!shouldLoadFull) {
            onQualityLabel("Thumb (Hemat Kuota)")
            return@LaunchedEffect
        }
        loadingFull = true
        downloadFailed = false
        val decoded = withContext(Dispatchers.IO) {
            val file = CloudGalleryStore.offlineCacheFile(ctx, item).takeIf { it.isFile && it.length() > 0L }
                ?: runCatching { CloudGalleryStore.downloadToPreviewFile(ctx, settings, item) }.getOrNull()
            if (file != null && file.isFile && file.length() > 0L) {
                ImageQualityManager.decodeFileSharp(
                    file = file,
                    mode = activeMode,
                    autoRotate = autoRotate,
                    cacheKey = "cloud:${item.source.name}:${item.id}",
                )
            } else {
                null
            }
        }
        loadingFull = false
        if (decoded != null) {
            fullBitmap = decoded.bitmap.asImageBitmap()
            onQualityLabel(decoded.label)
        } else {
            downloadFailed = true
            onQualityLabel("Thumb (Fallback)")
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            if (canZoomUpgrade) zoomUpgraded = true
                        }
                        onZoomChanged(scale > 1.05f)
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (event.changes.size >= 2 || scale > 1.05f) {
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            if (scale > 1.35f && canZoomUpgrade) zoomUpgraded = true
                            offset = if (scale > 1.02f) offset + pan else Offset.Zero
                            onZoomChanged(scale > 1.05f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (scale <= 1.05f) {
                        scale = 1f
                        offset = Offset.Zero
                        onZoomChanged(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = fullBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                filterQuality = filterQ,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = animScale
                    scaleY = animScale
                    translationX = offset.x
                    translationY = offset.y
                },
            )
        } else {
            CloudThumb(
                item = item,
                settings = settings,
                px = 720,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
            if (loadingFull) {
                CircularProgressIndicator(color = Nx.tokens.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(34.dp))
            } else if (!shouldLoadFull) {
                PrimaryButton(
                    text = "Muat HD (${humanSize(item.sizeBytes)})",
                    onClick = { manualLoadFull = true },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 148.dp),
                )
            } else if (downloadFailed) {
                PrimaryButton(
                    text = "Gagal muat HD • Coba lagi",
                    onClick = { retryTick++ },
                    tonal = true,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 148.dp),
                )
            }
        }
    }
}

@Composable
private fun CloudVideoPage(
    item: CloudMediaItem,
    settings: SettingsStore,
    isActivePage: Boolean,
    isAudio: Boolean,
    showCenterPlayButton: Boolean,
    fullscreenExpanded: Boolean,
    onToggleControls: () -> Unit,
    onPlayerStateReady: (NexoraPlayerState) -> Unit,
    onPlayerStateRemoved: (NexoraPlayerState) -> Unit,
) {
    val ctx = LocalContext.current
    var resolvedSource by remember(item.id, item.cachedOffline) {
        mutableStateOf<Pair<Uri, Map<String, String>>?>(null)
    }
    LaunchedEffect(item.id, item.cachedOffline) {
        val cached = CloudGalleryStore.offlineCacheFile(ctx, item).takeIf { it.isFile && it.length() > 0L }
            ?: item.localPath.takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.isFile && it.length() > 0L }
        resolvedSource = when {
            cached != null -> Uri.fromFile(cached) to emptyMap()
            item.source == GallerySource.GOOGLE_DRIVE -> {
                val (url, headers) = DriveApi.mediaStreamInfo(settings.str("gdrive_token"), item.id)
                Uri.parse(url) to headers
            }
            item.source == GallerySource.GITHUB -> {
                val (url, headers) = GitHubApi.mediaStreamInfo(
                    settings.str("gh_repo"),
                    settings.str("gh_branch", "main").ifEmpty { "main" },
                    settings.str("gh_token"),
                    item.id,
                )
                Uri.parse(url) to headers
            }
            item.source == GallerySource.WEBDAV -> {
                val (url, headers) = WebDavApi.mediaStreamInfo(
                    settings.str("webdav_url"),
                    settings.str("webdav_user"),
                    settings.str("webdav_pass"),
                    item.id,
                )
                Uri.parse(url) to headers
            }
            item.source == GallerySource.S3 -> {
                val (url, headers) = S3Api.mediaStreamInfo(S3Config.fromSettings(settings), item.id)
                Uri.parse(url) to headers
            }
            item.source == GallerySource.DROPBOX -> runCatching {
                val link = DropboxAuthManager.withFreshToken(settings) { tok -> DropboxApi.getTemporaryLink(tok, item.id) }
                Uri.parse(link) to emptyMap<String, String>()
            }.getOrNull()
            else -> runCatching {
                val file = CloudGalleryStore.downloadToPreviewFile(ctx, settings, item)
                Uri.fromFile(file) to emptyMap<String, String>()
            }.getOrNull()
        }
    }

    val src = resolvedSource
    if (src == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CloudThumb(item, settings, 720, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            CircularProgressIndicator(color = Nx.tokens.accent, strokeWidth = 3.dp, modifier = Modifier.size(44.dp))
        }
    } else {
        NexoraVideoPlayer(
            mediaUri = src.first,
            httpHeaders = src.second,
            isActivePage = isActivePage,
            isAudio = isAudio,
            showCenterPlayButton = showCenterPlayButton,
            fullscreenExpanded = fullscreenExpanded,
            onToggleControls = onToggleControls,
            onPlayerStateReady = onPlayerStateReady,
            onPlayerStateRemoved = onPlayerStateRemoved,
        )
    }
}

private fun isPlayableCloudMedia(item: CloudMediaItem): Boolean {
    val isAudio = item.isAudio || item.mime.startsWith("audio/", ignoreCase = true)
    return (item.isVideo || isAudio) && item.magic.status != MagicStatus.DISGUISED_FILE
}

@Composable
fun CloudMediaViewer(
    items: List<CloudMediaItem>,
    startIndex: Int,
    settings: SettingsStore,
    onClose: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val source = items.firstOrNull()?.source ?: return
    val storeItems = CloudGalleryStore.stateOf(source).items
    val liveById = remember(storeItems) { storeItems.associateBy { it.id } }
    var removedIds by remember { mutableStateOf(setOf<String>()) }
    val liveItems = remember(items, liveById, removedIds) {
        items.filterNot { it.id in removedIds }.map { liveById[it.id] ?: it }
    }
    if (liveItems.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val pager = rememberPagerState(initialPage = startIndex.coerceIn(0, liveItems.size - 1)) { liveItems.size }
    var chrome by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var videoFullscreen by remember { mutableStateOf(false) }
    var qualityBadge by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val showResBadge = remember(settings) { ImageQualityManager.showResBadge(settings) }
    var fullscreenControlsVisible by remember { mutableStateOf(true) }
    var activePlayerState by remember { mutableStateOf<NexoraPlayerState?>(null) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var infoItem by remember { mutableStateOf<CloudMediaItem?>(null) }
    var infoRows by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var safeDeleteEntries by remember { mutableStateOf<List<SyncedFileEntry>?>(null) }
    var pendingLocalDeleteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var transferDialog by remember { mutableStateOf<Pair<CloudMediaItem, CosmicTransferMode>?>(null) }

    val localDeleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK && pendingLocalDeleteIds.isNotEmpty()) {
            val ids = pendingLocalDeleteIds.map { com.nexoracloud.app.data.index.NexoraIndexDb.localItemKey(it) }
            runCatching { Graph.indexDb.removeItems(ids) }
            Toast.makeText(ctx, "${pendingLocalDeleteIds.size} berkas lokal dihapus aman", Toast.LENGTH_SHORT).show()
        }
        pendingLocalDeleteIds = emptySet()
    }

    val current = liveItems.getOrNull(pager.currentPage)
    val currentPlayable = current?.let(::isPlayableCloudMedia) == true
    val bottomPlayerState = if (currentPlayable) activePlayerState else null

    BackHandler(enabled = videoFullscreen) {
        videoFullscreen = false
        chrome = true
    }

    LaunchedEffect(infoItem) {
        val target = infoItem ?: return@LaunchedEffect
        val cached = CloudGalleryStore.offlineCacheFile(ctx, target).takeIf { it.isFile && it.length() > 0L }
            ?: target.localPath.takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.isFile && it.length() > 0L }
        val probed = if (target.isVideo && cached != null) {
            withContext(Dispatchers.IO) { probeFileVideoMetrics(cached) }
        } else emptyMap()

        val rows = ArrayList<Pair<String, String>>()
        rows += "Nama Berkas" to target.name
        rows += "Sumber Cloud" to target.source.displayName
        if (target.originChatTitle.isNotBlank()) rows += "Channel Asal" to target.originChatTitle
        rows += "Folder / Repo / Channel" to target.folder
        rows += "ID / Jalur Cloud" to target.id
        if (target.sha.isNotBlank()) rows += "SHA / Hash" to target.sha
        rows += "Ukuran" to humanSize(target.sizeBytes)
        rows += "Tanggal & Jam" to formatViewerTimestamp(target.dateMs)
        if (target.width > 0 && target.height > 0) rows += "Resolusi" to "${target.width} × ${target.height}"
        else probed["Resolusi"]?.let { rows += "Resolusi" to it }
        if (target.durationMs > 0L) rows += "Durasi" to formatDurationMs(target.durationMs)
        probed["Bitrate"]?.let { rows += "Bitrate" to it }
        rows += "Status Cache" to if (target.cachedOffline) "Tercache offline" else "Streaming / Online"
        rows += "Validasi Magic Bytes" to (target.magic.detectedLabel.ifEmpty { target.magic.status.name })
        infoRows = rows
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.96f))) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            pageSpacing = 12.dp,
            userScrollEnabled = !zoomed && !videoFullscreen,
            key = { liveItems[it].id },
        ) { page ->
            val item = liveItems[page]
            val playable = isPlayableCloudMedia(item)
            val isAudio = item.isAudio || item.mime.startsWith("audio/", ignoreCase = true)
            if (playable) {
                CloudVideoPage(
                    item = item,
                    settings = settings,
                    isActivePage = page == pager.currentPage,
                    isAudio = isAudio,
                    showCenterPlayButton = if (videoFullscreen) fullscreenControlsVisible else chrome,
                    fullscreenExpanded = videoFullscreen,
                    onToggleControls = {
                        if (videoFullscreen) {
                            fullscreenControlsVisible = !fullscreenControlsVisible
                        } else {
                            chrome = !chrome
                        }
                    },
                    onPlayerStateReady = { activePlayerState = it },
                    onPlayerStateRemoved = { removed ->
                        if (activePlayerState === removed) activePlayerState = null
                    },
                )
            } else if (item.isDocument || item.magic.status == MagicStatus.DISGUISED_FILE) {
                DocumentPreviewCard(
                    item = item,
                    onTap = { chrome = !chrome },
                    onDownload = {
                        Graph.transfers.enqueueCloudDownloads(listOf(item), settings)
                        Toast.makeText(ctx, "Mengunduh ${item.name}", Toast.LENGTH_SHORT).show()
                    },
                )
            } else {
                ZoomableCloudImage(
                    item = item,
                    settings = settings,
                    onTap = { chrome = !chrome },
                    onZoomChanged = { zoomed = it },
                    onQualityLabel = { lbl ->
                        if (qualityBadge[item.id] != lbl) {
                            qualityBadge = qualityBadge + (item.id to lbl)
                        }
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = chrome && !videoFullscreen && current != null,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
        ) {
            current?.let { item ->
                val srcLabel = if (item.originChatTitle.isNotBlank()) {
                    "${item.source.displayName} (${item.originChatTitle})"
                } else {
                    item.source.displayName
                }
                val resPart = if (showResBadge) qualityBadge[item.id]?.let { " • $it" }.orEmpty() else ""
                ViewerTopHeader(
                    fileName = item.name,
                    metaLine = "${humanSize(item.sizeBytes)} • ${formatViewerTimestamp(item.dateMs)} • $srcLabel$resPart",
                    closeTestTag = "cloud_viewer_close",
                    onClose = onClose,
                    trailingContent = null,
                )
            }
        }

        val bottomVisible = current != null && (
            (chrome && !videoFullscreen) ||
                (videoFullscreen && fullscreenControlsVisible && bottomPlayerState != null)
            )
        AnimatedVisibility(
            visible = bottomVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
        ) {
            current?.let { item ->
                val dockActions = listOf(
                    DockAction("Unduh", Icons.Rounded.Download, "dock_unduh") {
                        DownloadLocationBus.dispatchOrAsk(
                            settings = settings,
                            title = "Unduh ${item.name}",
                            itemCount = 1,
                        ) { treeOverride ->
                            scope.launch {
                                busyLabel = "Mengunduh ${item.name}…"
                                runCatching {
                                    val file = CloudGalleryStore.downloadToPreviewFile(ctx, settings, item)
                                    copyToDownloads(ctx, file, item.name, item.mime, overrideTreeUri = treeOverride)
                                }.onSuccess {
                                    Graph.log.ok("Unduh ${item.name} dari ${item.source.displayName}")
                                    Toast.makeText(ctx, "Berhasil diunduh ke folder pilihan", Toast.LENGTH_SHORT).show()
                                }.onFailure { e ->
                                    Toast.makeText(ctx, e.message ?: "Gagal mengunduh", Toast.LENGTH_LONG).show()
                                }
                                busyLabel = null
                            }
                        }
                    },
                    DockAction(
                        label = "Tercache",
                        icon = Icons.Rounded.Bolt,
                        tag = "dock_tercache",
                        active = item.cachedOffline,
                    ) {
                        scope.launch {
                            if (item.cachedOffline) {
                                CloudGalleryStore.removeOfflineCache(ctx, item)
                                Toast.makeText(ctx, "Cache offline dihapus", Toast.LENGTH_SHORT).show()
                            } else {
                                busyLabel = "Menyimpan cache offline…"
                                runCatching { CloudGalleryStore.cacheOffline(ctx, settings, item) }
                                    .onSuccess { Toast.makeText(ctx, "Tersedia cepat secara offline", Toast.LENGTH_SHORT).show() }
                                    .onFailure { Toast.makeText(ctx, it.message ?: "Gagal membuat cache", Toast.LENGTH_SHORT).show() }
                                busyLabel = null
                            }
                        }
                    },
                    DockAction("Salin", Icons.Rounded.ContentCopy, "dock_salin") {
                        transferDialog = item to CosmicTransferMode.COPY
                    },
                    DockAction("Pindah", Icons.AutoMirrored.Rounded.DriveFileMove, "dock_pindah") {
                        transferDialog = item to CosmicTransferMode.MOVE
                    },
                    DockAction("Aman", Icons.Rounded.Lock, "dock_aman") {
                        val added = Graph.safeRegistry.protectCloudItems(listOf(item))
                        if (added > 0) {
                            Graph.log.ok("${item.name} dipindah ke partisi Aman ${item.source.displayName}")
                            Toast.makeText(ctx, "${item.name} disembunyikan ke Aman (tanpa unduh)", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(ctx, "${item.name} sudah ada di Aman", Toast.LENGTH_SHORT).show()
                        }
                        removedIds = removedIds + item.id
                    },
                    DockAction("Informasi", Icons.Rounded.Info, "dock_info") {
                        infoItem = item
                    },
                    DockAction("Bagikan", Icons.Rounded.Share, "dock_share") {
                        scope.launch {
                            busyLabel = "Menyiapkan berkas…"
                            runCatching { CloudGalleryStore.downloadToPreviewFile(ctx, settings, item) }
                                .onSuccess { file -> shareCachedFile(ctx, file, item.mime, item.name) }
                                .onFailure { Toast.makeText(ctx, it.message ?: "Gagal menyiapkan", Toast.LENGTH_SHORT).show() }
                            busyLabel = null
                        }
                    },
                    DockAction("Hapus", Icons.Rounded.Delete, "dock_delete", destructive = true) {
                        scope.launch {
                            busyLabel = "Memeriksa salinan sinkronisasi…"
                            safeDeleteEntries = CrossCloudSyncEngine.resolveForCloudItems(ctx, emptyList(), listOf(item))
                            busyLabel = null
                        }
                    },
                )
                ViewerBottomArea(
                    actions = dockActions,
                    showActions = chrome && !videoFullscreen,
                    playerControlBar = bottomPlayerState?.let { pState ->
                        {
                            NexoraPlayerControlBar(
                                state = pState,
                                fullscreenExpanded = videoFullscreen,
                                onToggleFullscreen = {
                                    videoFullscreen = !videoFullscreen
                                    if (videoFullscreen) fullscreenControlsVisible = true else chrome = true
                                },
                            )
                        }
                    },
                )
            }
        }

        busyLabel?.let { msg ->
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                GlassSurface(strong = true, shape = RoundedCornerShape(22.dp)) {
                    Row(
                        Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = t.accent, strokeWidth = 2.5.dp)
                        Text(msg, color = t.palette.text, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (infoItem != null) {
        MediaInfoDialog(
            title = "Informasi Berkas ${source.displayName}",
            rows = infoRows,
            onDismiss = { infoItem = null },
        )
    }

    transferDialog?.let { (item, mode) ->
        CosmicDestinationSheet(
            title = if (mode == CosmicTransferMode.MOVE) "Pindahkan ke Cloud Lain" else "Salin ke Cloud Lain",
            itemCount = 1,
            mode = mode,
            settings = settings,
            defaultFolder = item.folder,
            onDismiss = { transferDialog = null },
            onConfirm = { dest ->
                transferDialog = null
                Graph.transfers.enqueueCrossCloudTransfer(
                    items = listOf(item),
                    targetProvider = dest.provider,
                    targetChatId = dest.chatId,
                    targetFolder = dest.folder,
                    move = mode == CosmicTransferMode.MOVE,
                    settings = settings,
                )
                if (mode == CosmicTransferMode.MOVE) {
                    removedIds = removedIds + item.id
                }
                Toast.makeText(ctx, "${item.name} masuk antrean transfer", Toast.LENGTH_SHORT).show()
            },
        )
    }

    safeDeleteEntries?.let { entries ->
        SafeDeleteSheet(
            entries = entries,
            settings = settings,
            onDismiss = { safeDeleteEntries = null },
            onExecute = { target ->
                val snapshot = entries.toList()
                safeDeleteEntries = null
                scope.launch {
                    busyLabel = "Mengeksekusi Aman Dihapus…"
                    val res = CrossCloudSyncEngine.executeCloudAndPrepareLocal(ctx, settings, snapshot, target)
                    if (target == SafeDeleteTarget.CLOUD_ONLY || target == SafeDeleteTarget.ALL_LOCATIONS) {
                        val deletedCloudIds = snapshot.flatMap { e ->
                            e.cloudLocations.mapNotNull { it.cloudItem?.id }
                        }.toSet()
                        removedIds = removedIds + deletedCloudIds
                    }
                    if (res.cloudDeletedCount > 0) {
                        Graph.log.ok("Aman Dihapus: ${res.cloudDeletedCount} berkas cloud dihapus")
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
                    } else if (res.cloudDeletedCount > 0) {
                        Toast.makeText(ctx, "${res.cloudDeletedCount} salinan cloud dihapus aman", Toast.LENGTH_SHORT).show()
                    } else if (res.cloudFailedCount > 0) {
                        Toast.makeText(ctx, "${res.cloudFailedCount} berkas gagal dihapus", Toast.LENGTH_LONG).show()
                    }
                    busyLabel = null
                }
            },
        )
    }
}
