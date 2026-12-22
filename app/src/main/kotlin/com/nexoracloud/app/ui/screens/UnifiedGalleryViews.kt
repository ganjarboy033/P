package com.nexoracloud.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.data.sync.CrossCloudSyncEngine
import com.nexoracloud.app.data.vault.SafePartition
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.NexoraShimmerGrid
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx

private val cloudSources = listOf(
    GallerySource.TELEGRAM,
    GallerySource.GOOGLE_DRIVE,
    GallerySource.WEBDAV,
    GallerySource.FTP_SFTP,
    GallerySource.S3,
    GallerySource.DROPBOX,
    GallerySource.GITHUB,
)

private fun unifiedCompositeKey(item: CloudMediaItem): String = "${item.source.name}:${item.id}"

private data class UnifiedAlbumBucket(
    val source: GallerySource,
    val folder: String,
    val items: List<CloudMediaItem>,
) {
    val compositeId: String get() = "${source.name}::$folder"
    val title: String get() = "${source.displayName} • ${folder.ifBlank { "Root" }}"
}

@Composable
private fun rememberUnifiedCloudItems(settings: SettingsStore): Pair<List<CloudMediaItem>, Boolean> {
    val auth by Graph.td.auth.collectAsState()
    val tick by Graph.transfers.changeTick.collectAsState()
    val safeEntries by Graph.safeRegistry.entries.collectAsState()

    LaunchedEffect(auth.ready, tick) {
        CrossCloudSyncEngine.triggerMissingCloudLoads(settings)
        if (tick > 0) {
            cloudSources.forEach { src ->
                if (CloudGalleryStore.stateOf(src).connected) {
                    CloudGalleryStore.load(src, settings, force = true)
                }
            }
        }
    }

    val states = cloudSources.map { it to CloudGalleryStore.stateOf(it) }
    val anyLoading = states.any { it.second.loading }
    val anyConnected = states.any { it.second.connected || it.second.items.isNotEmpty() }

    val merged = remember(states.map { it.second.items.size to it.second.loading }, safeEntries.size) {
        states.flatMap { (src, st) ->
            val hidden = Graph.safeRegistry.hiddenCloudIds(src)
            st.items.filter { it.id !in hidden }
        }.sortedByDescending { it.dateMs }
    }
    return merged to (anyLoading && merged.isEmpty() && anyConnected)
}

@Composable
fun UnifiedPhotosView(
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    gridState: LazyGridState = rememberLazyGridState(),
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onOpenHubOverview: () -> Unit,
) {
    val t = Nx.tokens
    val (allCloudItems, initialLoading) = rememberUnifiedCloudItems(settings)
    var sourceFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var typeFilter by rememberSaveable { mutableStateOf(OnlineMediaFilter.ALL) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }

    BackHandler(enabled = selectedKeys.isNotEmpty()) { selectedKeys = emptySet() }

    val activeSourceEnum = remember(sourceFilter) {
        sourceFilter?.let { nm -> cloudSources.firstOrNull { it.name == nm } }
    }

    val sourceFiltered = remember(allCloudItems, activeSourceEnum) {
        if (activeSourceEnum == null) allCloudItems else allCloudItems.filter { it.source == activeSourceEnum }
    }
    val visibleItems = remember(sourceFiltered, typeFilter) {
        when (typeFilter) {
            OnlineMediaFilter.ALL -> sourceFiltered
            OnlineMediaFilter.MEDIA -> sourceFiltered.filter { !it.isDocument && !it.isAudio && it.magic.status != MagicStatus.DISGUISED_FILE }
            OnlineMediaFilter.DOCS -> sourceFiltered.filter { (it.isDocument || it.isAudio) && it.magic.status != MagicStatus.DISGUISED_FILE }
            OnlineMediaFilter.DISGUISED -> sourceFiltered.filter { it.magic.status == MagicStatus.DISGUISED_FILE }
        }
    }
    val selectedItems = remember(visibleItems, selectedKeys) {
        visibleItems.filter { unifiedCompositeKey(it) in selectedKeys }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            initialLoading -> NexoraShimmerGrid(columns = columns, contentPadding = padding)
            allCloudItems.isEmpty() -> EmptyState(
                icon = Icons.Rounded.Cloud,
                title = "Belum ada cloud terhubung",
                message = "Hubungkan Telegram, Google Drive, WebDAV, FTP/SFTP, S3/R2, Dropbox, atau GitHub untuk melihat semua media di satu galeri terpadu.",
                actionLabel = "Kelola Hub Cloud",
                onAction = onOpenHubOverview,
                modifier = Modifier.testTag("unified_empty_state"),
            )
            else -> CloudMediaGrid(
                items = visibleItems,
                settings = settings,
                columns = columns,
                contentPadding = padding,
                onOpen = onOpen,
                state = gridState,
                groupByDay = true,
                showSourceBadge = true,
                selectedIds = visibleItems.filter { unifiedCompositeKey(it) in selectedKeys }.mapTo(HashSet()) { it.id },
                onLongPress = { item -> selectedKeys = selectedKeys + unifiedCompositeKey(item) },
                onToggle = { item ->
                    val k = unifiedCompositeKey(item)
                    selectedKeys = if (k in selectedKeys) selectedKeys - k else selectedKeys + k
                },
                headerContent = {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilterChipPill("Semua (${allCloudItems.size})", sourceFilter == null) { sourceFilter = null }
                                cloudSources.forEach { src ->
                                    val count = allCloudItems.count { it.source == src }
                                    if (count > 0 || CloudGalleryStore.stateOf(src).connected) {
                                        FilterChipPill("${src.displayName} ($count)", sourceFilter == src.name) {
                                            sourceFilter = if (sourceFilter == src.name) null else src.name
                                        }
                                    }
                                }
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(t.palette.surface.copy(alpha = 0.72f))
                                        .pressable {
                                            cloudSources.forEach { src ->
                                                if (CloudGalleryStore.stateOf(src).connected) {
                                                    CloudGalleryStore.load(src, settings, force = true)
                                                }
                                            }
                                        }
                                        .testTag("unified_refresh_button"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Refresh, "Muat ulang semua cloud", tint = t.palette.text, modifier = Modifier.size(18.dp))
                                }
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(t.accent.copy(alpha = 0.16f))
                                        .pressable(onClick = onOpenHubOverview)
                                        .testTag("unified_hub_settings_chip"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Settings, "Ringkasan Hub Cloud", tint = t.accent, modifier = Modifier.size(18.dp))
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OnlineMediaFilter.entries.forEach { f ->
                                    FilterChipPill(f.label, typeFilter == f) { typeFilter = f }
                                }
                            }
                        }
                    }
                },
            )
        }

        CloudSelectionToolbar(
            selectedItems = selectedItems,
            source = activeSourceEnum ?: GallerySource.TELEGRAM,
            settings = settings,
            onClear = { selectedKeys = emptySet() },
            onOpenTelegramLogin = onOpenTelegramLogin,
            modifier = Modifier.align(Alignment.BottomCenter),
            sourceLabel = "Unified Cloud",
        )
    }
}

@Composable
fun UnifiedSafeView(
    settings: SettingsStore,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
) {
    SafeScreen(
        settings = settings,
        padding = padding,
        initialPartition = SafePartition.GOOGLE_DRIVE,
        onOpenCloud = onOpen,
    )
}

@Composable
fun UnifiedAlbumsView(
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onOpenHubOverview: () -> Unit,
) {
    val t = Nx.tokens
    val (allCloudItems, initialLoading) = rememberUnifiedCloudItems(settings)
    var selectedBucketId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedKeys by remember(selectedBucketId) { mutableStateOf(emptySet<String>()) }

    val albums = remember(allCloudItems) {
        allCloudItems
            .groupBy { it.source to it.folder.ifBlank { "Root" } }
            .entries
            .map { (k, items) -> UnifiedAlbumBucket(k.first, k.second, items) }
            .sortedByDescending { it.items.size }
    }

    val activeBucket = remember(albums, selectedBucketId) {
        selectedBucketId?.let { id -> albums.firstOrNull { it.compositeId == id } }
    }

    BackHandler(enabled = selectedKeys.isNotEmpty()) { selectedKeys = emptySet() }
    BackHandler(enabled = activeBucket != null && selectedKeys.isEmpty()) { selectedBucketId = null }

    when {
        initialLoading -> NexoraShimmerGrid(columns = columns, contentPadding = padding)
        allCloudItems.isEmpty() -> EmptyState(
            icon = Icons.Rounded.Collections,
            title = "Belum ada album cloud",
            message = "Folder, channel Telegram, repo GitHub, atau bucket S3 dari semua cloud terhubung akan tampil di sini.",
            actionLabel = "Kelola Hub Cloud",
            onAction = onOpenHubOverview,
        )
        activeBucket != null -> {
            val selectedItems = remember(activeBucket.items, selectedKeys) {
                activeBucket.items.filter { unifiedCompositeKey(it) in selectedKeys }
            }
            Box(Modifier.fillMaxSize()) {
                CloudMediaGrid(
                    items = activeBucket.items,
                    settings = settings,
                    columns = columns,
                    contentPadding = padding,
                    onOpen = onOpen,
                    groupByDay = true,
                    showSourceBadge = true,
                    selectedIds = activeBucket.items.filter { unifiedCompositeKey(it) in selectedKeys }.mapTo(HashSet()) { it.id },
                    onLongPress = { item -> selectedKeys = selectedKeys + unifiedCompositeKey(item) },
                    onToggle = { item ->
                        val k = unifiedCompositeKey(item)
                        selectedKeys = if (k in selectedKeys) selectedKeys - k else selectedKeys + k
                    },
                    headerContent = {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            GlassSurface(
                                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(16.dp),
                                onClick = { selectedBucketId = null },
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali ke album", tint = t.accent, modifier = Modifier.size(20.dp))
                                    Text(activeBucket.title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("${activeBucket.items.size} item", color = t.palette.muted, fontSize = 12.sp)
                                }
                            }
                        }
                    },
                )
                CloudSelectionToolbar(
                    selectedItems = selectedItems,
                    source = activeBucket.source,
                    settings = settings,
                    onClear = { selectedKeys = emptySet() },
                    onOpenTelegramLogin = onOpenTelegramLogin,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    sourceLabel = activeBucket.title,
                )
            }
        }
        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.testTag("unified_albums_grid"),
        ) {
            itemsIndexed(albums, key = { _, b -> b.compositeId }) { i, bucket ->
                val cover = bucket.items.firstOrNull { it.magic.status != MagicStatus.DISGUISED_FILE } ?: bucket.items.firstOrNull()
                Column(Modifier.staggerIn(i)) {
                    GlassSurface(
                        Modifier.fillMaxWidth().aspectRatio(1f),
                        shape = RoundedCornerShape(t.radius),
                        onClick = { selectedBucketId = bucket.compositeId },
                    ) {
                        if (cover != null) {
                            CloudThumb(cover, settings, 360, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(t.radius)))
                        } else {
                            Box(Modifier.fillMaxSize().background(t.palette.variant), contentAlignment = Alignment.Center) {
                                Icon(bucket.source.icon, bucket.title, tint = t.accent.copy(alpha = 0.7f), modifier = Modifier.size(38.dp))
                            }
                        }
                    }
                    Text(
                        bucket.title,
                        color = t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                    )
                    Text(
                        "${bucket.items.size} item",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun UnifiedSearchView(
    settings: SettingsStore,
    columns: Int,
    padding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    onOpenOrbit: () -> Unit,
    onOpenTelegramLogin: () -> Unit,
) {
    val t = Nx.tokens
    val (allCloudItems, _) = rememberUnifiedCloudItems(settings)
    val indexTick by Graph.indexDb.indexTick.collectAsState()
    val tgState = CloudGalleryStore.stateOf(GallerySource.TELEGRAM)

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(OnlineSearchFilter.ALL) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }
    var serverHits by remember(query) { mutableStateOf<List<CloudMediaItem>>(emptyList()) }
    var serverSearching by remember(query) { mutableStateOf(false) }

    LaunchedEffect(query, tgState.connected) {
        val q = query.trim()
        if (!tgState.connected || q.length < 2) {
            serverHits = emptyList()
            serverSearching = false
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(350L)
        serverSearching = true
        serverHits = runCatching { CloudGalleryStore.searchTelegramServer(settings, q) }.getOrDefault(emptyList())
        serverSearching = false
    }

    val matchedKeys = remember(query, indexTick, serverHits) {
        if (query.isBlank()) emptySet()
        else runCatching { Graph.indexDb.matchingKeysForQuery(query, null) }.getOrDefault(emptySet())
    }

    BackHandler(enabled = selectedKeys.isNotEmpty()) { selectedKeys = emptySet() }

    val results = remember(allCloudItems, serverHits, query, filter, matchedKeys) {
        val hiddenMap = cloudSources.associateWith { Graph.safeRegistry.hiddenCloudIds(it) }
        val combined = LinkedHashMap<String, CloudMediaItem>()
        allCloudItems.forEach { combined[unifiedCompositeKey(it)] = it }
        serverHits.forEach { hit ->
            val hidden = hiddenMap[hit.source].orEmpty()
            val ck = unifiedCompositeKey(hit)
            if (hit.id !in hidden && !combined.containsKey(ck)) combined[ck] = hit
        }

        combined.values.filter { item ->
            val dbKey = NexoraIndexDb.cloudItemKey(item.source, item.id)
            val matchQuery = query.isBlank() || dbKey in matchedKeys || cloudMatchesQuery(item, query)
            val isArch = MagicBytesInspector.isArchiveNameOrLabel(item.name, item.magic)
            val matchFilter = when (filter) {
                OnlineSearchFilter.ALL -> true
                OnlineSearchFilter.PHOTO -> !item.isVideo && !item.isAudio && !item.isDocument && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.VIDEO -> item.isVideo && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.AUDIO -> item.isAudio && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.DOCS -> item.isDocument && !isArch && item.magic.status != MagicStatus.DISGUISED_FILE
                OnlineSearchFilter.ARCHIVE -> isArch
                OnlineSearchFilter.DISGUISED -> item.magic.status == MagicStatus.DISGUISED_FILE
            }
            matchQuery && matchFilter
        }.sortedByDescending { it.dateMs }
    }
    val selectedItems = remember(results, selectedKeys) {
        results.filter { unifiedCompositeKey(it) in selectedKeys }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().fillMaxSize()) {
            GlassSurface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                shape = CircleShape,
                strong = true,
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Cari di semua Cloud terhubung…", color = t.palette.muted) },
                    leadingIcon = { Icon(Icons.Rounded.Search, "Cari", tint = t.palette.muted) },
                    trailingIcon = {
                        IconButton(onClick = onOpenOrbit) {
                            Icon(Icons.Rounded.Cloud, "Ganti sumber: Unified Cloud", tint = t.accent)
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = t.accent,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("unified_search_input"),
                )
            }
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 4.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OnlineSearchFilter.entries.forEach { f ->
                    FilterChipPill(f.label, f == filter) { filter = f }
                }
            }
            if (serverSearching) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = t.accent, strokeWidth = 2.dp)
                    Text("Mencari Hybrid (Semua Cloud + TDLib)…", color = t.palette.muted, fontSize = 11.5.sp)
                }
            }

            if (results.isEmpty() && !serverSearching) {
                EmptyState(
                    Icons.Rounded.Search,
                    "Tidak ada hasil di Unified Cloud",
                    "Coba kata kunci lain (nama, jam 1950, -lbl-, kota, atau objek).",
                )
            } else {
                CloudMediaGrid(
                    items = results,
                    settings = settings,
                    columns = columns,
                    contentPadding = padding,
                    onOpen = onOpen,
                    showSourceBadge = true,
                    selectedIds = results.filter { unifiedCompositeKey(it) in selectedKeys }.mapTo(HashSet()) { it.id },
                    onLongPress = { item -> selectedKeys = selectedKeys + unifiedCompositeKey(item) },
                    onToggle = { item ->
                        val k = unifiedCompositeKey(item)
                        selectedKeys = if (k in selectedKeys) selectedKeys - k else selectedKeys + k
                    },
                )
            }
        }

        CloudSelectionToolbar(
            selectedItems = selectedItems,
            source = GallerySource.TELEGRAM,
            settings = settings,
            onClear = { selectedKeys = emptySet() },
            onOpenTelegramLogin = onOpenTelegramLogin,
            modifier = Modifier.align(Alignment.BottomCenter),
            sourceLabel = "Unified Cloud",
        )
    }
}

@Composable
private fun FilterChipPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val t = Nx.tokens
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (selected) t.accent else t.palette.surface.copy(alpha = 0.72f))
            .pressable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (selected) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}
