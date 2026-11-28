package com.chargy.pet

import android.service.dreams.DreamService
import com.chargy.pet.audio.HummingSynthesizer
import com.chargy.pet.audio.VoiceListener
import com.chargy.pet.sensor.MotionAnalyzer
import com.chargy.pet.ui.PetView

/**
 * Optional Android DreamService (Dock / Charging Screensaver) hosting Chargy directly.
 */
class ChargingDreamService : DreamService(), VoiceListener.Listener, MotionAnalyzer.Listener {

    private lateinit var synthesizer: HummingSynthesizer
    private lateinit var petView: PetView
    private var voiceListener: VoiceListener? = null
    private var motionAnalyzer: MotionAnalyzer? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = true

        synthesizer = HummingSynthesizer().apply { start() }
        petView = PetView(this, synthesizer)
        motionAnalyzer = MotionAnalyzer(this, this)
        setContentView(petView)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        petView.rig.triggerWakeUp()
        synthesizer.playAppear()

        voiceListener = VoiceListener(this, synthesizer, this).also { it.start() }
        motionAnalyzer?.start()
    }

    override fun onDreamingStopped() {
        motionAnalyzer?.stop()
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
}
