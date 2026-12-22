package com.nexoracloud.app.ui.components

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.nexoracloud.app.data.formatDurationMs
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.delay

@Stable
class NexoraPlayerState(val player: ExoPlayer) {
    var isPlaying by mutableStateOf(player.isPlaying)
    var isBuffering by mutableStateOf(player.playbackState == Player.STATE_BUFFERING)
    var muted by mutableStateOf(false)
    var durationMs by mutableLongStateOf(0L)
    var positionMs by mutableLongStateOf(0L)

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun toggleMute() {
        muted = !muted
        player.volume = if (muted) 0f else 1f
    }

    fun seekTo(ms: Long) {
        player.seekTo(ms.coerceAtLeast(0L))
    }
}

@Composable
fun NexoraPlayerControlBar(
    state: NexoraPlayerState,
    fullscreenExpanded: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    var dragging by remember(state) { mutableStateOf(false) }
    var dragFraction by remember(state) { mutableFloatStateOf(0f) }

    val durationMs = state.durationMs
    val positionMs = state.positionMs
    val shownPos = if (dragging && durationMs > 0L) (dragFraction * durationMs).toLong() else positionMs
    val sliderValue = if (dragging) dragFraction else if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    GlassSurface(
        modifier = modifier.fillMaxWidth().testTag("player_control_bar"),
        shape = RoundedCornerShape(20.dp),
        strong = true,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = formatDurationMs(shownPos).ifEmpty { "00:00" },
                color = t.palette.text,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
            )
            Slider(
                value = sliderValue,
                onValueChange = {
                    dragging = true
                    dragFraction = it
                },
                onValueChangeFinished = {
                    if (durationMs > 0L) {
                        state.seekTo((dragFraction * durationMs).toLong())
                    }
                    dragging = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = t.accent,
                    activeTrackColor = t.accent,
                    inactiveTrackColor = t.palette.muted.copy(alpha = 0.28f),
                ),
                modifier = Modifier.weight(1f).height(32.dp).testTag("video_seekbar"),
            )
            Text(
                text = formatDurationMs(durationMs).ifEmpty { "--:--" },
                color = t.palette.muted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .pressable(onClick = state::toggleMute)
                    .testTag("video_mute_toggle"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (state.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = if (state.muted) "Bunyikan" else "Bisukan",
                    tint = t.palette.text,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (onToggleFullscreen != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable(onClick = onToggleFullscreen)
                        .testTag("video_fullscreen_toggle"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (fullscreenExpanded) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        contentDescription = if (fullscreenExpanded) "Keluar layar penuh" else "Layar penuh",
                        tint = t.palette.text,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun NexoraVideoPlayer(
    mediaUri: Uri,
    httpHeaders: Map<String, String> = emptyMap(),
    isActivePage: Boolean,
    isAudio: Boolean = false,
    showCenterPlayButton: Boolean = true,
    fullscreenExpanded: Boolean = false,
    onToggleControls: () -> Unit,
    onPlayerStateReady: ((NexoraPlayerState) -> Unit)? = null,
    onPlayerStateRemoved: ((NexoraPlayerState) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val t = Nx.tokens

    val player = remember(mediaUri, httpHeaders) {
        val httpFactory = DefaultHttpDataSource.Factory().apply {
            if (httpHeaders.isNotEmpty()) setDefaultRequestProperties(httpHeaders)
        }
        val dataSourceFactory = DefaultDataSource.Factory(ctx, httpFactory)
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                setMediaItem(PlayerMediaItem.fromUri(mediaUri))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
                playWhenReady = isActivePage
            }
    }
    val playerState = remember(player) { NexoraPlayerState(player) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                playerState.isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                playerState.isBuffering = playbackState == Player.STATE_BUFFERING
                val d = player.duration
                if (d > 0L) playerState.durationMs = d
            }
        }
        player.addListener(listener)
        onDispose {
            onPlayerStateRemoved?.invoke(playerState)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(isActivePage, playerState) {
        if (!isActivePage) {
            player.pause()
            onPlayerStateRemoved?.invoke(playerState)
        } else {
            player.playWhenReady = true
            onPlayerStateReady?.invoke(playerState)
        }
    }

    LaunchedEffect(player, isActivePage) {
        while (isActivePage) {
            playerState.positionMs = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            if (d > 0L) playerState.durationMs = d
            delay(250L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onToggleControls() })
            },
        contentAlignment = Alignment.Center,
    ) {
        if (isAudio) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                GlassSurface(
                    modifier = Modifier.size(116.dp),
                    shape = CircleShape,
                    strong = true,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = "Audio",
                            tint = t.accent,
                            modifier = Modifier.size(54.dp),
                        )
                    }
                }
                GlassSurface(
                    modifier = Modifier
                        .size(64.dp)
                        .testTag("video_play_pause"),
                    shape = CircleShape,
                    strong = true,
                    onClick = playerState::togglePlayPause,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "Jeda" else "Putar",
                            tint = t.palette.text,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }
        } else {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        useController = false
                        this.player = player
                    }
                },
                update = { view ->
                    view.player = player
                    view.resizeMode = if (fullscreenExpanded) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize().testTag("native_video_surface"),
            )

            AnimatedVisibility(
                visible = showCenterPlayButton || !playerState.isPlaying,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                GlassSurface(
                    modifier = Modifier
                        .size(64.dp)
                        .testTag("video_play_pause"),
                    shape = CircleShape,
                    strong = true,
                    onClick = playerState::togglePlayPause,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "Jeda" else "Putar",
                            tint = t.palette.text,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }
        }

        if (playerState.isBuffering) {
            CircularProgressIndicator(
                color = t.accent,
                strokeWidth = 3.dp,
                modifier = Modifier.size(44.dp),
            )
        }
    }
}
