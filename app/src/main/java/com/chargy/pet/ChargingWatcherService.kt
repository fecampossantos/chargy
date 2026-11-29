package com.chargy.pet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import com.chargy.pet.complication.ChargyComplicationService
import com.chargy.pet.prefs.ChargyPrefs

/**
 * Lightweight foreground service that listens dynamically for magnetic/wireless charger
 * connection on Samsung Galaxy Watch (Wear OS) and wakes Chargy on top of the charging screen
 * when Auto-open is enabled in Settings.
 */
class ChargingWatcherService : Service() {

    companion object {
        const val CHANNEL_WATCHER = "chargy_watcher_channel"
        const val CHANNEL_WAKEUP = "chargy_wakeup_channel"
        const val NOTIF_ID_WATCHER = 1001
        const val NOTIF_ID_WAKEUP = 1002

        const val EXTRA_FROM_CHARGER = "extra_from_charger"
        const val EXTRA_REASSERT_TOP = "extra_reassert_top"

        fun ensureRunning(context: Context) {
            if (!ChargyPrefs.isAutoOpenEnabled(context)) {
                stopWatcher(context)
                return
            }
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, ChargingWatcherService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            } catch (_: Throwable) {
            }
        }

        fun stopWatcher(context: Context) {
            val appCtx = context.applicationContext
            cancelWakeupNotification(appCtx)
            try {
                appCtx.stopService(Intent(appCtx, ChargingWatcherService::class.java))
            } catch (_: Throwable) {
            }
        }

        fun cancelWakeupNotification(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIF_ID_WAKEUP)
        }

        fun isCurrentlyCharging(context: Context): Boolean {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            if (bm != null && bm.isCharging) return true

            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            return plugged != 0 ||
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var wasCharging = false
    private var receiverRegistered = false

    private val reassertRunnable1 = Runnable {
        if (ChargyPrefs.isAutoOpenEnabled(this) && isCurrentlyCharging(this)) {
            launchPetScreen(reassertOnly = true)
        }
    }
    private val reassertRunnable2 = Runnable {
        if (ChargyPrefs.isAutoOpenEnabled(this) && isCurrentlyCharging(this)) {
            launchPetScreen(reassertOnly = true)
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    wasCharging = true
                    ChargyComplicationService.requestComplicationUpdate(context)
                    onPowerConnected()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    wasCharging = false
                    handler.removeCallbacks(reassertRunnable1)
                    handler.removeCallbacks(reassertRunnable2)
                    cancelWakeupNotification(context)
                    ChargyComplicationService.requestComplicationUpdate(context)
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    val isNowCharging = plugged != 0
                    if (isNowCharging && !wasCharging) {
                        wasCharging = true
                        ChargyComplicationService.requestComplicationUpdate(context)
                        onPowerConnected()
                    } else if (!isNowCharging && wasCharging) {
                        wasCharging = false
                        ChargyComplicationService.requestComplicationUpdate(context)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!ChargyPrefs.isAutoOpenEnabled(this)) {
            stopSelf()
            return
        }
        createChannels()
        val notif = buildWatcherNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIF_ID_WATCHER,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIF_ID_WATCHER, notif)
            }
        } catch (_: Throwable) {
        }

        wasCharging = isCurrentlyCharging(this)
        registerPowerReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ChargyPrefs.isAutoOpenEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.getBooleanExtra(EXTRA_FROM_CHARGER, false) == true) {
            onPowerConnected()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (receiverRegistered) {
            try {
                unregisterReceiver(powerReceiver)
            } catch (_: Throwable) {
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerPowerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(powerReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun onPowerConnected() {
        if (!ChargyPrefs.isAutoOpenEnabled(this)) return
        wakeScreenBriefly()
        launchPetScreen(reassertOnly = false)

        handler.removeCallbacks(reassertRunnable1)
        handler.removeCallbacks(reassertRunnable2)
        handler.postDelayed(reassertRunnable1, 1450L)
        handler.postDelayed(reassertRunnable2, 2900L)
    }

    private fun launchPetScreen(reassertOnly: Boolean) {
        val activityIntent = Intent(this, PetActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            putExtra(EXTRA_FROM_CHARGER, true)
            putExtra(EXTRA_REASSERT_TOP, reassertOnly)
        }

        try {
            startActivity(activityIntent)
        } catch (_: Throwable) {
        }

        if (!reassertOnly && !Settings.canDrawOverlays(this)) {
            postFullScreenWakeupNotification(activityIntent)
        }
    }

    private fun postFullScreenWakeupNotification(activityIntent: Intent) {
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(this, 0, activityIntent, piFlags)

        val notif = Notification.Builder(this, CHANNEL_WAKEUP)
            .setSmallIcon(R.drawable.ic_stat_pet)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.charging_notif_text))
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(false)
            .setAutoCancel(true)
            .setFullScreenIntent(pendingIntent, true)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        try {
            nm?.notify(NOTIF_ID_WAKEUP, notif)
        } catch (_: Throwable) {
        }
    }

    private fun wakeScreenBriefly() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "chargy:ChargerWakeLock"
            )
            wl.acquire(4500L)
        } catch (_: Throwable) {
        }
    }

    private fun createChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val watcherChannel = NotificationChannel(
            CHANNEL_WATCHER,
            getString(R.string.watcher_channel_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(watcherChannel)

        val wakeupChannel = NotificationChannel(
            CHANNEL_WAKEUP,
            getString(R.string.fullscreen_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(wakeupChannel)
    }

    private fun buildWatcherNotification(): Notification {
        val openIntent = Intent(this, PetActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val settingsIntent = Intent(this, SettingsActivity::class.java)
        val settingsPi = PendingIntent.getActivity(
            this,
            2,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val settingsAction = Notification.Action.Builder(
            null,
            getString(R.string.settings_title),
            settingsPi
        ).build()

        return Notification.Builder(this, CHANNEL_WATCHER)
            .setSmallIcon(R.drawable.ic_stat_pet)
            .setContentTitle(getString(R.string.watcher_notif_title))
            .setContentText(getString(R.string.watcher_notif_text))
            .setContentIntent(openPi)
            .addAction(settingsAction)
            .setOngoing(true)
            .build()
    }
}
