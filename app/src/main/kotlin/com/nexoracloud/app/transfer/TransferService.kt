package com.nexoracloud.app.transfer

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.nexoracloud.app.Graph
import com.nexoracloud.app.MainActivity
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.util.TRANSFER_CHANNEL
import com.nexoracloud.app.util.ensureTransferChannel
import com.nexoracloud.app.util.humanSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground Service anti-kill untuk transfer Nexora Cloud:
 * - Menjaga WakeLock selama antrean aktif (jika sakelar Anti-Kill ON)
 * - Menampilkan progres, persentase, kecepatan transfer, serta tombol Jeda / Lanjutkan / Batal
 * - Memulihkan antrean lewat WorkManager ketika aplikasi disapu dari menu Recent Apps.
 */
class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureTransferChannel(this)
        val first = buildNotification(
            title = "Menyiapkan transfer…",
            text = "Sinkronisasi antrean cloud",
            progress = 0,
            max = 0,
            indeterminate = true,
            hasPausedOnly = false,
        )
        if (Build.VERSION.SDK_INT >= 29) {
            ServiceCompat.startForeground(this, NOTIF_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, first)
        }

        scope.launch {
            Graph.transfers.transfers.collect { list ->
                val active = list.filter { it.active }
                if (active.isEmpty() || !FeatureSwitches.bgTransferAntiKill) {
                    releaseWakeLock()
                    ServiceCompat.stopForeground(this@TransferService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val runningOrQueued = active.filter { it.runningOrQueued }
                    if (runningOrQueued.isNotEmpty()) acquireWakeLock() else releaseWakeLock()

                    val focus = active.firstOrNull { it.status == TransferStatus.RUNNING }
                        ?: runningOrQueued.firstOrNull()
                        ?: active.first()

                    val onlyPaused = runningOrQueued.isEmpty()
                    val title = when {
                        onlyPaused -> "Transfer dijeda (${active.size})"
                        focus.upload -> "Mengunggah ${focus.name}"
                        else -> "Mengunduh ${focus.name}"
                    }
                    val pct = (focus.fraction * 100).toInt()
                    val speedText = if (focus.speedBps > 0L) " • ${humanSize(focus.speedBps)}/s" else ""
                    val text = if (onlyPaused) {
                        "Ketuk Lanjutkan untuk meneruskan antrean"
                    } else {
                        "${active.size} aktif • $pct%$speedText"
                    }

                    val notif = buildNotification(
                        title = title,
                        text = text,
                        progress = pct,
                        max = 100,
                        indeterminate = !onlyPaused && focus.total <= 0L,
                        hasPausedOnly = onlyPaused,
                    )
                    getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notif)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_ALL -> Graph.transfers.pauseAll()
            ACTION_RESUME_ALL -> Graph.transfers.resumeAll()
            ACTION_CANCEL_ALL -> Graph.transfers.cancelAll()
        }
        return if (FeatureSwitches.bgTransferAntiKill) START_STICKY else START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (FeatureSwitches.bgTransferAntiKill && Graph.transfers.hasPendingOrRunning()) {
            Graph.transfers.scheduleRecoveryWorker()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (!FeatureSwitches.bgTransferAntiKill) return
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NexoraCloud::TransferWakeLock").apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun serviceActionPendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, TransferService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun buildNotification(
        title: String,
        text: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean,
        hasPausedOnly: Boolean,
    ): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, TRANSFER_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setProgress(max, progress, indeterminate)

        if (FeatureSwitches.transferNotifControls) {
            if (hasPausedOnly) {
                builder.addAction(
                    android.R.drawable.ic_media_play,
                    "Lanjutkan",
                    serviceActionPendingIntent(ACTION_RESUME_ALL, 101),
                )
            } else {
                builder.addAction(
                    android.R.drawable.ic_media_pause,
                    "Jeda",
                    serviceActionPendingIntent(ACTION_PAUSE_ALL, 102),
                )
            }
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Batal",
                serviceActionPendingIntent(ACTION_CANCEL_ALL, 103),
            )
        }
        return builder.build()
    }

    companion object {
        private const val NOTIF_ID = 4201
        const val ACTION_PAUSE_ALL = "com.nexoracloud.app.transfer.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.nexoracloud.app.transfer.RESUME_ALL"
        const val ACTION_CANCEL_ALL = "com.nexoracloud.app.transfer.CANCEL_ALL"
    }
}
