@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.CloudSourceData
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.formatDurationMs
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GitHubConnectDialog
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.GoogleConnectDialog
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.formatDayLabel
import com.nexoracloud.app.ui.components.formatTimeHms
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.copyToDownloads
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.launch

private sealed interface CloudGridRow {
    val key: String
    data class Header(val label: String, val timeRange: String) : CloudGridRow { override val key = "ch:$label" }
    data class Cell(val item: CloudMediaItem, val index: Int) : CloudGridRow { override val key = "cm:${item.source.name}:${item.id}" }
}

private fun docIconFor(item: CloudMediaItem) = when {
    item.isAudio -> Icons.Rounded.MusicNote
    com.nexoracloud.app.data.MagicBytesInspector.isArchiveNameOrLabel(item.name, item.magic) -> Icons.Rounded.FolderZip
    item.mime.contains("pdf", true) || item.name.endsWith(".pdf", true) -> Icons.Rounded.PictureAsPdf
    item.name.substringAfterLast('.', "").lowercase() in setOf("zip", "rar", "7z", "tar", "gz", "apk") -> Icons.Rounded.FolderZip
    item.isDocument -> Icons.AutoMirrored.Rounded.InsertDriveFile
    item.isVideo -> Icons.Rounded.Videocam
    else -> item.source.icon
}

@Composable
fun CloudThumb(
    item: CloudMediaItem,
    settings: SettingsStore,
    px: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val disguised = item.magic.status == MagicStatus.DISGUISED_FILE
    var bmp by remember(item.id, px, disguised) {
        mutableStateOf(if (disguised) null else CloudGalleryStore.getCachedThumb(item, px)?.asImageBitmap())
    }
    LaunchedEffect(item.id, px, disguised) {
        if (!disguised && bmp == null) {
            bmp = CloudGalleryStore.loadThumb(ctx, settings, item, px)?.asImageBitmap()
        }
    }
    val appear by animateFloatAsState(if (bmp != null) 1f else 0f, tween(340), label = "cthumb")
    val extLabel = remember(item.name) {
        item.name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 5 }?.uppercase().orEmpty()
    }

    Box(
        modifier.background(
            when {
                disguised -> Color(0xFFF59E0B).copy(alpha = 0.14f)
                item.isAudio -> t.accent.copy(alpha = 0.14f)
                item.isDocument -> t.accent.copy(alpha = 0.10f)
                else -> t.palette.variant
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (disguised) {
            Column(
                Modifier.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Rounded.WarningAmber, "File samaran", tint = Color(0xFFF59E0B), modifier = Modifier.size(24.dp))
                Text(
                    item.magic.detectedLabel.ifEmpty { "Samaran" },
                    color = t.palette.text,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (bmp != null) {
            Image(
                bitmap = bmp!!,
                contentDescription = item.name,
                contentScale = contentScale,
                filterQuality = com.nexoracloud.app.util.ImageQualityManager.filterQuality(settings),
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = appear
                    val s = 0.92f + 0.08f * appear
                    scaleX = s
                    scaleY = s
                },
            )
        } else {
            Column(
                Modifier.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    docIconFor(item),
                    item.name,
                    tint = if (item.isAudio || item.isDocument) t.accent else t.palette.muted.copy(alpha = 0.65f),
                    modifier = Modifier.size(24.dp),
                )
                if (extLabel.isNotEmpty() && (item.isAudio || item.isDocument)) {
                    Text(
                        extLabel,
                        color = t.accent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(
                    item.name,
                    color = t.palette.text.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun CloudMediaGrid(
    items: List<CloudMediaItem>,
    settings: SettingsStore,
    columns: Int,
    contentPadding: PaddingValues,
    onOpen: (List<CloudMediaItem>, Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    groupByDay: Boolean = true,
    selectedIds: Set<String> = emptySet(),
    onLongPress: ((CloudMediaItem) -> Unit)? = null,
    onToggle: ((CloudMediaItem) -> Unit)? = null,
    showSourceBadge: Boolean = false,
    headerContent: (LazyGridScope.() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val thumbPx = (1080 / columns).coerceIn(160, 540)

    var disguisedWarningFor by remember { mutableStateOf<Pair<CloudMediaItem, Int>?>(null) }

    val rows = remember(items, groupByDay) {
        val list = ArrayList<CloudGridRow>(items.size + 16)
        if (!groupByDay) {
            items.forEachIndexed { i, m -> list += CloudGridRow.Cell(m, i) }
        } else {
            val grouped = LinkedHashMap<String, MutableList<Pair<Int, CloudMediaItem>>>()
            items.forEachIndexed { i, m ->
                val label = formatDayLabel(m.dateMs)
                grouped.getOrPut(label) { ArrayList() }.add(i to m)
            }
            grouped.forEach { (label, entries) ->
                val newest = formatTimeHms(entries.maxOf { it.second.dateMs })
                val oldest = formatTimeHms(entries.minOf { it.second.dateMs })
                val range = if (entries.size == 1 || newest == oldest) newest else "$oldest – $newest"
                list += CloudGridRow.Header(label, range)
                entries.forEach { (idx, m) -> list += CloudGridRow.Cell(m, idx) }
            }
        }
        list
    }

    Box(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            modifier = Modifier.fillMaxSize().testTag("cloud_media_grid"),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            headerContent?.invoke(this)
            items(
                items = rows,
                key = { it.key },
                span = { row -> if (row is CloudGridRow.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                contentType = { if (it is CloudGridRow.Header) 0 else 1 },
            ) { row ->
                when (row) {
                    is CloudGridRow.Header -> Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(row.label, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        Text(row.timeRange, color = t.palette.muted, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp)
                    }
                    is CloudGridRow.Cell -> {
                        val item = row.item
                        val shape = RoundedCornerShape(if (columns >= 4) 6.dp else 12.dp)
                        val isSelected = item.id in selectedIds
                        val disguised = item.magic.status == MagicStatus.DISGUISED_FILE
                        val verifiedMedia = item.magic.status == MagicStatus.VERIFIED_MEDIA
                        val verifiedDoc = item.magic.status == MagicStatus.VERIFIED_DOCUMENT
                        val isRealVideo = item.isVideo && !disguised
                        val durLabel = remember(item.durationMs) { formatDurationMs(item.durationMs) }

                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .staggerIn(row.index % 18)
                                .clip(shape)
                                .then(
                                    when {
                                        isSelected -> Modifier.border(2.5.dp, t.accent, shape)
                                        disguised -> Modifier.border(2.dp, Color(0xFFF59E0B), shape)
                                        else -> Modifier
                                    },
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (selectedIds.isNotEmpty() && onToggle != null) {
                                            onToggle(item)
                                        } else if (disguised) {
                                            disguisedWarningFor = item to row.index
                                        } else {
                                            onOpen(items, row.index)
                                        }
                                    },
                                    onLongClick = onLongPress?.let { cb -> { cb(item) } },
                                ),
                        ) {
                            CloudThumb(item, settings, thumbPx, Modifier.fillMaxWidth().aspectRatio(1f))
                            if (isSelected) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(t.accent.copy(alpha = 0.22f)),
                                )
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    "Dipilih",
                                    tint = t.accent,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.White),
                                )
                            }
                            if (isRealVideo || (item.isAudio && durLabel.isNotEmpty())) {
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
                                    Icon(
                                        if (item.isAudio) Icons.Rounded.MusicNote else Icons.Rounded.PlayArrow,
                                        if (item.isAudio) "Audio" else "Video",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    if (durLabel.isNotEmpty()) {
                                        Text(
                                            durLabel,
                                            color = Color.White,
                                            fontSize = if (columns >= 4) 8.5.sp else 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            } else if (item.source == GallerySource.TELEGRAM && item.originChatTitle.isNotBlank() && columns <= 3) {
                                Box(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.56f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        item.originChatTitle,
                                        color = Color.White.copy(alpha = 0.92f),
                                        fontSize = 8.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            if (disguised) {
                                if (!isSelected) {
                                    Row(
                                        Modifier.align(Alignment.TopEnd).padding(4.dp).clip(CircleShape)
                                            .background(Color(0xFFD97706).copy(alpha = 0.92f))
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Icon(Icons.Rounded.WarningAmber, "File samaran", tint = Color.White, modifier = Modifier.size(11.dp))
                                        if (columns <= 3) Text("Samaran", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else {
                                Row(
                                    Modifier.align(Alignment.TopStart).padding(5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (showSourceBadge && columns <= 4) {
                                        Box(
                                            Modifier
                                                .clip(CircleShape)
                                                .background(t.accent.copy(alpha = 0.88f))
                                                .padding(horizontal = 5.dp, vertical = 2.dp),
                                        ) {
                                            Icon(
                                                imageVector = item.source.icon,
                                                contentDescription = item.source.displayName,
                                                tint = Color.White,
                                                modifier = Modifier.size(10.dp),
                                            )
                                        }
                                    }
                                    if (verifiedMedia || verifiedDoc) {
                                        Box(
                                            Modifier.size(18.dp).clip(CircleShape).background(
                                                (if (verifiedDoc) Color(0xFF6366F1) else Color(0xFF10B981)).copy(alpha = 0.88f),
                                            ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Rounded.Shield, "Terverifikasi", tint = Color.White, modifier = Modifier.size(11.dp))
                                        }
                                    }
                                    if (item.cachedOffline) {
                                        Box(
                                            Modifier.size(18.dp).clip(CircleShape).background(Color(0xFF0EA5E9).copy(alpha = 0.9f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Rounded.Bolt, "Tercache offline", tint = Color.White, modifier = Modifier.size(11.dp))
                                        }
                                    }
                                }
                            }
                            Box(
                                Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.56f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = formatTimeHms(item.dateMs),
                                    color = Color.White.copy(alpha = 0.94f),
                                    fontSize = if (columns >= 4) 8.5.sp else 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    disguisedWarningFor?.let { (item, idx) ->
        Dialog(onDismissRequest = { disguisedWarningFor = null }) {
            GlassSurface(strong = true, shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.WarningAmber, "Peringatan", tint = Color(0xFFF59E0B), modifier = Modifier.size(26.dp))
                        Text("File Samaran Terdeteksi", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                    }
                    Text(
                        "Berkas \"${item.name}\" (${humanSize(item.sizeBytes)}) bukan media asli (${item.magic.detectedLabel}). Anda tetap bisa membuka detail, menyalin, atau mengunduhnya.",
                        color = t.palette.muted,
                        fontSize = 13.5.sp,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Detail", {
                            disguisedWarningFor = null
                            onOpen(items, idx)
                        }, Modifier.weight(1f), tonal = true)
                        PrimaryButton("Unduh", {
                            val chosen = item
                            disguisedWarningFor = null
                            com.nexoracloud.app.util.DownloadLocationBus.dispatchOrAsk(
                                settings = settings,
                                title = "Unduh ${chosen.name}",
                                itemCount = 1,
                            ) { treeOverride ->
                                scope.launch {
                                    runCatching {
                                        val file = CloudGalleryStore.downloadToPreviewFile(ctx, settings, chosen)
                                        copyToDownloads(ctx, file, chosen.name, chosen.mime, overrideTreeUri = treeOverride)
                                    }.onSuccess {
                                        Graph.log.ok("Unduh ${chosen.name} dari ${chosen.source.displayName}")
                                        Toast.makeText(ctx, "Berkas disimpan ke tujuan unduhan", Toast.LENGTH_SHORT).show()
                                    }.onFailure { e ->
                                        Toast.makeText(ctx, e.message ?: "Gagal mengunduh", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }, Modifier.weight(1.2f))
                    }
                }
            }
        }
    }
}

@Composable
fun OnlineConnectEmptyState(
    source: GallerySource,
    state: CloudSourceData,
    settings: SettingsStore,
    onOpenTelegramLogin: () -> Unit,
    onOpenProviderSettings: ((GallerySource) -> Unit)? = null,
) {
    var showDriveDialog by remember { mutableStateOf(false) }
    var showGitHubDialog by remember { mutableStateOf(false) }

    val message = buildString {
        if (!state.error.isNullOrBlank()) {
            append(state.error)
            append("\n\n")
        }
        when (source) {
            GallerySource.GOOGLE_DRIVE -> append("Login langsung dengan Akun Google (1-tap) untuk memuat foto, video, dan folder Google Drive Anda.")
            GallerySource.GITHUB -> append("Hubungkan akun GitHub via OAuth (1-tap) dan pilih repositori untuk menelusuri media cloud.")
            GallerySource.TELEGRAM -> append("Masuk akun Telegram untuk menampilkan media cloud, topik channel, dan folder brankas Anda.")
            GallerySource.WEBDAV -> append("Hubungkan server WebDAV Universal (Koofr 10 GB, InfiniCLOUD 20 GB, Nextcloud, atau server pribadi).")
            GallerySource.FTP_SFTP -> append("Hubungkan server FTP, FTPS, atau SFTP melalui native socket bridge berkecepatan tinggi.")
            GallerySource.S3 -> append("Hubungkan bucket Cloudflare R2, Backblaze B2, MinIO, atau Custom S3 via AWS Signature V4.")
            GallerySource.DROPBOX -> append("Login Dropbox via OAuth 2.0 PKCE atau tempel Access/Refresh Token langsung.")
            GallerySource.LOCAL -> Unit
        }
    }

    EmptyState(
        icon = source.icon,
        title = "${source.displayName} belum terhubung",
        message = message,
        actionLabel = if (source == GallerySource.TELEGRAM) "Masuk Telegram" else "Hubungkan ${source.displayName}",
        onAction = {
            when (source) {
                GallerySource.TELEGRAM -> onOpenTelegramLogin()
                GallerySource.GOOGLE_DRIVE -> showDriveDialog = true
                GallerySource.GITHUB -> showGitHubDialog = true
                GallerySource.WEBDAV, GallerySource.FTP_SFTP, GallerySource.S3, GallerySource.DROPBOX -> {
                    onOpenProviderSettings?.invoke(source)
                }
                GallerySource.LOCAL -> Unit
            }
        },
        modifier = Modifier.testTag("online_connect_empty"),
    )

    if (showDriveDialog) {
        GoogleConnectDialog(
            provider = SettingsStore.PROVIDER_GDRIVE,
            settings = settings,
            onDismiss = { showDriveDialog = false },
            onConnected = {
                showDriveDialog = false
                CloudGalleryStore.load(GallerySource.GOOGLE_DRIVE, settings, force = true)
            },
        )
    }
    if (showGitHubDialog) {
        GitHubConnectDialog(
            settings = settings,
            requireRepo = true,
            onDismiss = { showGitHubDialog = false },
            onConnected = {
                showGitHubDialog = false
                CloudGalleryStore.load(GallerySource.GITHUB, settings, force = true)
            },
        )
    }
}
