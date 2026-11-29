package com.chargy.pet.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Loud, crystal-clear, super-expressive 48kHz Formant Vocal Synthesizer for Galaxy Watch.
 *
 * Combines MODE_STATIC (100% immune to streaming underruns/chopping) with two-formant
 * vowel sculpting (M, O, A, E, I, U glides) in the 420Hz-2200Hz smartwatch speaker sweet spot,
 * plus full-scale peak normalization so every vocalization projects clearly and warmly!
 */
class HummingSynthesizer {

    enum class Vowel(val f1Hz: Float, val f2Hz: Float) {
        HUM(330f, 980f),   // "mmmm"
        OO(440f, 860f),    // "oooo"
        AA(780f, 1320f),   // "aaaa"
        EE(510f, 1880f),   // "eeee"
        II(320f, 2280f),   // "iiii"
        UU(350f, 760f)     // "uuuu"
    }

    data class Syllable(
        val startHz: Float,
        val endHz: Float,
        val midHz: Float = (startHz + endHz) * 0.5f,
        val durationMs: Int,
        val startVowel: Vowel = Vowel.HUM,
        val endVowel: Vowel = startVowel,
        val weight: Float = 1.0f,
        val vibratoDepth: Float = 0.015f,
        val vibratoHz: Float = 5.5f,
        val dipAfterMs: Int = 0,
        val dipFloor: Float = 0.12f
    )

    companion object {
        private const val SAMPLE_RATE = 48000
        private const val ENV_FPS = 60
        private const val ECHO_COOLDOWN_MS = 400L
    }

    private var synthThread: HandlerThread? = null
    private var synthHandler: Handler? = null
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var playStartMs: Long = 0L

    @Volatile
    private var playDurationMs: Long = 0L

    @Volatile
    private var lastPlayEndMs: Long = 0L

    @Volatile
    private var envFrames: FloatArray = FloatArray(0)

    @Volatile
    var soundEnabled: Boolean = true

    @Volatile
    var quietModeActive: Boolean = false

    @Volatile
    var bondLevel: Int = 1

    private var lastPurrAtMs: Long = 0L
    private var lastLullabyAtMs: Long = 0L
    private var lastBezelChirpMs: Long = 0L
    private var petVariationIdx = 0
    private var tapVariationIdx = 0
    private var lullabyIdx = 0

    val isHumming: Boolean
        get() = SystemClock.elapsedRealtime() < playStartMs + playDurationMs

    val currentEnvelope: Float
        get() {
            val now = SystemClock.elapsedRealtime()
            val elapsed = now - playStartMs
            if (elapsed < 0L || elapsed >= playDurationMs) return 0f
            val frames = envFrames
            if (frames.isEmpty()) return 0f
            val idx = ((elapsed * ENV_FPS) / 1000L).toInt()
            return if (idx in frames.indices) frames[idx] else 0f
        }

    fun start() {
        if (synthThread != null) return
        val thread = HandlerThread("ChargyFormantSynth").apply { start() }
        synthThread = thread
        synthHandler = Handler(thread.looper)
    }

    fun stop() {
        synthHandler?.removeCallbacksAndMessages(null)
        synthHandler?.post { releaseActiveTrack() }
        synthThread?.quitSafely()
        synthThread = null
        synthHandler = null
        playDurationMs = 0L
    }

    fun isSpeakingOrCoolingDown(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val endMs = max(playStartMs + playDurationMs, lastPlayEndMs)
        return now <= endMs + ECHO_COOLDOWN_MS
    }

    private fun playPhrase(
        syllables: List<Syllable>,
        masterGain: Float = 0.96f,
        skipIfBusy: Boolean = false
    ) {
        if (!soundEnabled) return
        if (synthThread == null) start()
        if (skipIfBusy && isHumming) return

        val effectiveGain = if (quietModeActive) {
            (masterGain * 0.36f).coerceIn(0.12f, 0.45f)
        } else {
            masterGain
        }

        synthHandler?.let { handler ->
            handler.removeCallbacksAndMessages(null)
            handler.post {
                renderAndPlayStatic(syllables, effectiveGain)
            }
        }
    }

    // =========================================================================
    // 1. SIGNATURE GREETING ("HIII~!") & FAREWELL ("BYYYE~!")
    // =========================================================================

    /**
     * Unmistakable cheerful "Mm-Hiii~!!" greeting when Chargy appears!
     * Uses O -> I formant glide for a bright, welcoming greeting contour,
     * plus an extra star-harmony sparkle once Bond Level >= 3 is unlocked.
     */
    fun playAppear() {
        if (bondLevel >= 3 && Random.nextBoolean()) {
            playPhrase(
                listOf(
                    Syllable(392f, 440f, durationMs = 95, startVowel = Vowel.HUM, endVowel = Vowel.OO, dipAfterMs = 24, dipFloor = 0.22f),
                    Syllable(494f, 587f, durationMs = 115, startVowel = Vowel.OO, endVowel = Vowel.AA, dipAfterMs = 24, dipFloor = 0.25f),
                    Syllable(659f, 880f, 784f, 340, Vowel.II, Vowel.II, vibratoDepth = 0.022f, vibratoHz = 6.4f)
                ),
                masterGain = 0.98f
            )
            return
        }
        playPhrase(
            listOf(
                // Quick bouncy pickup "Mm-"
                Syllable(
                    startHz = 350f,
                    endHz = 430f,
                    durationMs = 105,
                    startVowel = Vowel.HUM,
                    endVowel = Vowel.OO,
                    weight = 0.78f,
                    dipAfterMs = 32,
                    dipFloor = 0.16f
                ),
                // Iconic rising "Oooo-iii~!!" greeting glide
                Syllable(
                    startHz = 430f,
                    midHz = 575f,
                    endHz = 740f,
                    durationMs = 360,
                    startVowel = Vowel.OO,
                    endVowel = Vowel.II,
                    weight = 1.0f,
                    vibratoDepth = 0.020f,
                    vibratoHz = 6.2f,
                    dipAfterMs = 28,
                    dipFloor = 0.35f
                ),
                // Little joyful sparkle tail "-ii!"
                Syllable(
                    startHz = 740f,
                    midHz = 810f,
                    endHz = 760f,
                    durationMs = 150,
                    startVowel = Vowel.II,
                    endVowel = Vowel.II,
                    weight = 0.88f,
                    vibratoDepth = 0.022f
                )
            ),
            masterGain = 0.98f
        )
    }

    /**
     * Unmistakable affectionate "Bye-byyye~ / Baa-byyye~" when Chargy disappears!
     * Uses II->AA->OO->UU formant glide with warm falling pitch contour.
     */
    fun playDisconnectBye() {
        playPhrase(
            listOf(
                // "Bye- / Baa-"
                Syllable(
                    startHz = 540f,
                    midHz = 620f,
                    endHz = 590f,
                    durationMs = 155,
                    startVowel = Vowel.II,
                    endVowel = Vowel.AA,
                    weight = 0.92f,
                    dipAfterMs = 38,
                    dipFloor = 0.15f
                ),
                // "-aaa-ooouuu~" warm waving goodbye glide
                Syllable(
                    startHz = 555f,
                    midHz = 425f,
                    endHz = 305f,
                    durationMs = 460,
                    startVowel = Vowel.AA,
                    endVowel = Vowel.UU,
                    weight = 1.0f,
                    vibratoDepth = 0.018f,
                    vibratoHz = 5.4f
                )
            ),
            masterGain = 0.98f
        )
    }

    // =========================================================================
    // 2. PETTING & TOUCH DIVERSITY
    // =========================================================================

    /** 6 distinct warm coos & melodic purrs while stroking the screen */
    fun playPettingPurr(intensity: Float = 0.7f) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPurrAtMs < 520L) return
        lastPurrAtMs = now

        val boost = intensity.coerceIn(0f, 1f) * 40f
        val idx = (petVariationIdx++) % 6
        val phrase = when (idx) {
            0 -> listOf(
                // Rolling coo "mrrr-ooooh~" (pitch trill, no choppy AM!)
                Syllable(310f + boost, 385f + boost, 365f + boost, 470, Vowel.HUM, Vowel.OO, vibratoDepth = 0.028f, vibratoHz = 10.5f)
            )
            1 -> listOf(
                // Two-note affectionate "mm-hmmmm~"
                Syllable(330f + boost, 360f + boost, durationMs = 140, startVowel = Vowel.HUM, dipAfterMs = 35, dipFloor = 0.22f),
                Syllable(415f + boost, 395f + boost, 435f + boost, 340, Vowel.OO, Vowel.HUM, vibratoDepth = 0.022f, vibratoHz = 8.5f)
            )
            2 -> listOf(
                // Sweet melting "uuu-aaaah~"
                Syllable(395f + boost, 335f + boost, 375f + boost, 460, Vowel.UU, Vowel.AA, vibratoDepth = 0.024f, vibratoHz = 9.5f)
            )
            3 -> listOf(
                // High cute "iii-hmmm♡"
                Syllable(480f + boost, 520f + boost, durationMs = 150, startVowel = Vowel.II, endVowel = Vowel.EE, dipAfterMs = 32, dipFloor = 0.20f),
                Syllable(440f + boost, 370f + boost, durationMs = 320, startVowel = Vowel.OO, endVowel = Vowel.HUM, vibratoDepth = 0.020f)
            )
            4 -> listOf(
                // Gentle rising purr "mmmm-oooh~"
                Syllable(295f + boost, 420f + boost, 350f + boost, 480, Vowel.HUM, Vowel.OO, vibratoDepth = 0.030f, vibratoHz = 11.0f)
            )
            else -> listOf(
                // Playful 3-note cuddle hum
                Syllable(350f + boost, 380f + boost, durationMs = 120, startVowel = Vowel.HUM, dipAfterMs = 28, dipFloor = 0.25f),
                Syllable(410f + boost, 440f + boost, durationMs = 120, startVowel = Vowel.OO, dipAfterMs = 28, dipFloor = 0.25f),
                Syllable(470f + boost, 430f + boost, durationMs = 260, startVowel = Vowel.II, endVowel = Vowel.OO, vibratoDepth = 0.022f)
            )
        }
        playPhrase(phrase, masterGain = 0.88f, skipIfBusy = true)
    }

    /** 3 distinct blissful sighs after finishing a good petting session */
    fun playPetBliss() {
        val phrase = when (Random.nextInt(3)) {
            0 -> listOf(
                Syllable(440f, 510f, durationMs = 150, startVowel = Vowel.OO, endVowel = Vowel.II, dipAfterMs = 35, dipFloor = 0.20f),
                Syllable(490f, 340f, 410f, 440, Vowel.AA, Vowel.HUM, vibratoDepth = 0.020f)
            )
            1 -> listOf(
                Syllable(520f, 590f, durationMs = 130, startVowel = Vowel.II, dipAfterMs = 30, dipFloor = 0.22f),
                Syllable(560f, 470f, durationMs = 140, startVowel = Vowel.EE, dipAfterMs = 30, dipFloor = 0.22f),
                Syllable(450f, 355f, durationMs = 360, startVowel = Vowel.OO, endVowel = Vowel.HUM, vibratoDepth = 0.022f)
            )
            else -> listOf(
                Syllable(480f, 330f, 445f, 490, Vowel.AA, Vowel.UU, vibratoDepth = 0.020f)
            )
        }
        playPhrase(phrase, masterGain = 0.94f)
    }

    /** 6 distinct cute curious chirps when tapping around the screen */
    fun playTapCurious() {
        val idx = (tapVariationIdx++) % 6
        val phrase = when (idx) {
            0 -> listOf(Syllable(380f, 540f, 430f, 175, Vowel.HUM, Vowel.II)) // "hm?"
            1 -> listOf(Syllable(430f, 610f, 510f, 185, Vowel.OO, Vowel.II))  // "oh?"
            2 -> listOf(Syllable(470f, 390f, 540f, 190, Vowel.UU, Vowel.EE))  // "huh?"
            3 -> listOf(
                Syllable(410f, 440f, durationMs = 85, startVowel = Vowel.HUM, dipAfterMs = 24, dipFloor = 0.15f),
                Syllable(520f, 580f, durationMs = 125, startVowel = Vowel.II)  // "m-hm!"
            )
            4 -> listOf(Syllable(560f, 460f, 590f, 165, Vowel.II, Vowel.OO))  // "iii-o!"
            else -> listOf(Syllable(360f, 590f, 450f, 200, Vowel.UU, Vowel.AA)) // "wah?"
        }
        playPhrase(phrase, masterGain = 0.94f)
    }

    /** Distinct surprised yelps when poking directly on Left or Right eye */
    fun playEyePoke(isLeftEye: Boolean = true) {
        val shift = if (isLeftEye) 0f else 55f
        val phrase = when (Random.nextInt(4)) {
            0 -> listOf(Syllable(620f + shift, 420f + shift, 560f + shift, 165, Vowel.UU, Vowel.II)) // "eep!"
            1 -> listOf(
                Syllable(550f + shift, 640f + shift, durationMs = 85, startVowel = Vowel.EE, dipAfterMs = 20, dipFloor = 0.12f),
                Syllable(520f + shift, 410f + shift, durationMs = 120, startVowel = Vowel.AA) // "oops!"
            )
            2 -> listOf(Syllable(680f + shift, 480f + shift, 630f + shift, 155, Vowel.AA, Vowel.II)) // "ouch!"
            else -> listOf(Syllable(490f + shift, 670f + shift, 590f + shift, 170, Vowel.OO, Vowel.II)) // "hey!"
        }
        playPhrase(phrase, masterGain = 0.96f)
    }

    /** 3 playful grumpy protests if poked 4+ times rapidly */
    fun playGrumpyPoke() {
        val phrase = when (Random.nextInt(3)) {
            0 -> listOf(
                Syllable(330f, 300f, durationMs = 135, startVowel = Vowel.EE, dipAfterMs = 35, dipFloor = 0.10f),
                Syllable(310f, 215f, 260f, 290, Vowel.AA, Vowel.HUM, vibratoDepth = 0.025f, vibratoHz = 14f)
            )
            1 -> listOf(
                Syllable(370f, 350f, durationMs = 105, startVowel = Vowel.AA, dipAfterMs = 28, dipFloor = 0.10f),
                Syllable(340f, 320f, durationMs = 105, startVowel = Vowel.AA, dipAfterMs = 28, dipFloor = 0.10f),
                Syllable(295f, 205f, durationMs = 260, startVowel = Vowel.UU, endVowel = Vowel.HUM, vibratoDepth = 0.022f, vibratoHz = 13f)
            )
            else -> listOf(
                Syllable(340f, 210f, 285f, 350, Vowel.EE, Vowel.UU, vibratoDepth = 0.030f, vibratoHz = 15f)
            )
        }
        playPhrase(phrase, masterGain = 0.98f)
    }

    /** 4 distinct happy giggles / melodies on double-tap */
    fun playDoubleTapJoy() {
        val phrase = when (Random.nextInt(4)) {
            0 -> listOf(
                // Giggle "hi-hi-hiii~!"
                Syllable(520f, 580f, durationMs = 105, startVowel = Vowel.II, dipAfterMs = 30, dipFloor = 0.12f),
                Syllable(580f, 650f, durationMs = 105, startVowel = Vowel.II, dipAfterMs = 30, dipFloor = 0.12f),
                Syllable(640f, 760f, 790f, 290, Vowel.II, Vowel.AA, vibratoDepth = 0.022f)
            )
            1 -> listOf(
                // Happy arpeggio "la-la-laaa!"
                Syllable(440f, 455f, durationMs = 120, startVowel = Vowel.AA, dipAfterMs = 28, dipFloor = 0.20f),
                Syllable(554f, 570f, durationMs = 120, startVowel = Vowel.AA, dipAfterMs = 28, dipFloor = 0.20f),
                Syllable(659f, 680f, 700f, 310, Vowel.AA, Vowel.II, vibratoDepth = 0.020f)
            )
            2 -> listOf(
                // "Woooah-eee!"
                Syllable(380f, 680f, 520f, 260, Vowel.UU, Vowel.AA, dipAfterMs = 30, dipFloor = 0.25f),
                Syllable(680f, 780f, 740f, 240, Vowel.II, Vowel.II, vibratoDepth = 0.020f)
            )
            else -> listOf(
                // Bouncy 4-note dance
                Syllable(460f, 500f, durationMs = 95, startVowel = Vowel.OO, dipAfterMs = 24, dipFloor = 0.18f),
                Syllable(540f, 580f, durationMs = 95, startVowel = Vowel.II, dipAfterMs = 24, dipFloor = 0.18f),
                Syllable(490f, 530f, durationMs = 95, startVowel = Vowel.OO, dipAfterMs = 24, dipFloor = 0.18f),
                Syllable(640f, 710f, durationMs = 260, startVowel = Vowel.II, vibratoDepth = 0.020f)
            )
        }
        playPhrase(phrase, masterGain = 0.97f)
    }

    /** Fascinated wondering "oooooh~?" on finger hold */
    fun playHoldWonder() {
        val phrase = if (Random.nextBoolean()) {
            listOf(Syllable(340f, 560f, 415f, 520, Vowel.OO, Vowel.UU, vibratoDepth = 0.018f))
        } else {
            listOf(Syllable(360f, 610f, 460f, 500, Vowel.HUM, Vowel.II, vibratoDepth = 0.018f))
        }
        playPhrase(phrase, masterGain = 0.92f)
    }

    // =========================================================================
    // 3. MOTION & SENSOR INTERACTIONS (SHAKE DIZZY, LULLABY ROCKING, SPIN)
    // =========================================================================

    /** Wobbling seasick "wooo-waaa-bleeegh~" when user shakes the watch! */
    fun playDizzySick() {
        val phrase = when (Random.nextInt(3)) {
            0 -> listOf(
                Syllable(520f, 340f, 470f, 240, Vowel.UU, Vowel.AA, vibratoDepth = 0.065f, vibratoHz = 7.5f, dipAfterMs = 25, dipFloor = 0.35f),
                Syllable(340f, 490f, 410f, 240, Vowel.AA, Vowel.OO, vibratoDepth = 0.065f, vibratoHz = 7.5f, dipAfterMs = 25, dipFloor = 0.35f),
                Syllable(470f, 235f, 330f, 430, Vowel.EE, Vowel.UU, vibratoDepth = 0.075f, vibratoHz = 6.8f)
            )
            1 -> listOf(
                Syllable(560f, 260f, 430f, 680, Vowel.OO, Vowel.EE, vibratoDepth = 0.085f, vibratoHz = 7.2f)
            )
            else -> listOf(
                Syllable(460f, 540f, durationMs = 170, startVowel = Vowel.UU, endVowel = Vowel.OO, vibratoDepth = 0.055f, vibratoHz = 8f, dipAfterMs = 22, dipFloor = 0.30f),
                Syllable(520f, 360f, durationMs = 190, startVowel = Vowel.AA, endVowel = Vowel.EE, vibratoDepth = 0.065f, vibratoHz = 8f, dipAfterMs = 22, dipFloor = 0.30f),
                Syllable(370f, 220f, durationMs = 390, startVowel = Vowel.EE, endVowel = Vowel.UU, vibratoDepth = 0.070f, vibratoHz = 6.5f)
            )
        }
        playPhrase(phrase, masterGain = 0.96f)
    }

    /** Cute head-shake recovery "brrr-hm!" when dizziness wears off */
    fun playDizzyRecover() {
        playPhrase(
            listOf(
                Syllable(320f, 440f, 380f, 180, Vowel.UU, Vowel.HUM, vibratoDepth = 0.050f, vibratoHz = 18f, dipAfterMs = 30, dipFloor = 0.15f),
                Syllable(450f, 520f, durationMs = 140, startVowel = Vowel.II)
            ),
            masterGain = 0.90f
        )
    }

    /** Gentle cradle lullaby hums when rocking the watch slowly */
    fun playLullabyRock(sleepProgress: Float) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLullabyAtMs < 2100L) return
        lastLullabyAtMs = now

        // Softens gently as Chargy gets closer to falling asleep
        val gain = (0.84f - sleepProgress * 0.24f).coerceIn(0.55f, 0.85f)
        val idx = (lullabyIdx++) % 4
        val phrase = when (idx) {
            0 -> listOf(
                // Brahms cradle motif "mi - mi - soool~"
                Syllable(330f, 332f, durationMs = 240, startVowel = Vowel.HUM, dipAfterMs = 45, dipFloor = 0.25f),
                Syllable(330f, 334f, durationMs = 240, startVowel = Vowel.OO, dipAfterMs = 45, dipFloor = 0.25f),
                Syllable(392f, 388f, 396f, 580, Vowel.OO, Vowel.HUM, vibratoDepth = 0.016f, vibratoHz = 4.5f)
            )
            1 -> listOf(
                // "na - na - naaa~" descending lullaby
                Syllable(392f, 388f, durationMs = 260, startVowel = Vowel.AA, endVowel = Vowel.OO, dipAfterMs = 45, dipFloor = 0.25f),
                Syllable(349f, 345f, durationMs = 260, startVowel = Vowel.OO, dipAfterMs = 45, dipFloor = 0.25f),
                Syllable(330f, 294f, 315f, 600, Vowel.OO, Vowel.HUM, vibratoDepth = 0.015f, vibratoHz = 4.4f)
            )
            2 -> listOf(
                // Gentle rocking "mmmm~ ooooh~"
                Syllable(330f, 370f, 355f, 440, Vowel.HUM, Vowel.OO, dipAfterMs = 40, dipFloor = 0.30f),
                Syllable(365f, 294f, 330f, 540, Vowel.OO, Vowel.HUM, vibratoDepth = 0.015f, vibratoHz = 4.3f)
            )
            else -> listOf(
                // Sleepy "hmmmm-mm~" sigh
                Syllable(349f, 262f, 305f, 680, Vowel.OO, Vowel.HUM, vibratoDepth = 0.014f, vibratoHz = 4.2f)
            )
        }
        playPhrase(phrase, masterGain = gain, skipIfBusy = true)
    }

    /** Playful "wheeee~!" on quick wrist spin */
    fun playWheeeSpin() {
        playPhrase(
            listOf(
                Syllable(390f, 760f, 590f, 420, Vowel.UU, Vowel.II, vibratoDepth = 0.022f, vibratoHz = 6.5f)
            ),
            masterGain = 0.94f
        )
    }

    /** Surprised "whoaaa-huh?!" when watch is held upside-down */
    fun playUpsideDownWhoa() {
        playPhrase(
            listOf(
                Syllable(520f, 350f, 440f, 260, Vowel.UU, Vowel.OO, dipAfterMs = 35, dipFloor = 0.18f),
                Syllable(380f, 620f, 480f, 260, Vowel.UU, Vowel.EE, vibratoDepth = 0.020f)
            ),
            masterGain = 0.95f
        )
    }

    // =========================================================================
    // 4. VOICE CONVERSATION & BATTERY MILESTONES
    // =========================================================================

    /** 6 expressive pondering & answering prosodies when user asks a question */
    fun playReplyToQuestion() {
        val phrase = when (Random.nextInt(6)) {
            0 -> listOf(
                // "Hmmmm... uh-huh!"
                Syllable(330f, 345f, 320f, 270, Vowel.HUM, Vowel.HUM, dipAfterMs = 80, dipFloor = 0.05f),
                Syllable(410f, 390f, durationMs = 135, startVowel = Vowel.AA, dipAfterMs = 35, dipFloor = 0.15f),
                Syllable(480f, 590f, 550f, 280, Vowel.AA, Vowel.II, vibratoDepth = 0.018f)
            )
            1 -> listOf(
                // Quizzical "Huuuh~? mm-hm!"
                Syllable(390f, 640f, 490f, 250, Vowel.UU, Vowel.EE, dipAfterMs = 75, dipFloor = 0.05f),
                Syllable(460f, 420f, durationMs = 125, startVowel = Vowel.HUM, dipAfterMs = 30, dipFloor = 0.18f),
                Syllable(510f, 560f, durationMs = 230, startVowel = Vowel.II, vibratoDepth = 0.018f)
            )
            2 -> listOf(
                // "Mm-hmmm??" rising curiosity
                Syllable(380f, 415f, durationMs = 140, startVowel = Vowel.HUM, dipAfterMs = 38, dipFloor = 0.15f),
                Syllable(430f, 670f, 520f, 330, Vowel.OO, Vowel.II, vibratoDepth = 0.020f)
            )
            3 -> listOf(
                // Playful "Nuh-uh-hm!" / head-shake opinion
                Syllable(490f, 450f, durationMs = 120, startVowel = Vowel.AA, dipAfterMs = 28, dipFloor = 0.14f),
                Syllable(450f, 410f, durationMs = 120, startVowel = Vowel.OO, dipAfterMs = 28, dipFloor = 0.14f),
                Syllable(480f, 610f, 550f, 250, Vowel.HUM, Vowel.II, vibratoDepth = 0.018f)
            )
            4 -> listOf(
                // "Ohh... uh-huh!"
                Syllable(540f, 420f, 490f, 260, Vowel.OO, Vowel.AA, dipAfterMs = 70, dipFloor = 0.06f),
                Syllable(400f, 430f, durationMs = 120, startVowel = Vowel.UU, dipAfterMs = 32, dipFloor = 0.16f),
                Syllable(500f, 545f, durationMs = 250, startVowel = Vowel.HUM, vibratoDepth = 0.018f)
            )
            else -> listOf(
                // Thoughtful "Mmmm... iii-o!"
                Syllable(310f, 325f, durationMs = 280, startVowel = Vowel.HUM, dipAfterMs = 75, dipFloor = 0.05f),
                Syllable(560f, 650f, durationMs = 150, startVowel = Vowel.II, dipAfterMs = 30, dipFloor = 0.20f),
                Syllable(580f, 470f, durationMs = 230, startVowel = Vowel.OO, vibratoDepth = 0.018f)
            )
        }
        playPhrase(phrase, masterGain = 0.97f)
    }

    /** 4 enthusiastic cheers when user speaks loudly/excitedly */
    fun playReplyToExcitement() {
        val phrase = when (Random.nextInt(4)) {
            0 -> listOf(
                Syllable(440f, 520f, durationMs = 125, startVowel = Vowel.OO, dipAfterMs = 28, dipFloor = 0.18f),
                Syllable(540f, 640f, durationMs = 130, startVowel = Vowel.AA, dipAfterMs = 28, dipFloor = 0.18f),
                Syllable(660f, 820f, 760f, 320, Vowel.II, Vowel.AA, vibratoDepth = 0.022f)
            )
            1 -> listOf(
                // "Woooah-hiii!!"
                Syllable(400f, 720f, 580f, 320, Vowel.UU, Vowel.AA, dipAfterMs = 30, dipFloor = 0.22f),
                Syllable(720f, 810f, durationMs = 240, startVowel = Vowel.II, vibratoDepth = 0.024f)
            )
            2 -> listOf(
                // Happy laugh "ha-ha-hiii!"
                Syllable(540f, 590f, durationMs = 105, startVowel = Vowel.AA, dipAfterMs = 28, dipFloor = 0.12f),
                Syllable(590f, 650f, durationMs = 105, startVowel = Vowel.AA, dipAfterMs = 28, dipFloor = 0.12f),
                Syllable(680f, 770f, durationMs = 280, startVowel = Vowel.II, vibratoDepth = 0.022f)
            )
            else -> listOf(
                Syllable(480f, 740f, 640f, 220, Vowel.EE, Vowel.II, dipAfterMs = 32, dipFloor = 0.18f),
                Syllable(690f, 780f, 750f, 290, Vowel.II, Vowel.OO, vibratoDepth = 0.022f)
            )
        }
        playPhrase(phrase, masterGain = 0.98f)
    }

    /** Varied vowel-rich conversational humming replies */
    fun playReplyToChat(syllableHint: Int = 2, gentle: Boolean = false) {
        val gain = if (gentle) 0.80f else 0.95f
        val base = (if (gentle) 340f else 410f) + Random.nextFloat() * 55f
        val vowels = arrayOf(Vowel.HUM, Vowel.OO, Vowel.AA, Vowel.EE, Vowel.II, Vowel.UU)
        val count = syllableHint.coerceIn(2, 5)

        val list = ArrayList<Syllable>(count)
        for (i in 0 until count) {
            val v1 = vowels[Random.nextInt(vowels.size)]
            val v2 = if (Random.nextBoolean()) vowels[Random.nextInt(vowels.size)] else v1
            val isLast = i == count - 1
            if (!isLast) {
                val stepPitch = base * (0.94f + Random.nextFloat() * 0.28f)
                list.add(
                    Syllable(
                        startHz = stepPitch,
                        endHz = stepPitch * (if (i % 2 == 0) 1.12f else 0.90f),
                        durationMs = 135 + Random.nextInt(55),
                        startVowel = v1,
                        endVowel = v2,
                        dipAfterMs = 36,
                        dipFloor = 0.16f
                    )
                )
            } else {
                val upEnd = Random.nextBoolean()
                list.add(
                    Syllable(
                        startHz = base * 1.08f,
                        midHz = base * (if (upEnd) 1.28f else 0.98f),
                        endHz = base * (if (upEnd) 1.22f else 0.84f),
                        durationMs = 285,
                        startVowel = v1,
                        endVowel = if (upEnd) Vowel.II else Vowel.OO,
                        vibratoDepth = 0.018f
                    )
                )
            }
        }
        playPhrase(list, masterGain = gain)
    }

    /** Celebratory 100% battery fanfare ("ta-da-da-daaaa~!") */
    fun playChargeComplete() {
        playPhrase(
            listOf(
                Syllable(392f, 400f, durationMs = 145, startVowel = Vowel.OO, dipAfterMs = 32, dipFloor = 0.20f),
                Syllable(494f, 502f, durationMs = 145, startVowel = Vowel.AA, dipAfterMs = 32, dipFloor = 0.20f),
                Syllable(587f, 596f, durationMs = 155, startVowel = Vowel.EE, dipAfterMs = 35, dipFloor = 0.20f),
                Syllable(784f, 795f, 810f, 520, Vowel.AA, Vowel.II, vibratoDepth = 0.022f)
            ),
            masterGain = 0.99f
        )
    }

    /** Cozy sleepy yawn-sigh when drifting into charging sleep */
    fun playSleepySigh() {
        playPhrase(
            listOf(
                Syllable(420f, 265f, 365f, 560, Vowel.AA, Vowel.HUM, vibratoDepth = 0.012f)
            ),
            masterGain = 0.72f
        )
    }

    /** Morning stretch & big cute yawn ("uuu-aaaaah-mmm... hii!") for 06:00-09:30 wake-ups */
    fun playMorningYawn() {
        playPhrase(
            listOf(
                Syllable(320f, 560f, 470f, 420, Vowel.UU, Vowel.AA, vibratoDepth = 0.016f, dipAfterMs = 35, dipFloor = 0.25f),
                Syllable(540f, 275f, 390f, 480, Vowel.AA, Vowel.HUM, vibratoDepth = 0.014f, dipAfterMs = 90, dipFloor = 0.08f),
                Syllable(440f, 640f, 550f, 210, Vowel.OO, Vowel.II, vibratoDepth = 0.020f)
            ),
            masterGain = 0.90f
        )
    }

    /** Soft whispered greeting for late-night quiet hours */
    fun playQuietNightHello() {
        playPhrase(
            listOf(
                Syllable(310f, 355f, durationMs = 150, startVowel = Vowel.HUM, endVowel = Vowel.OO, dipAfterMs = 35, dipFloor = 0.22f),
                Syllable(370f, 445f, 415f, 320, Vowel.OO, Vowel.HUM, vibratoDepth = 0.014f)
            ),
            masterGain = 0.62f
        )
    }

    /** Tired, droopy low-battery (<20%) hungry sigh when opened manually off-charger */
    fun playHungrySigh() {
        playPhrase(
            listOf(
                Syllable(380f, 290f, 330f, 260, Vowel.UU, Vowel.OO, dipAfterMs = 45, dipFloor = 0.14f),
                Syllable(305f, 220f, 255f, 460, Vowel.OO, Vowel.HUM, vibratoDepth = 0.018f, vibratoHz = 4.6f)
            ),
            masterGain = 0.84f
        )
    }

    /** Delighted "nom-nom-nom-aaah~!" energy feeding sound when snapping onto the charger! */
    fun playEnergyNomNom() {
        playPhrase(
            listOf(
                Syllable(370f, 450f, durationMs = 105, startVowel = Vowel.OO, endVowel = Vowel.AA, dipAfterMs = 26, dipFloor = 0.14f),
                Syllable(410f, 495f, durationMs = 105, startVowel = Vowel.OO, endVowel = Vowel.AA, dipAfterMs = 26, dipFloor = 0.14f),
                Syllable(455f, 545f, durationMs = 110, startVowel = Vowel.OO, endVowel = Vowel.AA, dipAfterMs = 30, dipFloor = 0.16f),
                Syllable(560f, 740f, 680f, 340, Vowel.AA, Vowel.II, vibratoDepth = 0.022f)
            ),
            masterGain = 0.96f
        )
    }

    /** Warm tired "pheeew~" sigh if wireless charging puck gets warm */
    fun playOverheatPhew() {
        playPhrase(
            listOf(
                Syllable(510f, 295f, 380f, 480, Vowel.EE, Vowel.UU, vibratoDepth = 0.016f)
            ),
            masterGain = 0.82f,
            skipIfBusy = true
        )
    }

    /** Short curious chirp while tracking slow rotary bezel movement */
    fun playBezelFollowChirp() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBezelChirpMs < 920L) return
        lastBezelChirpMs = now
        val base = 430f + Random.nextFloat() * 140f
        playPhrase(
            listOf(
                Syllable(base, base * 1.24f, durationMs = 115, startVowel = Vowel.OO, endVowel = Vowel.II)
            ),
            masterGain = 0.78f,
            skipIfBusy = true
        )
    }

    /** Bubbly tickle giggle when user spins the Galaxy Watch bezel rapidly! */
    fun playBezelTickle() {
        playPhrase(
            listOf(
                Syllable(520f, 600f, durationMs = 85, startVowel = Vowel.II, dipAfterMs = 22, dipFloor = 0.12f),
                Syllable(580f, 670f, durationMs = 85, startVowel = Vowel.EE, dipAfterMs = 22, dipFloor = 0.12f),
                Syllable(630f, 730f, durationMs = 85, startVowel = Vowel.II, dipAfterMs = 22, dipFloor = 0.12f),
                Syllable(690f, 840f, 790f, 260, Vowel.II, Vowel.AA, vibratoDepth = 0.028f, vibratoHz = 8.0f)
            ),
            masterGain = 0.95f
        )
    }

    /** Wide-eyed "oooooh~?!" when ambient room light suddenly turns off */
    fun playDarkSurprise() {
        playPhrase(
            listOf(
                Syllable(360f, 590f, 490f, 390, Vowel.UU, Vowel.OO, vibratoDepth = 0.018f)
            ),
            masterGain = 0.86f
        )
    }

    /** Dazzled "eep-mm!" squint when bright light suddenly hits the watch */
    fun playBrightSquint() {
        playPhrase(
            listOf(
                Syllable(680f, 510f, durationMs = 120, startVowel = Vowel.II, endVowel = Vowel.EE, dipAfterMs = 24, dipFloor = 0.15f),
                Syllable(460f, 380f, durationMs = 160, startVowel = Vowel.HUM)
            ),
            masterGain = 0.88f
        )
    }

    /**
     * "Sing Along" melody & whistle imitation!
     * Transposes the user's hummed or whistled musical contour into Chargy's sweet vocal range
     * while preserving exact musical pitch intervals.
     */
    fun playImitatedMelody(notes: List<VoiceListener.MelodyNote>) {
        if (notes.isEmpty()) return
        val avgHz = notes.map { it.pitchHz }.average().toFloat().coerceAtLeast(100f)
        // Octave-shift so average note lands cleanly around Chargy's ~520Hz vocal sweet spot
        var scale = 1f
        while (avgHz * scale < 370f) scale *= 2f
        while (avgHz * scale > 740f) scale *= 0.5f

        val singingVowels = arrayOf(Vowel.OO, Vowel.AA, Vowel.II, Vowel.EE)
        val syllables = ArrayList<Syllable>(notes.size)
        for (i in notes.indices) {
            val n = notes[i]
            val targetHz = (n.pitchHz * scale).coerceIn(280f, 1180f)
            val isLast = i == notes.lastIndex
            val vStart = singingVowels[i % singingVowels.size]
            val vEnd = if (isLast) Vowel.II else vStart
            syllables.add(
                Syllable(
                    startHz = targetHz * 0.985f,
                    midHz = targetHz * (if (isLast) 1.03f else 1.0f),
                    endHz = targetHz,
                    durationMs = if (isLast) (n.durationMs + 90).coerceIn(200, 560) else n.durationMs.coerceIn(115, 420),
                    startVowel = vStart,
                    endVowel = vEnd,
                    vibratoDepth = if (isLast) 0.022f else 0.015f,
                    vibratoHz = 5.8f,
                    dipAfterMs = if (isLast) 0 else 28,
                    dipFloor = 0.18f
                )
            )
        }
        playPhrase(syllables, masterGain = 0.96f)
    }

    // =========================================================================
    // 5. TWO-FORMANT STATIC RENDERER + FULL-SCALE PEAK NORMALIZATION
    // =========================================================================

    private fun renderAndPlayStatic(syllables: List<Syllable>, masterGain: Float) {
        if (syllables.isEmpty()) return

        var totalMs = 0
        for (s in syllables) {
            totalMs += s.durationMs + s.dipAfterMs
        }
        val totalSamples = ((totalMs.toLong() * SAMPLE_RATE) / 1000L).toInt().coerceAtLeast(256)
        val rawFloat = FloatArray(totalSamples)
        val totalEnvFrames = ((totalMs * ENV_FPS) / 1000).coerceAtLeast(1)
        val envTimeline = FloatArray(totalEnvFrames)

        val phraseFadeIn = ((0.020f * SAMPLE_RATE).toInt()).coerceAtMost(totalSamples / 3).coerceAtLeast(1)
        val phraseFadeOut = ((0.042f * SAMPLE_RATE).toInt()).coerceAtMost(totalSamples / 2).coerceAtLeast(1)

        var phase = 0.0
        var vibPhase = 0.0

        // Two parallel Chamberlin state-variable resonators for F1 & F2 vowel formants
        var svf1Low = 0f
        var svf1Band = 0f
        var svf2Low = 0f
        var svf2Band = 0f

        var writeCursor = 0
        var maxPeak = 0.001f

        for (idx in syllables.indices) {
            val syl = syllables[idx]
            val sylSamples = ((syl.durationMs.toLong() * SAMPLE_RATE) / 1000L).toInt().coerceAtLeast(1)
            val dipSamples = ((syl.dipAfterMs.toLong() * SAMPLE_RATE) / 1000L).toInt().coerceAtLeast(0)
            val nextSyl = syllables.getOrNull(idx + 1)
            val prevSyl = syllables.getOrNull(idx - 1)

            val entryFloor = prevSyl?.dipFloor ?: 1f
            val entryRamp = if (prevSyl != null && prevSyl.dipAfterMs > 0) {
                ((0.018f * SAMPLE_RATE).toInt()).coerceAtMost(sylSamples / 2)
            } else {
                0
            }

            // Syllable body
            for (i in 0 until sylSamples) {
                if (writeCursor >= totalSamples) break
                val t = i.toFloat() / sylSamples.toFloat()
                val omt = 1f - t
                val baseHz = omt * omt * syl.startHz + 2f * omt * t * syl.midHz + t * t * syl.endHz

                vibPhase += (2.0 * PI * syl.vibratoHz) / SAMPLE_RATE
                val vibRamp = (t * 1.8f).coerceAtMost(1f)
                val freq = (baseHz * (1f + sin(vibPhase).toFloat() * syl.vibratoDepth * vibRamp)).coerceIn(120f, 1900f)

                phase += (2.0 * PI * freq) / SAMPLE_RATE
                if (phase > 2.0 * PI) phase -= 2.0 * PI

                // Smooth vowel formant interpolation (startVowel -> endVowel)
                val smoothVowel = 0.5f * (1f - cos(PI.toFloat() * t))
                val f1 = syl.startVowel.f1Hz + (syl.endVowel.f1Hz - syl.startVowel.f1Hz) * smoothVowel
                val f2 = syl.startVowel.f2Hz + (syl.endVowel.f2Hz - syl.startVowel.f2Hz) * smoothVowel

                var amp = syl.weight
                if (i < entryRamp && entryRamp > 0) {
                    val r = i.toFloat() / entryRamp.toFloat()
                    val s = 0.5f * (1f - cos(PI.toFloat() * r))
                    amp *= (entryFloor + (1f - entryFloor) * s)
                }

                val sample = synthFormantSample(
                    phase = phase,
                    f1Hz = f1,
                    f2Hz = f2,
                    svfState = { glottal, c1, c2 ->
                        svf1Low += c1 * svf1Band
                        val h1 = glottal - svf1Low - 0.34f * svf1Band
                        svf1Band += c1 * h1

                        svf2Low += c2 * svf2Band
                        val h2 = glottal - svf2Low - 0.28f * svf2Band
                        svf2Band += c2 * h2

                        svf1Band * 0.62f + svf2Band * 0.44f + svf1Low * 0.28f
                    }
                )

                val out = applyOuterEnvelope(sample * amp, writeCursor, totalSamples, phraseFadeIn, phraseFadeOut, envTimeline, amp)
                rawFloat[writeCursor] = out
                val a = abs(out)
                if (a > maxPeak) maxPeak = a
                writeCursor++
            }

            // Smooth consonant valley bridge into next syllable
            if (dipSamples > 0 && nextSyl != null) {
                for (i in 0 until dipSamples) {
                    if (writeCursor >= totalSamples) break
                    val t = i.toFloat() / dipSamples.toFloat()
                    val bridge = 0.5f * (1f - cos(PI.toFloat() * t))
                    val freq = (syl.endHz + (nextSyl.startHz - syl.endHz) * bridge).coerceIn(120f, 1900f)

                    phase += (2.0 * PI * freq) / SAMPLE_RATE
                    if (phase > 2.0 * PI) phase -= 2.0 * PI

                    val f1 = syl.endVowel.f1Hz + (nextSyl.startVowel.f1Hz - syl.endVowel.f1Hz) * bridge
                    val f2 = syl.endVowel.f2Hz + (nextSyl.startVowel.f2Hz - syl.endVowel.f2Hz) * bridge

                    val valley = 0.5f * (1f + cos(PI.toFloat() * t))
                    val amp = syl.weight * (syl.dipFloor + (1f - syl.dipFloor) * valley)

                    val sample = synthFormantSample(
                        phase = phase,
                        f1Hz = f1,
                        f2Hz = f2,
                        svfState = { glottal, c1, c2 ->
                            svf1Low += c1 * svf1Band
                            val h1 = glottal - svf1Low - 0.34f * svf1Band
                            svf1Band += c1 * h1

                            svf2Low += c2 * svf2Band
                            val h2 = glottal - svf2Low - 0.28f * svf2Band
                            svf2Band += c2 * h2

                            svf1Band * 0.62f + svf2Band * 0.44f + svf1Low * 0.28f
                        }
                    )

                    val out = applyOuterEnvelope(sample * amp, writeCursor, totalSamples, phraseFadeIn, phraseFadeOut, envTimeline, amp)
                    rawFloat[writeCursor] = out
                    val a = abs(out)
                    if (a > maxPeak) maxPeak = a
                    writeCursor++
                }
            }
        }

        // Normalize buffer cleanly to full 16-bit dynamic range (32000 * masterGain) -> LOUD & ZERO CLIPPING!
        val pcm = ShortArray(totalSamples)
        val normScale = (32000f * masterGain.coerceIn(0.1f, 1f)) / maxPeak
        for (i in 0 until totalSamples) {
            pcm[i] = (rawFloat[i] * normScale).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

        releaseActiveTrack()

        val byteCount = pcm.size * 2
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(byteCount)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        } catch (_: Throwable) {
            return
        }

        try {
            track.setVolume(AudioTrack.getMaxVolume())
            val written = track.write(pcm, 0, pcm.size)
            if (written > 0) {
                envFrames = envTimeline
                val now = SystemClock.elapsedRealtime()
                playStartMs = now
                playDurationMs = totalMs.toLong()
                lastPlayEndMs = now + totalMs.toLong()
                activeTrack = track
                track.play()
            } else {
                track.release()
            }
        } catch (_: Throwable) {
            try {
                track.release()
            } catch (_: Throwable) {
            }
        }
    }

    private inline fun synthFormantSample(
        phase: Double,
        f1Hz: Float,
        f2Hz: Float,
        svfState: (glottal: Float, c1: Float, c2: Float) -> Float
    ): Float {
        // Rich noise-free glottal cord harmonics projecting strongly on smartwatch micro-speakers
        val h1 = sin(phase).toFloat()
        val h2 = sin(2.0 * phase).toFloat()
        val glottal = h1 * 0.85f +
            h2 * 0.72f +
            sin(3.0 * phase).toFloat() * 0.50f +
            sin(4.0 * phase).toFloat() * 0.30f +
            sin(5.0 * phase).toFloat() * 0.15f +
            sin(6.0 * phase).toFloat() * 0.07f

        val c1 = (2.0 * sin(PI * f1Hz.coerceIn(220f, 1200f) / SAMPLE_RATE)).toFloat().coerceIn(0.02f, 0.45f)
        val c2 = (2.0 * sin(PI * f2Hz.coerceIn(600f, 2600f) / SAMPLE_RATE)).toFloat().coerceIn(0.05f, 0.65f)

        val formantOut = svfState(glottal, c1, c2)
        // Blend crisp vowel formants with warm fundamental+octave body
        return formantOut * 0.78f + (h1 * 0.22f + h2 * 0.26f)
    }

    private fun applyOuterEnvelope(
        sample: Float,
        sampleIndex: Int,
        totalSamples: Int,
        fadeInSamples: Int,
        fadeOutSamples: Int,
        envTimeline: FloatArray,
        visualWeight: Float
    ): Float {
        val outerFade = when {
            sampleIndex < fadeInSamples -> {
                val a = sampleIndex.toFloat() / fadeInSamples.toFloat()
                0.5f * (1f - cos(PI.toFloat() * a))
            }
            sampleIndex > totalSamples - fadeOutSamples -> {
                val r = (totalSamples - sampleIndex).toFloat() / fadeOutSamples.toFloat()
                0.5f * (1f - cos(PI.toFloat() * r))
            }
            else -> 1f
        }

        val envIdx = ((sampleIndex.toLong() * ENV_FPS) / SAMPLE_RATE).toInt()
        val vis = (visualWeight * outerFade).coerceIn(0f, 1f)
        if (envIdx in envTimeline.indices && vis > envTimeline[envIdx]) {
            envTimeline[envIdx] = vis
        }
        return sample * outerFade
    }

    private fun releaseActiveTrack() {
        val prev = activeTrack ?: return
        activeTrack = null
        lastPlayEndMs = SystemClock.elapsedRealtime()
        playDurationMs = 0L
        try {
            if (prev.playState == AudioTrack.PLAYSTATE_PLAYING) {
                prev.pause()
                prev.flush()
            }
        } catch (_: Throwable) {
        }
        try {
            prev.release()
        } catch (_: Throwable) {
        }
    }
}
