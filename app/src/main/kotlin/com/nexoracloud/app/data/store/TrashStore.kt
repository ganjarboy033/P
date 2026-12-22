package com.nexoracloud.app.data.store

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class TrashEntry(
    val messageId: Long, val chatId: Long, val fileId: Int, val name: String,
    val mime: String, val sizeBytes: Long, val folder: String, val deletedAt: Long,
)

/**
 * Sampah lunak untuk berkas Telegram: berkas disembunyikan dari daftar tetapi pesannya baru
 * dihapus dari channel saat "Hapus permanen" / setelah 30 hari.
 */
class TrashStore(ctx: Context) {
    companion object { const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000 }
    private val sp = ctx.applicationContext.getSharedPreferences("nexora_trash", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<TrashEntry>> = _items.asStateFlow()

    private fun load(): List<TrashEntry> = runCatching {
        val arr = JSONArray(sp.getString("items", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            TrashEntry(o.getLong("m"), o.getLong("c"), o.getInt("f"), o.getString("n"), o.optString("t"), o.optLong("s"), o.optString("d"), o.getLong("at"))
        }
    }.getOrDefault(emptyList())

    private fun save(list: List<TrashEntry>) {
        _items.value = list
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("m", it.messageId).put("c", it.chatId).put("f", it.fileId).put("n", it.name).put("t", it.mime).put("s", it.sizeBytes).put("d", it.folder).put("at", it.deletedAt)) }
        sp.edit().putString("items", arr.toString()).apply()
    }

    @Synchronized fun add(e: TrashEntry) = save(_items.value.filterNot { it.messageId == e.messageId && it.chatId == e.chatId } + e)
    @Synchronized fun remove(ids: Set<Long>) = save(_items.value.filterNot { it.messageId in ids })
    @Synchronized fun expired(now: Long = System.currentTimeMillis()) = _items.value.filter { now - it.deletedAt > RETENTION_MS }
    fun hiddenIds(chatId: Long): Set<Long> = _items.value.filter { it.chatId == chatId }.map { it.messageId }.toSet()
    @Synchronized fun clear() = save(emptyList())
}
