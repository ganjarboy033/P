package com.nexoracloud.app.transfer

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.nexoracloud.app.Graph
import com.nexoracloud.app.MainActivity
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.util.TRANSFER_CHANNEL
import com.nexoracloud.app.util.ensureTransferChannel
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.delay

/**
 * Worker cadangan anti-kill berbasis WorkManager (`FOREGROUND_SERVICE_TYPE_DATA_SYNC`).
 * Berjalan otomatis saat proses aplikasi dimatikan atau disapu dari menu Recent Apps.
 */
class TransferWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    private fun buildNotification(title: String, text: String, pct: Int, indeterminate: Boolean): Notification {
        ensureTransferChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx,
            10,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(ctx, TRANSFER_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setProgress(100, pct, indeterminate)
            .build()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val n = buildNotification("Melanjutkan transfer latar belakang…", "Menyiapkan antrean", 0, true)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID, n)
        }
    }

    override suspend fun doWork(): Result {
        if (!FeatureSwitches.bgTransferAntiKill) return Result.success()
        runCatching { setForeground(getForegroundInfo()) }
        Graph.transfers.ensureEngineActive()

        while (!isStopped && FeatureSwitches.bgTransferAntiKill) {
            val active = Graph.transfers.transfers.value.filter { it.runningOrQueued }
            if (active.isEmpty()) break

            val focus = active.firstOrNull { it.status == TransferStatus.RUNNING } ?: active.first()
            val pct = (focus.fraction * 100).toInt()
            val speed = if (focus.speedBps > 0L) " • ${humanSize(focus.speedBps)}/s" else ""
            val n = buildNotification(
                title = (if (focus.upload) "Mengunggah " else "Mengunduh ") + focus.name,
                text = "${active.size} tersisa • $pct%$speed",
                pct = pct,
                indeterminate = focus.total <= 0L,
            )
            runCatching {
                setForeground(
                    if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                    else ForegroundInfo(NOTIF_ID, n),
                )
            }
            delay(800L)
        }

        return if (Graph.transfers.hasPendingOrRunning() && isStopped) Result.retry() else Result.success()
    }

    companion object {
        private const val NOTIF_ID = 4203
    }
}
