package com.nexoracloud.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

const val TRANSFER_CHANNEL = "nexora_transfer"

fun ensureTransferChannel(ctx: Context) {
    if (Build.VERSION.SDK_INT >= 26) {
        ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(TRANSFER_CHANNEL, "Transfer Nexora", NotificationManager.IMPORTANCE_LOW))
    }
}
