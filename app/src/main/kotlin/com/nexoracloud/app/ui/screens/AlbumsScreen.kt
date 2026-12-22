@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nexoracloud.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.FaceClusterRecord
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.MediaGrid
import com.nexoracloud.app.ui.components.MediaThumb
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import java.io.File

private data class SmartCollectionSelection(
    val title: String,
    val localIds: Set<Long>,
)

@Composable
fun AlbumsScreen(
    media: List<MediaItem>,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<MediaItem>, Int) -> Unit,
    selected: Set<Long> = emptySet(),
    onLongPress: ((MediaItem) -> Unit)? = null,
    onToggle: ((MediaItem) -> Unit)? = null,
    settings: SettingsStore? = null,
    onOpenSyncScan: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    var selectedAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var smartCollection by remember { mutableStateOf<SmartCollectionSelection?>(null) }
    var editingFace by remember { mutableStateOf<FaceClusterRecord?>(null) }
    var renameText by remember { mutableStateOf("") }

    val indexTick by Graph.indexDb.indexTick.collectAsState()
    val aiProgress by SmartGalleryIndexer.progress.collectAsState()
    var aiEnabled by remember {
        mutableStateOf(settings?.featureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING) ?: FeatureSwitches.smartGalleryAiIndexing)
    }

    LaunchedEffect(media.size, aiEnabled) {
        if (media.isNotEmpty() && settings != null && aiEnabled) {
            SmartGalleryIndexer.schedule(ctx, settings, immediate = false)
        }
    }

    val faceClusters = remember(indexTick) { runCatching { Graph.indexDb.getFaceClusters() }.getOrDefault(emptyList()) }
    val locations = remember(indexTick) { runCatching { Graph.indexDb.getLocationsSummary() }.getOrDefault(emptyList()) }
    val aiTags = remember(indexTick) { runCatching { Graph.indexDb.getTagsSummary() }.getOrDefault(emptyList()) }
    val archiveLocalIds = remember(media) {
        media.filter { m ->
            val magic = MagicBytesInspector.getCachedLocal(m.id, m.size) ?: MagicBytesInspector.quickFilenameCheck(m.name)
            MagicBytesInspector.isArchiveNameOrLabel(m.name, magic)
        }.map { it.id }.toSet()
    }

    val albums = remember(media) { media.groupBy { it.bucket }.entries.sortedByDescending { it.value.size } }
    BackHandler(enabled = (selectedAlbum != null || smartCollection != null) && selected.isEmpty()) {
        smartCollection = null
        selectedAlbum = null
    }

    val smart = smartCollection
    val current = selectedAlbum
    when {
        media.isEmpty() -> EmptyState(Icons.Rounded.Collections, "Belum ada album", "Album otomatis dibuat dari folder di perangkat.")
        smart != null -> {
            val list = remember(media, smart) { media.filter { it.id in smart.localIds } }
            Column {
                GlassSurface(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = padding.calculateTopPadding() - 62.dp, bottom = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    onClick = { smartCollection = null },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = t.accent, modifier = Modifier.size(20.dp))
                        Text(smart.title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${list.size} item", color = t.palette.muted, fontSize = 12.sp)
                    }
                }
                MediaGrid(
                    items = list,
                    columns = columns,
                    contentPadding = PaddingValues(
                        start = 6.dp,
                        end = 6.dp,
                        top = 4.dp,
                        bottom = padding.calculateBottomPadding(),
                    ),
                    onOpen = { onOpen(list, it) },
                    groupByDay = true,
                    selected = selected,
                    onLongPress = onLongPress,
                    onToggle = onToggle,
                )
            }
        }
        current != null -> {
            val list = remember(media, current) { media.filter { it.bucket == current } }
            MediaGrid(
                items = list,
                columns = columns,
                contentPadding = padding,
                onOpen = { onOpen(list, it) },
                groupByDay = false,
                selected = selected,
                onLongPress = onLongPress,
                onToggle = onToggle,
            )
        }
        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SmartGalleryShelf(
                    aiEnabled = aiEnabled,
                    progressText = if (aiProgress.running) "Mengindeks AI: ${aiProgress.processed}/${aiProgress.total} • ${aiProgress.currentLabel}"
                    else if (!aiEnabled) "Indeksasi AI Lokal dijeda"
                    else if (faceClusters.isEmpty() && locations.isEmpty() && aiTags.isEmpty()) "Indeksasi objek, wajah & kota GPS berjalan di latar belakang"
                    else "${faceClusters.size} wajah • ${locations.size} kota • ${aiTags.size} objek terindeks",
                    running = aiProgress.running,
                    fraction = if (aiProgress.total > 0) aiProgress.processed.toFloat() / aiProgress.total else 0f,
                    faces = faceClusters,
                    locations = locations,
                    tags = aiTags,
                    archiveCount = archiveLocalIds.size,
                    onToggleAi = {
                        val next = !aiEnabled
                        aiEnabled = next
                        settings?.setFeatureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING, next)
                        if (settings != null) SmartGalleryIndexer.schedule(ctx, settings, immediate = next)
                    },
                    onOpenSyncScan = onOpenSyncScan,
                    onPickKeys = { title, keys ->
                        val localIds = keys.mapNotNull { k ->
                            if (k.startsWith("LOCAL:")) k.removePrefix("LOCAL:").toLongOrNull() else null
                        }.toSet()
                        smartCollection = SmartCollectionSelection(title, localIds)
                    },
                    onOpenArchiveCollection = {
                        smartCollection = SmartCollectionSelection("Arsip & Dokumen ZIP", archiveLocalIds)
                    },
                    onEditFace = { fc ->
                        editingFace = fc
                        renameText = fc.displayName
                    },
                )
            }
            itemsIndexed(albums, key = { _, e -> e.key }) { i, entry ->
                Column(Modifier.staggerIn(i)) {
                    GlassSurface(
                        Modifier.fillMaxWidth().aspectRatio(1f),
                        shape = RoundedCornerShape(t.radius),
                        onClick = { selectedAlbum = entry.key },
                    ) {
                        MediaThumb(entry.value.first(), 360, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(t.radius)))
                    }
                    Text(
                        entry.key, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                    )
                    Text("${entry.value.size} item", color = t.palette.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }

    editingFace?.let { fc ->
        AlertDialog(
            onDismissRequest = { editingFace = null },
            title = { Text("Beri Nama Wajah", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nama ini akan tersimpan lokal & langsung dapat dicari di kolom Pencarian.", color = t.palette.muted, fontSize = 12.5.sp)
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        singleLine = true,
                        label = { Text("Nama Orang") },
                        modifier = Modifier.fillMaxWidth().testTag("face_rename_input"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        Graph.indexDb.renameFaceCluster(fc.clusterId, renameText)
                        editingFace = null
                    },
                ) { Text("Simpan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { editingFace = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun SmartGalleryShelf(
    aiEnabled: Boolean,
    progressText: String,
    running: Boolean,
    fraction: Float,
    faces: List<FaceClusterRecord>,
    locations: List<com.nexoracloud.app.data.index.LocationGroupRecord>,
    tags: List<com.nexoracloud.app.data.index.TagGroupRecord>,
    archiveCount: Int,
    onToggleAi: () -> Unit,
    onOpenSyncScan: (() -> Unit)?,
    onPickKeys: (String, List<String>) -> Unit,
    onOpenArchiveCollection: () -> Unit,
    onEditFace: (FaceClusterRecord) -> Unit,
) {
    val t = Nx.tokens
    GlassSurface(
        Modifier.fillMaxWidth().padding(bottom = 4.dp),
        shape = RoundedCornerShape(22.dp),
        strong = true,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = t.accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Galeri Pintar (AI Lokal)", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text(progressText, color = t.palette.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(if (aiEnabled) t.accent.copy(alpha = 0.15f) else t.palette.variant)
                        .pressable { onToggleAi() }
                        .padding(horizontal = 12.dp)
                        .testTag("smart_gallery_pause_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        if (aiEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (aiEnabled) "Jeda AI" else "Lanjutkan AI",
                        tint = t.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        if (aiEnabled) "Aktif" else "Jeda",
                        color = t.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                    )
                }
            }

            if (running) {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = t.accent,
                    trackColor = t.accent.copy(alpha = 0.16f),
                )
            }

            if (onOpenSyncScan != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF10B981).copy(alpha = 0.14f))
                        .pressable { onOpenSyncScan() }
                        .padding(horizontal = 12.dp)
                        .testTag("albums_open_sync_scan"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Shield, null, tint = Color(0xFF10B981), modifier = Modifier.size(18.dp))
                    Text(
                        "Scan Sinkronisasi & Aman Dihapus",
                        color = Color(0xFF059669),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (faces.isNotEmpty()) {
                Text("Orang & Wajah (tahan untuk beri nama)", color = t.palette.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(faces, key = { it.clusterId }) { fc ->
                        val bmp = remember(fc.avatarPath) {
                            File(fc.avatarPath).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
                        }
                        Column(
                            Modifier
                                .width(68.dp)
                                .combinedClickable(
                                    onClick = { onPickKeys(fc.displayName, fc.itemKeys) },
                                    onLongClick = { onEditFace(fc) },
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .border(1.5.dp, t.accent.copy(alpha = 0.55f), CircleShape)
                                    .background(t.palette.variant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (bmp != null) {
                                    Image(bmp, fc.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(Icons.Rounded.Face, fc.displayName, tint = t.accent)
                                }
                                Box(
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(t.accent)
                                        .pressable { onEditFace(fc) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Edit, "Ubah nama", tint = Color.White, modifier = Modifier.size(10.dp))
                                }
                            }
                            Text(
                                fc.displayName,
                                color = t.palette.text,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text("${fc.sampleCount} foto", color = t.palette.muted, fontSize = 9.5.sp)
                        }
                    }
                }
            }

            if (locations.isNotEmpty() || tags.isNotEmpty() || archiveCount > 0) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (archiveCount > 0) {
                        Row(
                            Modifier
                                .heightIn(min = 42.dp)
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.16f))
                                .pressable { onOpenArchiveCollection() }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.FolderZip, null, tint = t.accent, modifier = Modifier.size(15.dp))
                            Text("Arsip ($archiveCount)", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    locations.forEach { loc ->
                        Row(
                            Modifier
                                .heightIn(min = 42.dp)
                                .clip(CircleShape)
                                .background(t.palette.variant)
                                .pressable { onPickKeys("Lokasi: ${loc.city}", loc.itemKeys) }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.LocationOn, null, tint = t.accent, modifier = Modifier.size(15.dp))
                            Text("${loc.city} (${loc.itemCount})", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                    tags.forEach { tag ->
                        Row(
                            Modifier
                                .heightIn(min = 42.dp)
                                .clip(CircleShape)
                                .background(t.palette.variant)
                                .pressable { onPickKeys("Objek: ${tag.tag}", tag.itemKeys) }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Label, null, tint = t.accent, modifier = Modifier.size(14.dp))
                            Text("${tag.tag} (${tag.itemCount})", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
