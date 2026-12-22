package com.nexoracloud.app.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.AppIdentityManager

@Composable
fun AppIdentityScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current

    var selectedIconId by remember { mutableStateOf(settings.str(SettingsStore.KEY_APP_ICON_ID, AppIdentityManager.DEFAULT_ICON_ID)) }
    var selectedLabelId by remember { mutableStateOf(settings.str(SettingsStore.KEY_APP_LABEL_PRESET, AppIdentityManager.DEFAULT_LABEL_ID)) }
    var customName by remember { mutableStateOf(settings.str(SettingsStore.KEY_APP_CUSTOM_NAME)) }
    var customTagline by remember { mutableStateOf(settings.str(SettingsStore.KEY_APP_CUSTOM_TAGLINE)) }
    var followTheme by remember { mutableStateOf(settings.bool(SettingsStore.KEY_ICON_FOLLOW_THEME, false)) }
    var syncQuickShare by remember { mutableStateOf(settings.bool(SettingsStore.KEY_QUICK_SHARE_SYNC_ICON, true)) }
    var flagSecure by remember { mutableStateOf(settings.bool(SettingsStore.KEY_PRIVACY_FLAG_SECURE, false)) }
    var flipToLock by remember { mutableStateOf(settings.bool(SettingsStore.KEY_PRIVACY_FLIP_TO_LOCK, false)) }
    var logChanges by remember { mutableStateOf(settings.bool(SettingsStore.KEY_PRIVACY_LOG_CHANGES, true)) }

    var previewDarkWall by remember { mutableStateOf(t.isDark) }
    var previewCircleMask by remember { mutableStateOf(true) }
    var confirmApply by remember { mutableStateOf(false) }

    // Rekonsiliasi status alias aktual dari PackageManager saat layar dibuka
    LaunchedEffect(Unit) {
        val (actualIcon, actualLabel) = AppIdentityManager.reconcileActiveState(ctx)
        selectedIconId = actualIcon
        selectedLabelId = actualLabel
        settings.put(SettingsStore.KEY_APP_ICON_ID, actualIcon)
        settings.put(SettingsStore.KEY_APP_LABEL_PRESET, actualLabel)
    }

    val chosenIcon = AppIdentityManager.iconOption(selectedIconId)
    val chosenPreset = AppIdentityManager.labelPreset(selectedLabelId)
    val maskShape = if (previewCircleMask) CircleShape else RoundedCornerShape(16.dp)
    val activeTransfers = Graph.transfers.hasPendingOrRunning()

    fun maybeLog(msg: String) {
        if (logChanges) Graph.log.ok(msg)
    }

    fun applyLauncherNow(iconId: String, labelId: String, quickSync: Boolean) {
        val res = AppIdentityManager.applyLauncherIdentity(ctx, iconId, labelId, quickSync)
        if (res.isSuccess) {
            settings.put(SettingsStore.KEY_APP_ICON_ID, iconId)
            settings.put(SettingsStore.KEY_APP_LABEL_PRESET, labelId)
            settings.put(SettingsStore.KEY_QUICK_SHARE_SYNC_ICON, quickSync)
            val iconTitle = AppIdentityManager.iconOption(iconId).title
            val presetLabel = AppIdentityManager.labelPreset(labelId).label
            maybeLog("Ikon launcher diubah: $iconTitle • $presetLabel")
            Toast.makeText(
                ctx,
                "Diterapkan: $iconTitle ($presetLabel). Launcher dapat memerlukan beberapa detik untuk menyegarkan ikon.",
                Toast.LENGTH_LONG,
            ).show()
        } else {
            Toast.makeText(ctx, "Gagal mengubah ikon launcher: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("Ikon & Nama Aplikasi", onBack)
        Column(
            Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding() + 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Simulasi Pratinjau Layar Utama
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Simulasi Layar Utama", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Row(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.14f))
                                .pressable { previewCircleMask = !previewCircleMask }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("identity_mask_toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (previewCircleMask) "Lingkaran" else "Squircle", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.14f))
                                .pressable { previewDarkWall = !previewDarkWall }
                                .testTag("identity_wall_toggle"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (previewDarkWall) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Ganti latar wallpaper",
                                tint = t.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    val wallBrush = if (previewDarkWall) {
                        Brush.linearGradient(listOf(Color(0xFF121028), Color(0xFF231A4A), Color(0xFF0E2632)))
                    } else {
                        Brush.linearGradient(listOf(Color(0xFFEDE7FF), Color(0xFFDCEBFF), Color(0xFFFDE6F2)))
                    }
                    val labelColor = if (previewDarkWall) Color.White else Color(0xFF1B162D)

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(wallBrush)
                            .padding(vertical = 22.dp, horizontal = 14.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.Top,
                        ) {
                            DummyAppIcon("Galeri", Color(0xFF3B82F6), maskShape, labelColor)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.testTag("identity_preview_active"),
                            ) {
                                Image(
                                    painter = painterResource(chosenIcon.previewRes),
                                    contentDescription = chosenIcon.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(62.dp)
                                        .clip(maskShape)
                                        .border(2.dp, t.accent.copy(alpha = 0.65f), maskShape),
                                )
                                Text(
                                    chosenPreset.label,
                                    color = labelColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            DummyAppIcon("Berkas", Color(0xFF10B981), maskShape, labelColor)
                            DummyAppIcon("Pesan", Color(0xFF8B5CF6), maskShape, labelColor)
                        }
                    }

                    Text(
                        "Dalam aplikasi: ${customName.trim().ifEmpty { chosenPreset.label }} • ${customTagline.trim().ifEmpty { AppIdentityManager.DEFAULT_TAGLINE }}",
                        color = t.palette.muted,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Grid 4 Pilihan Ikon
            Text("Pilih Ikon Aplikasi", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            AppIdentityManager.iconOptions.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { opt ->
                        val isSel = opt.id == selectedIconId
                        val cardShape = RoundedCornerShape(22.dp)
                        GlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .border(if (isSel) 2.dp else 1.dp, if (isSel) t.accent else Color.Transparent, cardShape)
                                .testTag("icon_option_${opt.id}"),
                            shape = cardShape,
                            onClick = {
                                selectedIconId = opt.id
                                if (followTheme) {
                                    followTheme = false
                                    settings.put(SettingsStore.KEY_ICON_FOLLOW_THEME, false)
                                }
                            },
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box {
                                    Image(
                                        painter = painterResource(opt.previewRes),
                                        contentDescription = opt.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)),
                                    )
                                    if (isSel) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Aktif",
                                            tint = t.accent,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .align(Alignment.TopEnd)
                                                .clip(CircleShape)
                                                .background(Color.White),
                                        )
                                    }
                                }
                                Text(opt.title, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp, textAlign = TextAlign.Center)
                                Text(opt.subtitle, color = t.palette.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }

            // Preset Nama Launcher
            Text("Preset Nama di Layar Utama", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            Text(
                "Android mewajibkan label launcher menggunakan preset terdaftar. Pilih kombinasi favorit Anda dengan ikon di atas.",
                color = t.palette.muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppIdentityManager.labelPresets.forEach { preset ->
                    val sel = preset.id == selectedLabelId
                    GlassSurface(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .border(if (sel) 1.5.dp else 1.dp, if (sel) t.accent else Color.Transparent, CircleShape)
                            .testTag("label_preset_${preset.id}"),
                        shape = CircleShape,
                        onClick = { selectedLabelId = preset.id },
                    ) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(preset.label, color = if (sel) t.accent else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(preset.subtitle, color = t.palette.muted, fontSize = 10.5.sp)
                        }
                    }
                }
            }

            // Identitas Kustom Dalam Aplikasi
            Text("Identitas Dalam Aplikasi", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { if (it.length <= AppIdentityManager.MAX_NAME_LEN) customName = it },
                        label = { Text("Nama tampilan dalam app (${customName.length}/${AppIdentityManager.MAX_NAME_LEN})") },
                        placeholder = { Text(chosenPreset.label) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("identity_custom_name_input"),
                    )
                    OutlinedTextField(
                        value = customTagline,
                        onValueChange = { if (it.length <= AppIdentityManager.MAX_TAGLINE_LEN) customTagline = it },
                        label = { Text("Tagline singkat (${customTagline.length}/${AppIdentityManager.MAX_TAGLINE_LEN})") },
                        placeholder = { Text(AppIdentityManager.DEFAULT_TAGLINE) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("identity_custom_tagline_input"),
                    )
                    PrimaryButton(
                        text = "Simpan Nama & Tagline Dalam App",
                        onClick = {
                            settings.put(SettingsStore.KEY_APP_CUSTOM_NAME, customName.trim())
                            settings.put(SettingsStore.KEY_APP_CUSTOM_TAGLINE, customTagline.trim())
                            maybeLog("Identitas app disimpan: ${AppIdentityManager.effectiveAppName(settings)}")
                            Toast.makeText(ctx, "Nama & tagline dalam aplikasi diperbarui", Toast.LENGTH_SHORT).show()
                        },
                        tonal = true,
                        modifier = Modifier.fillMaxWidth().testTag("identity_save_text_btn"),
                    )
                }
            }

            // Sakelar Tema, Quick Share & Privasi Tambahan (Switch / Checkbox)
            Text("Sinkronisasi & Privasi Tambahan", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    IdentitySwitchRow(
                        title = "Ikuti Paket Tema Aplikasi",
                        subtitle = "Otomatis memilih ikon yang serasi dengan tema (Aurora, Midnight, Putih, Lavender)",
                        checked = followTheme,
                        tag = "identity_switch_follow_theme",
                    ) { on ->
                        followTheme = on
                        settings.put(SettingsStore.KEY_ICON_FOLLOW_THEME, on)
                        if (on) {
                            selectedIconId = AppIdentityManager.iconForTheme(settings.themeId)
                        }
                    }
                    IdentitySwitchRow(
                        title = "Samakan Ikon Quick NexoraCloud",
                        subtitle = "Gunakan gaya ikon yang sama di menu Bagikan sistem (tetap 1 entri)",
                        checked = syncQuickShare,
                        tag = "identity_switch_quick_share",
                    ) { on ->
                        syncQuickShare = on
                        settings.put(SettingsStore.KEY_QUICK_SHARE_SYNC_ICON, on)
                    }
                    IdentitySwitchRow(
                        title = "Sensor Recent Apps & Blokir Screenshot",
                        subtitle = "Aktifkan FLAG_SECURE agar layar & brankas tidak terbaca dari pratinjau/tangkapan layar",
                        checked = flagSecure,
                        tag = "identity_switch_flag_secure",
                    ) { on ->
                        flagSecure = on
                        settings.put(SettingsStore.KEY_PRIVACY_FLAG_SECURE, on)
                        AppIdentityManager.applyWindowSecurity(ctx as? Activity, on)
                        maybeLog("Sensor layar FLAG_SECURE: ${if (on) "AKTIF" else "NONAKTIF"}")
                    }
                    IdentitySwitchRow(
                        title = "Kunci Cepat Saat Ponsel Dibalik (Flip-to-Lock)",
                        subtitle = "Mengunci aplikasi otomatis saat layar dibalik menghadap ke bawah (bila Kunci App aktif)",
                        checked = flipToLock,
                        tag = "identity_switch_flip_lock",
                    ) { on ->
                        flipToLock = on
                        settings.put(SettingsStore.KEY_PRIVACY_FLIP_TO_LOCK, on)
                        maybeLog("Flip-to-Lock: ${if (on) "AKTIF" else "NONAKTIF"}")
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .pressable {
                                logChanges = !logChanges
                                settings.put(SettingsStore.KEY_PRIVACY_LOG_CHANGES, logChanges)
                            }
                            .testTag("identity_checkbox_log"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = logChanges,
                            onCheckedChange = {
                                logChanges = it
                                settings.put(SettingsStore.KEY_PRIVACY_LOG_CHANGES, it)
                            },
                        )
                        Column(Modifier.weight(1f).padding(start = 6.dp)) {
                            Text("Catat ke Riwayat Aktivitas", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text("Simpan catatan saat ikon, nama, atau opsi privasi diubah", color = t.palette.muted, fontSize = 11.5.sp)
                        }
                    }
                }
            }

            // Tombol Terapkan & Reset
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(
                    text = "Reset Default",
                    onClick = {
                        selectedIconId = AppIdentityManager.DEFAULT_ICON_ID
                        selectedLabelId = AppIdentityManager.DEFAULT_LABEL_ID
                        customName = ""
                        customTagline = ""
                        followTheme = false
                        syncQuickShare = true
                        settings.put(SettingsStore.KEY_APP_CUSTOM_NAME, "")
                        settings.put(SettingsStore.KEY_APP_CUSTOM_TAGLINE, "")
                        settings.put(SettingsStore.KEY_ICON_FOLLOW_THEME, false)
                        applyLauncherNow(AppIdentityManager.DEFAULT_ICON_ID, AppIdentityManager.DEFAULT_LABEL_ID, true)
                    },
                    tonal = true,
                    icon = Icons.Rounded.RestartAlt,
                    modifier = Modifier.weight(1f).testTag("identity_reset_btn"),
                )
                PrimaryButton(
                    text = "Terapkan Ikon & Nama",
                    onClick = { confirmApply = true },
                    icon = Icons.Rounded.Security,
                    modifier = Modifier.weight(1.35f).testTag("identity_apply_btn"),
                )
            }
        }
    }

    if (confirmApply) {
        AlertDialog(
            onDismissRequest = { confirmApply = false },
            icon = { Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFF59E0B)) },
            title = { Text("Terapkan ke Layar Utama?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ikon: ${chosenIcon.title}\nNama launcher: ${chosenPreset.label}\nQuick Share: ${if (syncQuickShare) "Disamakan" else "Default"}")
                    Text(
                        "Catatan Android: Beberapa launcher mungkin menyegarkan atau melepas sementara pintasan lama di layar utama. Anda dapat menariknya kembali dari App Drawer.",
                        color = t.palette.muted,
                        fontSize = 12.5.sp,
                    )
                    if (activeTransfers) {
                        Text(
                            "Peringatan: Ada antrean transfer aktif. Perubahan memakai mode aman (DONT_KILL_APP), namun disarankan menunggu hingga transfer kritis selesai.",
                            color = Color(0xFFF59E0B),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmApply = false
                        settings.put(SettingsStore.KEY_APP_CUSTOM_NAME, customName.trim())
                        settings.put(SettingsStore.KEY_APP_CUSTOM_TAGLINE, customTagline.trim())
                        applyLauncherNow(selectedIconId, selectedLabelId, syncQuickShare)
                    },
                    modifier = Modifier.testTag("identity_confirm_apply"),
                ) { Text("Ya, Terapkan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmApply = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun DummyAppIcon(label: String, tint: Color, shape: androidx.compose.ui.graphics.Shape, labelColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(54.dp).clip(shape).background(tint.copy(alpha = 0.85f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.65f)))
        }
        Text(label, color = labelColor.copy(alpha = 0.8f), fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun IdentitySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(subtitle, color = t.palette.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}
