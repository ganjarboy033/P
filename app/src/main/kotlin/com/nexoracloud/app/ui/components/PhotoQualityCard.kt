package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.ThumbCache
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.ImageQualityManager
import com.nexoracloud.app.util.PhotoQualityMode

@Composable
fun PhotoQualityCard(settings: SettingsStore, modifier: Modifier = Modifier) {
    val t = Nx.tokens
    var mode by remember { mutableStateOf(ImageQualityManager.currentMode(settings)) }
    var autoRotate by remember { mutableStateOf(ImageQualityManager.exifAutoRotate(settings)) }
    var highFilter by remember { mutableStateOf(ImageQualityManager.highFilterQuality(settings)) }
    var crispGrid by remember { mutableStateOf(ImageQualityManager.crispGridThumbs(settings)) }
    var zoomUpgrade by remember { mutableStateOf(ImageQualityManager.zoomUpgradeFull(settings)) }
    var cloudFullAuto by remember { mutableStateOf(ImageQualityManager.cloudFullAuto(settings)) }
    var showResBadge by remember { mutableStateOf(ImageQualityManager.showResBadge(settings)) }

    val sharpActive = mode == PhotoQualityMode.SHARP || mode == PhotoQualityMode.ORIGINAL

    GlassSurface(
        modifier.fillMaxWidth().testTag("photo_quality_card"),
        shape = RoundedCornerShape(24.dp),
        strong = true,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.HighQuality, "Kualitas tampilan foto", tint = t.accent, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Kualitas & Ketajaman Foto (Anti-Burem)",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                    )
                    Text(
                        "Berlaku untuk foto Lokal, seluruh Cloud, dan Brankas Aman",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                    )
                }
            }

            // Switch cepat Mode Jernih vs Standar
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(t.accent.copy(alpha = if (sharpActive) 0.12f else 0.04f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        "Mode Jernih (Anti-Burem)",
                        color = t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                    )
                    Text(
                        "Decode langsung dari berkas asli (bukan thumbnail kecil Android) saat membuka foto",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                    )
                }
                Switch(
                    checked = sharpActive,
                    onCheckedChange = { on ->
                        val next = if (on) PhotoQualityMode.SHARP else PhotoQualityMode.STANDARD
                        mode = next
                        settings.put(SettingsStore.KEY_PHOTO_QUALITY_MODE, next.id)
                        ImageQualityManager.clearCache()
                    },
                    modifier = Modifier.testTag("photo_quality_sharp_switch"),
                )
            }

            // Pemilih 4 mode kualitas
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Preset Ketajaman Viewer", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PhotoQualityMode.entries.forEach { opt ->
                        val selected = mode == opt
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(if (selected) t.accent else t.palette.surface.copy(alpha = 0.55f))
                                .border(
                                    width = 1.dp,
                                    color = if (selected) t.accent else t.palette.muted.copy(alpha = 0.25f),
                                    shape = CircleShape,
                                )
                                .pressable {
                                    mode = opt
                                    settings.put(SettingsStore.KEY_PHOTO_QUALITY_MODE, opt.id)
                                    ImageQualityManager.clearCache()
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("photo_quality_mode_${opt.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                opt.shortLabel,
                                color = if (selected) Color.White else t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                }
                Text(mode.hint, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
            }

            QualitySwitchRow(
                label = "Auto-Upgrade HD Saat Di-Zoom",
                hint = "Otomatis naik ke resolusi penuh saat Anda mencubit zoom > 1.35× di mode Hemat/Standar",
                checked = zoomUpgrade,
                tag = "photo_switch_zoom_upgrade",
            ) {
                zoomUpgrade = it
                settings.put(SettingsStore.KEY_PHOTO_ZOOM_UPGRADE_FULL, it)
            }
            QualitySwitchRow(
                label = "Otomatis Muat Foto Penuh dari Cloud",
                hint = "Unduh berkas asli dari Drive, Telegram, GitHub, WebDAV, S3, FTP, & Dropbox saat dibuka (matikan untuk hemat kuota)",
                checked = cloudFullAuto,
                tag = "photo_switch_cloud_full_auto",
            ) {
                cloudFullAuto = it
                settings.put(SettingsStore.KEY_PHOTO_CLOUD_FULL_AUTO, it)
            }
            QualitySwitchRow(
                label = "Thumbnail Grid Ekstra Tajam",
                hint = "Decode ulang dari berkas asli jika thumbnail MediaStore terlalu kecil/burem (sedikit lebih memakai RAM)",
                checked = crispGrid,
                tag = "photo_switch_crisp_grid",
            ) {
                crispGrid = it
                settings.put(SettingsStore.KEY_PHOTO_CRISP_GRID_THUMBS, it)
                ThumbCache.clear()
            }
            QualitySwitchRow(
                label = "Rotasi EXIF Otomatis",
                hint = "Pastikan foto potret dari cloud & perangkat selalu tampil tegak lurus",
                checked = autoRotate,
                tag = "photo_switch_exif_rotate",
            ) {
                autoRotate = it
                settings.put(SettingsStore.KEY_PHOTO_EXIF_AUTO_ROTATE, it)
                ImageQualityManager.clearCache()
            }
            QualitySwitchRow(
                label = "Filter Skala Tajam (High Quality)",
                hint = "Gunakan interpolasi FilterQuality.High agar garis teks & detail foto tetap halus saat zoom/resize",
                checked = highFilter,
                tag = "photo_switch_high_filter",
            ) {
                highFilter = it
                settings.put(SettingsStore.KEY_PHOTO_HIGH_FILTER_QUALITY, it)
            }
            QualitySwitchRow(
                label = "Tampilkan Info Resolusi di Viewer",
                hint = "Tampilkan label resolusi asli & mode (contoh: 4032×3024 • Jernih atau Thumb) di bilah atas penampil foto",
                checked = showResBadge,
                tag = "photo_switch_res_badge",
            ) {
                showResBadge = it
                settings.put(SettingsStore.KEY_PHOTO_SHOW_RES_BADGE, it)
            }
        }
    }
}

@Composable
private fun QualitySwitchRow(
    label: String,
    hint: String,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(hint, color = t.palette.muted, fontSize = 11.sp, lineHeight = 14.5.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}
