package com.nexoracloud.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Bottom-sheet konfirmasi hapus dengan komponen interaktif Slide-to-Delete
 * untuk mencegah penghapusan batch secara tidak sengaja.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideToDeleteSheet(
    itemCount: Int,
    sourceLabel: String,
    detailNote: String = "Tindakan ini akan menghapus item terpilih secara permanen dan tidak dapat dibatalkan.",
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit,
) {
    val t = Nx.tokens
    val danger = Color(0xFFEF4444)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = t.palette.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(danger.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.WarningAmber, null, tint = danger, modifier = Modifier.size(30.dp))
            }

            Text(
                "Hapus $itemCount Item ($sourceLabel)?",
                color = t.palette.text,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                textAlign = TextAlign.Center,
            )
            Text(
                detailNote,
                color = t.palette.muted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )

            SlideToDeleteTrack(
                label = "Geser ke kanan untuk hapus ($itemCount)",
                accentDanger = danger,
                onConfirmed = {
                    onDismiss()
                    onConfirmDelete()
                },
            )

            TextButton(
                onClick = {
                    scope.launch {
                        sheetState.hide()
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("slide_delete_cancel"),
            ) {
                Text("Batal", color = t.palette.muted, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
fun SlideToDeleteTrack(
    label: String,
    accentDanger: Color = Color(0xFFEF4444),
    onConfirmed: () -> Unit,
) {
    val t = Nx.tokens
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thumbSize = 52.dp
    val pad = 4.dp

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(CircleShape)
            .background(accentDanger.copy(alpha = 0.14f))
            .testTag("slide_to_delete_track"),
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackPx = with(density) { (maxWidth - thumbSize - pad * 2).toPx().coerceAtLeast(1f) }
        val offsetX = remember { Animatable(0f) }
        var crossed by remember { mutableStateOf(false) }
        var triggered by remember { mutableStateOf(false) }

        val progress = (offsetX.value / trackPx).coerceIn(0f, 1f)

        // Latar belakang pengisi dinamis
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.16f + 0.84f * progress)
                .clip(CircleShape)
                .background(accentDanger.copy(alpha = 0.20f + 0.55f * progress)),
        )

        Text(
            text = if (progress >= 0.85f) "Lepaskan untuk Hapus!" else label,
            color = if (progress > 0.45f) Color.White else accentDanger,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 13.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 56.dp)
                .alpha((1f - progress * 0.45f).coerceIn(0.45f, 1f)),
        )

        Box(
            Modifier
                .padding(start = pad)
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .size(thumbSize)
                .clip(CircleShape)
                .background(accentDanger)
                .pointerInput(trackPx) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            if (triggered) return@detectHorizontalDragGestures
                            scope.launch {
                                val next = (offsetX.value + dragAmount).coerceIn(0f, trackPx)
                                offsetX.snapTo(next)
                                val frac = next / trackPx
                                if (frac >= 0.9f && !crossed) {
                                    crossed = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                } else if (frac < 0.85f) {
                                    crossed = false
                                }
                            }
                        },
                        onDragEnd = {
                            if (triggered) return@detectHorizontalDragGestures
                            scope.launch {
                                if (offsetX.value / trackPx >= 0.9f) {
                                    triggered = true
                                    offsetX.animateTo(trackPx, spring())
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onConfirmed()
                                } else {
                                    crossed = false
                                    offsetX.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 420f))
                                }
                            }
                        },
                        onDragCancel = {
                            if (triggered) return@detectHorizontalDragGestures
                            scope.launch {
                                crossed = false
                                offsetX.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 420f))
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (progress >= 0.85f) Icons.Rounded.DeleteForever else Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "Geser untuk hapus",
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
