package com.nexoracloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.ui.theme.Nx

/** Bar atas ala Google Foto: kolom cari berbentuk kapsul + ikon sumber + pengaturan server + avatar akun. */
@Composable
fun GlassTopBar(
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Cari di Nexora Cloud",
    activeSource: GallerySource = GallerySource.LOCAL,
    sourceIconOverride: ImageVector? = null,
    sourceLabelOverride: String? = null,
    onOpenOrbit: (() -> Unit)? = null,
    showProviderSettings: Boolean = false,
    onProviderSettings: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val effectiveIcon = sourceIconOverride ?: activeSource.icon
    val effectiveLabel = sourceLabelOverride ?: activeSource.displayName
    GlassSurface(
        modifier = modifier.fillMaxWidth().height(56.dp).testTag("top_search_bar"),
        shape = CircleShape,
        strong = true,
        onClick = onSearch,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp).height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(Icons.Rounded.Search, "Cari", tint = t.palette.muted, modifier = Modifier.size(22.dp))
            Text(
                placeholder,
                color = t.palette.muted,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            )
            if (showProviderSettings && onProviderSettings != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable(onClick = onProviderSettings)
                        .testTag("top_bar_provider_settings"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Pengaturan $effectiveLabel",
                        tint = t.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (onOpenOrbit != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable(onClick = onOpenOrbit)
                        .testTag("top_bar_source_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = effectiveIcon,
                        contentDescription = "Ganti sumber: $effectiveLabel",
                        tint = if (sourceIconOverride == null && activeSource == GallerySource.LOCAL) t.palette.muted else t.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Box(
                Modifier
                    .size(48.dp)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(t.accent, t.accent.copy(alpha = 0.55f))))
                    .pressable(onClick = onProfile)
                    .testTag("profile_button"),
                contentAlignment = Alignment.Center,
            ) {
                Text("N", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
        }
    }
}
