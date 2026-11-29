package com.chargy.pet.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Spring-damper procedural animation rig for Chargy's two expressive eyes,
 * including accelerometer/gyroscope physics, rotary bezel tracking/tickles,
 * ambient light dilation/squint, wrist heart-rate rhythm, low-battery hunger,
 * overheating sweat state, time-of-day wakeups, and melody sing-along!
 */
class EyeRig {

    enum class Mood {
        WAKING_UP,
        MORNING_YAWN,
        QUIET_NIGHT_WAKE,
        CURIOUS_IDLE,
        EATING_ENERGY,
        PETTING,
        PET_BLISS,
        WINK_LEFT,
        WINK_RIGHT,
        GRUMPY,
        EXCITED_JOY,
        CURIOUS_HOLD,
        LISTENING,
        THINKING_QUESTION,
        TALKING_HUM,
        SINGING_ALONG,
        BEZEL_FOLLOW,
        BEZEL_TICKLE,
        DARK_SURPRISE,
        BRIGHT_SQUINT,
        DIZZY_SICK,
        ROCKING_LULLABY,
        WHEEE_SPIN,
        UPSIDE_DOWN,
        CHARGE_COMPLETE,
        SLEEPY_DOZE,
        GOODBYE
    }

    enum class FrameEvent {
        NONE,
        ENTERED_SLEEP,
        RECOVERED_FROM_DIZZY
    }

    class SpringValue(
        initial: Float,
        var stiffness: Float = 170f,
        var damping: Float = 16f
    ) {
        var value: Float = initial
        var target: Float = initial
        var velocity: Float = 0f

        fun impulse(velDelta: Float) {
            velocity += velDelta
        }

        fun snap(v: Float) {
            value = v
            target = v
            velocity = 0f
        }

        fun update(dt: Float) {
            val clampedDt = dt.coerceIn(0.001f, 0.050f)
            val force = (target - value) * stiffness
            velocity = (velocity + force * clampedDt) * exp(-damping * clampedDt)
            value += velocity * clampedDt
        }
    }

    // Gaze in [-1..+1] normalized watch space
    val gazeX = SpringValue(0f, stiffness = 210f, damping = 18f)
    val gazeY = SpringValue(0f, stiffness = 210f, damping = 18f)

    // Physical accelerometer gravity / tilt follow-through
    val tiltShiftX = SpringValue(0f, stiffness = 120f, damping = 14f)
    val tiltShiftY = SpringValue(0f, stiffness = 120f, damping = 14f)
    val gyroRollDeg = SpringValue(0f, stiffness = 130f, damping = 14f)

    // Smooth 90-degree nightstand orientation spring
    val nightstandRotDeg = SpringValue(0f, stiffness = 115f, damping = 16f)

    // Overall head/pair bounce & tilt
    val bounceY = SpringValue(0f, stiffness = 260f, damping = 11f)
    val bounceX = SpringValue(0f, stiffness = 280f, damping = 13f)
    val headTiltDeg = SpringValue(0f, stiffness = 150f, damping = 13f)

    // Per-eye scale (squash & stretch)
    val leftScaleX = SpringValue(1f, stiffness = 230f, damping = 14f)
    val leftScaleY = SpringValue(1f, stiffness = 230f, damping = 14f)
    val rightScaleX = SpringValue(1f, stiffness = 230f, damping = 14f)
    val rightScaleY = SpringValue(1f, stiffness = 230f, damping = 14f)

    // Upper eyelid closure [0 = open, 1 = shut] and slope [-1 = sad/puppy, +1 = angry/determined]
    val leftUpperClose = SpringValue(0.95f, stiffness = 220f, damping = 17f)
    val rightUpperClose = SpringValue(0.95f, stiffness = 220f, damping = 17f)
    val leftUpperSlope = SpringValue(0f, stiffness = 180f, damping = 16f)
    val rightUpperSlope = SpringValue(0f, stiffness = 180f, damping = 16f)

    // Lower eyelid happy crescent arc [0..1] & flat squint
    val leftHappyArc = SpringValue(0f, stiffness = 200f, damping = 15f)
    val rightHappyArc = SpringValue(0f, stiffness = 200f, damping = 15f)
    val lowerFlatSquint = SpringValue(0f, stiffness = 190f, damping = 16f)

    // Eye convergence [-1 = wide, +1 = cross-eyed]
    val convergence = SpringValue(0f, stiffness = 160f, damping = 16f)

    // Emotional & environmental color blends
    val warmthBlend = SpringValue(0f, stiffness = 65f, damping = 12f)
    val grumpyBlend = SpringValue(0f, stiffness = 95f, damping = 12f)
    val fullChargeBlend = SpringValue(0f, stiffness = 60f, damping = 12f)
    val sickGreenBlend = SpringValue(0f, stiffness = 85f, damping = 12f)
    val lullabyBlend = SpringValue(0f, stiffness = 55f, damping = 12f)
    val hungryBlend = SpringValue(0f, stiffness = 55f, damping = 12f)
    val overheatBlend = SpringValue(0f, stiffness = 55f, damping = 12f)
    val brightnessDim = SpringValue(1f, stiffness = 45f, damping = 10f)

    // Per-eye independent swirl offsets (used during DIZZY_SICK & BEZEL_TICKLE)
    var leftSwirlNormX = 0f
        private set
    var leftSwirlNormY = 0f
        private set
    var rightSwirlNormX = 0f
        private set
    var rightSwirlNormY = 0f
        private set

    var mood: Mood = Mood.WAKING_UP
        private set

    var totalTimeSec = 0f
        private set

    private var moodTimerSec = 0f
    private var moodDurationSec = 1.4f
    private var idleSeconds = 0f

    private var rockSwayX = 0f
    private var rockSleepProgress = 0f
    private var spinDirection = 1f
    private var bezelAngleRad = -PI.toFloat() * 0.5f

    // Heartbeat phase accumulator
    private var heartPhase = 0f
    var heartBeatPulse = 0f
        private set

    // Natural blinking state
    private var blinkTimerSec = 1.8f
    private var blinkPhaseSec = -1f
    private var pendingDoubleBlink = false
    var blinkAmount = 0f
        private set

    // Idle saccades
    private var saccadeTimerSec = 1.2f
    private var idleTargetX = 0f
    private var idleTargetY = 0f

    // External real-time inputs & settings
    var liveVoiceLevel = 0f
    var liveHumEnvelope = 0f
    var isBatteryFull = false
    var isLowBatteryHungry = false
    var isOverheated = false
    var isQuietNight = false
    var ambientDarknessFactor = 0f
    var liveHeartRateBpm = 0f
    var dozeTimeoutSec = 30f
    var bondLevel = 1

    val showBondSparkles: Boolean
        get() = bondLevel >= 2 && (
            mood == Mood.CHARGE_COMPLETE ||
                mood == Mood.PET_BLISS ||
                mood == Mood.SINGING_ALONG ||
                (bondLevel >= 3 && mood == Mood.EXCITED_JOY)
            )

    // Subtle AMOLED pixel-orbit offset (px)
    var orbitOffsetX = 0f
        private set
    var orbitOffsetY = 0f
        private set

    fun triggerWakeUp(morningStretch: Boolean = false, quietNight: Boolean = false) {
        leftUpperClose.snap(0.96f)
        rightUpperClose.snap(0.96f)
        leftScaleY.snap(0.50f)
        rightScaleY.snap(0.50f)
        idleSeconds = 0f
        when {
            quietNight -> {
                setMood(Mood.QUIET_NIGHT_WAKE, 1.35f)
                bounceY.impulse(-90f)
            }
            morningStretch -> {
                setMood(Mood.MORNING_YAWN, 1.85f)
                bounceY.impulse(-140f)
            }
            else -> {
                setMood(Mood.WAKING_UP, 1.45f)
                bounceY.impulse(-250f)
            }
        }
    }

    fun triggerEnergyEating() {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        setMood(Mood.EATING_ENERGY, 1.45f)
        bounceY.impulse(-240f)
    }

    // -------------------------------------------------------------------------
    // Physical Watch Motion, Bezel & Ambient Light Triggers
    // -------------------------------------------------------------------------

    fun onContinuousTilt(normTiltX: Float, normTiltY: Float, angularVelZ: Float) {
        tiltShiftX.target = normTiltX.coerceIn(-1f, 1f)
        tiltShiftY.target = normTiltY.coerceIn(-1f, 1f)
        gyroRollDeg.target = (angularVelZ * 3.8f).coerceIn(-16f, 16f)
    }

    fun onNightstandRotation(targetDeg: Float) {
        nightstandRotDeg.target = targetDeg
    }

    fun onBezelRotate(deltaAngleRad: Float, rapidTickle: Boolean) {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE || mood == Mood.DIZZY_SICK) return
        bezelAngleRad += deltaAngleRad
        if (rapidTickle) {
            setMood(Mood.BEZEL_TICKLE, 1.55f)
            bounceY.impulse(-210f)
        } else {
            if (mood != Mood.BEZEL_TICKLE) {
                setMood(Mood.BEZEL_FOLLOW, 0.95f)
            }
        }
    }

    fun onSuddenDarkness() {
        if (mood == Mood.GOODBYE || mood == Mood.DIZZY_SICK) return
        idleSeconds = 0f
        setMood(Mood.DARK_SURPRISE, 1.65f)
        bounceY.impulse(-170f)
    }

    fun onSuddenBrightLight() {
        if (mood == Mood.GOODBYE || mood == Mood.DIZZY_SICK) return
        idleSeconds = 0f
        setMood(Mood.BRIGHT_SQUINT, 1.25f)
        bounceY.impulse(110f)
    }

    fun onShakeDizzy(intensity: Float) {
        idleSeconds = 0f
        setMood(Mood.DIZZY_SICK, 3.6f + intensity * 0.9f)
        bounceX.impulse((if (Random.nextBoolean()) 1f else -1f) * 340f)
        bounceY.impulse(-220f)
    }

    fun onGentleRocking(swayX: Float, sleepProgress: Float) {
        idleSeconds = 0f
        rockSwayX = swayX
        rockSleepProgress = sleepProgress.coerceIn(0f, 1f)
        if (mood != Mood.DIZZY_SICK && mood != Mood.GOODBYE) {
            if (mood != Mood.ROCKING_LULLABY) {
                setMood(Mood.ROCKING_LULLABY, 1.2f)
            } else {
                moodTimerSec = 0f
            }
        }
    }

    fun enterSleepyDoze() {
        setMood(Mood.SLEEPY_DOZE, 9999f)
    }

    fun onPlayfulSpin(direction: Float) {
        if (mood == Mood.DIZZY_SICK || mood == Mood.GOODBYE) return
        idleSeconds = 0f
        spinDirection = direction
        setMood(Mood.WHEEE_SPIN, 1.15f)
        bounceX.impulse(direction * 260f)
        bounceY.impulse(-200f)
    }

    fun onUpsideDown() {
        if (mood == Mood.DIZZY_SICK || mood == Mood.GOODBYE) return
        idleSeconds = 0f
        setMood(Mood.UPSIDE_DOWN, 1.8f)
        bounceY.impulse(220f)
    }

    // -------------------------------------------------------------------------
    // Touch, Voice & Charger Triggers
    // -------------------------------------------------------------------------

    fun onPettingMove(normX: Float, normY: Float, strokeVelocityNorm: Float) {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        if (mood != Mood.PETTING) {
            setMood(Mood.PETTING, 0.65f)
        } else {
            moodTimerSec = 0f
        }
        gazeX.target = (normX * 0.65f).coerceIn(-0.85f, 0.85f)
        gazeY.target = (normY * 0.45f + 0.08f).coerceIn(-0.6f, 0.6f)
        headTiltDeg.target = (normX * 11f).coerceIn(-12f, 12f)
        bounceX.impulse(strokeVelocityNorm * 14f)
    }

    fun onPettingFinished(longSession: Boolean) {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        if (longSession) {
            setMood(Mood.PET_BLISS, 1.6f)
            bounceY.impulse(-190f)
        } else {
            setMood(Mood.CURIOUS_IDLE, 2.0f)
        }
    }

    fun onTapAt(normX: Float, normY: Float, hitLeftEye: Boolean, hitRightEye: Boolean, consecutivePokes: Int) {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        if (consecutivePokes >= 4) {
            setMood(Mood.GRUMPY, 1.85f)
            bounceX.impulse(if (Random.nextBoolean()) 320f else -320f)
            return
        }

        when {
            hitLeftEye -> {
                setMood(Mood.WINK_LEFT, 0.75f)
                gazeX.target = -0.35f
                gazeY.target = normY.coerceIn(-0.5f, 0.5f)
                leftScaleX.impulse(2.8f)
                leftScaleY.impulse(-3.2f)
                bounceY.impulse(140f)
            }
            hitRightEye -> {
                setMood(Mood.WINK_RIGHT, 0.75f)
                gazeX.target = 0.35f
                gazeY.target = normY.coerceIn(-0.5f, 0.5f)
                rightScaleX.impulse(2.8f)
                rightScaleY.impulse(-3.2f)
                bounceY.impulse(140f)
            }
            else -> {
                setMood(Mood.CURIOUS_IDLE, 1.5f)
                idleTargetX = normX.coerceIn(-0.9f, 0.9f)
                idleTargetY = normY.coerceIn(-0.8f, 0.8f)
                gazeX.target = idleTargetX
                gazeY.target = idleTargetY
                saccadeTimerSec = 1.9f
                leftScaleY.impulse(2.1f)
                rightScaleY.impulse(2.1f)
                leftScaleX.impulse(-1.1f)
                rightScaleX.impulse(-1.1f)
                bounceY.impulse(-180f)
            }
        }
    }

    fun onDoubleTap() {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        setMood(Mood.EXCITED_JOY, 1.65f)
        bounceY.impulse(-340f)
        leftScaleY.impulse(2.5f)
        rightScaleY.impulse(2.5f)
    }

    fun onHoldFinger(normX: Float, normY: Float) {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        if (mood != Mood.CURIOUS_HOLD) {
            setMood(Mood.CURIOUS_HOLD, 0.8f)
        } else {
            moodTimerSec = 0f
        }
        gazeX.target = normX.coerceIn(-0.85f, 0.85f)
        gazeY.target = normY.coerceIn(-0.75f, 0.75f)
        val centerProximity = (1f - (abs(normX) + abs(normY)) * 0.8f).coerceIn(0f, 1f)
        convergence.target = 0.35f + centerProximity * 0.55f
    }

    fun onUserSpeaking(level: Float) {
        idleSeconds = 0f
        liveVoiceLevel = level
        if (mood != Mood.LISTENING && mood != Mood.PETTING && mood != Mood.DIZZY_SICK && mood != Mood.GOODBYE) {
            setMood(Mood.LISTENING, 0.8f)
        } else if (mood == Mood.LISTENING) {
            moodTimerSec = 0f
        }
    }

    fun onVoiceReplyQuestion() {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        setMood(Mood.THINKING_QUESTION, 1.45f)
        bounceY.impulse(-150f)
    }

    fun onVoiceReplyExcited() {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        setMood(Mood.EXCITED_JOY, 1.45f)
        bounceY.impulse(-290f)
    }

    fun onVoiceReplyChat() {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        setMood(Mood.TALKING_HUM, 1.35f)
        bounceY.impulse(-120f)
    }

    fun onVoiceSingAlong(durationSec: Float) {
        idleSeconds = 0f
        if (mood == Mood.GOODBYE) return
        setMood(Mood.SINGING_ALONG, durationSec.coerceIn(1.3f, 3.8f))
        bounceY.impulse(-220f)
    }

    fun onChargeCompleted(): Boolean {
        val newlyFull = !isBatteryFull
        isBatteryFull = true
        if (newlyFull) {
            idleSeconds = 0f
            setMood(Mood.CHARGE_COMPLETE, 3.2f)
            bounceY.impulse(-360f)
        }
        return newlyFull
    }

    fun onChargerDisconnected() {
        idleSeconds = 0f
        setMood(Mood.GOODBYE, 2.0f)
        bounceY.impulse(-200f)
    }

    private fun setMood(newMood: Mood, durationSec: Float) {
        mood = newMood
        moodTimerSec = 0f
        moodDurationSec = durationSec
    }

    fun update(dt: Float, maxOrbitPx: Float): FrameEvent {
        totalTimeSec += dt
        moodTimerSec += dt
        idleSeconds += dt

        orbitOffsetX = sin(totalTimeSec * 0.12f) * maxOrbitPx
        orbitOffsetY = cos(totalTimeSec * 0.085f) * maxOrbitPx

        // Heart-rate rhythm accumulator when active off-charger on wrist
        if (liveHeartRateBpm >= 40f) {
            val beatsPerSec = (liveHeartRateBpm / 60f).coerceIn(0.65f, 3.3f)
            heartPhase = (heartPhase + dt * beatsPerSec) % 1f
            // Sharp systolic lub-dub envelope
            val lub = sin((heartPhase * PI).toFloat()).coerceAtLeast(0f).pow(6f)
            heartBeatPulse = lub
        } else {
            heartBeatPulse *= 0.90f
        }

        var event = FrameEvent.NONE

        if (mood != Mood.CURIOUS_IDLE && mood != Mood.SLEEPY_DOZE && mood != Mood.GOODBYE) {
            if (moodTimerSec >= moodDurationSec) {
                val prev = mood
                if (prev == Mood.ROCKING_LULLABY && rockSleepProgress >= 0.78f) {
                    mood = Mood.SLEEPY_DOZE
                    event = FrameEvent.ENTERED_SLEEP
                } else {
                    mood = Mood.CURIOUS_IDLE
                    if (prev == Mood.DIZZY_SICK) {
                        bounceX.impulse(220f)
                        event = FrameEvent.RECOVERED_FROM_DIZZY
                    }
                }
                moodTimerSec = 0f
            }
        }

        if (mood == Mood.CURIOUS_IDLE && dozeTimeoutSec > 0f && idleSeconds > dozeTimeoutSec && !isBatteryFull) {
            setMood(Mood.SLEEPY_DOZE, 9999f)
            event = FrameEvent.ENTERED_SLEEP
        }

        applyMoodTargets(dt)
        updateBlinking(dt)

        gazeX.update(dt)
        gazeY.update(dt)
        tiltShiftX.update(dt)
        tiltShiftY.update(dt)
        gyroRollDeg.update(dt)
        nightstandRotDeg.update(dt)
        bounceX.update(dt)
        bounceY.update(dt)
        headTiltDeg.update(dt)
        leftScaleX.update(dt)
        leftScaleY.update(dt)
        rightScaleX.update(dt)
        rightScaleY.update(dt)
        leftUpperClose.update(dt)
        rightUpperClose.update(dt)
        leftUpperSlope.update(dt)
        rightUpperSlope.update(dt)
        leftHappyArc.update(dt)
        rightHappyArc.update(dt)
        lowerFlatSquint.update(dt)
        convergence.update(dt)
        warmthBlend.update(dt)
        grumpyBlend.update(dt)
        fullChargeBlend.update(dt)
        sickGreenBlend.update(dt)
        lullabyBlend.update(dt)
        hungryBlend.update(dt)
        overheatBlend.update(dt)
        brightnessDim.update(dt)

        return event
    }

    private fun applyMoodTargets(dt: Float) {
        val breathHz = when {
            isOverheated -> 5.2f // Panting softly when warm
            isLowBatteryHungry -> 1.35f // Slow tired breathing
            liveHeartRateBpm >= 45f -> (liveHeartRateBpm / 60f) * 2.0f * PI.toFloat() * 0.5f
            else -> 2.4f
        }
        val breathAmp = if (isOverheated) 0.045f else 0.025f
        val breath = sin(totalTimeSec * breathHz) * breathAmp + heartBeatPulse * 0.035f
        val humPulse = liveHumEnvelope * 0.18f
        val darkDilation = ambientDarknessFactor.coerceIn(0f, 1f) * 0.085f

        // Reset per-eye swirl unless dizzy or bezel-tickled
        leftSwirlNormX = 0f
        leftSwirlNormY = 0f
        rightSwirlNormX = 0f
        rightSwirlNormY = 0f

        leftScaleX.target = 1f - humPulse * 0.35f + darkDilation * 0.25f
        rightScaleX.target = 1f - humPulse * 0.35f + darkDilation * 0.25f
        leftScaleY.target = 1f + breath + humPulse + darkDilation
        rightScaleY.target = 1f + breath + humPulse + darkDilation
        leftUpperClose.target = 0f
        rightUpperClose.target = 0f
        leftUpperSlope.target = 0f
        rightUpperSlope.target = 0f
        leftHappyArc.target = 0f
        rightHappyArc.target = 0f
        lowerFlatSquint.target = 0f
        convergence.target = 0f
        headTiltDeg.target = gyroRollDeg.value * 0.65f
        warmthBlend.target = if (liveHeartRateBpm >= 108f) 0.45f else 0f
        grumpyBlend.target = 0f
        sickGreenBlend.target = 0f
        lullabyBlend.target = 0f
        hungryBlend.target = if (isLowBatteryHungry) 1f else 0f
        overheatBlend.target = if (isOverheated) 1f else 0f
        fullChargeBlend.target = if (isBatteryFull) 1f else 0f
        brightnessDim.target = if (isQuietNight) 0.64f else 1f

        when (mood) {
            Mood.WAKING_UP -> {
                if (moodTimerSec < 0.32f) {
                    leftUpperClose.target = 0.42f
                    rightUpperClose.target = 0.42f
                    gazeY.target = 0.12f
                } else {
                    leftScaleY.target = 1.25f + humPulse
                    rightScaleY.target = 1.25f + humPulse
                    leftHappyArc.target = 0.56f
                    rightHappyArc.target = 0.56f
                    gazeX.target = sin(moodTimerSec * 10f) * 0.12f
                    gazeY.target = -0.10f
                    headTiltDeg.target = 8f
                    warmthBlend.target = 0.45f
                }
            }

            Mood.MORNING_YAWN -> {
                if (moodTimerSec < 1.15f) {
                    // Big morning stretch & yawn!
                    leftUpperClose.target = 0.58f
                    rightUpperClose.target = 0.58f
                    leftHappyArc.target = 0.45f
                    rightHappyArc.target = 0.45f
                    leftScaleY.target = 1.32f
                    rightScaleY.target = 1.32f
                    leftScaleX.target = 0.88f
                    rightScaleX.target = 0.88f
                    headTiltDeg.target = -11f
                    gazeY.target = -0.18f
                    warmthBlend.target = 0.5f
                } else {
                    // Fresh awake smile!
                    leftScaleY.target = 1.16f + humPulse
                    rightScaleY.target = 1.16f + humPulse
                    leftHappyArc.target = 0.60f
                    rightHappyArc.target = 0.60f
                    headTiltDeg.target = 7f
                    gazeY.target = -0.06f
                    warmthBlend.target = 0.6f
                }
            }

            Mood.QUIET_NIGHT_WAKE -> {
                leftUpperClose.target = 0.48f
                rightUpperClose.target = 0.48f
                leftUpperSlope.target = -0.22f
                rightUpperSlope.target = -0.22f
                leftHappyArc.target = 0.38f
                rightHappyArc.target = 0.38f
                gazeY.target = 0.08f
                lullabyBlend.target = 0.55f
                brightnessDim.target = 0.56f
            }

            Mood.EATING_ENERGY -> {
                // Happy rhythmic "nom-nom-nom!" chewing squints as energy sparks flow in!
                val chew = abs(sin(moodTimerSec * 16f))
                leftHappyArc.target = 0.45f + chew * 0.35f
                rightHappyArc.target = 0.45f + chew * 0.35f
                leftScaleY.target = 1.18f - chew * 0.24f + humPulse
                rightScaleY.target = 1.18f - chew * 0.24f + humPulse
                leftScaleX.target = 0.96f + chew * 0.16f
                rightScaleX.target = 0.96f + chew * 0.16f
                bounceY.target = -chew * 12f
                gazeY.target = 0.18f * (1f - moodTimerSec / moodDurationSec)
                warmthBlend.target = 0.85f
            }

            Mood.CURIOUS_IDLE -> {
                saccadeTimerSec -= dt
                if (saccadeTimerSec <= 0f) {
                    if (Random.nextFloat() < 0.35f) {
                        idleTargetX = (Random.nextFloat() - 0.5f) * 0.16f
                        idleTargetY = (Random.nextFloat() - 0.5f) * 0.14f
                    } else {
                        idleTargetX = (Random.nextFloat() - 0.5f) * 1.30f
                        idleTargetY = (Random.nextFloat() - 0.5f) * 0.85f
                    }
                    saccadeTimerSec = if (isLowBatteryHungry) {
                        2.2f + Random.nextFloat() * 3.0f
                    } else {
                        1.1f + Random.nextFloat() * 2.6f
                    }
                }
                gazeX.target = (idleTargetX + tiltShiftX.value * 0.45f).coerceIn(-1f, 1f)
                gazeY.target = (idleTargetY + tiltShiftY.value * 0.45f).coerceIn(-0.9f, 0.9f)
                headTiltDeg.target = idleTargetX * 4.5f + tiltShiftX.value * 7f + gyroRollDeg.value

                when {
                    isOverheated -> {
                        leftUpperClose.target = 0.28f
                        rightUpperClose.target = 0.28f
                        leftUpperSlope.target = -0.34f
                        rightUpperSlope.target = -0.34f
                        lowerFlatSquint.target = 0.18f
                    }
                    isLowBatteryHungry -> {
                        // Droopy, tired low-battery eyes craving the charger
                        leftUpperClose.target = 0.44f
                        rightUpperClose.target = 0.44f
                        leftUpperSlope.target = -0.30f
                        rightUpperSlope.target = -0.30f
                        leftScaleY.target = 0.88f + breath
                        rightScaleY.target = 0.88f + breath
                        gazeY.target = (gazeY.target + 0.18f).coerceAtMost(0.85f)
                        brightnessDim.target = 0.78f
                    }
                    isQuietNight -> {
                        leftUpperClose.target = 0.30f
                        rightUpperClose.target = 0.30f
                        leftUpperSlope.target = -0.16f
                        rightUpperSlope.target = -0.16f
                        lullabyBlend.target = 0.35f
                    }
                    isBatteryFull -> {
                        leftHappyArc.target = 0.34f
                        rightHappyArc.target = 0.34f
                    }
                }
            }

            Mood.PETTING -> {
                val purrWiggle = sin(totalTimeSec * 20f) * 1.6f
                leftScaleX.target = 1.14f
                rightScaleX.target = 1.14f
                leftScaleY.target = 0.86f
                rightScaleY.target = 0.86f
                leftUpperClose.target = 0.22f
                rightUpperClose.target = 0.22f
                leftUpperSlope.target = -0.35f
                rightUpperSlope.target = -0.35f
                leftHappyArc.target = 0.70f
                rightHappyArc.target = 0.70f
                warmthBlend.target = 1f
                bounceX.target = purrWiggle
            }

            Mood.PET_BLISS -> {
                leftScaleX.target = 1.12f
                rightScaleX.target = 1.12f
                leftScaleY.target = 0.92f + humPulse
                rightScaleY.target = 0.92f + humPulse
                leftHappyArc.target = 0.76f
                rightHappyArc.target = 0.76f
                leftUpperSlope.target = -0.25f
                rightUpperSlope.target = -0.25f
                headTiltDeg.target = sin(totalTimeSec * 6f) * 7f
                warmthBlend.target = 1f
                gazeX.target = 0f
                gazeY.target = -0.05f
            }

            Mood.WINK_LEFT -> {
                leftUpperClose.target = 0.24f
                leftHappyArc.target = 0.78f
                leftScaleX.target = 1.16f
                leftScaleY.target = 0.76f
                rightScaleY.target = 1.22f
                rightScaleX.target = 0.96f
                headTiltDeg.target = -8f
            }

            Mood.WINK_RIGHT -> {
                rightUpperClose.target = 0.24f
                rightHappyArc.target = 0.78f
                rightScaleX.target = 1.16f
                rightScaleY.target = 0.76f
                leftScaleY.target = 1.22f
                leftScaleX.target = 0.96f
                headTiltDeg.target = 8f
            }

            Mood.GRUMPY -> {
                leftUpperClose.target = 0.44f
                rightUpperClose.target = 0.44f
                leftUpperSlope.target = 0.85f
                rightUpperSlope.target = 0.85f
                leftHappyArc.target = 0.26f
                rightHappyArc.target = 0.26f
                leftScaleX.target = 1.08f
                rightScaleX.target = 1.08f
                grumpyBlend.target = 1f
                gazeX.target = sin(totalTimeSec * 18f) * 0.08f
                gazeY.target = -0.06f
            }

            Mood.EXCITED_JOY -> {
                leftHappyArc.target = 0.74f
                rightHappyArc.target = 0.74f
                leftScaleX.target = 1.08f
                rightScaleX.target = 1.08f
                leftScaleY.target = 1.12f + humPulse
                rightScaleY.target = 1.12f + humPulse
                headTiltDeg.target = sin(totalTimeSec * 10f) * 9f
                bounceY.target = sin(totalTimeSec * 14f) * 8f
                warmthBlend.target = 0.75f
                gazeX.target = 0f
                gazeY.target = -0.12f
            }

            Mood.CURIOUS_HOLD -> {
                leftScaleY.target = 1.22f + humPulse * 0.5f
                rightScaleY.target = 1.22f + humPulse * 0.5f
                leftScaleX.target = 0.93f
                rightScaleX.target = 0.93f
                headTiltDeg.target = gazeX.value * 7f
            }

            Mood.LISTENING -> {
                val voiceBoost = liveVoiceLevel * 0.24f
                leftScaleY.target = 1.06f + voiceBoost
                rightScaleY.target = 1.22f + voiceBoost
                leftUpperClose.target = 0.16f
                leftUpperSlope.target = 0.18f
                headTiltDeg.target = 7.5f
                gazeX.target = 0.08f
                gazeY.target = -0.10f
            }

            Mood.THINKING_QUESTION -> {
                leftUpperClose.target = 0.46f
                leftUpperSlope.target = 0.38f
                leftHappyArc.target = 0.22f
                leftScaleY.target = 0.88f + humPulse
                rightScaleY.target = 1.28f + humPulse
                headTiltDeg.target = -10.5f
                gazeX.target = if (moodTimerSec < 0.35f) 0.38f else 0f
                gazeY.target = if (moodTimerSec < 0.35f) -0.32f else -0.06f
            }

            Mood.TALKING_HUM -> {
                leftHappyArc.target = 0.36f + liveHumEnvelope * 0.25f
                rightHappyArc.target = 0.36f + liveHumEnvelope * 0.25f
                leftScaleY.target = 1.05f + humPulse * 1.25f
                rightScaleY.target = 1.05f + humPulse * 1.25f
                bounceY.target = -liveHumEnvelope * 10f
                headTiltDeg.target = sin(totalTimeSec * 5.5f) * 5f
                gazeX.target = 0f
                gazeY.target = -0.05f
            }

            Mood.SINGING_ALONG -> {
                // Musical singing sway + bright joyful crescents!
                leftHappyArc.target = 0.66f + liveHumEnvelope * 0.18f
                rightHappyArc.target = 0.66f + liveHumEnvelope * 0.18f
                leftScaleY.target = 1.12f + humPulse * 1.3f
                rightScaleY.target = 1.12f + humPulse * 1.3f
                headTiltDeg.target = sin(totalTimeSec * 8.5f) * 12f
                bounceY.target = -abs(sin(totalTimeSec * 8.5f)) * 11f
                gazeX.target = sin(totalTimeSec * 4.25f) * 0.22f
                gazeY.target = -0.12f
                warmthBlend.target = 0.85f
            }

            Mood.BEZEL_FOLLOW -> {
                // Eyes follow the rotating bezel position around the circular screen!
                val tx = cos(bezelAngleRad) * 0.82f
                val ty = sin(bezelAngleRad) * 0.78f
                gazeX.target = tx
                gazeY.target = ty
                headTiltDeg.target = tx * 11f
                leftScaleY.target = 1.14f
                rightScaleY.target = 1.14f
                convergence.target = -0.12f
            }

            Mood.BEZEL_TICKLE -> {
                // Playful hypnosis swirl + ticklish giggling crescents!
                val swirl = totalTimeSec * 11f
                leftSwirlNormX = cos(swirl) * 0.036f
                leftSwirlNormY = sin(swirl) * 0.036f
                rightSwirlNormX = cos(-swirl) * 0.036f
                rightSwirlNormY = sin(-swirl) * 0.036f

                leftHappyArc.target = 0.76f
                rightHappyArc.target = 0.76f
                leftScaleX.target = 1.12f
                rightScaleX.target = 1.12f
                leftScaleY.target = 0.94f + humPulse
                rightScaleY.target = 0.94f + humPulse
                headTiltDeg.target = sin(totalTimeSec * 18f) * 11f
                bounceX.target = sin(totalTimeSec * 22f) * 7f
                warmthBlend.target = 0.9f
            }

            Mood.DARK_SURPRISE -> {
                // Huge wide night-vision pupils looking left & right in the dark!
                leftScaleY.target = 1.34f
                rightScaleY.target = 1.34f
                leftScaleX.target = 1.08f
                rightScaleX.target = 1.08f
                gazeX.target = sin(moodTimerSec * 6.5f) * 0.42f
                gazeY.target = -0.08f
                headTiltDeg.target = sin(moodTimerSec * 6.5f) * 6f
            }

            Mood.BRIGHT_SQUINT -> {
                // Dazzled squint when bright light turns on!
                leftUpperClose.target = 0.56f
                rightUpperClose.target = 0.56f
                lowerFlatSquint.target = 0.55f
                leftScaleX.target = 1.14f
                rightScaleX.target = 1.14f
                leftScaleY.target = 0.78f
                rightScaleY.target = 0.78f
                headTiltDeg.target = -7f
            }

            Mood.DIZZY_SICK -> {
                val spinAngle = totalTimeSec * 7.8f
                val fadeOut = ((moodDurationSec - moodTimerSec) / 0.8f).coerceIn(0.15f, 1f)
                leftSwirlNormX = cos(spinAngle) * 0.065f * fadeOut
                leftSwirlNormY = sin(spinAngle) * 0.065f * fadeOut
                rightSwirlNormX = cos(-spinAngle + 1.2f) * 0.065f * fadeOut
                rightSwirlNormY = sin(-spinAngle + 1.2f) * 0.065f * fadeOut

                val wobble = sin(totalTimeSec * 6.5f) * 0.26f * fadeOut
                leftScaleX.target = 1.0f + wobble
                leftScaleY.target = 1.0f - wobble
                rightScaleX.target = 1.0f - wobble
                rightScaleY.target = 1.0f + wobble

                leftUpperClose.target = 0.32f
                rightUpperClose.target = 0.32f
                leftUpperSlope.target = sin(totalTimeSec * 5.2f) * 0.72f
                rightUpperSlope.target = -sin(totalTimeSec * 5.2f) * 0.72f
                lowerFlatSquint.target = 0.22f

                headTiltDeg.target = sin(totalTimeSec * 4.6f) * 19f * fadeOut
                gazeX.target = sin(totalTimeSec * 3.8f) * 0.35f
                gazeY.target = cos(totalTimeSec * 4.2f) * 0.25f
                sickGreenBlend.target = 1f
            }

            Mood.ROCKING_LULLABY -> {
                val p = rockSleepProgress.coerceIn(0f, 1f)
                gazeX.target = (rockSwayX * 0.65f).coerceIn(-0.7f, 0.7f)
                gazeY.target = 0.14f + p * 0.12f
                headTiltDeg.target = rockSwayX * 13f

                val droop = 0.36f + p * 0.48f
                leftUpperClose.target = droop
                rightUpperClose.target = droop
                leftUpperSlope.target = -0.32f
                rightUpperSlope.target = -0.32f
                leftHappyArc.target = 0.42f * (1f - p * 0.55f)
                rightHappyArc.target = 0.42f * (1f - p * 0.55f)
                leftScaleX.target = 1.06f
                rightScaleX.target = 1.06f
                leftScaleY.target = 0.90f - p * 0.08f
                rightScaleY.target = 0.90f - p * 0.08f
                lullabyBlend.target = 1f
                brightnessDim.target = 1f - p * 0.35f
            }

            Mood.WHEEE_SPIN -> {
                gazeX.target = spinDirection * 0.85f
                gazeY.target = -0.15f
                headTiltDeg.target = spinDirection * 16f
                leftScaleY.target = 1.24f + humPulse
                rightScaleY.target = 1.24f + humPulse
                leftHappyArc.target = 0.58f
                rightHappyArc.target = 0.58f
                warmthBlend.target = 0.6f
            }

            Mood.UPSIDE_DOWN -> {
                gazeX.target = tiltShiftX.value * 0.5f
                gazeY.target = -0.65f
                leftScaleY.target = 1.32f + humPulse
                rightScaleY.target = 1.32f + humPulse
                leftScaleX.target = 0.88f
                rightScaleX.target = 0.88f
                convergence.target = 0.35f
                headTiltDeg.target = sin(totalTimeSec * 9f) * 8f
            }

            Mood.CHARGE_COMPLETE -> {
                leftHappyArc.target = 0.78f
                rightHappyArc.target = 0.78f
                leftScaleY.target = 1.15f + humPulse
                rightScaleY.target = 1.15f + humPulse
                headTiltDeg.target = sin(totalTimeSec * 9f) * 10f
                bounceY.target = -abs(sin(totalTimeSec * 8.5f)) * 14f
                fullChargeBlend.target = 1f
                gazeX.target = 0f
                gazeY.target = -0.10f
            }

            Mood.SLEEPY_DOZE -> {
                val slowBreath = sin(totalTimeSec * 1.15f)
                leftUpperClose.target = 0.72f + slowBreath * 0.06f
                rightUpperClose.target = 0.72f + slowBreath * 0.06f
                leftUpperSlope.target = -0.24f
                rightUpperSlope.target = -0.24f
                leftScaleY.target = 0.88f + slowBreath * 0.03f
                rightScaleY.target = 0.88f + slowBreath * 0.03f
                gazeX.target = tiltShiftX.value * 0.25f
                gazeY.target = 0.18f
                lullabyBlend.target = 0.5f
                brightnessDim.target = 0.52f
            }

            Mood.GOODBYE -> {
                leftHappyArc.target = 0.74f
                rightHappyArc.target = 0.74f
                leftScaleY.target = 1.08f + humPulse
                rightScaleY.target = 1.08f + humPulse
                headTiltDeg.target = sin(totalTimeSec * 16f) * 15f
                bounceX.target = sin(totalTimeSec * 16f) * 14f
                warmthBlend.target = 0.85f
                gazeX.target = sin(totalTimeSec * 16f) * 0.28f
                gazeY.target = -0.06f
            }
        }

        if (
            mood != Mood.EXCITED_JOY &&
            mood != Mood.CHARGE_COMPLETE &&
            mood != Mood.TALKING_HUM &&
            mood != Mood.SINGING_ALONG &&
            mood != Mood.EATING_ENERGY
        ) {
            bounceY.target = 0f
        }
        if (mood != Mood.PETTING && mood != Mood.GOODBYE && mood != Mood.BEZEL_TICKLE) {
            bounceX.target = 0f
        }
    }

    private fun updateBlinking(dt: Float) {
        val blinkDuration = if (mood == Mood.SLEEPY_DOZE || mood == Mood.ROCKING_LULLABY) 0.34f else 0.145f

        if (blinkPhaseSec >= 0f) {
            blinkPhaseSec += dt
            if (blinkPhaseSec >= blinkDuration) {
                blinkPhaseSec = -1f
                blinkAmount = 0f
                if (pendingDoubleBlink) {
                    pendingDoubleBlink = false
                    blinkTimerSec = 0.09f
                } else {
                    blinkTimerSec = when (mood) {
                        Mood.SLEEPY_DOZE, Mood.ROCKING_LULLABY -> 2.0f + Random.nextFloat() * 2.2f
                        Mood.PETTING -> 1.8f + Random.nextFloat() * 1.8f
                        else -> 2.4f + Random.nextFloat() * 3.8f
                    }
                    val doubleChance = if (bondLevel >= 3) 0.34f else 0.22f
                    if (Random.nextFloat() < doubleChance && mood == Mood.CURIOUS_IDLE) {
                        pendingDoubleBlink = true
                    }
                }
            } else {
                val norm = blinkPhaseSec / blinkDuration
                blinkAmount = sin(norm * PI.toFloat()).coerceIn(0f, 1f)
            }
        } else {
            blinkTimerSec -= dt
            if (
                blinkTimerSec <= 0f &&
                mood != Mood.WINK_LEFT &&
                mood != Mood.WINK_RIGHT &&
                mood != Mood.THINKING_QUESTION &&
                mood != Mood.DIZZY_SICK &&
                mood != Mood.BRIGHT_SQUINT
            ) {
                blinkPhaseSec = 0f
            }
        }
    }

    fun effectiveLeftUpperClose(): Float {
        val base = leftUpperClose.value.coerceIn(0f, 0.96f)
        return max(base, base + (0.96f - base) * blinkAmount)
    }

    fun effectiveRightUpperClose(): Float {
        val base = rightUpperClose.value.coerceIn(0f, 0.96f)
        return max(base, base + (0.96f - base) * blinkAmount)
    }
}
