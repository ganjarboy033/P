package com.nexoracloud.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Tab(val label: String, val icon: ImageVector) {
    PHOTOS("Foto", Icons.Rounded.PhotoLibrary),
    SAFE("Aman", Icons.Rounded.Lock),
    ALBUMS("Album", Icons.Rounded.Collections),
    SEARCH("Cari", Icons.Rounded.Search),
}

/** Kapsul navigasi kaca melayang dengan indikator yang bergeser kenyal. */
@Composable
fun FloatingNav(
    current: Tab,
    showLabels: Boolean,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
    cosmicOrbitEnabled: Boolean = false,
    longPressDurationMs: Long = 450L,
    hapticEnabled: Boolean = true,
    orbitActive: Boolean = false,
    orbitAccent: Color = Color(0xFFA855FF),
    onOpenCosmicOrbit: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val off = t.motion == MotionLevel.OFF
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var photoHolding by remember { mutableStateOf(false) }

    val capsuleGlowModifier = if (orbitActive) {
        Modifier.border(1.5.dp, orbitAccent.copy(alpha = 0.72f), CircleShape)
    } else {
        Modifier
    }

    GlassSurface(
        modifier = modifier.fillMaxWidth().widthIn(max = 460.dp).height(68.dp).then(capsuleGlowModifier),
        shape = CircleShape,
        strong = true,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
            val itemW: Dp = maxWidth / Tab.entries.size
            val x by animateDpAsState(itemW * current.ordinal, nxSpring(off), label = "indicator")

            Box(
                Modifier
                    .offset { IntOffset(x.roundToPx(), 0) }
                    .width(itemW)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                (if (orbitActive) orbitAccent else t.accent).copy(alpha = if (t.isDark) 0.34f else 0.26f),
                                (if (orbitActive) orbitAccent else t.accent).copy(alpha = 0.12f),
                            ),
                        ),
                    )
                    .border(1.dp, (if (orbitActive) orbitAccent else t.accent).copy(alpha = 0.28f), CircleShape),
            )

            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Tab.entries.forEach { tab ->
                    val selected = tab == current
                    val isPhotoCosmicGlow = tab == Tab.PHOTOS && (photoHolding || orbitActive)
                    val activeTint = if (isPhotoCosmicGlow) orbitAccent else if (selected) t.accent else t.palette.muted
                    val tint by animateColorAsState(activeTint, label = "tint")
                    val targetScale = when {
                        tab == Tab.PHOTOS && photoHolding -> 1.24f
                        tab == Tab.PHOTOS && orbitActive -> 1.22f
                        selected -> 1.18f
                        else -> 1f
                    }
                    val scale by animateFloatAsState(targetScale, nxSpring(off, 0.5f, 450f), label = "scale")

                    val tabModifier = if (tab == Tab.PHOTOS && cosmicOrbitEnabled && onOpenCosmicOrbit != null) {
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .then(
                                if (isPhotoCosmicGlow) {
                                    Modifier.background(
                                        Brush.radialGradient(
                                            listOf(orbitAccent.copy(alpha = 0.30f), Color.Transparent),
                                        ),
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .testTag("nav_tab_photos")
                            .pointerInput(cosmicOrbitEnabled, longPressDurationMs, hapticEnabled) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    photoHolding = true
                                    var triggeredOrbit = false
                                    val timerJob = scope.launch {
                                        delay(longPressDurationMs.coerceIn(200L, 1200L))
                                        triggeredOrbit = true
                                        photoHolding = false
                                        if (hapticEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                        onOpenCosmicOrbit()
                                    }
                                    val up = waitForUpOrCancellation()
                                    timerJob.cancel()
                                    photoHolding = false
                                    if (up != null && !triggeredOrbit) {
                                        if (tab != current) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        onSelect(tab)
                                    }
                                }
                            }
                    } else {
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .testTag("nav_tab_${tab.name.lowercase()}")
                            .pressable {
                                if (tab != current) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(tab)
                            }
                    }

                    Column(
                        modifier = tabModifier,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                        )
                        if (showLabels) {
                            Text(
                                tab.label,
                                color = tint,
                                fontSize = 11.sp,
                                fontWeight = if (selected || isPhotoCosmicGlow) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}
