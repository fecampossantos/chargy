package com.chargy.pet

import android.content.Intent
import android.service.dreams.DreamService
import com.chargy.pet.audio.HummingSynthesizer
import com.chargy.pet.audio.VoiceListener
import com.chargy.pet.prefs.ChargyPrefs
import com.chargy.pet.sensor.EnvironmentSensorManager
import com.chargy.pet.sensor.MotionAnalyzer
import com.chargy.pet.ui.PetView

/**
 * Optional Android DreamService (Dock / Charging Screensaver) hosting Chargy directly,
 * respecting all ChargyPrefs settings, themes, sing-along, and sensors.
 */
class ChargingDreamService :
    DreamService(),
    VoiceListener.Listener,
    MotionAnalyzer.Listener,
    EnvironmentSensorManager.Listener {

    private lateinit var synthesizer: HummingSynthesizer
    private lateinit var petView: PetView
    private var voiceListener: VoiceListener? = null
    private var motionAnalyzer: MotionAnalyzer? = null
    private var envSensorManager: EnvironmentSensorManager? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = !ChargyPrefs.isQuietNightActive(this)

        val bond = ChargyPrefs.getBondInfo(this)
        val quietNight = ChargyPrefs.isQuietNightActive(this)

        synthesizer = HummingSynthesizer().apply {
            soundEnabled = ChargyPrefs.isSoundEnabled(this@ChargingDreamService)
            quietModeActive = quietNight
            bondLevel = bond.level
            start()
        }
        petView = PetView(this, synthesizer).apply {
            eyeTheme = ChargyPrefs.getEyeTheme(this@ChargingDreamService)
            hapticsEnabled = ChargyPrefs.isHapticsEnabled(this@ChargingDreamService)
            showBatteryRingSetting = ChargyPrefs.isShowBatteryRingEnabled(this@ChargingDreamService)
            energySparksEnabled = ChargyPrefs.isEnergySparksEnabled(this@ChargingDreamService)
            isChargingNow = ChargingWatcherService.isCurrentlyCharging(this@ChargingDreamService)
            rig.dozeTimeoutSec = ChargyPrefs.getDozeTimeoutSec(this@ChargingDreamService).toFloat()
            rig.isQuietNight = quietNight
            rig.bondLevel = bond.level
            onSettingsTapped = {
                startActivity(
                    Intent(this@ChargingDreamService, SettingsActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
        motionAnalyzer = MotionAnalyzer(this, this).apply {
            nightstandModeEnabled = ChargyPrefs.isNightstandModeEnabled(this@ChargingDreamService)
        }
        envSensorManager = EnvironmentSensorManager(this, this)
        setContentView(petView)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val quietNight = ChargyPrefs.isQuietNightActive(this)
        petView.rig.triggerWakeUp(
            morningStretch = ChargyPrefs.currentTimeMood() == ChargyPrefs.TimeMood.MORNING_STRETCH,
            quietNight = quietNight
        )
        if (quietNight) {
            synthesizer.playQuietNightHello()
        } else {
            synthesizer.playAppear()
        }

        if (ChargyPrefs.isVoiceListeningEnabled(this)) {
            voiceListener = VoiceListener(this, synthesizer, this).also { it.start() }
        }
        motionAnalyzer?.start()
        envSensorManager?.updateRegistration(
            ambientLightEnabled = ChargyPrefs.isAmbientLightEnabled(this),
            heartRateEnabled = false,
            isCharging = true
        )
    }

    override fun onDreamingStopped() {
        motionAnalyzer?.stop()
        envSensorManager?.stopAll()
        voiceListener?.stop()
        voiceListener = null
        synthesizer.stop()
        super.onDreamingStopped()
    }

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
                synthesizer.playReplyToChat(utterance.syllableEstimate, utterance.isGentle)
            }
        }
    }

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
    }

    override fun onUpsideDown() {
        petView.rig.onUpsideDown()
        synthesizer.playUpsideDownWhoa()
    }

    override fun onNightstandOrientationChanged(rotationDeg: Float, isSidewaysNightstand: Boolean) {
        petView.isSidewaysNightstand = isSidewaysNightstand
        petView.rig.onNightstandRotation(rotationDeg)
    }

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
