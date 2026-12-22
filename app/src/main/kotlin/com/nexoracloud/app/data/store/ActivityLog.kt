package com.nexoracloud.app.data.store

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class LogEntry(val ts: Long, val level: String, val text: String)

/** Riwayat aktivitas (maks 300 entri) tersimpan di SharedPreferences. */
class ActivityLog(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("nexora_activity", Context.MODE_PRIVATE)
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private fun load(): List<LogEntry> = runCatching {
        val arr = JSONArray(sp.getString("log", "[]"))
        (0 until arr.length()).map { val o = arr.getJSONObject(it); LogEntry(o.getLong("t"), o.getString("l"), o.getString("x")) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(level: String, text: String) {
        val list = (listOf(LogEntry(System.currentTimeMillis(), level, text)) + _entries.value).take(300)
        _entries.value = list
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.ts).put("l", it.level).put("x", it.text)) }
        sp.edit().putString("log", arr.toString()).apply()
    }

    fun ok(text: String) = add("OK", text)
    fun warn(text: String) = add("WARN", text)
    fun info(text: String) = add("INFO", text)

    @Synchronized
    fun clear() { _entries.value = emptyList(); sp.edit().remove("log").apply() }
}
