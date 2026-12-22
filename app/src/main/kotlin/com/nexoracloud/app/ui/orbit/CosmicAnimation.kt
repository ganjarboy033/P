package com.nexoracloud.app.ui.orbit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object OrbitMotion {
    fun polarOffset(
        index: Int,
        total: Int,
        radiusPx: Float,
        rotationDeg: Float,
    ): Pair<Float, Float> {
        val step = 360.0 / total.coerceAtLeast(1)
        val angle = Math.toRadians(index * step - 90.0 + rotationDeg)
        return (radiusPx * cos(angle)).toFloat() to (radiusPx * sin(angle)).toFloat()
    }
}

@Stable
class CosmicAnimationController(
    private val scope: CoroutineScope,
    nodeCount: Int = CosmicStorageNodes.size,
) {
    var state by mutableStateOf(CosmicOrbitState.CLOSED)
        private set
    var focusedNodeIndex by mutableStateOf<Int?>(null)
    var selectedNodeIndex by mutableStateOf<Int?>(null)
        private set

    val touchPulse = Animatable(0f)
    val distortProgress = Animatable(0f)
    val ringExpansion = Animatable(0f)
    val centerOrbReveal = Animatable(0f)
    val selectionZoom = Animatable(0f)
    val nodeReveals = List(nodeCount) { Animatable(0f) }

    private var activeJob: Job? = null

    val isVisible: Boolean get() = state != CosmicOrbitState.CLOSED

    private fun scaledMs(ms: Int, cfg: CosmicOrbitConfig): Int {
        if (cfg.reduceMotion) return 0
        val spd = cfg.animationSpeed.coerceIn(0.25f, 3f)
        return (ms / spd).roundToInt().coerceAtLeast(40)
    }

    fun open(cfg: CosmicOrbitConfig) {
        if (!cfg.enabled) return
        if (state == CosmicOrbitState.OPENING || state == CosmicOrbitState.ACTIVE) return
        activeJob?.cancel()
        selectedNodeIndex = null
        focusedNodeIndex = null

        activeJob = scope.launch {
            state = CosmicOrbitState.OPENING
            selectionZoom.snapTo(0f)

            if (cfg.reduceMotion) {
                touchPulse.snapTo(1f)
                distortProgress.snapTo(1f)
                ringExpansion.snapTo(1f)
                centerOrbReveal.snapTo(1f)
                nodeReveals.forEach { it.snapTo(1f) }
                state = CosmicOrbitState.ACTIVE
                return@launch
            }

            val totalRatio = (cfg.openingDuration / 1200f).coerceIn(0.3f, 3f)
            val touchMs = scaledMs((100 * totalRatio).roundToInt(), cfg)
            val distortMs = scaledMs((250 * totalRatio).roundToInt(), cfg)
            val ringMs = scaledMs((500 * totalRatio).roundToInt(), cfg)
            val staggerMs = scaledMs((cfg.nodeStaggerDelay * totalRatio).roundToInt(), cfg).toLong()

            // Phase 1: Touch response
            launch { touchPulse.animateTo(1f, tween(touchMs)) }
            // Phase 2: Space distortion (blur + dim + particles + center glow)
            launch { distortProgress.animateTo(1f, tween(distortMs, easing = FastOutSlowInEasing)) }
            // Phase 3: Orbital formation + center orb spring
            launch {
                delay((touchMs * 0.6f).toLong())
                ringExpansion.animateTo(1f, tween(ringMs, easing = FastOutSlowInEasing))
            }
            launch {
                delay((touchMs * 0.5f).toLong())
                centerOrbReveal.animateTo(
                    1f,
                    spring(
                        dampingRatio = cfg.springDamping.coerceIn(0.35f, 0.95f),
                        stiffness = cfg.springStiffness.coerceIn(80f, 600f),
                    ),
                )
            }
            // Phase 4: Staggered node materialization with slight spring overshoot
            delay((distortMs * 0.55f).toLong())
            coroutineScope {
                nodeReveals.mapIndexed { idx, anim ->
                    async {
                        delay(idx * staggerMs)
                        anim.animateTo(
                            1f,
                            spring(
                                dampingRatio = cfg.springDamping.coerceIn(0.35f, 0.95f),
                                stiffness = cfg.springStiffness.coerceIn(80f, 600f),
                            ),
                        )
                    }
                }.awaitAll()
            }
            // Phase 5: Active interactive state
            state = CosmicOrbitState.ACTIVE
        }
    }

    fun close(cfg: CosmicOrbitConfig) {
        if (state == CosmicOrbitState.CLOSED || state == CosmicOrbitState.CLOSING) return
        activeJob?.cancel()
        activeJob = scope.launch {
            state = CosmicOrbitState.CLOSING
            focusedNodeIndex = null
            if (cfg.reduceMotion) {
                snapClosed()
                return@launch
            }
            val closeMs = scaledMs(cfg.closingDuration, cfg)
            coroutineScope {
                nodeReveals.mapIndexed { idx, anim ->
                    async {
                        delay((nodeReveals.size - 1 - idx) * 16L)
                        anim.animateTo(0f, tween((closeMs * 0.6f).roundToInt(), easing = FastOutSlowInEasing))
                    }
                }
                launch { centerOrbReveal.animateTo(0f, tween((closeMs * 0.7f).roundToInt())) }
                launch { ringExpansion.animateTo(0f, tween((closeMs * 0.85f).roundToInt(), easing = FastOutSlowInEasing)) }
                launch { distortProgress.animateTo(0f, tween(closeMs, easing = FastOutSlowInEasing)) }
                launch { touchPulse.animateTo(0f, tween((closeMs * 0.5f).roundToInt())) }
            }
            snapClosed()
        }
    }

    fun selectNode(
        index: Int,
        cfg: CosmicOrbitConfig,
        onNavigate: (StorageDestination) -> Unit,
    ) {
        if (state == CosmicOrbitState.CLOSED || state == CosmicOrbitState.SELECTING) return
        val node = CosmicStorageNodes.getOrNull(index) ?: return
        activeJob?.cancel()
        activeJob = scope.launch {
            state = CosmicOrbitState.SELECTING
            selectedNodeIndex = index
            focusedNodeIndex = index

            if (!cfg.reduceMotion) {
                val zoomMs = scaledMs(340, cfg)
                coroutineScope {
                    launch { selectionZoom.animateTo(1f, tween(zoomMs, easing = FastOutSlowInEasing)) }
                    launch {
                        delay((zoomMs * 0.45f).toLong())
                        distortProgress.animateTo(0f, tween((zoomMs * 0.55f).roundToInt()))
                    }
                }
            }
            onNavigate(node.destination)
            if (cfg.autoClose) {
                snapClosed()
            } else {
                selectionZoom.snapTo(0f)
                selectedNodeIndex = null
                focusedNodeIndex = null
                state = CosmicOrbitState.ACTIVE
            }
        }
    }

    fun forceSnapClosed() {
        activeJob?.cancel()
        snapClosed()
    }

    private fun snapClosed() {
        state = CosmicOrbitState.CLOSED
        selectedNodeIndex = null
        focusedNodeIndex = null
        scope.launch {
            touchPulse.snapTo(0f)
            distortProgress.snapTo(0f)
            ringExpansion.snapTo(0f)
            centerOrbReveal.snapTo(0f)
            selectionZoom.snapTo(0f)
            nodeReveals.forEach { it.snapTo(0f) }
        }
    }
}

@Composable
fun rememberCosmicOrbitController(): CosmicAnimationController {
    val scope = rememberCoroutineScope()
    return remember { CosmicAnimationController(scope) }
}
