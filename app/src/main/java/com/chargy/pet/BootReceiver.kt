package com.chargy.pet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.chargy.pet.complication.ChargyComplicationService
import com.chargy.pet.prefs.ChargyPrefs

/**
 * Automatically starts ChargingWatcherService when the Samsung Galaxy Watch boots up
 * or right after the APK is installed/updated via ADB — if Auto-open is enabled in Settings.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        ChargyComplicationService.requestComplicationUpdate(context)

        if (!ChargyPrefs.isAutoOpenEnabled(context)) {
            return
        }

        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                ChargingWatcherService.ensureRunning(context)
            }
            Intent.ACTION_POWER_CONNECTED -> {
                val svcIntent = Intent(context.applicationContext, ChargingWatcherService::class.java).apply {
                    putExtra(ChargingWatcherService.EXTRA_FROM_CHARGER, true)
                }
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.applicationContext.startForegroundService(svcIntent)
                    } else {
                        context.applicationContext.startService(svcIntent)
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }
}
