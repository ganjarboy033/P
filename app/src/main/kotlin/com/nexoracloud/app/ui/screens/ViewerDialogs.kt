package com.nexoracloud.app.ui.screens

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.Nx
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val viewerDateTimeFmt: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss", Locale("id"))

fun formatViewerTimestamp(ms: Long): String {
    if (ms <= 0L) return "Waktu tidak diketahui"
    return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(viewerDateTimeFmt)
}

data class DockAction(
    val label: String,
    val icon: ImageVector,
    val tag: String,
    val active: Boolean = false,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun ViewerTopHeader(
    fileName: String,
    metaLine: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    closeTestTag: String = "viewer_close_button",
    trailingContent: @Composable (() -> Unit)? = null,
) {
    val t = Nx.tokens
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.74f),
                        Color.Black.copy(alpha = 0.28f),
                        Color.Transparent,
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSurface(
                modifier = Modifier.size(48.dp).testTag(closeTestTag),
                shape = CircleShape,
                strong = true,
                onClick = onClose,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Tutup", tint = t.palette.text)
                }
            }
            Column(
                modifier = Modifier.weight(1f).testTag("viewer_header_meta"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = fileName,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailingContent?.invoke()
        }
    }
}

@Composable
fun ViewerBottomArea(
    actions: List<DockAction>,
    modifier: Modifier = Modifier,
    showActions: Boolean = true,
    playerControlBar: @Composable (() -> Unit)? = null,
) {
    val t = Nx.tokens
    if (playerControlBar == null && (!showActions || actions.isEmpty())) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (playerControlBar != null) {
            playerControlBar()
        }
        if (showActions && actions.isNotEmpty()) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth().testTag("viewer_action_dock"),
                shape = CircleShape,
                strong = true,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions.forEach { action ->
                        val fg = when {
                            action.destructive -> Color(0xFFEF4444)
                            action.active -> t.accent
                            else -> t.palette.text
                        }
                        val bg = if (action.active) t.accent.copy(alpha = 0.18f) else Color.Transparent
                        Column(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(bg)
                                .pressable(onClick = action.onClick)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag(action.tag),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(action.icon, action.label, tint = fg, modifier = Modifier.size(20.dp))
                            Text(
                                text = action.label,
                                color = fg,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MediaInfoDialog(
    title: String,
    rows: List<Pair<String, String>>,
    onDismiss: () -> Unit,
) {
    val t = Nx.tokens
    Dialog(onDismissRequest = onDismiss) {
        GlassSurface(strong = true, shape = RoundedCornerShape(24.dp)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                rows.forEach { (k, v) ->
                    if (v.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(k, color = t.palette.muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(v, color = t.palette.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                PrimaryButton("Tutup", onDismiss, Modifier.padding(top = 6.dp))
            }
        }
    }
}

fun probeLocalVideoMetrics(ctx: Context, uri: Uri): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(ctx, uri)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.let { w ->
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.let { h ->
                out["Resolusi"] = "${w} × ${h}"
            }
        }
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { bps ->
            out["Bitrate"] = "${bps / 1000} kbps"
        }
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let { loc ->
            out["Lokasi"] = loc
        }
    } catch (_: Exception) {
    } finally {
        runCatching { r.release() }
    }
    return out
}

fun probeFileVideoMetrics(file: File): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(file.absolutePath)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.let { w ->
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.let { h ->
                out["Resolusi"] = "${w} × ${h}"
            }
        }
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { bps ->
            out["Bitrate"] = "${bps / 1000} kbps"
        }
    } catch (_: Exception) {
    } finally {
        runCatching { r.release() }
    }
    return out
}

fun shareLocalMediaUri(ctx: Context, uri: Uri, mime: String, name: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime.ifEmpty { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Bagikan $name"))
    }.onFailure {
        Toast.makeText(ctx, "Gagal membagikan berkas: ${it.message}", Toast.LENGTH_SHORT).show()
    }
}

fun shareCachedFile(ctx: Context, file: File, mime: String, name: String) {
    runCatching {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime.ifEmpty { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Bagikan $name"))
    }.onFailure {
        Toast.makeText(ctx, "Gagal membagikan berkas: ${it.message}", Toast.LENGTH_SHORT).show()
    }
}
