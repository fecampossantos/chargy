package com.chargy.pet.sensor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock

/**
 * Manages Galaxy Watch ambient light (`TYPE_LIGHT`) and wrist heart rate (`TYPE_HEART_RATE`) sensors.
 *
 * - Ambient Light:
 *   * Continuous pupil dilation in dark rooms
 *   * Sudden light-off -> wide-eyed dark surprise ("oooh?!")
 *   * Sudden bright light -> dazzled squint ("eep!")
 * - Heart Rate:
 *   * Active only when Chargy is opened manually off-charger on the wrist and permitted
 *   * Syncs Chargy's subtle glow pulse and breathing rhythm to the user's live BPM
 */
class EnvironmentSensorManager(
    private val context: Context,
    private val listener: Listener
) : SensorEventListener {

    interface Listener {
        fun onAmbientDarknessChanged(darknessFactor: Float)
        fun onSuddenDarkness()
        fun onSuddenBrightLight()
        fun onHeartRateUpdated(bpm: Float)
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val lightSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val heartRateSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_HEART_RATE)

    private var lightRegistered = false
    private var hrRegistered = false

    private var luxInitialized = false
    private var slowLux = 60f
    private var fastLux = 60f
    private var lastLightNs = 0L
    private var lastLightReactionMs = 0L
    private var lastDispatchedDarkness = -1f

    private var smoothedBpm = 0f

    fun hasBodySensorsPermission(): Boolean {
        return context.checkSelfPermission(Manifest.permission.BODY_SENSORS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun updateRegistration(
        ambientLightEnabled: Boolean,
        heartRateEnabled: Boolean,
        isCharging: Boolean
    ) {
        if (sensorManager == null) return

        // 1. Ambient Light Sensor
        if (ambientLightEnabled && lightSensor != null) {
            if (!lightRegistered) {
                luxInitialized = false
                lastLightNs = 0L
                try {
                    sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_UI)
                    lightRegistered = true
                } catch (_: Throwable) {
                }
            }
        } else if (lightRegistered) {
            try {
                sensorManager.unregisterListener(this, lightSensor)
            } catch (_: Throwable) {
            }
            lightRegistered = false
            listener.onAmbientDarknessChanged(0f)
        }

        // 2. Heart Rate Sensor (only off-charger on wrist, to avoid firing green PPG LED on dock)
        val shouldRunHr = heartRateEnabled && !isCharging && heartRateSensor != null && hasBodySensorsPermission()
        if (shouldRunHr) {
            if (!hrRegistered) {
                smoothedBpm = 0f
                registerHeartRateInternal()
            }
        } else if (hrRegistered) {
            try {
                sensorManager.unregisterListener(this, heartRateSensor)
            } catch (_: Throwable) {
            }
            hrRegistered = false
            smoothedBpm = 0f
            listener.onHeartRateUpdated(0f)
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerHeartRateInternal() {
        val sm = sensorManager ?: return
        val hr = heartRateSensor ?: return
        try {
            sm.registerListener(this, hr, SensorManager.SENSOR_DELAY_NORMAL)
            hrRegistered = true
        } catch (_: Throwable) {
        }
    }

    fun stopAll() {
        if (lightRegistered || hrRegistered) {
            try {
                sensorManager?.unregisterListener(this)
            } catch (_: Throwable) {
            }
        }
        lightRegistered = false
        hrRegistered = false
        smoothedBpm = 0f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_LIGHT -> {
                val lux = event.values.firstOrNull()?.coerceAtLeast(0f) ?: return
                val dt = if (lastLightNs == 0L) {
                    0.1f
                } else {
                    ((event.timestamp - lastLightNs) / 1_000_000_000f).coerceIn(0.02f, 1.0f)
                }
                lastLightNs = event.timestamp

                if (!luxInitialized) {
                    slowLux = lux
                    fastLux = lux
                    luxInitialized = true
                } else {
                    val fastAlpha = (dt / (0.15f + dt)).coerceIn(0.15f, 0.85f)
                    val slowAlpha = (dt / (2.4f + dt)).coerceIn(0.02f, 0.30f)
                    fastLux += fastAlpha * (lux - fastLux)

                    val now = SystemClock.elapsedRealtime()
                    if (now - lastLightReactionMs > 7500L) {
                        // Sudden room lights turned off -> wide dilated surprise
                        if (slowLux >= 32f && fastLux <= 4.5f) {
                            lastLightReactionMs = now
                            slowLux = fastLux
                            listener.onSuddenDarkness()
                        } else if (
                            (slowLux <= 18f && fastLux >= 195f) ||
                            (fastLux >= slowLux * 8.5f && fastLux >= 165f)
                        ) {
                            // Sudden bright light -> dazzled squint
                            lastLightReactionMs = now
                            slowLux = fastLux
                            listener.onSuddenBrightLight()
                        }
                    }

                    slowLux += slowAlpha * (lux - slowLux)
                }

                // Continuous darkness factor: 1.0 at <=3 lux, 0.0 at >=45 lux
                val darkness = ((45f - fastLux) / 42f).coerceIn(0f, 1f)
                if (kotlin.math.abs(darkness - lastDispatchedDarkness) >= 0.04f) {
                    lastDispatchedDarkness = darkness
                    listener.onAmbientDarknessChanged(darkness)
                }
            }

            Sensor.TYPE_HEART_RATE -> {
                val rawBpm = event.values.firstOrNull() ?: return
                if (rawBpm in 40f..205f) {
                    smoothedBpm = if (smoothedBpm <= 0f) {
                        rawBpm
                    } else {
                        smoothedBpm * 0.72f + rawBpm * 0.28f
                    }
                    listener.onHeartRateUpdated(smoothedBpm)
                }
            }
        }
    }
}
