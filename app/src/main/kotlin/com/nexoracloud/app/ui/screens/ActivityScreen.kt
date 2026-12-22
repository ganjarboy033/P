package com.nexoracloud.app.ui.screens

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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.Nx
import java.text.DateFormat
import java.util.Date

@Composable
fun ActivityScreen(padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    val entries by Graph.log.entries.collectAsState()
    Column {
        ScreenHeader("Riwayat Aktivitas", onBack)
        if (entries.isEmpty()) {
            EmptyState(Icons.Rounded.History, "Belum ada aktivitas", "Unggah, unduh, backup, dan penghapusan akan tercatat di sini.", modifier = Modifier.weight(1f))
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = padding.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item { PrimaryButton("Hapus riwayat", { Graph.log.clear() }, tonal = true) }
                itemsIndexed(entries.take(200)) { i, e ->
                    val c = when (e.level) { "OK" -> Color(0xFF16A34A); "WARN" -> Color(0xFFDC2626); else -> t.accent }
                    GlassSurface(Modifier.fillMaxWidth().staggerIn(i), shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.padding(top = 6.dp).size(9.dp).clip(CircleShape).background(c))
                            Column {
                                Text(e.text, color = t.palette.text, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(e.ts)), color = t.palette.muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
