package com.nexoracloud.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.ThumbCache
import com.nexoracloud.app.ui.theme.Nx

@Composable
fun MediaThumb(
    item: MediaItem,
    px: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    filterQuality: FilterQuality = FilterQuality.High,
) {
    val ctx = LocalContext.current
    var bmp by remember(item.id, px) {
        mutableStateOf(ThumbCache.get("${item.id}:$px")?.asImageBitmap())
    }
    LaunchedEffect(item.id, px) {
        if (bmp == null) bmp = ThumbCache.load(ctx, item, px)?.asImageBitmap()
    }
    val appear by animateFloatAsState(if (bmp != null) 1f else 0f, tween(380), label = "thumb")
    Box(modifier.background(Nx.tokens.palette.variant)) {
        bmp?.let {
            Image(
                bitmap = it,
                contentDescription = item.name,
                contentScale = contentScale,
                filterQuality = filterQuality,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = appear
                    val s = 0.9f + 0.1f * appear
                    scaleX = s
                    scaleY = s
                },
            )
        }
    }
}
