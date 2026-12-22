package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.orbit.CosmicOrbitConfig
import com.nexoracloud.app.ui.theme.Nx
import kotlin.math.roundToInt

@Composable
private fun OrbitSectionTitle(text: String) {
    Text(
        text = text,
        color = Nx.tokens.accent,
        fontWeight = FontWeight.Bold,
        fontSize = 14.5.sp,
        modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun OrbitSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    val t = Nx.tokens
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
            Text(subtitle, color = t.palette.muted, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun OrbitSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    val t = Nx.tokens
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(valueText, color = t.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValueChange, valueRange = range)
    }
}

@Composable
fun CosmicOrbitSettingsScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val cfg = settings.cosmicOrbitConfig
    fun update(block: CosmicOrbitConfig.() -> CosmicOrbitConfig) = settings.updateCosmicOrbitConfig(cfg.block())

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("Cosmic Storage Orbit", onBack)
        Column(
            Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Keterangan: Cosmic Storage Orbit adalah menu navigasi melingkar yang muncul saat Anda menahan tombol Foto. Gunakan preset Ringan atau Mati bila perangkat terasa berat.",
                color = t.palette.muted,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            // Master Switch Card
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OrbitSwitchRow(
                        title = "Aktifkan Cosmic Storage Orbit",
                        subtitle = "Tahan lama tombol Foto di navigasi bawah untuk membuka orbit penyimpanan",
                        checked = cfg.enabled,
                        tag = "cosmic_orbit_master_switch",
                        onCheckedChange = { v -> update { copy(enabled = v) } },
                    )
                    Text("Preset Performa Cepat", color = t.palette.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val presets = listOf(
                            "Penuh" to {
                                settings.updateCosmicOrbitConfig(CosmicOrbitConfig(enabled = true, useAppTheme = cfg.useAppTheme))
                            },
                            "Ringan" to {
                                settings.updateCosmicOrbitConfig(
                                    cfg.copy(
                                        enabled = true,
                                        particleEnabled = true,
                                        particleCount = 24,
                                        ringsEnabled = true,
                                        ringCount = 3,
                                        backgroundBlur = 8f,
                                        bloomIntensity = 0.5f,
                                        openingDuration = 750,
                                        nodeStaggerDelay = 40,
                                        targetFps = 45,
                                        reduceMotion = false,
                                    ),
                                )
                            },
                            "Mati" to {
                                update { copy(enabled = false) }
                            },
                        )
                        presets.forEach { (label, apply) ->
                            val active = when (label) {
                                "Mati" -> !cfg.enabled
                                "Ringan" -> cfg.enabled && cfg.particleCount <= 30 && cfg.ringCount <= 3
                                else -> cfg.enabled && cfg.particleCount > 30
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(CircleShape)
                                    .background(if (active) t.accent else t.palette.variant.copy(alpha = 0.7f))
                                    .pressable { apply() }
                                    .testTag("cosmic_preset_${label.lowercase()}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, color = if (active) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // Theme Mode
            OrbitSectionTitle("Tema Visual")
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(false to "Deep Space Purple", true to "Tema Aplikasi").forEach { (appTheme, label) ->
                            val sel = cfg.useAppTheme == appTheme
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) t.accent else t.palette.variant.copy(alpha = 0.65f))
                                    .pressable { update { copy(useAppTheme = appTheme) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                    }
                    OrbitSliderRow("Opacity Kaca Node", "${(cfg.glassOpacity * 100).roundToInt()}%", cfg.glassOpacity, 0.35f..0.95f) {
                        update { copy(glassOpacity = it) }
                    }
                    OrbitSliderRow("Intensitas Cahaya (Glow)", "${(cfg.glowIntensity * 100).roundToInt()}%", cfg.glowIntensity, 0.2f..1.5f) {
                        update { copy(glowIntensity = it) }
                    }
                    OrbitSliderRow("Intensitas Bloom", "${(cfg.bloomIntensity * 100).roundToInt()}%", cfg.bloomIntensity, 0f..1.5f) {
                        update { copy(bloomIntensity = it) }
                    }
                    OrbitSliderRow("Blur Latar Belakang", "${cfg.backgroundBlur.roundToInt()} dp", cfg.backgroundBlur, 0f..30f) {
                        update { copy(backgroundBlur = it) }
                    }
                    OrbitSliderRow("Redup Latar Belakang", "${(cfg.backgroundDim * 100).roundToInt()}%", cfg.backgroundDim, 0.2f..0.92f) {
                        update { copy(backgroundDim = it) }
                    }
                }
            }

            // Interaction & General
            OrbitSectionTitle("Interaksi & Kontrol")
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OrbitSwitchRow("Tutup otomatis saat memilih node", "Kembali tertutup setelah berpindah ke penyimpanan", cfg.autoClose, "co_auto_close") {
                        update { copy(autoClose = it) }
                    }
                    OrbitSwitchRow("Tutup saat ketuk area kosong", "Ketuk ruang kosong di luar node untuk menutup orbit", cfg.dismissOnOutsideTap, "co_outside_tap") {
                        update { copy(dismissOnOutsideTap = it) }
                    }
                    OrbitSwitchRow("Haptic feedback", "Getaran ringan saat long press & memilih node", cfg.hapticEnabled, "co_haptic") {
                        update { copy(hapticEnabled = it) }
                    }
                    OrbitSwitchRow("Kurangi gerakan (Reduce Motion)", "Tampilkan langsung tanpa animasi berat agar anti-lag", cfg.reduceMotion, "co_reduce_motion") {
                        update { copy(reduceMotion = it) }
                    }
                    OrbitSliderRow("Durasi Tahan (Long Press)", "${cfg.longPressDuration} ms", cfg.longPressDuration.toFloat(), 250f..900f) {
                        update { copy(longPressDuration = it.roundToInt().toLong()) }
                    }
                    OrbitSliderRow("Skala Node Saat Ditekan", "${String.format("%.2f", cfg.nodeScaleOnPress)}x", cfg.nodeScaleOnPress, 1.0f..1.35f) {
                        update { copy(nodeScaleOnPress = it) }
                    }
                }
            }

            // Orbit Geometry
            OrbitSectionTitle("Geometri Orbit")
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OrbitSliderRow("Radius Orbit", "${cfg.orbitRadius.roundToInt()} dp", cfg.orbitRadius, 110f..210f) {
                        update { copy(orbitRadius = it) }
                    }
                    OrbitSliderRow("Ukuran Pusat Orbit", "${cfg.centerOrbSize.roundToInt()} dp", cfg.centerOrbSize, 120f..190f) {
                        update { copy(centerOrbSize = it) }
                    }
                    OrbitSliderRow("Ukuran Node", "${cfg.nodeSize.roundToInt()} dp", cfg.nodeSize, 68f..108f) {
                        update { copy(nodeSize = it) }
                    }
                    OrbitSliderRow("Jarak Node (Spacing)", "${cfg.nodeSpacing.roundToInt()}°", cfg.nodeSpacing, 32f..58f) {
                        update { copy(nodeSpacing = it) }
                    }
                    OrbitSliderRow("Rotasi Awal Orbit", "${cfg.orbitRotation.roundToInt()}°", cfg.orbitRotation, -180f..180f) {
                        update { copy(orbitRotation = it) }
                    }
                }
            }

            // Particles & Orbital Rings
            OrbitSectionTitle("Partikel & Orbital Rings")
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OrbitSwitchRow("Partikel Bintang Kosmik", "Partikel cahaya yang mengorbit di latar belakang", cfg.particleEnabled, "co_particles") {
                        update { copy(particleEnabled = it) }
                    }
                    if (cfg.particleEnabled) {
                        OrbitSliderRow("Jumlah Partikel", "${cfg.particleCount}", cfg.particleCount.toFloat(), 0f..120f) {
                            update { copy(particleCount = it.roundToInt()) }
                        }
                        OrbitSliderRow("Kecepatan Partikel", "${String.format("%.1f", cfg.particleSpeed)}x", cfg.particleSpeed, 0.2f..2.5f) {
                            update { copy(particleSpeed = it) }
                        }
                        OrbitSliderRow("Ukuran Partikel", "${String.format("%.1f", cfg.particleSize)} dp", cfg.particleSize, 1f..5f) {
                            update { copy(particleSize = it) }
                        }
                        OrbitSliderRow("Opacity Partikel", "${(cfg.particleOpacity * 100).roundToInt()}%", cfg.particleOpacity, 0.1f..1f) {
                            update { copy(particleOpacity = it) }
                        }
                    }

                    OrbitSwitchRow("Orbital Rings", "Cincin cahaya ungu yang berputar mengelilingi pusat", cfg.ringsEnabled, "co_rings") {
                        update { copy(ringsEnabled = it) }
                    }
                    if (cfg.ringsEnabled) {
                        OrbitSliderRow("Jumlah Cincin", "${cfg.ringCount}", cfg.ringCount.toFloat(), 1f..8f) {
                            update { copy(ringCount = it.roundToInt()) }
                        }
                        OrbitSliderRow("Ketebalan Cincin", "${String.format("%.1f", cfg.ringThickness)} dp", cfg.ringThickness, 0.5f..4f) {
                            update { copy(ringThickness = it) }
                        }
                        OrbitSliderRow("Kecepatan Rotasi Cincin", "${String.format("%.1f", cfg.ringRotationSpeed)}x", cfg.ringRotationSpeed, 0f..2.5f) {
                            update { copy(ringRotationSpeed = it) }
                        }
                        OrbitSliderRow("Cahaya Cincin", "${(cfg.ringGlow * 100).roundToInt()}%", cfg.ringGlow, 0.1f..1.5f) {
                            update { copy(ringGlow = it) }
                        }
                    }
                }
            }

            // Animation & FPS
            OrbitSectionTitle("Animasi & Target FPS")
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OrbitSliderRow("Durasi Buka Orbit", "${cfg.openingDuration} ms", cfg.openingDuration.toFloat(), 400f..2000f) {
                        update { copy(openingDuration = it.roundToInt()) }
                    }
                    OrbitSliderRow("Durasi Tutup Orbit", "${cfg.closingDuration} ms", cfg.closingDuration.toFloat(), 200f..900f) {
                        update { copy(closingDuration = it.roundToInt()) }
                    }
                    OrbitSliderRow("Stagger Delay Node", "${cfg.nodeStaggerDelay} ms", cfg.nodeStaggerDelay.toFloat(), 0f..150f) {
                        update { copy(nodeStaggerDelay = it.roundToInt()) }
                    }
                    OrbitSliderRow("Kecepatan Animasi", "${String.format("%.2f", cfg.animationSpeed)}x", cfg.animationSpeed, 0.4f..2.0f) {
                        update { copy(animationSpeed = it) }
                    }
                    OrbitSliderRow("Spring Damping", String.format("%.2f", cfg.springDamping), cfg.springDamping, 0.40f..0.95f) {
                        update { copy(springDamping = it) }
                    }
                    OrbitSliderRow("Spring Stiffness", "${cfg.springStiffness.roundToInt()}", cfg.springStiffness, 80f..400f) {
                        update { copy(springStiffness = it) }
                    }
                    Text("Target FPS", color = t.palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30, 45, 60, 90, 120).forEach { fps ->
                            val sel = cfg.targetFps == fps
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) t.accent else t.palette.variant.copy(alpha = 0.65f))
                                    .pressable { update { copy(targetFps = fps) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("$fps", color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            }

            PrimaryButton(
                "Reset Semua ke Default",
                {
                    settings.resetCosmicOrbitConfig()
                    Toast.makeText(ctx, "Setelan Cosmic Orbit direset", Toast.LENGTH_SHORT).show()
                },
                tonal = true,
            )
        }
    }
}
