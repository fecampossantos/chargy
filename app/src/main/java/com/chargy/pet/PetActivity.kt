package com.chargy.pet

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.chargy.pet.audio.HummingSynthesizer
import com.chargy.pet.audio.VoiceListener
import com.chargy.pet.sensor.MotionAnalyzer
import com.chargy.pet.ui.EyeRig
import com.chargy.pet.ui.PetView

/**
 * Full-screen interactive pet activity for Samsung Galaxy Watch.
 *
 * Wakes up with a cheerful "Oiii~!", responds to petting, taps, voice/questions,
 * physical watch motion (shake -> dizzy/sick, slow cradle -> lullaby sleep, spin, upside-down),
 * celebrates 100% full charge, and waves "Tchaaau~!" when closing or unplugging.
 */
class PetActivity : Activity(), VoiceListener.Listener, MotionAnalyzer.Listener {

    companion object {
        private const val REQ_PERMISSIONS = 2001
    }

    private lateinit var synthesizer: HummingSynthesizer
    private lateinit var petView: PetView
    private var voiceListener: VoiceListener? = null
    private var motionAnalyzer: MotionAnalyzer? = null

    private val handler = Handler(Looper.getMainLooper())
    private var batteryReceiverRegistered = false
    private var wasChargingInSession = false
    private var isExitingWithGoodbye = false
    private var lastAppliedLowBrightness = false
    private var backCallback: OnBackInvokedCallback? = null

    private val brightnessWatcher = object : Runnable {
        override fun run() {
            val shouldDim = petView.rig.mood == EyeRig.Mood.SLEEPY_DOZE
            if (shouldDim != lastAppliedLowBrightness) {
                lastAppliedLowBrightness = shouldDim
                val lp = window.attributes
                lp.screenBrightness = if (shouldDim) {
                    0.10f
                } else {
                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
                window.attributes = lp
            }
            handler.postDelayed(this, 500L)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val pct = (level * 100) / scale

                    val isChargingNow = plugged != 0 ||
                        status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL

                    if (isChargingNow) {
                        wasChargingInSession = true
                        isExitingWithGoodbye = false
                        petView.showOverlayHint = false
                    }

                    val isFull = isChargingNow && (pct >= 100 || status == BatteryManager.BATTERY_STATUS_FULL)
                    if (isFull) {
                        val newlyFull = petView.rig.onChargeCompleted()
                        if (newlyFull) {
                            synthesizer.playChargeComplete()
                        }
                    } else {
                        petView.rig.isBatteryFull = false
                    }
                }

                Intent.ACTION_POWER_DISCONNECTED -> {
                    if (wasChargingInSession && !isExitingWithGoodbye) {
                        triggerGoodbyeAndFinish(delayMs = 1350L)
                    }
                }

                Intent.ACTION_POWER_CONNECTED -> {
                    wasChargingInSession = true
                    isExitingWithGoodbye = false
                    petView.showOverlayHint = false
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWatchWindow()
        ensureAudibleWatchMediaVolume()

        ChargingWatcherService.ensureRunning(this)
        ChargingWatcherService.cancelWakeupNotification(this)

        synthesizer = HummingSynthesizer().apply { start() }
        petView = PetView(this, synthesizer).apply {
            onOverlayHintTapped = { openOverlayPermissionSettings() }
        }
        motionAnalyzer = MotionAnalyzer(this, this)

        setContentView(petView)
        window.decorView.post { hideSystemBars() }
        registerGoodbyeBackHandler()

        wasChargingInSession = intent?.getBooleanExtra(ChargingWatcherService.EXTRA_FROM_CHARGER, false) == true ||
            ChargingWatcherService.isCurrentlyCharging(this)

        requestNeededRuntimePermissions()

        // Signature cheerful "Oiii~!!" greeting on appear!
        petView.rig.triggerWakeUp()
        handler.postDelayed({
            synthesizer.playAppear()
        }, 90L)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        ChargingWatcherService.cancelWakeupNotification(this)

        val reassertOnly = intent?.getBooleanExtra(ChargingWatcherService.EXTRA_REASSERT_TOP, false) == true
        val fromCharger = intent?.getBooleanExtra(ChargingWatcherService.EXTRA_FROM_CHARGER, false) == true
        if (fromCharger) {
            wasChargingInSession = true
            isExitingWithGoodbye = false
            petView.showOverlayHint = false
        }
        if (!reassertOnly && fromCharger) {
            petView.rig.triggerWakeUp()
            synthesizer.playAppear()
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        ChargingWatcherService.cancelWakeupNotification(this)
        registerBatteryUpdates()

        petView.showOverlayHint = !wasChargingInSession && !Settings.canDrawOverlays(this)

        startVoiceListeningIfPermitted()
        motionAnalyzer?.start()
        handler.post(brightnessWatcher)
    }

    override fun onPause() {
        handler.removeCallbacks(brightnessWatcher)
        motionAnalyzer?.stop()
        stopVoiceListening()
        unregisterBatteryUpdates()
        super.onPause()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
        handler.removeCallbacksAndMessages(null)
        motionAnalyzer?.stop()
        stopVoiceListening()
        synthesizer.stop()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        triggerGoodbyeAndFinish(delayMs = 760L)
    }

    private fun registerGoodbyeBackHandler() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = OnBackInvokedCallback {
                triggerGoodbyeAndFinish(delayMs = 760L)
            }
            backCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                cb
            )
        }
    }

    private fun triggerGoodbyeAndFinish(delayMs: Long) {
        if (isExitingWithGoodbye) return
        isExitingWithGoodbye = true
        petView.rig.onChargerDisconnected()
        synthesizer.playDisconnectBye()
        handler.postDelayed({
            finishAndRemoveTask()
        }, delayMs)
    }

    private fun ensureAudibleWatchMediaVolume() {
        volumeControlStream = AudioManager.STREAM_MUSIC
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            // On Galaxy Watch, default STREAM_MUSIC is often <=7/15 (very quiet on an 8mm speaker);
            // if not explicitly muted (curVol > 0), lift to ~75% so Chargy is clearly audible.
            val comfortableFloor = (maxVol * 0.74f).toInt().coerceAtLeast(1)
            if (curVol in 1 until comfortableFloor) {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, comfortableFloor, 0)
            }
        } catch (_: Throwable) {
        }
    }

    private fun configureWatchWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun hideSystemBars() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.peekDecorView()?.windowInsetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.peekDecorView()?.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    )
            }
        } catch (_: Throwable) {
        }
    }

    private fun requestNeededRuntimePermissions() {
        val missing = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), REQ_PERMISSIONS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS) {
            startVoiceListeningIfPermitted()
        }
    }

    private fun startVoiceListeningIfPermitted() {
        if (voiceListener != null) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            voiceListener = VoiceListener(this, synthesizer, this).also {
                it.start()
            }
        }
    }

    private fun stopVoiceListening() {
        voiceListener?.stop()
        voiceListener = null
    }

    private fun registerBatteryUpdates() {
        if (batteryReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_POWER_CONNECTED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(batteryReceiver, filter)
        }
        batteryReceiverRegistered = true
    }

    private fun unregisterBatteryUpdates() {
        if (!batteryReceiverRegistered) return
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: Throwable) {
        }
        batteryReceiverRegistered = false
    }

    private fun openOverlayPermissionSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (_: Throwable) {
            }
        }
    }

    // -------------------------------------------------------------------------
    // VoiceListener Callbacks
    // -------------------------------------------------------------------------

    override fun onVoiceLevelChanged(level: Float, speaking: Boolean) {
        if (speaking) {
            petView.rig.onUserSpeaking(level)
        } else {
            petView.rig.liveVoiceLevel = 0f
        }
    }

    override fun onUtteranceDetected(utterance: VoiceListener.Utterance) {
        when {
            utterance.isQuestion -> {
                petView.rig.onVoiceReplyQuestion()
                synthesizer.playReplyToQuestion()
            }
            utterance.isExcited -> {
                petView.rig.onVoiceReplyExcited()
                synthesizer.playReplyToExcitement()
            }
            else -> {
                petView.rig.onVoiceReplyChat()
                synthesizer.playReplyToChat(
                    syllableHint = utterance.syllableEstimate,
                    gentle = utterance.isGentle
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // MotionAnalyzer Callbacks (Shake -> Dizzy, Slow Rocking -> Lullaby, Spin)
    // -------------------------------------------------------------------------

    override fun onContinuousTilt(normTiltX: Float, normTiltY: Float, angularVelZ: Float) {
        petView.rig.onContinuousTilt(normTiltX, normTiltY, angularVelZ)
    }

    override fun onShakeDizzy(intensity: Float) {
        petView.rig.onShakeDizzy(intensity)
        synthesizer.playDizzySick()
        petView.pulseHaptic(45L, 175)
    }

    override fun onGentleRocking(swayX: Float, sleepProgress: Float) {
        petView.rig.onGentleRocking(swayX, sleepProgress)
        synthesizer.playLullabyRock(sleepProgress)
    }

    override fun onRockingSettledToSleep() {
        petView.rig.enterSleepyDoze()
        synthesizer.playSleepySigh()
    }

    override fun onPlayfulSpin(direction: Float) {
        petView.rig.onPlayfulSpin(direction)
        synthesizer.playWheeeSpin()
        petView.pulseHaptic(14L, 80)
    }

    override fun onUpsideDown() {
        petView.rig.onUpsideDown()
        synthesizer.playUpsideDownWhoa()
        petView.pulseHaptic(18L, 95)
    }
}
