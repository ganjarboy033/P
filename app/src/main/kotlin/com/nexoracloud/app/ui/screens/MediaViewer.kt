package com.nexoracloud.app.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.formatDurationMs
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.MediaThumb
import com.nexoracloud.app.ui.components.NexoraPlayerControlBar
import com.nexoracloud.app.ui.components.NexoraPlayerState
import com.nexoracloud.app.ui.components.NexoraVideoPlayer
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.SlideToDeleteSheet
import com.nexoracloud.app.ui.components.nxSpring
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ImageQualityManager
import com.nexoracloud.app.util.PhotoQualityMode
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun ZoomableImage(
    item: MediaItem,
    settings: SettingsStore?,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    onQualityLabel: (String) -> Unit,
) {
    val ctx = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var zoomUpgraded by remember(item.id) { mutableStateOf(false) }
    val off = Nx.tokens.motion == MotionLevel.OFF
    val animScale by animateFloatAsState(scale, nxSpring(off, 0.85f, 400f), label = "zoom")

    val baseMode = remember(settings) { ImageQualityManager.currentMode(settings) }
    val autoRotate = remember(settings) { ImageQualityManager.exifAutoRotate(settings) }
    val filterQ = remember(settings) { ImageQualityManager.filterQuality(settings) }
    val canZoomUpgrade = remember(settings) { ImageQualityManager.zoomUpgradeFull(settings) }
    val activeMode = if (zoomUpgraded && canZoomUpgrade && (baseMode == PhotoQualityMode.SAVER || baseMode == PhotoQualityMode.STANDARD)) {
        PhotoQualityMode.SHARP
    } else {
        baseMode
    }

    var sharpBitmap by remember(item.id) {
        mutableStateOf(
            ImageQualityManager.getCached("local:${item.id}:${activeMode.id}:rot=$autoRotate")?.bitmap?.asImageBitmap(),
        )
    }

    LaunchedEffect(item.id, activeMode, autoRotate) {
        val decoded = ImageQualityManager.decodeUriSharp(
            ctx = ctx,
            uri = item.uri,
            mode = activeMode,
            autoRotate = autoRotate,
            cacheKey = "local:${item.id}",
        )
        if (decoded != null) {
            sharpBitmap = decoded.bitmap.asImageBitmap()
            onQualityLabel(decoded.label)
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
        val bmp = sharpBitmap
        val transformMod = Modifier.fillMaxSize().graphicsLayer {
            scaleX = animScale
            scaleY = animScale
            translationX = offset.x
            translationY = offset.y
        }
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                filterQuality = filterQ,
                modifier = transformMod,
            )
        } else {
            // Tampilkan pratinjau cepat selagi decoder full-res membaca berkas asli
            MediaThumb(
                item = item,
                px = 480,
                modifier = transformMod,
                contentScale = ContentScale.Fit,
                filterQuality = filterQ,
            )
        }
    }
}

private fun isLocalArchiveMedia(item: MediaItem): Boolean {
    val magic = MagicBytesInspector.getCachedLocal(item.id, item.size)
        ?: MagicBytesInspector.quickFilenameCheck(item.name)
    return MagicBytesInspector.isArchiveNameOrLabel(item.name, magic)
}

private fun isPlayableLocalMedia(item: MediaItem): Boolean {
    val magic = MagicBytesInspector.getCachedLocal(item.id, item.size)
        ?: MagicBytesInspector.quickFilenameCheck(item.name)
    val isAudio = item.mime.startsWith("audio/", ignoreCase = true)
    return (item.isVideo || isAudio) &&
        magic?.status != MagicStatus.DISGUISED_FILE &&
        !MagicBytesInspector.isArchiveNameOrLabel(item.name, magic)
}

@Composable
private fun LocalArchivePreviewCard(item: MediaItem, onTap: () -> Unit) {
    val t = Nx.tokens
    val magic = MagicBytesInspector.getCachedLocal(item.id, item.size)
        ?: MagicBytesInspector.quickFilenameCheck(item.name)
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
                        .background(t.accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        androidx.compose.material.icons.Icons.Rounded.FolderZip,
                        item.name,
                        tint = t.accent,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Text(
                    item.name,
                    color = t.palette.text,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Text(
                    "${humanSize(item.size)} • ${magic?.detectedLabel?.ifEmpty { "Arsip" } ?: "Arsip"}",
                    color = t.accent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun MediaViewer(
    items: List<MediaItem>,
    startIndex: Int,
    onClose: () -> Unit,
    onUpload: ((MediaItem) -> Unit)? = null,
    onMoveToVault: ((MediaItem) -> Unit)? = null,
    onDelete: ((MediaItem) -> Unit)? = null,
    settings: SettingsStore? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeItems = items.ifEmpty { return }
    val pager = rememberPagerState(initialPage = startIndex.coerceIn(0, safeItems.size - 1)) { safeItems.size }

    var chrome by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var videoFullscreen by remember { mutableStateOf(false) }
    var fullscreenControlsVisible by remember { mutableStateOf(true) }
    var activePlayerState by remember { mutableStateOf<NexoraPlayerState?>(null) }
    var infoItem by remember { mutableStateOf<MediaItem?>(null) }
    var infoRows by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var qualityBadge by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    val showResBadge = remember(settings) { ImageQualityManager.showResBadge(settings) }

    val current = safeItems.getOrNull(pager.currentPage)
    val currentPlayable = current?.let(::isPlayableLocalMedia) == true
    val bottomPlayerState = if (currentPlayable) activePlayerState else null

    BackHandler(enabled = videoFullscreen) {
        videoFullscreen = false
        chrome = true
    }

    LaunchedEffect(infoItem) {
        val target = infoItem ?: return@LaunchedEffect
        val magic = MagicBytesInspector.inspectLocalCached(ctx, target.id, target.size, target.uri, target.name, target.mime)
        val probed = if (target.isVideo) withContext(Dispatchers.IO) { probeLocalVideoMetrics(ctx, target.uri) } else emptyMap()
        val rows = ArrayList<Pair<String, String>>()
        rows += "Nama Berkas" to target.name
        rows += "Sumber" to "Lokal (Perangkat)"
        rows += "Album / Folder" to target.bucket
        rows += "Ukuran" to humanSize(target.size)
        rows += "Tanggal & Jam" to formatViewerTimestamp(target.dateMs)
        if (target.width > 0 && target.height > 0) rows += "Resolusi" to "${target.width} × ${target.height}"
        else probed["Resolusi"]?.let { rows += "Resolusi" to it }
        if (target.durationMs > 0L) rows += "Durasi" to formatDurationMs(target.durationMs)
        probed["Bitrate"]?.let { rows += "Bitrate" to it }
        probed["Lokasi"]?.let { rows += "Koordinat" to it }
        rows += "Jalur URI" to target.uri.toString()
        rows += "Tipe MIME" to target.mime.ifEmpty { "-" }
        rows += "Validasi Magic Bytes" to (magic.detectedLabel.ifEmpty { magic.status.name })
        infoRows = rows
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.96f))) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            pageSpacing = 12.dp,
            userScrollEnabled = !zoomed && !videoFullscreen,
            key = { safeItems[it].id },
        ) { page ->
            val item = safeItems[page]
            val playable = isPlayableLocalMedia(item)
            val isAudio = item.mime.startsWith("audio/", ignoreCase = true)

            if (playable) {
                NexoraVideoPlayer(
                    mediaUri = item.uri,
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
            } else if (isLocalArchiveMedia(item)) {
                LocalArchivePreviewCard(item = item, onTap = { chrome = !chrome })
            } else {
                ZoomableImage(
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

        // Top Header: Close + Title & Metadata (ukuran • tanggal • status) + Upload button
        AnimatedVisibility(
            visible = chrome && !videoFullscreen && current != null,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
        ) {
            current?.let { item ->
                val resPart = if (showResBadge) qualityBadge[item.id]?.let { " • $it" }.orEmpty() else ""
                ViewerTopHeader(
                    fileName = item.name,
                    metaLine = "${humanSize(item.size)} • ${formatViewerTimestamp(item.dateMs)} • Lokal$resPart",
                    closeTestTag = "viewer_close_button",
                    onClose = onClose,
                    trailingContent = if (onUpload != null) {
                        {
                            GlassSurface(
                                Modifier.height(48.dp).testTag("viewer_upload_button"),
                                shape = CircleShape,
                                strong = true,
                                onClick = { onUpload(item) },
                            ) {
                                Row(
                                    Modifier.height(48.dp).padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.Upload, "Unggah", tint = t.accent)
                                    Text("Unggah", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                            }
                        }
                    } else null,
                )
            }
        }

        // Bottom Vertical Column: Player Controls (only video/audio) stacked cleanly above 4-Action Dock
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
                    DockAction("Aman", Icons.Rounded.Lock, "dock_aman") {
                        onMoveToVault?.invoke(item)
                    },
                    DockAction("Informasi", Icons.Rounded.Info, "dock_info") {
                        infoRows = listOf("Memuat detail…" to item.name)
                        infoItem = item
                    },
                    DockAction("Bagikan", Icons.Rounded.Share, "dock_share") {
                        shareLocalMediaUri(ctx, item.uri, item.mime, item.name)
                    },
                    DockAction("Hapus", Icons.Rounded.Delete, "dock_delete", destructive = true) {
                        onDelete?.invoke(item)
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
    }

    if (infoItem != null) {
        MediaInfoDialog(
            title = "Informasi Media Lokal",
            rows = infoRows,
            onDismiss = { infoItem = null },
        )
    }
}
