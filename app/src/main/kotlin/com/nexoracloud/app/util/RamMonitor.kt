package com.nexoracloud.app.util

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.ThumbCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Snapshot penggunaan memori RAM perangkat dan proses aplikasi Nexora Cloud secara real-time. */
data class RamSnapshot(
    val systemTotalBytes: Long,
    val systemAvailBytes: Long,
    val systemUsedBytes: Long,
    val systemThresholdBytes: Long,
    val lowMemory: Boolean,
    val appPssKb: Int,
    val privateDirtyKb: Int,
    val privateCleanKb: Int,
    val nativeHeapAllocatedBytes: Long,
    val nativeHeapSizeBytes: Long,
    val jvmUsedBytes: Long,
    val jvmTotalBytes: Long,
    val jvmMaxBytes: Long,
    val graphicsKb: Int,
    val timestampMs: Long,
) {
    val systemUsedFraction: Float
        get() = if (systemTotalBytes > 0L) (systemUsedBytes.toFloat() / systemTotalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val jvmUsedFraction: Float
        get() = if (jvmMaxBytes > 0L) (jvmUsedBytes.toFloat() / jvmMaxBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val appPssBytes: Long get() = appPssKb.toLong() * 1024L
    val graphicsBytes: Long get() = graphicsKb.toLong() * 1024L
}

object RamMonitor {
    fun capture(ctx: Context): RamSnapshot {
        val am = ctx.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val dbg = Debug.MemoryInfo()
        runCatching { Debug.getMemoryInfo(dbg) }

        val rt = Runtime.getRuntime()
        val jvmTotal = rt.totalMemory()
        val jvmFree = rt.freeMemory()
        val jvmUsed = (jvmTotal - jvmFree).coerceAtLeast(0L)
        val jvmMax = rt.maxMemory().coerceAtLeast(jvmTotal)

        val sysTotal = memInfo.totalMem.coerceAtLeast(1L)
        val sysAvail = memInfo.availMem.coerceAtLeast(0L)
        val sysUsed = (sysTotal - sysAvail).coerceAtLeast(0L)
        val graphicsKb = runCatching { dbg.getMemoryStat("summary.graphics")?.toIntOrNull() ?: 0 }.getOrDefault(0)

        return RamSnapshot(
            systemTotalBytes = sysTotal,
            systemAvailBytes = sysAvail,
            systemUsedBytes = sysUsed,
            systemThresholdBytes = memInfo.threshold,
            lowMemory = memInfo.lowMemory,
            appPssKb = dbg.totalPss.coerceAtLeast(0),
            privateDirtyKb = dbg.totalPrivateDirty.coerceAtLeast(0),
            privateCleanKb = dbg.totalPrivateClean.coerceAtLeast(0),
            nativeHeapAllocatedBytes = Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L),
            nativeHeapSizeBytes = Debug.getNativeHeapSize().coerceAtLeast(0L),
            jvmUsedBytes = jvmUsed,
            jvmTotalBytes = jvmTotal,
            jvmMaxBytes = jvmMax,
            graphicsKb = graphicsKb.coerceAtLeast(0),
            timestampMs = System.currentTimeMillis(),
        )
    }

    fun observe(ctx: Context, intervalMs: Long = 1000L): Flow<RamSnapshot> = flow {
        val appCtx = ctx.applicationContext
        while (true) {
            emit(capture(appCtx))
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.Default)

    fun trimAndGc(ctx: Context): RamSnapshot {
        val before = capture(ctx)
        ThumbCache.clear()
        ImageQualityManager.clearCache()
        CloudGalleryStore.trimMemoryCaches()
        Graph.vault.clearCache()
        System.gc()
        @Suppress("DEPRECATION")
        runCatching { Runtime.getRuntime().runFinalization() }
        val after = capture(ctx)
        DebugLogger.system(
            "INFO",
            "Trim Cache & Uji GC dijalankan",
            "App PSS: ${before.appPssKb / 1024} MB -> ${after.appPssKb / 1024} MB | JVM: ${before.jvmUsedBytes / (1024 * 1024)} MB -> ${after.jvmUsedBytes / (1024 * 1024)} MB",
        )
        return after
    }
}
