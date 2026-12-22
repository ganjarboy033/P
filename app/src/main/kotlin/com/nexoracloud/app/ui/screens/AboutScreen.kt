package com.nexoracloud.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.R
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx

@Composable
fun AboutScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current

    val smoothAnim = settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.SMOOTH_GLASS_ANIMATIONS)
    val shimmerTransition = rememberInfiniteTransition(label = "gandzar_gold")
    val shimmerShift by shimmerTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween<Float>(3200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "gold_shift",
    )

    fun openExternal(url: String, fallbackLabel: String, copyValue: String) {
        val parsed = Uri.parse(url)
        val launched = runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(viewIntent)
            true
        }.getOrElse {
            runCatching {
                val tabs = androidx.browser.customtabs.CustomTabsIntent.Builder().setShowTitle(true).build()
                tabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                tabs.launchUrl(ctx, parsed)
                true
            }.getOrDefault(false)
        }
        if (!launched) {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(fallbackLabel, copyValue))
            Toast.makeText(ctx, "$fallbackLabel disalin: $copyValue", Toast.LENGTH_SHORT).show()
        }
    }

    val goldBrush = if (smoothAnim) {
        Brush.linearGradient(
            colors = listOf(Color(0xFFFDE68A), Color(0xFFF59E0B), Color(0xFFD97706), Color(0xFFFDE047)),
            start = androidx.compose.ui.geometry.Offset(shimmerShift * 140f, 0f),
            end = androidx.compose.ui.geometry.Offset(140f + shimmerShift * 140f, 180f),
        )
    } else {
        Brush.linearGradient(
            listOf(Color(0xFFFDE68A), Color(0xFFF59E0B), Color(0xFFD97706), Color(0xFFFDE047)),
        )
    }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("Tentang Aplikasi", onBack)
        Column(
            Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Kartu Frosted Glass Developer Eksklusif
            GlassSurface(
                Modifier.fillMaxWidth().testTag("about_developer_card"),
                shape = RoundedCornerShape(28.dp),
                strong = true,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    // Header Banner + Overlapping Avatar + Pill Badges
                    Box(Modifier.fillMaxWidth().height(186.dp)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(144.dp)
                                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.img_dev_circuit_banner),
                                contentDescription = "Latar sirkuit digital GANDZAR",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color(0x330B0A1A),
                                                Color(0x99120F28),
                                            ),
                                        ),
                                    ),
                            )
                        }

                        // Pill badge kanan atas pada banner
                        Row(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .clip(CircleShape)
                                .background(Color(0xAA16122B))
                                .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                "✨ Digital Tinkerer & Vibe Coder",
                                color = Color(0xFFF5F3FF),
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                            )
                        }

                        // Avatar monogram berbingkai emas menindih kiri bawah banner
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 18.dp)
                                .size(88.dp)
                                .shadow(12.dp, CircleShape, ambientColor = Color(0xFFF59E0B), spotColor = Color(0xFFF59E0B))
                                .clip(CircleShape)
                                .background(Color(0xFF141129))
                                .border(3.dp, goldBrush, CircleShape)
                                .padding(3.dp),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.img_gandzar_monogram),
                                contentDescription = "Monogram GANDZAR",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        }

                        // Badge versi aplikasi di kanan bawah sejajar dengan avatar
                        Row(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 16.dp, bottom = 8.dp)
                                .clip(CircleShape)
                                .background(t.accent.copy(alpha = 0.18f))
                                .border(1.dp, t.accent.copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "v${settings.appVersionName} • #${settings.appVersionCode}",
                                color = t.accent,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.5.sp,
                            )
                        }
                    }

                    // Identitas Developer & Social Links
                    Column(
                        Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "GANDZAR",
                                color = t.palette.text,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 23.sp,
                                letterSpacing = 0.6.sp,
                            )
                            Icon(
                                Icons.Rounded.Verified,
                                contentDescription = "Developer Terverifikasi",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        Text(
                            "Digital Tinkerer • Vibe Coder • APK Modder",
                            color = t.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                        )

                        Text(
                            "Merancang & memodifikasi aplikasi Android unik berbasis AI.",
                            color = t.palette.text.copy(alpha = 0.85f),
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                        )

                        Spacer(Modifier.height(4.dp))

                        // Instagram soft-pink card
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFFF472B6).copy(alpha = if (t.isDark) 0.16f else 0.14f))
                                .border(1.dp, Color(0xFFF472B6).copy(alpha = 0.36f), RoundedCornerShape(18.dp))
                                .pressable {
                                    openExternal(
                                        "https://instagram.com/gandzar_dev",
                                        "Instagram GANDZAR",
                                        "@gandzar_dev",
                                    )
                                }
                                .testTag("about_instagram_card")
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFEC4899).copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = Color(0xFFEC4899), modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text("Instagram", color = t.palette.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("@gandzar_dev", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                            }
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Buka Instagram", tint = Color(0xFFEC4899), modifier = Modifier.size(18.dp))
                        }

                        // GitHub neutral-gray card
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF94A3B8).copy(alpha = if (t.isDark) 0.16f else 0.14f))
                                .border(1.dp, Color(0xFF94A3B8).copy(alpha = 0.34f), RoundedCornerShape(18.dp))
                                .pressable {
                                    openExternal(
                                        "https://github.com/gandzar-build",
                                        "GitHub GANDZAR",
                                        "gandzar-build",
                                    )
                                }
                                .testTag("about_github_card")
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF64748B).copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Code, contentDescription = null, tint = t.palette.text, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text("GitHub", color = t.palette.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("gandzar-build", color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                            }
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Buka GitHub", tint = t.palette.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Ringkasan Aplikasi & Teknologi
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = t.accent)
                        val customTitle = com.nexoracloud.app.util.AppIdentityManager.effectiveAppName(settings)
                        val displayTitle = if (customTitle != "Nexora Cloud") {
                            "$customTitle (Nexora Cloud v${settings.appVersionName})"
                        } else {
                            "Nexora Cloud v${settings.appVersionName}"
                        }
                        Text(displayTitle, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    }
                    Text(
                        "Galeri multi-cloud native berbasis Kotlin & Jetpack Compose Material 3 (gaya Nexora Cosmic).",
                        color = t.palette.muted,
                        fontSize = 13.sp,
                    )
                    Text(
                        "• Sumber: Penyimpanan Lokal, Telegram (TDLib), Google Drive, Google Photos, & GitHub.\n" +
                            "• Keamanan: Brankas Aman Multi-Partisi, Kunci Master & Per-Partisi, format portabel .nxenc (XOR-1024) dan ZIP Store berpassword.\n" +
                            "• Perlindungan Hapus: Konfirmasi Slide-to-Delete di seluruh aksi batch & penampil media.",
                        color = t.palette.text,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                    )
                }
            }

            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = Color(0xFF10B981))
                        Text("Privasi & Kebijakan Sesi Bersih", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    }
                    Text(
                        "APK ini bersih dari kredensial developer. Seluruh API ID, API Hash, Access Token, dan PIN brankas hanya tersimpan secara lokal di ruang privat aplikasi.",
                        color = t.palette.muted,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
        }
    }
}
