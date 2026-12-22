package com.nexoracloud.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.MediaGrid
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.delay

private enum class SearchFilter(val label: String) {
    ALL("Semua"),
    PHOTO("Foto"),
    VIDEO("Video"),
    ARCHIVE("Arsip"),
}

private fun matchesLocalFallback(item: MediaItem, query: String): Boolean {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return true
    val (hms, compact, dateLbl) = NexoraIndexDb.formatTimeTokens(item.dateMs)
    val norm = NexoraIndexDb.normalizeForSearch(item.name)
    val hay = "$norm ${item.bucket.lowercase()} $hms $compact $dateLbl"
    return tokens.all { tok ->
        val clean = tok.replace(":", "").replace("-", "")
        tok in hay || (clean.isNotEmpty() && clean in hay)
    }
}

private fun matchesCloudFallback(item: CloudMediaItem, query: String): Boolean {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return true
    val (hms, compact, dateLbl) = NexoraIndexDb.formatTimeTokens(item.dateMs)
    val norm = NexoraIndexDb.normalizeForSearch(item.name)
    val hay = buildString {
        append(norm).append(' ')
        append(item.folder.lowercase()).append(' ')
        append(item.originChatTitle.lowercase()).append(' ')
        append(item.caption.lowercase()).append(' ')
        append(item.labels.joinToString(" ").lowercase()).append(' ')
        append(hms).append(' ').append(compact).append(' ').append(dateLbl)
    }
    return tokens.all { tok ->
        val clean = tok.replace(":", "").replace("-", "")
        tok in hay || (clean.isNotEmpty() && clean in hay)
    }
}

@Composable
fun SearchScreen(
    media: List<MediaItem>,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<MediaItem>, Int) -> Unit,
    onOpenOrbit: () -> Unit = {},
    selected: Set<Long> = emptySet(),
    onLongPress: ((MediaItem) -> Unit)? = null,
    onToggle: ((MediaItem) -> Unit)? = null,
    settings: SettingsStore? = null,
    onOpenCloud: ((List<CloudMediaItem>, Int) -> Unit)? = null,
) {
    val t = Nx.tokens
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(SearchFilter.ALL) }
    val indexTick by Graph.indexDb.indexTick.collectAsState()
    val auth by Graph.td.auth.collectAsState()
    val tgState = CloudGalleryStore.stateOf(GallerySource.TELEGRAM)

    var tgServerHits by remember(query) { mutableStateOf<List<CloudMediaItem>>(emptyList()) }
    var tgSearching by remember(query) { mutableStateOf(false) }

    LaunchedEffect(query, auth.ready) {
        val q = query.trim()
        if (q.length < 2 || !auth.ready || settings == null) {
            tgServerHits = emptyList()
            tgSearching = false
            return@LaunchedEffect
        }
        delay(350L)
        tgSearching = true
        tgServerHits = runCatching { CloudGalleryStore.searchTelegramServer(settings, q) }.getOrDefault(emptyList())
        tgSearching = false
    }

    val matchedLocalKeys = remember(query, indexTick) {
        if (query.isBlank()) null
        else runCatching { Graph.indexDb.matchingKeysForQuery(query, GallerySource.LOCAL) }.getOrNull()
    }

    val results = remember(media, query, filter, matchedLocalKeys) {
        media.filter { item ->
            val key = NexoraIndexDb.localItemKey(item.id)
            val matchQuery = query.isBlank() ||
                (matchedLocalKeys != null && key in matchedLocalKeys) ||
                matchesLocalFallback(item, query)
            val magic = MagicBytesInspector.getCachedLocal(item.id, item.size)
                ?: MagicBytesInspector.quickFilenameCheck(item.name)
            val isArch = MagicBytesInspector.isArchiveNameOrLabel(item.name, magic)
            val matchFilter = when (filter) {
                SearchFilter.ALL -> true
                SearchFilter.PHOTO -> !item.isVideo && !isArch
                SearchFilter.VIDEO -> item.isVideo && !isArch
                SearchFilter.ARCHIVE -> isArch
            }
            matchQuery && matchFilter
        }
    }

    val matchedCloudKeys = remember(query, indexTick, tgServerHits) {
        if (query.isBlank()) emptySet()
        else runCatching { Graph.indexDb.matchingKeysForQuery(query, GallerySource.TELEGRAM) }.getOrDefault(emptySet())
    }

    val cloudResults = remember(query, filter, tgState.items, tgServerHits, matchedCloudKeys) {
        val q = query.trim()
        if (q.length < 2 || !auth.ready) emptyList()
        else {
            val hidden = Graph.safeRegistry.hiddenCloudIds(GallerySource.TELEGRAM)
            val combined = LinkedHashMap<String, CloudMediaItem>()
            tgServerHits.forEach { if (it.id !in hidden) combined[it.id] = it }
            tgState.items.forEach { if (it.id !in hidden && !combined.containsKey(it.id)) combined[it.id] = it }
            combined.values.filter { item ->
                val cKey = NexoraIndexDb.cloudItemKey(GallerySource.TELEGRAM, item.id)
                val matchQ = cKey in matchedCloudKeys || matchesCloudFallback(item, q)
                val isArch = MagicBytesInspector.isArchiveNameOrLabel(item.name, item.magic)
                val matchF = when (filter) {
                    SearchFilter.ALL -> true
                    SearchFilter.PHOTO -> !item.isVideo && !item.isDocument && !item.isAudio && !isArch
                    SearchFilter.VIDEO -> item.isVideo && !isArch
                    SearchFilter.ARCHIVE -> isArch
                }
                matchQ && matchF
            }.sortedByDescending { it.dateMs }
        }
    }

    Column(Modifier.statusBarsPadding()) {
        GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shape = CircleShape, strong = true) {
            TextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Cari nama, jam 1950, tag AI, kota, atau wajah…", color = t.palette.muted) },
                leadingIcon = { Icon(Icons.Rounded.Search, "Cari", tint = t.palette.muted) },
                trailingIcon = {
                    androidx.compose.material3.IconButton(onClick = onOpenOrbit) {
                        Icon(GallerySource.LOCAL.icon, "Ganti sumber penyimpanan", tint = t.palette.muted)
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = t.accent,
                ),
                modifier = Modifier.fillMaxWidth().testTag("local_search_input"),
            )
        }
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 4.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchFilter.entries.forEach { f ->
                val sel = f == filter
                Row(
                    Modifier.clip(CircleShape)
                        .background(if (sel) t.accent else t.palette.surface.copy(alpha = 0.7f))
                        .pressable { filter = f }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(f.label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }

        if (settings != null && auth.ready && (tgSearching || cloudResults.isNotEmpty())) {
            GlassSurface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Telegram Hybrid", tint = t.accent, modifier = Modifier.size(16.dp))
                        Text(
                            if (tgSearching) "Mencari di seluruh channel Telegram…"
                            else "Telegram Cloud (${cloudResults.size} cocok)",
                            color = t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (tgSearching) CircularProgressIndicator(Modifier.size(15.dp), color = t.accent, strokeWidth = 2.dp)
                    }
                    if (cloudResults.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(cloudResults.take(20), key = { _, it -> "tg_hit_${it.id}" }) { idx, item ->
                                Column(
                                    Modifier.width(84.dp).pressable { onOpenCloud?.invoke(cloudResults, idx) },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    CloudThumb(
                                        item = item,
                                        settings = settings,
                                        px = 200,
                                        modifier = Modifier.size(84.dp).aspectRatio(1f).clip(RoundedCornerShape(12.dp)),
                                    )
                                    Text(
                                        item.name,
                                        color = t.palette.text,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (results.isEmpty() && cloudResults.isEmpty() && !tgSearching) {
            EmptyState(Icons.Rounded.Search, "Tidak ada hasil", "Coba kata kunci lain seperti nama file, jam (1950), label, kota, atau objek.")
        } else if (results.isNotEmpty()) {
            MediaGrid(
                items = results,
                columns = columns,
                contentPadding = padding,
                onOpen = { onOpen(results, it) },
                selected = selected,
                onLongPress = onLongPress,
                onToggle = onToggle,
            )
        }
    }
}
