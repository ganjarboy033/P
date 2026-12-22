package com.nexoracloud.app.ui.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private class StarParticle(
    val radiusFactor: Float,
    val baseAngleRad: Float,
    val angularVel: Float,
    val sizeFactor: Float,
    val alphaFactor: Float,
    val twinkleOffset: Float,
)

@Composable
fun CosmicOrbitOverlay(
    controller: CosmicAnimationController,
    config: CosmicOrbitConfig,
    theme: CosmicOrbitTheme,
    connectedProviders: Set<String> = emptySet(),
    onNavigate: (StorageDestination) -> Unit,
) {
    if (!controller.isVisible) return

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    BackHandler(enabled = true) {
        controller.close(config)
    }

    val particlePool = remember {
        val rnd = Random(42_2026)
        List(160) {
            StarParticle(
                radiusFactor = 0.25f + rnd.nextFloat() * 1.15f,
                baseAngleRad = (rnd.nextFloat() * 2f * PI).toFloat(),
                angularVel = (0.15f + rnd.nextFloat() * 0.55f) * if (rnd.nextBoolean()) 1f else -1f,
                sizeFactor = 0.6f + rnd.nextFloat() * 1.15f,
                alphaFactor = 0.35f + rnd.nextFloat() * 0.65f,
                twinkleOffset = rnd.nextFloat() * 6.28f,
            )
        }
    }

    var elapsedSec by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(controller.state, config.targetFps, config.reduceMotion, config.particleEnabled, config.ringsEnabled) {
        if (!controller.isVisible || config.reduceMotion || (!config.particleEnabled && !config.ringsEnabled)) return@LaunchedEffect
        val minIntervalNs = 1_000_000_000L / config.targetFps.coerceIn(15, 120)
        var lastFrameNs = 0L
        var lastUpdateNs = 0L
        while (controller.isVisible) {
            withFrameNanos { now ->
                if (lastFrameNs == 0L) {
                    lastFrameNs = now
                    lastUpdateNs = now
                    return@withFrameNanos
                }
                if (now - lastUpdateNs >= minIntervalNs) {
                    val dt = ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val speedBoost = if (controller.state == CosmicOrbitState.SELECTING) 3.8f else 1f
                    elapsedSec += dt * speedBoost
                    lastUpdateNs = now
                }
                lastFrameNs = now
            }
        }
    }

    val distort = controller.distortProgress.value
    val ringExp = controller.ringExpansion.value
    val centerReveal = controller.centerOrbReveal.value
    val selZoom = controller.selectionZoom.value
    val focusedIdx = controller.focusedNodeIndex

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(config.dismissOnOutsideTap) {
                detectTapGestures {
                    if (config.dismissOnOutsideTap) {
                        controller.close(config)
                    }
                }
            },
    ) {
        // Dimmed space distortion backdrop
        Box(
            Modifier
                .fillMaxSize()
                .background(theme.background.copy(alpha = (config.backgroundDim * distort).coerceIn(0f, 0.94f))),
        )

        val minDimDp = min(maxWidth, maxHeight)
        val spacingScale = (config.nodeSpacing / 45f).coerceIn(0.85f, 1.25f)
        val outerNodeSizeDp: Dp = (min(config.nodeSize.dp * 0.72f, minDimDp * 0.165f)).coerceIn(58.dp, 82.dp)
        val innerNodeSizeDp: Dp = (min(config.nodeSize.dp * 0.67f, minDimDp * 0.155f)).coerceIn(54.dp, 76.dp)

        val maxSafeOuterRadius = (minDimDp / 2f) - (outerNodeSizeDp / 2f) - 10.dp
        val outerRadiusDp: Dp = min(
            (config.orbitRadius * 1.15f * spacingScale).dp,
            maxSafeOuterRadius.coerceAtLeast(124.dp),
        )
        val innerRadiusDp: Dp = (outerRadiusDp * 0.54f).coerceAtLeast(68.dp)
        val centerOrbSizeDp: Dp = min(
            config.centerOrbSize.dp * 0.68f,
            ((innerRadiusDp - innerNodeSizeDp / 2f - 6.dp) * 2f),
        ).coerceIn(72.dp, 128.dp)

        val centerX = with(density) { (maxWidth / 2f).toPx() }
        val centerY = with(density) { (maxHeight / 2f).toPx() }
        val innerRadiusPx = with(density) { innerRadiusDp.toPx() }
        val outerRadiusPx = with(density) { outerRadiusDp.toPx() }

        // Single hardware-accelerated Canvas for cosmic nebula bloom, dual orbital rings & star particles
        Canvas(modifier = Modifier.fillMaxSize()) {
            val baseGlowRadius = outerRadiusPx * (1.22f + 0.22f * ringExp)
            val glowAlpha = (0.38f * config.glowIntensity * distort).coerceIn(0f, 0.85f)
            if (glowAlpha > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            theme.primaryGlow.copy(alpha = glowAlpha),
                            theme.secondaryGlow.copy(alpha = glowAlpha * 0.45f),
                            Color.Transparent,
                        ),
                        center = Offset(centerX, centerY),
                        radius = baseGlowRadius.coerceAtLeast(1f),
                    ),
                    radius = baseGlowRadius,
                    center = Offset(centerX, centerY),
                )
            }

            if (config.ringsEnabled && ringExp > 0.01f) {
                val strokePx = config.ringThickness.dp.toPx().coerceAtLeast(1f)
                val ringAlphaBase = (0.62f * config.ringGlow * ringExp * (1f - selZoom * 0.65f)).coerceIn(0f, 1f)

                // Cincin Dalam & Cincin Luar utama + cincin dekoratif
                val ringRadii = listOf(
                    innerRadiusPx * ringExp,
                    outerRadiusPx * ringExp,
                    ((innerRadiusPx + outerRadiusPx) * 0.5f) * ringExp,
                    (outerRadiusPx * 1.12f) * ringExp,
                )
                ringRadii.forEachIndexed { rIdx, rPx ->
                    val dir = if (rIdx % 2 == 0) 1f else -1f
                    val rotDeg = elapsedSec * 16f * config.ringRotationSpeed * dir + rIdx * 42f
                    val isPrimary = rIdx <= 1
                    val alpha = if (isPrimary) ringAlphaBase else (ringAlphaBase * 0.42f)

                    drawCircle(
                        color = theme.ringColor.copy(alpha = alpha * if (isPrimary) 0.36f else 0.16f),
                        radius = rPx,
                        center = Offset(centerX, centerY),
                        style = Stroke(width = if (isPrimary) strokePx * 1.2f else strokePx * 0.8f),
                    )
                    val arcSpan = 74f + (rIdx % 2) * 36f
                    val topLeft = Offset(centerX - rPx, centerY - rPx)
                    val arcSize = Size(rPx * 2f, rPx * 2f)
                    if (config.bloomIntensity > 0.1f && isPrimary) {
                        drawArc(
                            color = theme.secondaryGlow.copy(alpha = (alpha * 0.26f * config.bloomIntensity).coerceIn(0f, 0.6f)),
                            startAngle = rotDeg,
                            sweepAngle = arcSpan,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx * 4.5f, cap = StrokeCap.Round),
                        )
                    }
                    drawArc(
                        color = theme.ringColor.copy(alpha = alpha),
                        startAngle = rotDeg,
                        sweepAngle = arcSpan,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx * 1.3f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = theme.particleColor.copy(alpha = alpha * 0.7f),
                        startAngle = rotDeg + 180f,
                        sweepAngle = arcSpan * 0.6f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
            }

            if (config.particleEnabled && distort > 0.02f) {
                val count = config.particleCount.coerceIn(0, particlePool.size)
                val baseSizePx = config.particleSize.dp.toPx().coerceAtLeast(1f)
                for (i in 0 until count) {
                    val p = particlePool[i]
                    val ang = p.baseAngleRad + elapsedSec * p.angularVel * config.particleSpeed
                    val pr = outerRadiusPx * p.radiusFactor * (0.4f + 0.6f * ringExp.coerceAtLeast(distort))
                    val px = centerX + pr * cos(ang)
                    val py = centerY + pr * sin(ang)
                    val twinkle = 0.6f + 0.4f * sin(elapsedSec * 2.5f + p.twinkleOffset)
                    val pa = (config.particleOpacity * p.alphaFactor * twinkle * distort * (1f - selZoom)).coerceIn(0f, 1f)
                    val pRad = baseSizePx * p.sizeFactor
                    if (config.bloomIntensity > 0.25f) {
                        drawCircle(
                            color = theme.secondaryGlow.copy(alpha = pa * 0.28f),
                            radius = pRad * 2.6f,
                            center = Offset(px, py),
                        )
                    }
                    drawCircle(
                        color = theme.particleColor.copy(alpha = pa),
                        radius = pRad,
                        center = Offset(px, py),
                    )
                }
            }
        }

        // Top Cosmic Header + Close Button
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp)
                .graphicsLayer { alpha = distort * (1f - selZoom) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(theme.nodeBackground.copy(alpha = config.glassOpacity))
                    .border(1.dp, theme.nodeBorder, CircleShape)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = theme.particleColor, modifier = Modifier.size(16.dp))
                Text(
                    text = "NEXORA COSMIC ORBIT",
                    color = theme.textColor,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(theme.nodeBackground.copy(alpha = config.glassOpacity))
                    .border(1.dp, theme.nodeBorder, CircleShape)
                    .testTag("orbit_close_button")
                    .semantics { contentDescription = "Tutup Cosmic Orbit" }
                    .pointerInput(Unit) {
                        detectTapGestures { controller.close(config) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Tutup Orbit", tint = theme.textColor, modifier = Modifier.size(20.dp))
            }
        }

        // Central Media / Album Orb
        val centerSizePx = with(density) { centerOrbSizeDp.toPx() }
        val focusedNode = focusedIdx?.let { CosmicStorageNodes.getOrNull(it) }
        val focusedConnected = focusedNode?.providerKey?.let { it in connectedProviders }
        val centerScale = centerReveal * (1f + selZoom * 0.25f)
        val centerAlpha = centerReveal.coerceIn(0f, 1f) * (1f - selZoom * 0.85f)

        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (centerX - centerSizePx / 2f).roundToInt(),
                        (centerY - centerSizePx / 2f).roundToInt(),
                    )
                }
                .size(centerOrbSizeDp)
                .graphicsLayer {
                    scaleX = centerScale
                    scaleY = centerScale
                    alpha = centerAlpha
                }
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            theme.primaryGlow.copy(alpha = 0.45f * config.glowIntensity.coerceIn(0.3f, 1.5f)),
                            theme.centerOrbColor.copy(alpha = 0.92f),
                            theme.background.copy(alpha = 0.96f),
                        ),
                    ),
                )
                .border(
                    width = 1.8.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            theme.particleColor.copy(alpha = 0.85f),
                            theme.primaryGlow.copy(alpha = 0.55f),
                            theme.nodeBorder,
                        ),
                    ),
                    shape = CircleShape,
                )
                .testTag("orbit_center_orb")
                .semantics { contentDescription = "Pusat Nexora Storage. Ketuk untuk menutup." }
                .pointerInput(Unit) {
                    detectTapGestures { controller.close(config) }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(8.dp),
            ) {
                Icon(
                    imageVector = focusedNode?.icon ?: Icons.Rounded.Collections,
                    contentDescription = null,
                    tint = focusedNode?.accent ?: theme.particleColor,
                    modifier = Modifier.size((centerOrbSizeDp * 0.28f).coerceIn(22.dp, 36.dp)),
                )
                Text(
                    text = focusedNode?.title ?: "Nexora",
                    color = theme.textColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 3.dp),
                )
                Text(
                    text = when {
                        focusedNode == null -> "2 Cincin Cloud"
                        focusedConnected == true -> "Aktif • ${focusedNode.subtitle}"
                        focusedConnected == false -> "Belum Diatur"
                        else -> focusedNode.subtitle
                    },
                    color = if (focusedConnected == true) Color(0xFF34D399) else theme.particleColor.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Dual-Ring Holographic Orbital Storage Nodes (Inner Core + Outer External Clouds)
        val innerNodes = remember { CosmicStorageNodes.filter { it.ring == OrbitRing.INNER } }
        val outerNodes = remember { CosmicStorageNodes.filter { it.ring == OrbitRing.OUTER } }
        val dynamicOrbitSpin = if (config.reduceMotion) 0f else elapsedSec * 4.2f * config.ringRotationSpeed

        CosmicStorageNodes.forEachIndexed { globalIndex, node ->
            val reveal = controller.nodeReveals.getOrNull(globalIndex)?.value ?: 0f
            if (reveal <= 0.01f) return@forEachIndexed

            val isInner = node.ring == OrbitRing.INNER
            val ringList = if (isInner) innerNodes else outerNodes
            val ringIdx = ringList.indexOf(node).coerceAtLeast(0)
            val nodeDp = if (isInner) innerNodeSizeDp else outerNodeSizeDp
            val nodePx = with(density) { nodeDp.toPx() }
            val ringRadiusPx = if (isInner) innerRadiusPx else outerRadiusPx
            val ringSpin = if (isInner) dynamicOrbitSpin else -(dynamicOrbitSpin * 0.72f) + 28f

            val isSelected = controller.selectedNodeIndex == globalIndex
            val isFocused = focusedIdx == globalIndex
            val anyFocused = focusedIdx != null

            val (dx, dy) = OrbitMotion.polarOffset(
                index = ringIdx,
                total = ringList.size,
                radiusPx = ringRadiusPx * (if (isSelected) (1f - selZoom) else 1f),
                rotationDeg = config.orbitRotation + ringSpin,
            )

            val nodeX = centerX + dx - nodePx / 2f
            val nodeY = centerY + dy - nodePx / 2f

            val pressBoost = if (isFocused) config.nodeScaleOnPress else 1f
            val selectScaleBoost = if (isSelected) 1f + selZoom * 1.45f else 1f
            val nodeScale = reveal * pressBoost * selectScaleBoost
            val nodeAlpha = when {
                isSelected -> (1f - selZoom * 0.2f).coerceIn(0f, 1f)
                controller.state == CosmicOrbitState.SELECTING -> (1f - selZoom).coerceIn(0f, 1f) * 0.45f
                anyFocused && !isFocused -> reveal.coerceIn(0f, 1f) * 0.56f
                else -> reveal.coerceIn(0f, 1f)
            }

            val isConnected = node.providerKey?.let { it in connectedProviders }

            CosmicOrbitNodeItem(
                node = node,
                nodeSizeDp = nodeDp,
                theme = theme,
                glassOpacity = config.glassOpacity,
                glowIntensity = config.glowIntensity,
                highlighted = isFocused || isSelected,
                connectedStatus = isConnected,
                modifier = Modifier
                    .offset { IntOffset(nodeX.roundToInt(), nodeY.roundToInt()) }
                    .size(nodeDp)
                    .graphicsLayer {
                        scaleX = nodeScale
                        scaleY = nodeScale
                        alpha = nodeAlpha
                    }
                    .testTag("orbit_node_${node.id}")
                    .semantics {
                        val statusText = when (isConnected) {
                            true -> "Terhubung"
                            false -> "Belum dikonfigurasi"
                            null -> node.subtitle
                        }
                        contentDescription = "${node.title}, $statusText"
                    }
                    .pointerInput(node.id, config.hapticEnabled) {
                        detectTapGestures(
                            onPress = {
                                controller.focusedNodeIndex = globalIndex
                                if (config.hapticEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                val released = tryAwaitRelease()
                                if (!released && controller.state != CosmicOrbitState.SELECTING) {
                                    controller.focusedNodeIndex = null
                                }
                            },
                            onTap = {
                                if (config.hapticEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                controller.selectNode(globalIndex, config, onNavigate)
                            },
                        )
                    },
            )
        }
    }
}

@Composable
private fun CosmicOrbitNodeItem(
    node: StorageNode,
    nodeSizeDp: Dp,
    theme: CosmicOrbitTheme,
    glassOpacity: Float,
    glowIntensity: Float,
    highlighted: Boolean,
    connectedStatus: Boolean?,
    modifier: Modifier = Modifier,
) {
    val iconSize = (nodeSizeDp * 0.38f).coerceIn(20.dp, 32.dp)
    val borderColor = if (highlighted) theme.particleColor else theme.nodeBorder
    val bgBrush = Brush.radialGradient(
        colors = listOf(
            (if (highlighted) theme.secondaryGlow else node.accent).copy(alpha = (0.34f * glowIntensity).coerceIn(0.12f, 0.72f)),
            theme.nodeBackground.copy(alpha = glassOpacity.coerceIn(0.30f, 0.95f)),
            theme.background.copy(alpha = (glassOpacity + 0.14f).coerceIn(0.45f, 0.96f)),
        ),
    )

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bgBrush)
            .border(width = if (highlighted) 2.dp else 1.2.dp, color = borderColor, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Icon(
                imageVector = node.icon,
                contentDescription = null,
                tint = if (highlighted) theme.particleColor else node.accent,
                modifier = Modifier.size(iconSize),
            )
            Text(
                text = node.title,
                color = theme.textColor,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 2.dp),
            )
        }

        if (connectedStatus != null) {
            val dotColor = if (connectedStatus) Color(0xFF10B981) else Color(0xFF94A3B8).copy(alpha = 0.55f)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(1.dp, theme.background.copy(alpha = 0.85f), CircleShape),
            )
        }
    }
}
