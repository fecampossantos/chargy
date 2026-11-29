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
import com.chargy.pet.complication.ChargyComplicationService
import com.chargy.pet.prefs.ChargyPrefs
import com.chargy.pet.sensor.EnvironmentSensorManager
import com.chargy.pet.sensor.MotionAnalyzer
import com.chargy.pet.ui.EyeRig
import com.chargy.pet.ui.PetView

/**
 * Full-screen interactive pet activity for Samsung Galaxy Watch.
 *
 * Wakes up contextually (Morning yawn, Quiet night whisper, Low-battery hunger, or cheerful "Hiii~!"),
 * responds to petting, taps, rotary bezel spins, ambient light, wrist heart rate, voice questions,
 * whistled/sung melodies ("Sing Along"), physical watch motion, and sideways 90° Nightstand docking.
 */
class PetActivity :
    Activity(),
    VoiceListener.Listener,
    MotionAnalyzer.Listener,
    EnvironmentSensorManager.Listener {

    companion object {
        private const val REQ_PERMISSIONS = 2001
    }

    private lateinit var synthesizer: HummingSynthesizer
    private lateinit var petView: PetView
    private var voiceListener: VoiceListener? = null
    private var motionAnalyzer: MotionAnalyzer? = null
    private var envSensorManager: EnvironmentSensorManager? = null

    private val handler = Handler(Looper.getMainLooper())
    private var batteryReceiverRegistered = false
    private var wasChargingInSession = false
    private var isCurrentlyCharging = false
    private var lastMilestoneBucket = -1
    private var isExitingWithGoodbye = false
    private var lastAppliedLowBrightness = false
    private var backCallback: OnBackInvokedCallback? = null

    private val brightnessWatcher = object : Runnable {
        override fun run() {
            val shouldDim = petView.rig.mood == EyeRig.Mood.SLEEPY_DOZE ||
                ChargyPrefs.isQuietNightActive(this@PetActivity)
            if (shouldDim != lastAppliedLowBrightness) {
                lastAppliedLowBrightness = shouldDim
                val lp = window.attributes
                lp.screenBrightness = when {
                    petView.rig.mood == EyeRig.Mood.SLEEPY_DOZE -> 0.08f
                    shouldDim -> 0.22f
                    else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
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
                    val pct = if (level >= 0) ((level * 100) / scale).coerceIn(0, 100) else petView.batteryPct
                    val rawTemp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280)
                    val tempCelsius = rawTemp / 10f

                    val chargingNow = plugged != 0 ||
                        status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL

                    val justPluggedIn = chargingNow && !isCurrentlyCharging
                    isCurrentlyCharging = chargingNow
                    petView.batteryPct = pct
                    petView.isChargingNow = chargingNow
                    petView.rig.isLowBatteryHungry = !chargingNow && pct in 1..19

                    // Thermal overheating alert with hysteresis (>=39.5°C on, <=38.2°C off)
                    val prevOverheated = petView.rig.isOverheated
                    val nowOverheated = if (prevOverheated) tempCelsius > 38.2f else tempCelsius >= 39.5f
                    petView.rig.isOverheated = nowOverheated
                    if (nowOverheated && !prevOverheated) {
                        synthesizer.playOverheatPhew()
                    }

                    if (chargingNow) {
                        wasChargingInSession = true
                        isExitingWithGoodbye = false
                        petView.showOverlayHint = false
                        if (justPluggedIn) {
                            onMagneticChargerSnap()
                        }
                    }

                    // Show brief orbital ring on 25 / 50 / 75% milestones while charging
                    val bucket = pct / 25
                    if (chargingNow && lastMilestoneBucket in 0..3 && bucket > lastMilestoneBucket && pct < 100) {
                        petView.showBatteryHudBriefly(2.6f)
                    }
                    lastMilestoneBucket = bucket

                    val isFull = chargingNow && (pct >= 100 || status == BatteryManager.BATTERY_STATUS_FULL)
                    if (isFull) {
                        val newlyFull = petView.rig.onChargeCompleted()
                        if (newlyFull) {
                            petView.showBatteryHudBriefly(3.4f)
                            synthesizer.playChargeComplete()
                            recordBondAffection(points = 8, isPetSession = false, isChargeSession = false)
                        }
                    } else {
                        petView.rig.isBatteryFull = false
                    }

                    updateEnvironmentSensors()
                }

                Intent.ACTION_POWER_DISCONNECTED -> {
                    isCurrentlyCharging = false
                    petView.isChargingNow = false
                    updateEnvironmentSensors()
                    if (wasChargingInSession && !isExitingWithGoodbye) {
                        triggerGoodbyeAndFinish(delayMs = 1350L)
                    }
                }

                Intent.ACTION_POWER_CONNECTED -> {
                    val wasOffCharger = !isCurrentlyCharging
                    isCurrentlyCharging = true
                    wasChargingInSession = true
                    isExitingWithGoodbye = false
                    petView.isChargingNow = true
                    petView.rig.isLowBatteryHungry = false
                    petView.showOverlayHint = false
                    updateEnvironmentSensors()
                    if (wasOffCharger) {
                        onMagneticChargerSnap()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWatchWindow()

        ChargingWatcherService.ensureRunning(this)
        ChargingWatcherService.cancelWakeupNotification(this)

        synthesizer = HummingSynthesizer().apply { start() }
        petView = PetView(this, synthesizer).apply {
            onOverlayHintTapped = { openOverlayPermissionSettings() }
            onSettingsTapped = {
                startActivity(Intent(this@PetActivity, SettingsActivity::class.java))
            }
            onAffectionEarned = { pts, isPet ->
                recordBondAffection(points = pts, isPetSession = isPet, isChargeSession = false)
            }
        }
        motionAnalyzer = MotionAnalyzer(this, this)
        envSensorManager = EnvironmentSensorManager(this, this)

        setContentView(petView)
        window.decorView.post { hideSystemBars() }
        registerGoodbyeBackHandler()

        val initialCharging = intent?.getBooleanExtra(ChargingWatcherService.EXTRA_FROM_CHARGER, false) == true ||
            ChargingWatcherService.isCurrentlyCharging(this)
        wasChargingInSession = initialCharging
        isCurrentlyCharging = initialCharging
        seedInitialBatteryState(initialCharging)

        applyUserPreferences()
        if (ChargyPrefs.isSoundEnabled(this) && !ChargyPrefs.isQuietNightActive(this)) {
            ensureAudibleWatchMediaVolume()
        }

        requestNeededRuntimePermissions()

        if (initialCharging) {
            recordBondAffection(points = 4, isPetSession = false, isChargeSession = true)
            petView.showBatteryHudBriefly(2.8f)
        }
        triggerContextualAppearGreeting()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        ChargingWatcherService.cancelWakeupNotification(this)

        val reassertOnly = intent?.getBooleanExtra(ChargingWatcherService.EXTRA_REASSERT_TOP, false) == true
        val fromCharger = intent?.getBooleanExtra(ChargingWatcherService.EXTRA_FROM_CHARGER, false) == true
        if (fromCharger) {
            wasChargingInSession = true
            isCurrentlyCharging = true
            isExitingWithGoodbye = false
            petView.isChargingNow = true
            petView.rig.isLowBatteryHungry = false
            petView.showOverlayHint = false
        }
        if (!reassertOnly && fromCharger) {
            recordBondAffection(points = 4, isPetSession = false, isChargeSession = true)
            petView.showBatteryHudBriefly(2.8f)
            onMagneticChargerSnap()
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        ChargingWatcherService.cancelWakeupNotification(this)
        applyUserPreferences()
        registerBatteryUpdates()

        petView.showGearBriefly(3.2f)
        petView.requestFocus()

        syncVoiceListeningState()
        motionAnalyzer?.start()
        updateEnvironmentSensors()
        handler.post(brightnessWatcher)
    }

    override fun onPause() {
        handler.removeCallbacks(brightnessWatcher)
        motionAnalyzer?.stop()
        envSensorManager?.stopAll()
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
        envSensorManager?.stopAll()
        stopVoiceListening()
        synthesizer.stop()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        triggerGoodbyeAndFinish(delayMs = 760L)
    }

    private fun applyUserPreferences() {
        val quietNight = ChargyPrefs.isQuietNightActive(this)
        val bond = ChargyPrefs.getBondInfo(this)

        petView.eyeTheme = ChargyPrefs.getEyeTheme(this)
        petView.hapticsEnabled = ChargyPrefs.isHapticsEnabled(this)
        petView.showBatteryRingSetting = ChargyPrefs.isShowBatteryRingEnabled(this)
        petView.energySparksEnabled = ChargyPrefs.isEnergySparksEnabled(this)

        petView.rig.dozeTimeoutSec = ChargyPrefs.getDozeTimeoutSec(this).toFloat()
        petView.rig.isQuietNight = quietNight
        petView.rig.bondLevel = bond.level

        synthesizer.soundEnabled = ChargyPrefs.isSoundEnabled(this)
        synthesizer.quietModeActive = quietNight
        synthesizer.bondLevel = bond.level

        motionAnalyzer?.nightstandModeEnabled = ChargyPrefs.isNightstandModeEnabled(this)
        if (!ChargyPrefs.isNightstandModeEnabled(this)) {
            petView.isSidewaysNightstand = false
            petView.rig.onNightstandRotation(0f)
        }

        ChargingWatcherService.ensureRunning(this)
        petView.showOverlayHint = ChargyPrefs.isAutoOpenEnabled(this) &&
            !wasChargingInSession &&
            !Settings.canDrawOverlays(this)
    }

    private fun seedInitialBatteryState(initialCharging: Boolean) {
        try {
            val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, 80) ?: 80
            val scale = (sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
            val pct = ((level * 100) / scale).coerceIn(0, 100)
            petView.batteryPct = pct
            petView.isChargingNow = initialCharging
            petView.rig.isLowBatteryHungry = !initialCharging && pct in 1..19
            lastMilestoneBucket = pct / 25
        } catch (_: Throwable) {
        }
    }

    private fun triggerContextualAppearGreeting() {
        val quietNight = ChargyPrefs.isQuietNightActive(this)
        val timeMood = ChargyPrefs.currentTimeMood()
        val hungry = petView.rig.isLowBatteryHungry

        when {
            hungry -> {
                petView.rig.triggerWakeUp(morningStretch = false, quietNight = false)
                handler.postDelayed({ synthesizer.playHungrySigh() }, 90L)
            }
            quietNight -> {
                petView.rig.triggerWakeUp(morningStretch = false, quietNight = true)
                handler.postDelayed({ synthesizer.playQuietNightHello() }, 90L)
            }
            timeMood == ChargyPrefs.TimeMood.MORNING_STRETCH -> {
                petView.rig.triggerWakeUp(morningStretch = true, quietNight = false)
                handler.postDelayed({ synthesizer.playMorningYawn() }, 90L)
            }
            else -> {
                petView.rig.triggerWakeUp()
                handler.postDelayed({ synthesizer.playAppear() }, 90L)
            }
        }
    }

    private fun onMagneticChargerSnap() {
        petView.rig.triggerEnergyEating()
        petView.showBatteryHudBriefly(3.0f)
        petView.pulseHaptic(22L, 125)
        synthesizer.playEnergyNomNom()
        recordBondAffection(points = 3, isPetSession = false, isChargeSession = true)
        ChargyComplicationService.requestComplicationUpdate(this)
    }

    private fun recordBondAffection(
        points: Int,
        isPetSession: Boolean,
        isChargeSession: Boolean
    ) {
        val updated = ChargyPrefs.recordAffection(
            context = this,
            points = points,
            petSession = isPetSession,
            chargeSession = isChargeSession
        )
        petView.rig.bondLevel = updated.level
        synthesizer.bondLevel = updated.level
    }

    private fun updateEnvironmentSensors() {
        envSensorManager?.updateRegistration(
            ambientLightEnabled = ChargyPrefs.isAmbientLightEnabled(this),
            heartRateEnabled = ChargyPrefs.isHeartRateSyncEnabled(this),
            isCharging = isCurrentlyCharging
        )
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
        if (ChargyPrefs.isVoiceListeningEnabled(this) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.RECORD_AUDIO)
        }
        if (!isCurrentlyCharging &&
            ChargyPrefs.isHeartRateSyncEnabled(this) &&
            checkSelfPermission(Manifest.permission.BODY_SENSORS) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.BODY_SENSORS)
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
            syncVoiceListeningState()
            updateEnvironmentSensors()
        }
    }

    private fun syncVoiceListeningState() {
        if (!ChargyPrefs.isVoiceListeningEnabled(this)) {
            stopVoiceListening()
            return
        }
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
    // VoiceListener Callbacks (Questions, Sing-Along Melodies, Chat)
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
            utterance.isMelody && utterance.melodyNotes.isNotEmpty() -> {
                val durSec = (utterance.melodyNotes.sumOf { it.durationMs } / 1000f) + 0.35f
                petView.rig.onVoiceSingAlong(durSec)
                synthesizer.playImitatedMelody(utterance.melodyNotes)
                recordBondAffection(points = 3, isPetSession = false, isChargeSession = false)
            }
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
    // MotionAnalyzer Callbacks (Shake, Lullaby, Spin, Nightstand 90°)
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

    override fun onNightstandOrientationChanged(rotationDeg: Float, isSidewaysNightstand: Boolean) {
        petView.isSidewaysNightstand = isSidewaysNightstand
        petView.rig.onNightstandRotation(rotationDeg)
        if (isSidewaysNightstand) {
            petView.showBatteryHudBriefly(3.2f)
        }
    }

    // -------------------------------------------------------------------------
    // EnvironmentSensorManager Callbacks (Ambient Light & Wrist Heart Rate)
    // -------------------------------------------------------------------------

    override fun onAmbientDarknessChanged(darknessFactor: Float) {
        petView.rig.ambientDarknessFactor = darknessFactor
    }

    override fun onSuddenDarkness() {
        petView.rig.onSuddenDarkness()
        synthesizer.playDarkSurprise()
    }

    override fun onSuddenBrightLight() {
        petView.rig.onSuddenBrightLight()
        synthesizer.playBrightSquint()
    }

    override fun onHeartRateUpdated(bpm: Float) {
        petView.rig.liveHeartRateBpm = bpm
    }
}
