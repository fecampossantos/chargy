package com.chargy.pet.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Lightweight, 100% offline real-time voice & prosody listener for Samsung Galaxy Watch.
 *
 * Detects:
 * - Live voice amplitude (so the eyes visibly listen and react as you speak)
 * - Utterance boundaries (voice activity detection with adaptive ambient noise floor)
 * - Question intonation (rising pitch contour at the end of a spoken phrase -> "hmm? mm-hm!")
 * - Excited/loud speech vs soft/gentle speech vs multi-syllable conversation
 */
class VoiceListener(
    private val context: Context,
    private val synthesizer: HummingSynthesizer,
    private val listener: Listener
) {

    data class Utterance(
        val durationMs: Long,
        val isQuestion: Boolean,
        val isExcited: Boolean,
        val isGentle: Boolean,
        val syllableEstimate: Int
    )

    interface Listener {
        fun onVoiceLevelChanged(level: Float, speaking: Boolean)
        fun onUtteranceDetected(utterance: Utterance)
    }

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val FRAME_SAMPLES = 512 // 32ms per analysis frame
        private const val SILENCE_HANGOVER_MS = 470L
        private const val MIN_SPEECH_MS = 210L
        private const val MAX_SPEECH_MS = 6500L
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var running = false

    private var recordThread: Thread? = null

    fun hasMicPermission(): Boolean {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun start() {
        if (running || !hasMicPermission()) return
        running = true
        recordThread = Thread({ runCaptureLoop() }, "ChargyVoiceListener").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        recordThread?.interrupt()
        recordThread = null
    }

    @SuppressLint("MissingPermission")
    private fun runCaptureLoop() {
        if (!hasMicPermission()) {
            running = false
            return
        }

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SAMPLES * 4)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
        } catch (_: Throwable) {
            running = false
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            running = false
            return
        }

        try {
            recorder.startRecording()
        } catch (_: Throwable) {
            recorder.release()
            running = false
            return
        }

        val frame = ShortArray(FRAME_SAMPLES)
        val normFrame = FloatArray(FRAME_SAMPLES)

        var noiseFloor = 0.008f
        var inSpeech = false
        var speechStartMs = 0L
        var lastVoiceFrameMs = 0L

        val pitchSamples = ArrayList<Float>(64)
        val rmsSamples = ArrayList<Float>(128)
        var syllablePeaks = 0
        var prevAboveSyllable = false

        try {
            while (running && !Thread.currentThread().isInterrupted) {
                val read = recorder.read(frame, 0, FRAME_SAMPLES)
                if (read <= 0) continue

                // Ignore mic completely while Chargy is humming + acoustic echo cooldown
                if (synthesizer.isSpeakingOrCoolingDown()) {
                    if (inSpeech) {
                        inSpeech = false
                        pitchSamples.clear()
                        rmsSamples.clear()
                        dispatchLevel(0f, false)
                    }
                    continue
                }

                // Compute normalized RMS and zero-crossing rate
                var sumSq = 0f
                var zeroCrossings = 0
                var prevSample = 0f
                for (i in 0 until read) {
                    val s = frame[i] / 32768f
                    normFrame[i] = s
                    sumSq += s * s
                    if (i > 0 && ((s >= 0f && prevSample < 0f) || (s < 0f && prevSample >= 0f))) {
                        zeroCrossings++
                    }
                    prevSample = s
                }
                val rms = sqrt(sumSq / read)
                val zcr = zeroCrossings.toFloat() / read.toFloat()

                // Adaptive ambient noise tracking when not speaking
                if (!inSpeech) {
                    noiseFloor = if (rms < noiseFloor) {
                        noiseFloor * 0.94f + rms * 0.06f
                    } else {
                        noiseFloor * 0.995f + rms * 0.005f
                    }
                    noiseFloor = noiseFloor.coerceIn(0.0035f, 0.035f)
                }

                val triggerThreshold = max(noiseFloor * 2.8f, 0.016f)
                val sustainThreshold = max(noiseFloor * 1.9f, 0.011f)
                val isVoiceFrame = (rms > if (inSpeech) sustainThreshold else triggerThreshold) && zcr < 0.38f

                val now = SystemClock.elapsedRealtime()
                val visualLevel = ((rms - noiseFloor) / 0.085f).coerceIn(0f, 1f)

                if (isVoiceFrame) {
                    if (!inSpeech) {
                        inSpeech = true
                        speechStartMs = now
                        pitchSamples.clear()
                        rmsSamples.clear()
                        syllablePeaks = 1
                        prevAboveSyllable = true
                    }
                    lastVoiceFrameMs = now
                    rmsSamples.add(rms)

                    // Count syllable rhythm pulses
                    val sylThresh = triggerThreshold * 1.25f
                    if (rms > sylThresh && !prevAboveSyllable) {
                        syllablePeaks++
                    }
                    prevAboveSyllable = rms > sylThresh

                    // Estimate vocal fundamental pitch (85Hz..420Hz) on voiced frames
                    if (zcr < 0.22f && rms > triggerThreshold) {
                        val f0 = estimatePitchHz(normFrame, read)
                        if (f0 > 0f) {
                            pitchSamples.add(f0)
                        }
                    }

                    dispatchLevel(visualLevel, true)

                    // Cap ultra-long continuous noise/talk so Chargy still replies naturally
                    if (now - speechStartMs > MAX_SPEECH_MS) {
                        finishUtterance(now - speechStartMs, pitchSamples, rmsSamples, noiseFloor, syllablePeaks)
                        inSpeech = false
                    }
                } else if (inSpeech) {
                    dispatchLevel(visualLevel * 0.5f, true)
                    if (now - lastVoiceFrameMs >= SILENCE_HANGOVER_MS) {
                        val speechDuration = lastVoiceFrameMs - speechStartMs
                        if (speechDuration >= MIN_SPEECH_MS && rmsSamples.size >= 4) {
                            finishUtterance(speechDuration, pitchSamples, rmsSamples, noiseFloor, syllablePeaks)
                        }
                        inSpeech = false
                        dispatchLevel(0f, false)
                    }
                } else {
                    dispatchLevel(0f, false)
                }
            }
        } catch (_: Throwable) {
        } finally {
            try {
                recorder.stop()
            } catch (_: Throwable) {
            }
            recorder.release()
        }
    }

    private fun finishUtterance(
        durationMs: Long,
        pitches: List<Float>,
        rmsValues: List<Float>,
        noiseFloor: Float,
        syllablePeaks: Int
    ) {
        var peakRms = 0f
        var sumRms = 0f
        for (r in rmsValues) {
            if (r > peakRms) peakRms = r
            sumRms += r
        }
        val avgRms = if (rmsValues.isNotEmpty()) sumRms / rmsValues.size else 0f

        // Detect rising terminal pitch ("question intonation")
        var isQuestion = false
        if (pitches.size >= 4) {
            val split = (pitches.size * 0.65f).toInt().coerceIn(1, pitches.size - 1)
            val bodyPitch = median(pitches.subList(0, split))
            val tailPitch = median(pitches.subList(split, pitches.size))
            val tailPeak = pitches.subList(split, pitches.size).maxOrNull() ?: tailPitch

            // Classic question inflection: tail pitch rises >8.5% above body or strong upward glide
            if (tailPitch > bodyPitch * 1.085f || (tailPeak > bodyPitch * 1.15f && pitches.last() > bodyPitch * 1.05f)) {
                isQuestion = true
            }
        } else if (durationMs in 320L..1450L && rmsValues.size >= 5) {
            // Fallback prosody cue when pitch frames are sparse: rising energy inflection at phrase end
            val mid = rmsValues.size / 2
            val firstAvg = rmsValues.subList(0, mid).average().toFloat()
            val secondAvg = rmsValues.subList(mid, rmsValues.size).average().toFloat()
            if (secondAvg > firstAvg * 1.18f) {
                isQuestion = true
            }
        }

        val isExcited = peakRms > max(noiseFloor * 8.0f, 0.085f) && avgRms > 0.048f
        val isGentle = !isExcited && peakRms < max(noiseFloor * 4.5f, 0.042f)
        val syllables = syllablePeaks.coerceIn(2, 5)

        val utterance = Utterance(
            durationMs = durationMs,
            isQuestion = isQuestion,
            isExcited = isExcited,
            isGentle = isGentle,
            syllableEstimate = syllables
        )

        mainHandler.post {
            listener.onUtteranceDetected(utterance)
        }
    }

    private fun dispatchLevel(level: Float, speaking: Boolean) {
        mainHandler.post {
            listener.onVoiceLevelChanged(level, speaking)
        }
    }

    /**
     * Normalized autocorrelation pitch tracker in human vocal range (85 Hz .. 420 Hz).
     */
    private fun estimatePitchHz(samples: FloatArray, length: Int): Float {
        val minLag = SAMPLE_RATE / 420 // ~38 samples
        val maxLag = minOf(SAMPLE_RATE / 85, length / 2) // ~188 samples
        if (maxLag <= minLag) return 0f

        // Remove DC offset
        var mean = 0f
        for (i in 0 until length) mean += samples[i]
        mean /= length

        var bestCorr = 0f
        var bestLag = -1

        for (lag in minLag..maxLag) {
            var cross = 0f
            var normA = 0f
            var normB = 0f
            val limit = length - lag
            var i = 0
            while (i < limit) {
                val a = samples[i] - mean
                val b = samples[i + lag] - mean
                cross += a * b
                normA += a * a
                normB += b * b
                i += 2 // 2x decimation keeps autocorrelation <0.03ms per frame on watch CPU
            }
            val denom = sqrt(normA * normB)
            if (denom > 1e-6f) {
                val corr = cross / denom
                if (corr > bestCorr) {
                    bestCorr = corr
                    bestLag = lag
                }
            }
        }

        return if (bestCorr >= 0.52f && bestLag > 0 && abs(bestLag) > 0) {
            SAMPLE_RATE.toFloat() / bestLag.toFloat()
        } else {
            0f
        }
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5f
    }
}
