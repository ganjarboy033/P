package com.nexoracloud.app.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/** Helper status & navigasi pengecualian optimasi baterai dan Autostart MIUI/HyperOS. */
object BatteryOptimizationHelper {

    fun isIgnoringBatteryOptimizations(ctx: Context): Boolean {
        val pm = ctx.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    fun isMiuiOrHyperOs(ctx: Context): Boolean {
        val brand = Build.BRAND.lowercase()
        val mfg = Build.MANUFACTURER.lowercase()
        if ("xiaomi" in brand || "redmi" in brand || "poco" in brand || "xiaomi" in mfg || "redmi" in mfg || "poco" in mfg) {
            return true
        }
        val probe = Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        )
        return ctx.packageManager.resolveActivity(probe, 0) != null
    }

    fun requestIgnoreBatteryOptimizations(ctx: Context): Boolean {
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${ctx.packageName}")
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${ctx.packageName}")
            },
        )
        return launchFirstResolvable(ctx, candidates)
    }

    fun openMiuiAutostartSettings(ctx: Context): Boolean {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            },
            Intent("miui.intent.action.OP_AUTO_START").apply {
                addCategory(Intent.CATEGORY_DEFAULT)
            },
            Intent().apply {
                component = ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                putExtra("package_name", ctx.packageName)
                putExtra("package_label", "Nexora Cloud")
            },
            Intent().apply {
                component = ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.PowerHideModeActivity")
            },
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${ctx.packageName}")
            },
        )
        return launchFirstResolvable(ctx, candidates)
    }

    private fun launchFirstResolvable(ctx: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching {
                if (intent.resolveActivity(ctx.packageManager) != null) {
                    ctx.startActivity(intent)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }
}
