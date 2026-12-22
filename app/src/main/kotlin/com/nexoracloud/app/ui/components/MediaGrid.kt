@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nexoracloud.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MagicResult
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.formatDurationMs
import com.nexoracloud.app.ui.theme.Nx
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeHmsFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

fun formatDayLabel(ms: Long): String {
    if (ms <= 0L) return "Tanggal tidak diketahui"
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when (d) {
        today -> "Hari ini"
        today.minusDays(1) -> "Kemarin"
        else -> d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("id")))
    }
}

fun formatTimeHms(ms: Long): String {
    if (ms <= 0L) return "--:--:--"
    return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().format(timeHmsFormatter)
}

private sealed interface GridRow {
    val key: String
    data class Header(val label: String, val timeRange: String) : GridRow { override val key = "h:$label" }
    data class Cell(val item: MediaItem, val index: Int) : GridRow { override val key = "m:${item.id}" }
}

/** Grid media ala Google Foto: header per hari + presisi HH:mm:ss, validasi magic bytes, durasi video. */
@Composable
fun MediaGrid(
    items: List<MediaItem>,
    columns: Int,
    contentPadding: PaddingValues,
    onOpen: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    groupByDay: Boolean = true,
    selected: Set<Long> = emptySet(),
    onLongPress: ((MediaItem) -> Unit)? = null,
    onToggle: ((MediaItem) -> Unit)? = null,
    headerContent: (LazyGridScope.() -> Unit)? = null,
) {
    val rows = remember(items, groupByDay) {
        val list = ArrayList<GridRow>(items.size + 16)
        if (!groupByDay) {
            items.forEachIndexed { i, m -> list += GridRow.Cell(m, i) }
        } else {
            val grouped = LinkedHashMap<String, MutableList<Pair<Int, MediaItem>>>()
            items.forEachIndexed { i, m ->
                val label = formatDayLabel(m.dateMs)
                grouped.getOrPut(label) { ArrayList() }.add(i to m)
            }
            grouped.forEach { (label, entries) ->
                val newest = formatTimeHms(entries.maxOf { it.second.dateMs })
                val oldest = formatTimeHms(entries.minOf { it.second.dateMs })
                val range = if (entries.size == 1 || newest == oldest) newest else "$oldest – $newest"
                list += GridRow.Header(label, range)
                entries.forEach { (idx, m) -> list += GridRow.Cell(m, idx) }
            }
        }
        list
    }
    val t = Nx.tokens
    val ctx = LocalContext.current
    val thumbPx = (1080 / columns).coerceIn(160, 540)

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        headerContent?.invoke(this)
        items(
            items = rows,
            key = { it.key },
            span = { row -> if (row is GridRow.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
            contentType = { if (it is GridRow.Header) 0 else 1 },
        ) { row ->
            when (row) {
                is GridRow.Header -> Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        row.label,
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                    )
                    Text(
                        row.timeRange,
                        color = t.palette.muted,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                    )
                }
                is GridRow.Cell -> {
                    val isSel = row.item.id in selected
                    val inSelectionMode = selected.isNotEmpty()
                    val sc by animateFloatAsState(if (isSel) 0.86f else 1f, spring(dampingRatio = 0.55f, stiffness = 420f), label = "sel")
                    val shape = RoundedCornerShape(if (columns >= 4) 6.dp else 12.dp)
                    var magic by remember(row.item.id) {
                        mutableStateOf(
                            MagicBytesInspector.getCachedLocal(row.item.id, row.item.size)
                                ?: MagicBytesInspector.quickFilenameCheck(row.item.name)
                                ?: MagicResult(MagicStatus.PENDING),
                        )
                    }
                    LaunchedEffect(row.item.id) {
                        if (magic.status == MagicStatus.PENDING) {
                            magic = MagicBytesInspector.inspectLocalCached(
                                ctx, row.item.id, row.item.size, row.item.uri, row.item.name, row.item.mime,
                            )
                        }
                    }
                    val disguised = magic.status == MagicStatus.DISGUISED_FILE
                    val isArchive = MagicBytesInspector.isArchiveNameOrLabel(row.item.name, magic)
                    val isRealVideo = row.item.isVideo && !disguised && !isArchive
                    val durLabel = remember(row.item.durationMs) { formatDurationMs(row.item.durationMs) }

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .staggerIn(row.index % 18)
                            .graphicsLayer { scaleX = sc; scaleY = sc }
                            .clip(shape)
                            .then(
                                when {
                                    isSel -> Modifier.border(3.dp, t.accent, shape)
                                    disguised -> Modifier.border(2.dp, Color(0xFFF59E0B), shape)
                                    else -> Modifier
                                },
                            )
                            .combinedClickable(
                                onClick = {
                                    if (inSelectionMode && onToggle != null) onToggle(row.item) else onOpen(row.index)
                                },
                                onLongClick = { onLongPress?.invoke(row.item) },
                            ),
                    ) {
                        if (isArchive) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .background(t.accent.copy(alpha = 0.14f))
                                    .padding(8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                androidx.compose.foundation.layout.Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Rounded.FolderZip, "Arsip", tint = t.accent, modifier = Modifier.size(30.dp))
                                    Text(
                                        magic.detectedLabel.ifEmpty { "Arsip ZIP" },
                                        color = t.accent,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                    )
                                    Text(
                                        row.item.name,
                                        color = t.palette.text.copy(alpha = 0.85f),
                                        fontSize = 9.sp,
                                        maxLines = 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                }
                            }
                        } else {
                            MediaThumb(row.item, thumbPx, Modifier.fillMaxWidth().aspectRatio(1f))
                        }
                        if (isRealVideo) {
                            Row(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(4.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.64f))
                                    .padding(horizontal = if (durLabel.isNotEmpty()) 6.dp else 5.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, "Video", tint = Color.White, modifier = Modifier.size(13.dp))
                                if (durLabel.isNotEmpty()) {
                                    Text(
                                        durLabel,
                                        color = Color.White,
                                        fontSize = if (columns >= 4) 8.5.sp else 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                        if (disguised) {
                            Row(
                                Modifier.align(Alignment.TopEnd).padding(4.dp).clip(CircleShape)
                                    .background(Color(0xFFD97706).copy(alpha = 0.92f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(Icons.Rounded.WarningAmber, "File samaran", tint = Color.White, modifier = Modifier.size(11.dp))
                                if (columns <= 3) {
                                    Text("Samaran", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.56f))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = formatTimeHms(row.item.dateMs),
                                color = Color.White.copy(alpha = 0.94f),
                                fontSize = if (columns >= 4) 8.5.sp else 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (inSelectionMode) {
                            Box(
                                Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape)
                                    .background(if (isSel) t.accent else Color.Black.copy(alpha = 0.35f))
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { if (isSel) Icon(Icons.Rounded.Check, "Dipilih", tint = Color.White, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
            }
        }
    }
}
