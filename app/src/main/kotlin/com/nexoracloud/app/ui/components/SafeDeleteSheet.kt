package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.sync.SafeDeleteTarget
import com.nexoracloud.app.data.sync.SyncCategory
import com.nexoracloud.app.data.sync.SyncedFileEntry
import com.nexoracloud.app.ui.screens.CloudThumb
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.launch

/**
 * Dialog / Bottom Sheet interaktif "Aman Dihapus":
 * - Menampilkan status lokasi penyimpanan (Lokal + Telegram/Drive/dll) secara jelas
 * - Menyediakan Galeri Preview yang dapat digeser (HorizontalPager) dan thumbnail strip untuk meninjau 1..N berkas
 * - Peringatan kuning eksplisit untuk berkas yang belum ter-backup (hanya 1 salinan)
 * - Pilihan target fleksibel: Hapus Lokal Saja, Hapus Cloud Saja, atau Hapus Semua (konfirmasi pengaman ganda Slide-to-Delete)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SafeDeleteSheet(
    entries: List<SyncedFileEntry>,
    settings: SettingsStore,
    onDismiss: () -> Unit,
    onExecute: (SafeDeleteTarget) -> Unit,
) {
    if (entries.isEmpty()) {
        onDismiss()
        return
    }
    val t = Nx.tokens
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pager = rememberPagerState(initialPage = 0) { entries.size }

    val hasAnyLocal = remember(entries) { entries.any { it.hasLocal } }
    val hasAnyCloud = remember(entries) { entries.any { it.hasCloud } }
    val unbackedUpCount = remember(entries) { entries.count { it.category == SyncCategory.UNBACKED_UP } }
    val localWithCloudCount = remember(entries) { entries.count { it.hasLocal && it.hasCloud } }
    val totalLocalFreed = remember(entries) {
        entries.filter { it.hasLocal }.sumOf { it.sizeBytes }
    }

    var target by remember(entries) {
        mutableStateOf(
            when {
                hasAnyLocal && hasAnyCloud -> SafeDeleteTarget.LOCAL_ONLY
                hasAnyLocal -> SafeDeleteTarget.LOCAL_ONLY
                else -> SafeDeleteTarget.CLOUD_ONLY
            },
        )
    }
    var doubleConfirmArmed by remember(target) { mutableStateOf(false) }

    val danger = Color(0xFFEF4444)
    val warn = Color(0xFFF59E0B)
    val safeGreen = Color(0xFF10B981)
    val current = entries[pager.currentPage.coerceIn(0, entries.lastIndex)]

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = t.palette.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (unbackedUpCount == 0 && localWithCloudCount > 0) safeGreen.copy(alpha = 0.16f)
                            else warn.copy(alpha = 0.16f),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (unbackedUpCount == 0 && localWithCloudCount > 0) Icons.Rounded.Shield else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (unbackedUpCount == 0 && localWithCloudCount > 0) safeGreen else warn,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (entries.size == 1) "Aman Dihapus" else "Aman Dihapus (${entries.size} Berkas)",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                    )
                    Text(
                        "Tinjau pratinjau & pilih salinan yang ingin dihapus",
                        color = t.palette.muted,
                        fontSize = 12.sp,
                    )
                }
            }

            // Galeri Preview interaktif (swipe kanan/kiri)
            GlassSurface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                strong = true,
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.25f)),
                        pageSpacing = 8.dp,
                        key = { entries[it].entryId },
                    ) { page ->
                        val item = entries[page]
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            SafeDeletePreviewSurface(item, settings, large = true)
                            Row(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.62f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    "${page + 1} / ${entries.size}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                )
                            }
                            val catColor = when (item.category) {
                                SyncCategory.SAFE_IN_CLOUD -> safeGreen
                                SyncCategory.INTERNAL_DUPLICATE -> t.accent
                                SyncCategory.UNBACKED_UP -> warn
                            }
                            Row(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .clip(CircleShape)
                                    .background(catColor.copy(alpha = 0.92f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    if (item.category == SyncCategory.UNBACKED_UP) Icons.Rounded.WarningAmber else Icons.Rounded.CloudDone,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    item.category.label,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 10.5.sp,
                                )
                            }
                        }
                    }

                    Text(
                        current.primaryName,
                        color = t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        current.distinctSources.forEach { src ->
                            val isLocal = src == GallerySource.LOCAL
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (isLocal) t.accent.copy(alpha = 0.14f) else safeGreen.copy(alpha = 0.15f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    if (isLocal) Icons.Rounded.PhoneAndroid else src.icon,
                                    contentDescription = null,
                                    tint = if (isLocal) t.accent else safeGreen,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    if (isLocal) "Lokal" else src.displayName,
                                    color = if (isLocal) t.accent else safeGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(t.palette.variant)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        ) {
                            Text(
                                "${humanSize(current.sizeBytes)} • ${current.matchMethod}",
                                color = t.palette.muted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    if (entries.size > 1) {
                        LazyRow(
                            contentPadding = PaddingValues(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(entries, key = { idx, e -> "${idx}_${e.entryId}" }) { idx, entry ->
                                val active = idx == pager.currentPage
                                Box(
                                    Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = if (active) 2.5.dp else 1.dp,
                                            color = if (active) t.accent else t.palette.muted.copy(alpha = 0.25f),
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .clickable { scope.launch { pager.animateScrollToPage(idx) } },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SafeDeletePreviewSurface(entry, settings, large = false)
                                    if (entry.category == SyncCategory.UNBACKED_UP) {
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(2.dp)
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(warn),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Ringkasan jelas lokasi salinan
            val summaryText = if (entries.size == 1) {
                if (current.isSingleCopy) {
                    "Peringatan: File ini hanya tersimpan di ${current.locationSummary()} dan belum memiliki salinan backup di cloud."
                } else {
                    "File ini tersimpan di ${current.locationSummary()}. Silakan pilih salinan mana yang ingin dihapus dengan aman."
                }
            } else {
                buildString {
                    append("$localWithCloudCount berkas sudah punya cadangan cloud")
                    if (hasAnyLocal) append(" (${humanSize(totalLocalFreed)} ruang lokal)")
                    append(". ")
                    if (unbackedUpCount > 0) {
                        append("Perhatian: $unbackedUpCount berkas belum ter-backup (hanya ada di 1 lokasi)!")
                    } else {
                        append("Semua berkas memiliki salinan cadangan aktif.")
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background((if (unbackedUpCount > 0) warn else safeGreen).copy(alpha = 0.12f))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    if (unbackedUpCount > 0) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (unbackedUpCount > 0) warn else safeGreen,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    summaryText,
                    color = t.palette.text,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            // Pilihan target penghapusan fleksibel
            if (hasAnyLocal && hasAnyCloud) {
                TargetOptionRow(
                    selected = target == SafeDeleteTarget.LOCAL_ONLY,
                    title = "Hapus di Lokal Saja (Pertahankan Cloud)",
                    subtitle = "Kosongkan ${humanSize(totalLocalFreed)} ruang HP, file tetap aman di Cloud",
                    accentColor = safeGreen,
                    tag = "safe_delete_opt_local",
                ) { target = SafeDeleteTarget.LOCAL_ONLY }
            } else if (hasAnyLocal) {
                TargetOptionRow(
                    selected = target == SafeDeleteTarget.LOCAL_ONLY,
                    title = "Hapus dari Penyimpanan Lokal",
                    subtitle = if (unbackedUpCount > 0) "Perhatian: Berkas belum punya backup cloud (${humanSize(totalLocalFreed)})"
                    else "Hapus salinan di perangkat (${humanSize(totalLocalFreed)})",
                    accentColor = warn,
                    tag = "safe_delete_opt_local",
                ) { target = SafeDeleteTarget.LOCAL_ONLY }
            }

            if (hasAnyCloud) {
                TargetOptionRow(
                    selected = target == SafeDeleteTarget.CLOUD_ONLY,
                    title = "Hapus di Cloud Saja",
                    subtitle = if (hasAnyLocal) "Hapus salinan cloud, simpan berkas asli di perangkat"
                    else "Hapus permanen dari penyimpanan cloud yang terhubung",
                    accentColor = t.accent,
                    tag = "safe_delete_opt_cloud",
                ) { target = SafeDeleteTarget.CLOUD_ONLY }
            }

            if (hasAnyLocal && hasAnyCloud) {
                TargetOptionRow(
                    selected = target == SafeDeleteTarget.ALL_LOCATIONS,
                    title = "Hapus di Semua Lokasi",
                    subtitle = "Hapus sekaligus di Lokal & seluruh Cloud (tanpa sisa salinan)",
                    accentColor = danger,
                    tag = "safe_delete_opt_all",
                ) { target = SafeDeleteTarget.ALL_LOCATIONS }
            }

            val requiresSlideConfirm = target == SafeDeleteTarget.ALL_LOCATIONS ||
                (unbackedUpCount > 0 && target == SafeDeleteTarget.LOCAL_ONLY && !hasAnyCloud) ||
                (unbackedUpCount > 0 && target == SafeDeleteTarget.CLOUD_ONLY && !hasAnyLocal)

            if (requiresSlideConfirm) {
                if (!doubleConfirmArmed) {
                    PrimaryButton(
                        text = if (target == SafeDeleteTarget.ALL_LOCATIONS) {
                            "Lanjutkan Hapus Semua Salinan…"
                        } else {
                            "Saya Paham, Lanjutkan Hapus Permanen…"
                        },
                        onClick = { doubleConfirmArmed = true },
                        modifier = Modifier.testTag("safe_delete_arm_confirm"),
                    )
                } else {
                    Text(
                        "Konfirmasi Pengaman Ganda: Tidak ada salinan cadangan tersisa setelah tindakan ini.",
                        color = danger,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SlideToDeleteTrack(
                        label = "Geser untuk hapus permanen (${entries.size})",
                        accentDanger = danger,
                        onConfirmed = {
                            onDismiss()
                            onExecute(target)
                        },
                    )
                }
            } else {
                PrimaryButton(
                    text = when (target) {
                        SafeDeleteTarget.LOCAL_ONLY -> "Hapus Lokal & Pertahankan Cloud (${entries.size})"
                        SafeDeleteTarget.CLOUD_ONLY -> "Hapus dari Cloud (${entries.size})"
                        SafeDeleteTarget.ALL_LOCATIONS -> "Hapus Semua Lokasi (${entries.size})"
                    },
                    onClick = {
                        onDismiss()
                        onExecute(target)
                    },
                    icon = Icons.Rounded.DeleteForever,
                    modifier = Modifier.testTag("safe_delete_execute_btn"),
                )
            }

            TextButton(
                onClick = {
                    scope.launch {
                        sheetState.hide()
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("safe_delete_cancel"),
            ) {
                Text("Batal", color = t.palette.muted, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun TargetOptionRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    accentColor: Color,
    tag: String,
    onClick: () -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) accentColor.copy(alpha = 0.12f) else t.palette.variant.copy(alpha = 0.5f))
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accentColor else Color.Transparent,
                shape = RoundedCornerShape(18.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(selectedColor = accentColor),
        )
        Column(Modifier.weight(1f)) {
            Text(title, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            Text(subtitle, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.5.sp)
        }
    }
}

@Composable
private fun SafeDeletePreviewSurface(
    entry: SyncedFileEntry,
    settings: SettingsStore,
    large: Boolean,
) {
    val t = Nx.tokens
    val local = entry.previewLocal
    val cloud = entry.previewCloud
    val isArchive = MagicBytesInspector.isArchiveNameOrLabel(
        entry.primaryName,
        cloud?.magic ?: local?.let { MagicBytesInspector.getCachedLocal(it.id, it.size) ?: MagicBytesInspector.quickFilenameCheck(it.name) },
    )
    when {
        isArchive -> Box(
            Modifier.fillMaxSize().background(t.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.FolderZip,
                entry.primaryName,
                tint = t.accent,
                modifier = Modifier.size(if (large) 48.dp else 22.dp),
            )
        }
        local != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            MediaThumb(
                local,
                px = if (large) 640 else 160,
                modifier = Modifier.fillMaxSize(),
                contentScale = if (large) ContentScale.Fit else ContentScale.Crop,
            )
            if (local.isVideo && large) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, "Video", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
        }
        cloud != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CloudThumb(
                cloud,
                settings = settings,
                px = if (large) 640 else 160,
                modifier = Modifier.fillMaxSize(),
                contentScale = if (large) ContentScale.Fit else ContentScale.Crop,
            )
            if (cloud.isVideo && large) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, "Video", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
        }
        else -> Box(
            Modifier.fillMaxSize().background(t.palette.variant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.CloudOff, null, tint = t.palette.muted)
        }
    }
}
