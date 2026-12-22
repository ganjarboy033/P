package com.nexoracloud.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nexoracloud.app.ui.screens.ViewerTopHeader
import com.nexoracloud.app.ui.screens.formatViewerTimestamp
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Pratinjau layar penuh: gambar, video/audio (Media3), PDF (PdfRenderer), teks/kode. */
@Composable
fun FilePreviewDialog(
    title: String,
    file: File,
    mime: String,
    onDismiss: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    val isVideo = mime.startsWith("video/", ignoreCase = true)
    val isAudio = mime.startsWith("audio/", ignoreCase = true)
    val isPlayableMedia = isVideo || isAudio

    var chrome by remember { mutableStateOf(true) }
    var videoFullscreen by remember { mutableStateOf(false) }
    var fullscreenControlsVisible by remember { mutableStateOf(true) }
    var playerState by remember(file) { mutableStateOf<NexoraPlayerState?>(null) }

    val metaLine = remember(file, mime) {
        val kind = when {
            isVideo -> "Video"
            isAudio -> "Audio"
            mime.startsWith("image/", ignoreCase = true) -> "Foto"
            mime == "application/pdf" -> "PDF"
            mime.startsWith("text/", ignoreCase = true) || mime == "application/json" -> "Teks"
            else -> mime.ifBlank { "Berkas" }
        }
        "${humanSize(file.length())} • ${formatViewerTimestamp(file.lastModified())} • $kind"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BackHandler(enabled = videoFullscreen) {
            videoFullscreen = false
            chrome = true
        }

        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.96f))) {
            when {
                mime.startsWith("image/", ignoreCase = true) -> ImageBody(file) { chrome = !chrome }
                isPlayableMedia -> NexoraVideoPlayer(
                    mediaUri = Uri.fromFile(file),
                    isActivePage = true,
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
                    onPlayerStateReady = { playerState = it },
                    onPlayerStateRemoved = { removed ->
                        if (playerState === removed) playerState = null
                    },
                )
                mime == "application/pdf" -> PdfBody(file)
                mime.startsWith("text/", ignoreCase = true) || mime == "application/json" -> TextBody(file)
                else -> Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures(onTap = { chrome = !chrome }) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Tidak ada pratinjau untuk jenis berkas ini.\nGunakan Unduh untuk membukanya di aplikasi lain.",
                        color = Color.White,
                        modifier = Modifier.padding(32.dp),
                    )
                }
            }

            // Top Header with title + metadata (ukuran • tanggal • tipe)
            AnimatedVisibility(
                visible = chrome && !videoFullscreen,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
            ) {
                ViewerTopHeader(
                    fileName = title,
                    metaLine = metaLine,
                    closeTestTag = "file_preview_close",
                    onClose = onDismiss,
                )
            }

            // Bottom Column: Player control bar (only for video/audio) stacked above action buttons
            val activeControls = if (isPlayableMedia) playerState else null
            val bottomVisible = (chrome && !videoFullscreen) ||
                (videoFullscreen && fullscreenControlsVisible && activeControls != null)
            AnimatedVisibility(
                visible = bottomVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    activeControls?.let { pState ->
                        NexoraPlayerControlBar(
                            state = pState,
                            fullscreenExpanded = videoFullscreen,
                            onToggleFullscreen = {
                                videoFullscreen = !videoFullscreen
                                if (videoFullscreen) fullscreenControlsVisible = true else chrome = true
                            },
                        )
                    }
                    if (chrome && !videoFullscreen) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            actions()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageBody(file: File, onTap: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val settings = remember(ctx) { runCatching { com.nexoracloud.app.data.SettingsStore(ctx.applicationContext) }.getOrNull() }
    val baseMode = remember(settings) { com.nexoracloud.app.util.ImageQualityManager.currentMode(settings) }
    val autoRotate = remember(settings) { com.nexoracloud.app.util.ImageQualityManager.exifAutoRotate(settings) }
    val filterQ = remember(settings) { com.nexoracloud.app.util.ImageQualityManager.filterQuality(settings) }
    var bmp by remember(file, baseMode, autoRotate) { mutableStateOf<Bitmap?>(null) }
    var scale by remember(file) { androidx.compose.runtime.mutableFloatStateOf(1f) }
    var offset by remember(file) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    LaunchedEffect(file, baseMode, autoRotate) {
        bmp = com.nexoracloud.app.util.ImageQualityManager.decodeFileSharp(
            file = file,
            mode = baseMode,
            autoRotate = autoRotate,
            cacheKey = "preview:${file.absolutePath}",
        )?.bitmap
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
                            offset = androidx.compose.ui.geometry.Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2 || scale > 1.05f) {
                            var zoom = 1f
                            var panX = 0f
                            var panY = 0f
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                val c0 = pressed[0]
                                val c1 = pressed[1]
                                val prevDist = kotlin.math.hypot((c0.previousPosition.x - c1.previousPosition.x).toDouble(), (c0.previousPosition.y - c1.previousPosition.y).toDouble()).toFloat()
                                val currDist = kotlin.math.hypot((c0.position.x - c1.position.x).toDouble(), (c0.position.y - c1.position.y).toDouble()).toFloat()
                                if (prevDist > 1f) zoom = currDist / prevDist
                                panX = ((c0.position.x - c0.previousPosition.x) + (c1.position.x - c1.previousPosition.x)) / 2f
                                panY = ((c0.position.y - c0.previousPosition.y) + (c1.position.y - c1.previousPosition.y)) / 2f
                            } else if (pressed.size == 1 && scale > 1.05f) {
                                val c0 = pressed[0]
                                panX = c0.position.x - c0.previousPosition.x
                                panY = c0.position.y - c0.previousPosition.y
                            }
                            if (zoom != 1f || panX != 0f || panY != 0f) {
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                offset = if (scale > 1.02f) androidx.compose.ui.geometry.Offset(offset.x + panX, offset.y + panY) else androidx.compose.ui.geometry.Offset.Zero
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b == null) CircularProgressIndicator(color = Color.White)
        else Image(
            bitmap = b.asImageBitmap(),
            contentDescription = file.name,
            contentScale = ContentScale.Fit,
            filterQuality = filterQ,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}

@Composable
private fun PdfBody(file: File) {
    val holder = remember(file) {
        runCatching {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            Pair(pfd, PdfRenderer(pfd))
        }.getOrNull()
    }
    DisposableEffect(holder) { onDispose { holder?.let { runCatching { it.second.close(); it.first.close() } } } }
    val mutex = remember { Mutex() }
    if (holder == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("PDF tidak dapat dibuka.", color = Color.White) }
        return
    }
    val renderer = holder.second
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 84.dp, bottom = 104.dp, start = 8.dp, end = 8.dp),
    ) {
        items((0 until renderer.pageCount).toList()) { index ->
            var page by remember(index) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(index) {
                page = mutex.withLock {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            renderer.openPage(index).use { p ->
                                val w = 1080
                                val h = (w.toFloat() * p.height / p.width).toInt()
                                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bm ->
                                    bm.eraseColor(android.graphics.Color.WHITE)
                                    p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                        }.getOrNull()
                    }
                }
            }
            Box(Modifier.fillMaxWidth().background(Color.White), contentAlignment = Alignment.Center) {
                val b = page
                if (b == null) CircularProgressIndicator(Modifier.padding(60.dp))
                else Image(b.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
            }
        }
    }
}

@Composable
private fun TextBody(file: File) {
    var text by remember(file) { mutableStateOf("") }
    LaunchedEffect(file) {
        text = withContext(Dispatchers.IO) {
            runCatching {
                file.inputStream().use { i ->
                    val buf = ByteArray(256 * 1024)
                    val n = i.read(buf)
                    String(buf, 0, maxOf(n, 0), Charsets.UTF_8)
                }
            }.getOrDefault("Gagal membaca berkas.")
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 84.dp, bottom = 104.dp, start = 14.dp, end = 14.dp),
    ) {
        Text(text, color = Color(0xFFE5E7EB), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}
