package com.nexoracloud.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.MediaGrid
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx

@Composable
fun PhotosScreen(
    media: List<MediaItem>,
    hasAccess: Boolean,
    loading: Boolean,
    columns: Int,
    gridState: LazyGridState,
    padding: PaddingValues,
    onRequestAccess: () -> Unit,
    onOpen: (List<MediaItem>, Int) -> Unit,
    selected: Set<Long> = emptySet(),
    onLongPress: ((MediaItem) -> Unit)? = null,
    onToggle: ((MediaItem) -> Unit)? = null,
    onUploadSafFiles: (() -> Unit)? = null,
    onOpenLocalVolumes: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    when {
        !hasAccess -> EmptyState(
            Icons.Rounded.PhotoLibrary, "Izinkan akses media",
            "Nexora butuh izin membaca foto & video perangkat untuk menampilkan galeri dan mencadangkannya ke cloud.",
            "Izinkan akses", onRequestAccess,
        )
        media.isEmpty() && !loading -> EmptyState(
            Icons.Rounded.PhotoLibrary, "Belum ada foto", "Foto, video, atau berkas SD Card / USB OTG siap dicadangkan.",
            actionLabel = if (onUploadSafFiles != null) "Unggah Berkas (SD/OTG)" else null,
            onAction = onUploadSafFiles,
        )
        else -> MediaGrid(
            items = media,
            columns = columns,
            contentPadding = padding,
            state = gridState,
            modifier = Modifier,
            onOpen = { onOpen(media, it) },
            selected = selected,
            onLongPress = onLongPress,
            onToggle = onToggle,
            headerContent = if (onUploadSafFiles != null || onOpenLocalVolumes != null) {
                {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (onUploadSafFiles != null) {
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(t.accent.copy(alpha = 0.16f))
                                        .pressable(onClick = onUploadSafFiles)
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                        .testTag("local_quick_saf_upload"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.CloudUpload, "Unggah berkas SD/OTG", tint = t.accent, modifier = Modifier.size(16.dp))
                                    Text("Unggah Berkas / SD / OTG", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                            }
                            if (onOpenLocalVolumes != null) {
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(t.palette.surface.copy(alpha = 0.72f))
                                        .pressable(onClick = onOpenLocalVolumes)
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                        .testTag("local_open_volumes"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.SdStorage, "Memori & SD/OTG", tint = t.palette.text, modifier = Modifier.size(16.dp))
                                    Text("Penyimpanan & SD/OTG", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                            }
                        }
                    }
                }
            } else null,
        )
    }
}
