package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.tdlib.CloudChat
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.launch

private fun chatIcon(type: String): ImageVector = when (type) {
    "saved" -> Icons.Rounded.Bookmark
    "forum" -> Icons.Rounded.Forum
    "supergroup" -> Icons.Rounded.Group
    else -> Icons.Rounded.Campaign
}

@Composable
fun ChannelsScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by Graph.td.auth.collectAsState()

    var mode by remember { mutableStateOf("write") } // write | read
    var chats by remember { mutableStateOf<List<CloudChat>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newTitle by remember { mutableStateOf("Nexora Cloud") }
    var creating by remember { mutableStateOf(false) }
    var checkedRead by remember(settings.readChatIds, settings.cloudChatId) {
        mutableStateOf(settings.readChatIds.ifEmpty { setOf(settings.cloudChatId) })
    }

    LaunchedEffect(auth.ready) {
        if (!auth.ready) return@LaunchedEffect
        loading = true
        error = null
        try {
            chats = Graph.td.getChats(150, writableOnly = false)
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }

    val shownChats = remember(chats, mode) {
        if (mode == "write") chats.filter { it.canPost } else chats
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { ScreenHeader("Channel Telegram", onBack) }

        item {
            GlassSurface(Modifier.fillMaxWidth(), shape = CircleShape, strong = true) {
                Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("write" to "Tujuan Unggah (Tulis)", "read" to "Filter Galeri (Baca)").forEach { (id, label) ->
                        val sel = mode == id
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(if (sel) t.accent else Color.Transparent)
                                .pressable { mode = id }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = if (sel) Color.White else t.palette.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        if (mode == "write") {
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Buat channel privat baru", color = t.palette.text, fontWeight = FontWeight.ExtraBold)
                        GlassField(newTitle, { newTitle = it }, "Nama channel")
                        PrimaryButton(
                            "Buat & jadikan tujuan unggah", {
                                scope.launch {
                                    creating = true
                                    try {
                                        val c = Graph.td.createPrivateChannel(newTitle)
                                        settings.setCloudChat(c.chatId, c.title)
                                        Toast.makeText(ctx, "Channel \"${c.title}\" dibuat", Toast.LENGTH_SHORT).show()
                                        onBack()
                                    } catch (e: Exception) {
                                        Toast.makeText(ctx, e.message ?: "Gagal membuat channel", Toast.LENGTH_LONG).show()
                                    } finally { creating = false }
                                }
                            },
                            loading = creating, enabled = auth.ready,
                        )
                    }
                }
            }
            item {
                Text(
                    "Pilih channel tujuan unggahan (hanya chat/channel dengan izin tulis)",
                    color = t.palette.muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, top = 6.dp),
                )
            }
        } else {
            item {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Checklist Channel Galeri Telegram", color = t.palette.text, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "Centang 1 atau beberapa channel (termasuk channel baca-saja) untuk digabung ke galeri Telegram Nexora Cloud.",
                            color = t.palette.muted, fontSize = 12.5.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton("Pilih Semua", { checkedRead = chats.map { it.chatId }.toSet() }, Modifier.weight(1f), tonal = true)
                            PrimaryButton(
                                "Terapkan (${checkedRead.size})",
                                {
                                    val chosen = checkedRead.ifEmpty { setOf(settings.cloudChatId) }
                                    settings.setReadChats(chosen)
                                    CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
                                    Toast.makeText(ctx, "${chosen.size} sumber channel aktif", Toast.LENGTH_SHORT).show()
                                    onBack()
                                },
                                Modifier.weight(1.2f).testTag("apply_read_channels"),
                            )
                        }
                    }
                }
            }
        }

        if (loading) item { Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.accent) } }
        error?.let { item { Text(it, color = Color(0xFFDC2626), fontSize = 13.sp, modifier = Modifier.padding(8.dp)) } }

        itemsIndexed(shownChats, key = { _, c -> c.chatId }) { i, c ->
            val selected = if (mode == "write") c.chatId == settings.cloudChatId else c.chatId in checkedRead
            GlassSurface(
                Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(20.dp),
                onClick = {
                    if (mode == "write") {
                        settings.setCloudChat(c.chatId, c.title)
                        onBack()
                    } else {
                        checkedRead = if (c.chatId in checkedRead) {
                            (checkedRead - c.chatId).ifEmpty { setOf(c.chatId) }
                        } else {
                            checkedRead + c.chatId
                        }
                    }
                },
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(t.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(chatIcon(c.type), null, tint = t.accent) }
                    Column(Modifier.weight(1f)) {
                        Text(c.title, color = t.palette.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val accessLabel = if (c.canPost) "Baca & Tulis" else "Baca-saja"
                        Text("${c.type} • ${c.memberCount} anggota • $accessLabel", color = t.palette.muted, fontSize = 12.sp)
                    }
                    if (mode == "write") {
                        if (selected) Icon(Icons.Rounded.Check, "Dipilih", tint = t.accent)
                    } else {
                        Checkbox(
                            checked = selected,
                            onCheckedChange = { on ->
                                checkedRead = if (on) checkedRead + c.chatId else (checkedRead - c.chatId).ifEmpty { setOf(c.chatId) }
                            },
                        )
                    }
                }
            }
        }
    }
}
