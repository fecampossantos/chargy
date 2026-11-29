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
 * Lightweight, 100% offline real-time voice, prosody & melody/whistle listener for Samsung Galaxy Watch.
 *
 * Detects:
 * - Live voice amplitude (so the eyes visibly listen and react as you speak)
 * - Utterance boundaries (voice activity detection with adaptive ambient noise floor)
 * - Sung melodies & whistles ("Sing Along" -> extracts musical note contours to imitate!)
 * - Question intonation (rising pitch contour at the end of a spoken phrase -> "hmm? mm-hm!")
 * - Excited/loud speech vs soft/gentle speech vs multi-syllable conversation
 */
class VoiceListener(
    private val context: Context,
    private val synthesizer: HummingSynthesizer,
    private val listener: Listener
) {

    data class MelodyNote(
        val pitchHz: Float,
        val durationMs: Int
    )

    data class Utterance(
        val durationMs: Long,
        val isQuestion: Boolean,
        val isExcited: Boolean,
        val isGentle: Boolean,
        val syllableEstimate: Int,
        val isMelody: Boolean = false,
        val melodyNotes: List<MelodyNote> = emptyList()
    )

    interface Listener {
        fun onVoiceLevelChanged(level: Float, speaking: Boolean)
        fun onUtteranceDetected(utterance: Utterance)
    }

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val FRAME_SAMPLES = 512 // 32ms per analysis frame
        private const val FRAME_MS = 32
        private const val SILENCE_HANGOVER_MS = 480L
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

        val speechPitchSamples = ArrayList<Float>(64)
        val timelinePitches = ArrayList<Float>(160)
        val timelineCorrs = ArrayList<Float>(160)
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
                        speechPitchSamples.clear()
                        timelinePitches.clear()
                        timelineCorrs.clear()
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

                val triggerThreshold = max(noiseFloor * 2.8f, 0.015f)
                val sustainThreshold = max(noiseFloor * 1.9f, 0.010f)
                val isVoiceFrame = (rms > if (inSpeech) sustainThreshold else triggerThreshold) && zcr < 0.38f

                val now = SystemClock.elapsedRealtime()
                val visualLevel = ((rms - noiseFloor) / 0.085f).coerceIn(0f, 1f)

                if (isVoiceFrame) {
                    if (!inSpeech) {
                        inSpeech = true
                        speechStartMs = now
                        speechPitchSamples.clear()
                        timelinePitches.clear()
                        timelineCorrs.clear()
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

                    // Estimate fundamental pitch (95Hz..1850Hz covers speech, singing, and whistling!)
                    if (zcr < 0.34f && rms > sustainThreshold) {
                        val (f0, corr) = estimatePitchAndClarity(normFrame, read)
                        if (f0 > 0f) {
                            timelinePitches.add(f0)
                            timelineCorrs.add(corr)
                            if (f0 <= 460f) {
                                speechPitchSamples.add(f0)
                            }
                        } else {
                            timelinePitches.add(0f)
                            timelineCorrs.add(0f)
                        }
                    } else {
                        timelinePitches.add(0f)
                        timelineCorrs.add(0f)
                    }

                    dispatchLevel(visualLevel, true)

                    // Cap ultra-long continuous noise/talk so Chargy still replies naturally
                    if (now - speechStartMs > MAX_SPEECH_MS) {
                        finishUtterance(
                            now - speechStartMs,
                            speechPitchSamples,
                            timelinePitches,
                            timelineCorrs,
                            rmsSamples,
                            noiseFloor,
                            syllablePeaks
                        )
                        inSpeech = false
                    }
                } else if (inSpeech) {
                    timelinePitches.add(0f)
                    timelineCorrs.add(0f)
                    dispatchLevel(visualLevel * 0.5f, true)
                    if (now - lastVoiceFrameMs >= SILENCE_HANGOVER_MS) {
                        val speechDuration = lastVoiceFrameMs - speechStartMs
                        if (speechDuration >= MIN_SPEECH_MS && rmsSamples.size >= 4) {
                            finishUtterance(
                                speechDuration,
                                speechPitchSamples,
                                timelinePitches,
                                timelineCorrs,
                                rmsSamples,
                                noiseFloor,
                                syllablePeaks
                            )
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
        speechPitches: List<Float>,
        timelinePitches: List<Float>,
        timelineCorrs: List<Float>,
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

        // 1. Check for Sung Melody or Whistle ("Sing Along")
        val (isMelody, melodyNotes) = analyzeMelodyOrWhistle(timelinePitches, timelineCorrs, rmsValues.size)

        // 2. Detect rising terminal pitch ("question intonation") when not singing
        var isQuestion = false
        if (!isMelody) {
            if (speechPitches.size >= 4) {
                val split = (speechPitches.size * 0.65f).toInt().coerceIn(1, speechPitches.size - 1)
                val bodyPitch = median(speechPitches.subList(0, split))
                val tailPitch = median(speechPitches.subList(split, speechPitches.size))
                val tailPeak = speechPitches.subList(split, speechPitches.size).maxOrNull() ?: tailPitch

                if (tailPitch > bodyPitch * 1.085f || (tailPeak > bodyPitch * 1.15f && speechPitches.last() > bodyPitch * 1.05f)) {
                    isQuestion = true
                }
            } else if (durationMs in 320L..1450L && rmsValues.size >= 5) {
                val mid = rmsValues.size / 2
                val firstAvg = rmsValues.subList(0, mid).average().toFloat()
                val secondAvg = rmsValues.subList(mid, rmsValues.size).average().toFloat()
                if (secondAvg > firstAvg * 1.18f) {
                    isQuestion = true
                }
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
            syllableEstimate = syllables,
            isMelody = isMelody,
            melodyNotes = melodyNotes
        )

        mainHandler.post {
            listener.onUtteranceDetected(utterance)
        }
    }

    private fun analyzeMelodyOrWhistle(
        timelinePitches: List<Float>,
        timelineCorrs: List<Float>,
        activeVoiceFrames: Int
    ): Pair<Boolean, List<MelodyNote>> {
        if (activeVoiceFrames < 8 || timelinePitches.isEmpty()) {
            return false to emptyList()
        }

        var tonalFrames = 0
        var corrSum = 0f
        val allTonalPitches = ArrayList<Float>()

        val notes = ArrayList<MelodyNote>()
        val curCluster = ArrayList<Float>()

        fun flushCluster() {
            if (curCluster.size >= 3 && notes.size < 6) {
                val noteHz = median(curCluster)
                val durMs = (curCluster.size * FRAME_MS).coerceIn(110, 620)
                notes.add(MelodyNote(noteHz, durMs))
            }
            curCluster.clear()
        }

        for (i in timelinePitches.indices) {
            val f = timelinePitches[i]
            val c = timelineCorrs.getOrElse(i) { 0f }
            if (f > 0f && c >= 0.68f) {
                tonalFrames++
                corrSum += c
                allTonalPitches.add(f)

                if (curCluster.isEmpty()) {
                    curCluster.add(f)
                } else {
                    val ref = median(curCluster)
                    val ratio = if (f >= ref) f / ref else ref / f
                    // Within ~2.1 semitones -> belongs to same sustained note; otherwise start new note!
                    if (ratio <= 1.13f) {
                        curCluster.add(f)
                    } else {
                        flushCluster()
                        curCluster.add(f)
                    }
                }
            } else {
                flushCluster()
            }
        }
        flushCluster()

        if (notes.isEmpty() || tonalFrames < 6) return false to emptyList()

        val avgCorr = corrSum / tonalFrames
        val tonalRatio = tonalFrames.toFloat() / activeVoiceFrames.coerceAtLeast(1).toFloat()
        val medianAll = median(allTonalPitches)

        val minNote = notes.minOf { it.pitchHz }
        val maxNote = notes.maxOf { it.pitchHz }
        val intervalSpan = if (minNote > 0f) maxNote / minNote else 1f

        val isClearWhistle = medianAll >= 540f && tonalRatio >= 0.52f && avgCorr >= 0.72f
        val isSungMelody = notes.size >= 2 &&
            tonalRatio >= 0.64f &&
            avgCorr >= 0.75f &&
            intervalSpan >= 1.12f

        return if (isClearWhistle || isSungMelody) {
            true to notes
        } else {
            false to emptyList()
        }
    }

    private fun dispatchLevel(level: Float, speaking: Boolean) {
        mainHandler.post {
            listener.onVoiceLevelChanged(level, speaking)
        }
    }

    /**
     * Normalized autocorrelation pitch tracker (95 Hz .. 1850 Hz) covering speech, humming & whistling.
     */
    private fun estimatePitchAndClarity(samples: FloatArray, length: Int): Pair<Float, Float> {
        val minLag = (SAMPLE_RATE / 1850).coerceAtLeast(6) // ~8 samples (whistle top)
        val maxLag = minOf(SAMPLE_RATE / 95, length / 2)   // ~168 samples (bass bottom)
        if (maxLag <= minLag) return 0f to 0f

        var mean = 0f
        for (i in 0 until length) mean += samples[i]
        mean /= length

        val corrs = FloatArray(maxLag + 2)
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
                i += 2
            }
            val denom = sqrt(normA * normB)
            if (denom > 1e-6f) {
                val corr = cross / denom
                corrs[lag] = corr
                if (corr > bestCorr) {
                    bestCorr = corr
                    bestLag = lag
                }
            }
        }

        // Avoid octave-halving errors by picking the first strong local peak >= 88% of global max
        if (bestCorr >= 0.52f && bestLag > minLag) {
            val threshold = bestCorr * 0.88f
            for (lag in (minLag + 1) until bestLag) {
                val c = corrs[lag]
                if (c >= threshold && c >= corrs[lag - 1] && c >= corrs[lag + 1]) {
                    bestLag = lag
                    bestCorr = c
                    break
                }
            }

            // Parabolic sub-sample lag refinement
            var refinedLag = bestLag.toFloat()
            if (bestLag in (minLag + 1) until maxLag) {
                val cPrev = corrs[bestLag - 1]
                val cMid = corrs[bestLag]
                val cNext = corrs[bestLag + 1]
                val denom = 2f * (2f * cMid - cPrev - cNext)
                if (abs(denom) > 1e-5f) {
                    refinedLag += ((cPrev - cNext) / denom).coerceIn(-0.5f, 0.5f)
                }
            }
            return (SAMPLE_RATE / refinedLag) to bestCorr
        }

        return 0f to 0f
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5f
    }
}
