package com.chargy.pet.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Real-time accelerometer & gyroscope motion interpreter for Samsung Galaxy Watch.
 *
 * Detects:
 * 1. Continuous gravity tilt & wrist rotation -> natural eye inertia inside the watch
 * 2. Vigorous shaking ("chacoalhar") -> Chargy gets dizzy/nauseous (green spinning eyes!)
 * 3. Slow rhythmic cradling ("balançar devagar") -> Chargy gets rocked to sleep ("ninar")
 * 4. Quick spin / upside-down hold -> playful "wheee!" / surprised "whoa?!"
 */
class MotionAnalyzer(
    context: Context,
    private val listener: Listener
) : SensorEventListener {

    interface Listener {
        fun onContinuousTilt(normTiltX: Float, normTiltY: Float, angularVelZ: Float)
        fun onShakeDizzy(intensity: Float)
        fun onGentleRocking(swayX: Float, sleepProgress: Float)
        fun onRockingSettledToSleep()
        fun onPlayfulSpin(direction: Float)
        fun onUpsideDown()
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private var registered = false
    private var lastAccelNs = 0L

    // Low-pass gravity vector (m/s^2)
    private var gravX = 0f
    private var gravY = 0f
    private var gravZ = 9.81f
    private var gravityInitialized = false

    private var prevGravX = 0f
    private var prevGravY = 0f
    private var latestGyroZ = 0f
    private var latestGyroMag = 0f

    // Shake ("chacoalhar") accumulator
    private var shakeEnergy = 0f
    private var lastDizzyTriggerMs = 0L

    // Gentle rocking ("balançar devagar / ninar") detector
    private var rockingScore = 0f
    private var rockSleepProgress = 0f
    private var isCurrentlyRocking = false
    private var lastSwaySign = 0
    private var swayReversals = 0
    private var lastReversalMs = 0L

    // Spin & upside-down trackers
    private var upsideDownSec = 0f
    private var lastUpsideDownMs = 0L
    private var lastSpinMs = 0L

    fun start() {
        if (registered || sensorManager == null) return
        gravityInitialized = false
        lastAccelNs = 0L
        shakeEnergy = 0f
        rockingScore = 0f
        swayReversals = 0

        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        registered = true
    }

    fun stop() {
        if (!registered) return
        try {
            sensorManager?.unregisterListener(this)
        } catch (_: Throwable) {
        }
        registered = false
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val wx = event.values[0]
                val wy = event.values[1]
                val wz = event.values[2]
                latestGyroZ = wz
                latestGyroMag = hypot(hypot(wx, wy), wz)

                val now = SystemClock.elapsedRealtime()
                // Quick flat spin on wrist without violent linear shaking -> playful "wheee!"
                if (abs(wz) > 4.6f && shakeEnergy < 1.1f && now - lastSpinMs > 3800L && now - lastDizzyTriggerMs > 4000L) {
                    lastSpinMs = now
                    listener.onPlayfulSpin(if (wz > 0f) 1f else -1f)
                }
            }

            Sensor.TYPE_ACCELEROMETER -> {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]

                val dt = if (lastAccelNs == 0L) {
                    0.02f
                } else {
                    ((event.timestamp - lastAccelNs) / 1_000_000_000f).coerceIn(0.002f, 0.10f)
                }
                lastAccelNs = event.timestamp

                if (!gravityInitialized) {
                    gravX = ax
                    gravY = ay
                    gravZ = az
                    prevGravX = ax
                    prevGravY = ay
                    gravityInitialized = true
                    return
                }

                // Smooth gravity low-pass filter
                val alpha = (dt / (0.18f + dt)).coerceIn(0.02f, 0.35f)
                prevGravX = gravX
                prevGravY = gravY
                gravX += alpha * (ax - gravX)
                gravY += alpha * (ay - gravY)
                gravZ += alpha * (az - gravZ)

                // Linear acceleration (high-pass)
                val lx = ax - gravX
                val ly = ay - gravY
                val lz = az - gravZ
                val linearMag = hypot(hypot(lx, ly), lz)

                // Normalized tilt [-1..+1] for continuous eye weight/inertia
                // On Android Watch: +ax is left tilt, -ax is right tilt -> invert X so eyes slide downhill!
                val normTiltX = (-gravX / 7.5f).coerceIn(-1f, 1f)
                val normTiltY = (gravY / 7.5f).coerceIn(-1f, 1f)
                listener.onContinuousTilt(normTiltX, normTiltY, latestGyroZ)

                val now = SystemClock.elapsedRealtime()

                // 1. Detect vigorous SHAKING ("chacoalhar" -> fica enjoado!)
                if (linearMag > 6.8f) {
                    shakeEnergy = (shakeEnergy + dt * (linearMag - 4.5f) * 1.4f).coerceAtMost(6.0f)
                    // Cancel gentle rocking immediately if user shakes hard
                    rockingScore = 0f
                    swayReversals = 0
                    isCurrentlyRocking = false
                } else {
                    shakeEnergy = (shakeEnergy - dt * 3.2f).coerceAtLeast(0f)
                }

                if (shakeEnergy >= 2.1f && now - lastDizzyTriggerMs > 1200L) {
                    lastDizzyTriggerMs = now
                    val intensity = ((shakeEnergy - 1.5f) / 3.5f).coerceIn(0.4f, 1f)
                    listener.onShakeDizzy(intensity)
                    return
                }

                // Ignore gentle gestures while recovering from violent shake
                if (now - lastDizzyTriggerMs < 3800L) return

                // 2. Detect GENTLE ROCKING ("balançar devagar" -> ninar!)
                val tiltVelX = (gravX - prevGravX) / dt
                val tiltVelY = (gravY - prevGravY) / dt
                val tiltSpeed = hypot(tiltVelX, tiltVelY)

                // Track smooth side-to-side / back-and-forth sway reversals
                val dominantSwayVel = if (abs(tiltVelX) >= abs(tiltVelY)) tiltVelX else tiltVelY
                if (abs(dominantSwayVel) > 1.05f && linearMag < 5.6f) {
                    val sign = if (dominantSwayVel > 0f) 1 else -1
                    if (sign != lastSwaySign) {
                        val sinceLastRev = now - lastReversalMs
                        // Natural slow cradle rhythm: 260ms .. 1900ms per half-swing
                        if (lastSwaySign != 0 && sinceLastRev in 240L..1950L) {
                            swayReversals = (swayReversals + 1).coerceAtMost(12)
                        } else if (sinceLastRev > 2400L) {
                            swayReversals = 1
                        }
                        lastSwaySign = sign
                        lastReversalMs = now
                    }
                }

                val isGentleMotion = linearMag < 5.2f &&
                    latestGyroMag < 3.8f &&
                    (tiltSpeed in 0.85f..10.5f || linearMag in 0.55f..3.8f)

                if (isGentleMotion && swayReversals >= 2) {
                    rockingScore = (rockingScore + dt * 1.45f).coerceAtMost(5.0f)
                } else {
                    rockingScore = (rockingScore - dt * 1.1f).coerceAtLeast(0f)
                    if (now - lastReversalMs > 2200L) {
                        swayReversals = 0
                    }
                }

                if (rockingScore >= 1.15f) {
                    isCurrentlyRocking = true
                    rockSleepProgress = (rockSleepProgress + dt * 0.23f).coerceAtMost(1f)
                    listener.onGentleRocking(normTiltX, rockSleepProgress)
                } else {
                    if (isCurrentlyRocking && rockSleepProgress >= 0.72f && linearMag < 1.2f) {
                        listener.onRockingSettledToSleep()
                    }
                    isCurrentlyRocking = false
                    rockSleepProgress = (rockSleepProgress - dt * 0.18f).coerceAtLeast(0f)
                }

                // 3. Detect holding watch upside-down (top edge pointing toward floor)
                if (gravY < -7.2f && linearMag < 2.5f && !isCurrentlyRocking) {
                    upsideDownSec += dt
                    if (upsideDownSec >= 0.95f && now - lastUpsideDownMs > 6500L) {
                        lastUpsideDownMs = now
                        upsideDownSec = 0f
                        listener.onUpsideDown()
                    }
                } else {
                    upsideDownSec = 0f
                }
            }
        }
    }
}
