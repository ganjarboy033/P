package com.nexoracloud.app.util

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.PrintWriter
import java.io.StringWriter
import java.security.MessageDigest

enum class DebugCategory(val label: String) {
    HTTP("HTTP"),
    AUTH("Auth"),
    TDLIB("TDLib"),
    SAFE("Aman"),
    TRANSFER("Transfer"),
    SYSTEM("Sistem"),
    CRASH("Crash"),
}

data class DebugLogEntry(
    val ts: Long,
    val category: DebugCategory,
    val level: String, // INFO, OK, WARN, ERROR
    val message: String,
    val detail: String = "",
)

data class ApkSigningInfo(
    val packageName: String,
    val sha1: String,
    val sha256: String,
)

/**
 * Pencatat diagnostik & crash terpusat untuk halaman Debug Center di Setelan.
 * Token/rahasia disensor otomatis sebelum dicatat.
 */
object DebugLogger {
    private const val MAX_MEMORY = 400
    private const val CRASH_PREFS = "nexora_debug_crash"

    private val _entries = MutableStateFlow<List<DebugLogEntry>>(emptyList())
    val entries: StateFlow<List<DebugLogEntry>> = _entries.asStateFlow()

    private var appCtx: Context? = null
    private var crashInstalled = false

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        if (!crashInstalled) {
            crashInstalled = true
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    val trace = sw.toString().take(4000)
                    val entry = DebugLogEntry(
                        ts = System.currentTimeMillis(),
                        category = DebugCategory.CRASH,
                        level = "ERROR",
                        message = "Uncaught [${thread.name}]: ${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}",
                        detail = trace,
                    )
                    saveCrashEntry(entry)
                }
                prev?.uncaughtException(thread, throwable)
            }
            loadSavedCrashes()
        }
    }

    private fun saveCrashEntry(e: DebugLogEntry) {
        val ctx = appCtx ?: return
        val sp = ctx.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(sp.getString("crashes", "[]")) }.getOrDefault(JSONArray())
        val next = JSONArray()
        next.put(
            JSONObject()
                .put("ts", e.ts)
                .put("msg", e.message)
                .put("det", e.detail),
        )
        for (i in 0 until minOf(arr.length(), 9)) next.put(arr.getJSONObject(i))
        sp.edit().putString("crashes", next.toString()).commit()
    }

    private fun loadSavedCrashes() {
        val ctx = appCtx ?: return
        val sp = ctx.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(sp.getString("crashes", "[]")) }.getOrDefault(JSONArray())
        if (arr.length() == 0) return
        val loaded = (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                DebugLogEntry(
                    ts = o.optLong("ts"),
                    category = DebugCategory.CRASH,
                    level = "ERROR",
                    message = o.optString("msg"),
                    detail = o.optString("det"),
                )
            }.getOrNull()
        }
        synchronized(this) {
            _entries.value = (loaded + _entries.value).take(MAX_MEMORY)
        }
    }

    fun redact(text: String): String = text
        .replace(Regex("(Bearer\\s+)[A-Za-z0-9._~+/=-]+", RegexOption.IGNORE_CASE), "$1***")
        .replace(Regex("(gh[psou]_[A-Za-z0-9_]+)"), "gh*_***")
        .replace(Regex("(github_pat_[A-Za-z0-9_]+)"), "github_pat_***")
        .replace(Regex("(access_token=|refresh_token=|token=|client_secret=|code=)[^&\\s\"]+", RegexOption.IGNORE_CASE), "$1***")

    @Synchronized
    fun log(category: DebugCategory, level: String, message: String, detail: String = "") {
        val entry = DebugLogEntry(
            ts = System.currentTimeMillis(),
            category = category,
            level = level,
            message = redact(message),
            detail = redact(detail),
        )
        _entries.value = (listOf(entry) + _entries.value).take(MAX_MEMORY)
    }

    fun http(method: String, url: String, code: Int, durationMs: Long, note: String = "") {
        val level = when {
            code in 200..299 -> "OK"
            code in 300..399 -> "INFO"
            else -> "ERROR"
        }
        log(
            DebugCategory.HTTP,
            level,
            "$method $url → HTTP $code (${durationMs}ms)",
            note.take(2000),
        )
    }

    fun auth(level: String, msg: String, detail: String = "") = log(DebugCategory.AUTH, level, msg, detail)
    fun safe(level: String, msg: String, detail: String = "") = log(DebugCategory.SAFE, level, msg, detail)
    fun td(level: String, msg: String, detail: String = "") = log(DebugCategory.TDLIB, level, msg, detail)
    fun system(level: String, msg: String, detail: String = "") = log(DebugCategory.SYSTEM, level, msg, detail)

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
        appCtx?.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
    }

    @Suppress("DEPRECATION")
    fun getApkSigningInfo(ctx: Context): ApkSigningInfo {
        val pkg = ctx.packageName
        var sha1 = "-"
        var sha256 = "-"
        runCatching {
            val certs = if (Build.VERSION.SDK_INT >= 28) {
                val pi = ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                pi.signingInfo?.apkContentsSigners
            } else {
                val pi = ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                pi.signatures
            }
            val raw = certs?.firstOrNull()?.toByteArray()
            if (raw != null) {
                sha1 = MessageDigest.getInstance("SHA-1").digest(raw).joinToString(":") { "%02X".format(it) }
                sha256 = MessageDigest.getInstance("SHA-256").digest(raw).joinToString(":") { "%02X".format(it) }
            }
        }
        return ApkSigningInfo(pkg, sha1, sha256)
    }
}
