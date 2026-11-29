package com.chargy.pet.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.GestureDetector
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.chargy.pet.R
import com.chargy.pet.audio.HummingSynthesizer
import com.chargy.pet.prefs.ChargyPrefs
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-screen 60fps custom Canvas view rendering Chargy's two super-expressive eyes
 * on pure AMOLED black (#000000).
 *
 * Includes:
 * - Pure vector boolean geometry (Path.Op.DIFFERENCE) per eye
 * - Customizable color themes + Battery Dynamic gradient
 * - Temporary fade-out Settings gear icon at 12h (zero AMOLED burn-in)
 * - On-demand orbital battery ring + Nightstand 90° sideways clock
 * - Zero-allocation charging energy sparks, thermal sweat drop & Bond star sparkles (✦)
 * - Galaxy Watch rotary bezel / crown tracking & tickle hypnosis
 */
class PetView(
    context: Context,
    private val synthesizer: HummingSynthesizer
) : View(context) {

    val rig = EyeRig()

    // Live user settings & battery state
    var eyeTheme: ChargyPrefs.EyeColorTheme = ChargyPrefs.EyeColorTheme.ICE_CYAN
    var hapticsEnabled: Boolean = true
    var showBatteryRingSetting: Boolean = true
    var energySparksEnabled: Boolean = true

    var batteryPct: Int = 80
    var isChargingNow: Boolean = false
    var isSidewaysNightstand: Boolean = false

    // Callbacks
    var showOverlayHint: Boolean = false
    var onOverlayHintTapped: (() -> Unit)? = null
    var onSettingsTapped: (() -> Unit)? = null
    var onAffectionEarned: ((points: Int, isPetSession: Boolean) -> Unit)? = null

    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val gearStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val hudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val leftEyeRect = RectF()
    private val rightEyeRect = RectF()
    private val tempRect = RectF()
    private val arcRect = RectF()
    private val eyePath = Path()
    private val cutPath = Path()
    private val fxPath = Path()

    private var lastFrameNanos = 0L

    // Temporary UI visibility timers (auto-fade to pure #000000 for zero burn-in)
    private var gearVisibleSec = 3.8f
    private var batteryHudVisibleSec = 0f
    private val gearHitRect = RectF()

    // Touch & petting tracking
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastMoveTimeMs = 0L
    private var cumulativeDragPx = 0f
    private var isPettingGesture = false
    private var isHoldGesture = false
    private var pettingStartMs = 0L
    private var lastHapticPurrMs = 0L

    // Consecutive poke counter
    private var consecutivePokes = 0
    private var lastPokeMs = 0L

    // Galaxy Watch Rotary Bezel / Crown tracking
    private val scaledVerticalScrollFactor: Float = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ViewConfiguration.get(context).scaledVerticalScrollFactor
        } else {
            48f
        }
    } catch (_: Throwable) {
        48f
    }
    private var bezelRapidAccumulator = 0f
    private var lastBezelEventMs = 0L
    private var lastBezelTickleMs = 0L

    // Zero-allocation Charging Energy Sparks pool
    private companion object {
        private const val MAX_SPARKS = 10
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
    private val sparkActive = BooleanArray(MAX_SPARKS)
    private val sparkNormX = FloatArray(MAX_SPARKS)
    private val sparkNormY = FloatArray(MAX_SPARKS)
    private val sparkPhase = FloatArray(MAX_SPARKS)
    private val sparkLife = FloatArray(MAX_SPARKS)
    private val sparkMaxLife = FloatArray(MAX_SPARKS)
    private val sparkToLeftEye = BooleanArray(MAX_SPARKS)
    private var sparkSpawnTimer = 0f

    // Setup hint banner paints
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(165, 160, 235, 250)
        textAlign = Paint.Align.CENTER
    }
    private val hintPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(42, 92, 244, 255)
        style = Paint.Style.FILL
    }
    private val hintRect = RectF()

    private val vibrator: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    } catch (_: Throwable) {
        null
    }

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                val (lx, ly) = toLocalWatchPoint(e.x, e.y)

                // 1. Settings gear tap at 12h
                if (gearVisibleSec > 0.15f && gearHitRect.contains(lx, ly)) {
                    pulseHaptic(14L, 95)
                    onSettingsTapped?.invoke()
                    return true
                }

                // 2. Setup overlay hint banner tap
                if (showOverlayHint && hintRect.contains(lx, ly)) {
                    onOverlayHintTapped?.invoke()
                    return true
                }

                // 3. Tapping near the top rim reveals the Settings gear icon cleanly
                if (ly < height * 0.20f) {
                    gearVisibleSec = 3.8f
                }

                handleSingleTap(lx, ly)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                consecutivePokes = 0
                rig.onDoubleTap()
                synthesizer.playDoubleTapJoy()
                pulseHaptic(18L, 110)
                onAffectionEarned?.invoke(1, false)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!isPettingGesture) {
                    isHoldGesture = true
                    val (lx, ly) = toLocalWatchPoint(e.x, e.y)
                    val (nx, ny) = toNormalizedCoords(lx, ly)
                    rig.onHoldFinger(nx, ny)
                    synthesizer.playHoldWonder()
                    pulseHaptic(12L, 65)
                }
            }
        }
    )

    init {
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Color.BLACK)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFocus()
    }

    fun showGearBriefly(durationSec: Float = 3.8f) {
        gearVisibleSec = maxOf(gearVisibleSec, durationSec)
    }

    fun showBatteryHudBriefly(durationSec: Float = 2.8f) {
        if (showBatteryRingSetting || isSidewaysNightstand) {
            batteryHudVisibleSec = maxOf(batteryHudVisibleSec, durationSec)
        }
    }

    /**
     * Converts raw touch coordinates into Chargy's local upright coordinate space
     * (compensating for +/-90° Nightstand sideways dock rotation).
     */
    private fun toLocalWatchPoint(rawX: Float, rawY: Float): Pair<Float, Float> {
        val rotDeg = rig.nightstandRotDeg.value
        if (abs(rotDeg) < 1f) return rawX to rawY
        val cx = width * 0.5f
        val cy = height * 0.5f
        val rad = (-rotDeg * PI / 180.0)
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dx = rawX - cx
        val dy = rawY - cy
        return (cx + dx * c - dy * s) to (cy + dx * s + dy * c)
    }

    private fun toNormalizedCoords(x: Float, y: Float): Pair<Float, Float> {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        val nx = ((x - w * 0.5f) / (w * 0.5f)).coerceIn(-1f, 1f)
        val ny = ((y - h * 0.5f) / (h * 0.5f)).coerceIn(-1f, 1f)
        return nx to ny
    }

    private fun handleSingleTap(x: Float, y: Float) {
        val now = SystemClock.elapsedRealtime()
        val pad = min(width, height) * 0.05f
        val hitLeft = RectF(leftEyeRect).apply { inset(-pad, -pad) }.contains(x, y)
        val hitRight = RectF(rightEyeRect).apply { inset(-pad, -pad) }.contains(x, y)

        if (hitLeft || hitRight) {
            if (now - lastPokeMs < 1600L) {
                consecutivePokes++
            } else {
                consecutivePokes = 1
            }
            lastPokeMs = now
        } else {
            if (now - lastPokeMs > 1800L) consecutivePokes = 0
            // Show subtle orbital battery ring (and nightstand time if sideways) on background tap
            showBatteryHudBriefly(2.8f)
        }

        val (nx, ny) = toNormalizedCoords(x, y)
        rig.onTapAt(nx, ny, hitLeft, hitRight, consecutivePokes)

        when {
            consecutivePokes >= 4 -> {
                synthesizer.playGrumpyPoke()
                pulseHaptic(32L, 160)
                consecutivePokes = 0
            }
            hitLeft || hitRight -> {
                synthesizer.playEyePoke(isLeftEye = hitLeft)
                pulseHaptic(14L, 100)
            }
            else -> {
                synthesizer.playTapCurious()
                pulseHaptic(10L, 65)
            }
        }
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL &&
            event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
        ) {
            val rawAxis = -event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (abs(rawAxis) > 0.001f) {
                val now = SystemClock.elapsedRealtime()
                val dtMs = (now - lastBezelEventMs).coerceIn(1L, 1500L)
                lastBezelEventMs = now

                val deltaRad = (rawAxis * scaledVerticalScrollFactor / 180f).coerceIn(-0.85f, 0.85f)
                if (dtMs > 450L) {
                    bezelRapidAccumulator *= 0.25f
                }
                bezelRapidAccumulator = (bezelRapidAccumulator * 0.86f + abs(deltaRad)).coerceAtMost(8f)

                val triggerTickle = bezelRapidAccumulator >= 2.25f && now - lastBezelTickleMs > 2200L
                rig.onBezelRotate(deltaRad, rapidTickle = triggerTickle)

                if (triggerTickle) {
                    lastBezelTickleMs = now
                    bezelRapidAccumulator = 0.6f
                    synthesizer.playBezelTickle()
                    pulseHaptic(22L, 125)
                    onAffectionEarned?.invoke(2, false)
                } else {
                    synthesizer.playBezelFollowChirp()
                    pulseHaptic(6L, 38)
                }
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(event)

        val (lx, ly) = toLocalWatchPoint(event.x, event.y)
        val now = SystemClock.elapsedRealtime()
        val minDim = min(width, height).coerceAtLeast(200).toFloat()
        val petThresholdPx = minDim * 0.11f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = lx
                lastTouchY = ly
                lastMoveTimeMs = now
                cumulativeDragPx = 0f
                isPettingGesture = false
                isHoldGesture = false
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = lx - lastTouchX
                val dy = ly - lastTouchY
                val stepDist = hypot(dx, dy)
                cumulativeDragPx += stepDist

                val dtMs = (now - lastMoveTimeMs).coerceAtLeast(1L)
                val velNorm = ((dx / dtMs) * 12f).coerceIn(-1.5f, 1.5f)
                lastTouchX = lx
                lastTouchY = ly
                lastMoveTimeMs = now

                val (nx, ny) = toNormalizedCoords(lx, ly)

                if (!isPettingGesture && cumulativeDragPx >= petThresholdPx) {
                    isPettingGesture = true
                    isHoldGesture = false
                    pettingStartMs = now
                    consecutivePokes = 0
                }

                if (isPettingGesture) {
                    rig.onPettingMove(nx, ny, velNorm)
                    val intensity = (abs(velNorm) * 0.6f + 0.35f).coerceIn(0.2f, 1f)
                    synthesizer.playPettingPurr(intensity)

                    if (now - lastHapticPurrMs > 150L && stepDist > 1.5f) {
                        lastHapticPurrMs = now
                        pulseHaptic(8L, 45)
                    }
                } else if (isHoldGesture) {
                    rig.onHoldFinger(nx, ny)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isPettingGesture) {
                    val petDuration = now - pettingStartMs
                    val wasLongPet = petDuration >= 900L || cumulativeDragPx >= minDim * 0.55f
                    rig.onPettingFinished(wasLongPet)
                    if (wasLongPet) {
                        synthesizer.playPetBliss()
                        pulseHaptic(18L, 85)
                        onAffectionEarned?.invoke(2, true)
                    }
                }
                isPettingGesture = false
                isHoldGesture = false
            }
        }

        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val nowNanos = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f else ((nowNanos - lastFrameNanos) / 1_000_000_000f)
        lastFrameNanos = nowNanos

        if (gearVisibleSec > 0f) gearVisibleSec = (gearVisibleSec - dt).coerceAtLeast(0f)
        if (batteryHudVisibleSec > 0f) batteryHudVisibleSec = (batteryHudVisibleSec - dt).coerceAtLeast(0f)

        rig.liveHumEnvelope = synthesizer.currentEnvelope

        val w = width.toFloat()
        val h = height.toFloat()
        val minDim = min(w, h)

        when (rig.update(dt, maxOrbitPx = minDim * 0.016f)) {
            EyeRig.FrameEvent.ENTERED_SLEEP -> synthesizer.playSleepySigh()
            EyeRig.FrameEvent.RECOVERED_FROM_DIZZY -> synthesizer.playDizzyRecover()
            EyeRig.FrameEvent.NONE -> Unit
        }

        canvas.drawColor(Color.BLACK)

        val eyeColor = computeEyeColor()
        eyePaint.color = eyeColor

        val baseEyeW = minDim * 0.225f
        val baseEyeH = minDim * 0.305f
        val baseHalfGap = minDim * 0.168f

        val gx = rig.gazeX.value
        val gy = rig.gazeY.value
        val shiftX = gx * (minDim * 0.125f)
        val shiftY = gy * (minDim * 0.105f)

        val leftDepthScale = 1f - (gx.coerceAtMost(0f) * -0.13f) + (gx.coerceAtLeast(0f) * 0.03f)
        val rightDepthScale = 1f - (gx.coerceAtLeast(0f) * 0.13f) - (gx.coerceAtMost(0f) * 0.03f)
        val convOffset = rig.convergence.value * (minDim * 0.032f)
        val dynamicHalfGap = baseHalfGap * (1f - abs(gx) * 0.07f) - convOffset

        val centerX = w * 0.5f + shiftX + rig.bounceX.value + rig.orbitOffsetX
        val centerY = h * 0.5f + shiftY + rig.bounceY.value + rig.orbitOffsetY

        val lw = baseEyeW * rig.leftScaleX.value * leftDepthScale
        val lh = baseEyeH * rig.leftScaleY.value
        val rw = baseEyeW * rig.rightScaleX.value * rightDepthScale
        val rh = baseEyeH * rig.rightScaleY.value

        val leftCx = centerX - dynamicHalfGap + rig.leftSwirlNormX * minDim
        val leftCy = centerY + rig.leftSwirlNormY * minDim
        val rightCx = centerX + dynamicHalfGap + rig.rightSwirlNormX * minDim
        val rightCy = centerY + rig.rightSwirlNormY * minDim

        leftEyeRect.set(leftCx - lw * 0.5f, leftCy - lh * 0.5f, leftCx + lw * 0.5f, leftCy + lh * 0.5f)
        rightEyeRect.set(rightCx - rw * 0.5f, rightCy - rh * 0.5f, rightCx + rw * 0.5f, rightCy + rh * 0.5f)

        val leftOpenFactor = (1f - rig.effectiveLeftUpperClose()).coerceIn(0.06f, 1f)
        val rightOpenFactor = (1f - rig.effectiveRightUpperClose()).coerceIn(0.06f, 1f)

        // Apply Nightstand sideways rotation (+/-90° when docked sideways) around screen center
        val dockRot = rig.nightstandRotDeg.value
        val rotatedDock = abs(dockRot) > 0.2f
        if (rotatedDock) {
            canvas.save()
            canvas.rotate(dockRot, w * 0.5f, h * 0.5f)
        }

        // 1. Subtle upward charging energy sparks behind/into the eyes
        updateAndDrawEnergySparks(canvas, dt, w, h, minDim, leftCx, leftCy, rightCx, rightCy, eyeColor)

        // 2. Expressive eyes + soft radial glow + heart/hum pulse
        canvas.save()
        canvas.rotate(rig.headTiltDeg.value, centerX, centerY)

        drawEyeGlow(canvas, leftCx, leftCy, maxOf(lw, lh) * 1.12f, eyeColor, leftOpenFactor)
        drawEyeGlow(canvas, rightCx, rightCy, maxOf(rw, rh) * 1.12f, eyeColor, rightOpenFactor)

        drawSingleExpressiveEye(
            canvas = canvas,
            rect = leftEyeRect,
            isLeftEye = true,
            upperClose = rig.effectiveLeftUpperClose(),
            upperSlope = rig.leftUpperSlope.value,
            happyArc = maxOf(rig.leftHappyArc.value, rig.lowerFlatSquint.value * 0.8f)
        )

        drawSingleExpressiveEye(
            canvas = canvas,
            rect = rightEyeRect,
            isLeftEye = false,
            upperClose = rig.effectiveRightUpperClose(),
            upperSlope = rig.rightUpperSlope.value,
            happyArc = maxOf(rig.rightHappyArc.value, rig.lowerFlatSquint.value * 0.8f)
        )

        // 3. Cute thermal alert sweat drop if wireless puck gets warm (>=39.5°C)
        if (rig.overheatBlend.value > 0.12f) {
            drawThermalSweatDrop(canvas, rightEyeRect, minDim, rig.overheatBlend.value)
        }

        // 4. Progressive Bond star sparkles (✦) at Bond Lv.2+
        if (rig.showBondSparkles) {
            drawBondStarSparkles(canvas, leftEyeRect, rightEyeRect, minDim, eyeColor)
        }

        canvas.restore()

        // 5. On-demand minimal orbital battery arc + Nightstand digital clock
        if (batteryHudVisibleSec > 0.01f) {
            drawBatteryOrbitalHud(canvas, w, h, minDim, eyeColor)
        }

        // 6. Temporary 12h Settings gear pill (fades out cleanly to #000000)
        if (gearVisibleSec > 0.01f) {
            drawSettingsGearButton(canvas, w, minDim, eyeColor)
        }

        // 7. First-time setup banner if opened manually without overlay permission
        if (showOverlayHint) {
            drawOverlaySetupHint(canvas, w, h, minDim)
        }

        if (rotatedDock) {
            canvas.restore()
        }

        postInvalidateOnAnimation()
    }

    private fun drawEyeGlow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        eyeColor: Int,
        openFactor: Float
    ) {
        if (radius <= 2f) return
        val humAndHeartBoost = 1f + rig.liveHumEnvelope * 0.35f + rig.heartBeatPulse * 0.24f
        val alpha = (52f * openFactor * rig.brightnessDim.value * humAndHeartBoost).toInt().coerceIn(0, 120)
        val centerGlow = Color.argb(
            alpha,
            Color.red(eyeColor),
            Color.green(eyeColor),
            Color.blue(eyeColor)
        )
        glowPaint.shader = RadialGradient(
            cx,
            cy,
            radius * humAndHeartBoost,
            intArrayOf(centerGlow, Color.TRANSPARENT),
            floatArrayOf(0.15f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * humAndHeartBoost, glowPaint)
    }

    private fun drawSingleExpressiveEye(
        canvas: Canvas,
        rect: RectF,
        isLeftEye: Boolean,
        upperClose: Float,
        upperSlope: Float,
        happyArc: Float
    ) {
        val w = rect.width()
        val h = rect.height()
        if (w <= 1f || h <= 1f) return

        val cornerRadius = min(w, h) * 0.47f
        eyePath.reset()
        eyePath.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)

        if (upperClose > 0.008f || abs(upperSlope) > 0.025f) {
            val c = upperClose.coerceIn(0f, 0.94f)
            val closedY = rect.top + c * h
            val slopeDelta = upperSlope * h * 0.26f

            val leftEdgeY = if (isLeftEye) closedY - slopeDelta else closedY + slopeDelta
            val rightEdgeY = if (isLeftEye) closedY + slopeDelta else closedY - slopeDelta

            if (leftEdgeY > rect.top + 0.5f || rightEdgeY > rect.top + 0.5f) {
                val margin = w * 1.5f
                val midCurveY = (leftEdgeY + rightEdgeY) * 0.5f + h * 0.03f * c

                cutPath.reset()
                cutPath.moveTo(rect.left - margin, rect.top - h * 2f)
                cutPath.lineTo(rect.right + margin, rect.top - h * 2f)
                cutPath.lineTo(rect.right + margin, rightEdgeY)
                cutPath.quadTo(rect.centerX(), midCurveY, rect.left - margin, leftEdgeY)
                cutPath.close()

                eyePath.op(cutPath, Path.Op.DIFFERENCE)
            }
        }

        if (happyArc > 0.01f) {
            val arcPush = happyArc.coerceIn(0f, 0.84f) * h * 0.74f
            tempRect.set(
                rect.left - w * 0.38f,
                rect.bottom - arcPush,
                rect.right + w * 0.38f,
                rect.bottom + h * 1.15f
            )
            cutPath.reset()
            cutPath.addOval(tempRect, Path.Direction.CW)
            eyePath.op(cutPath, Path.Op.DIFFERENCE)
        }

        if (!eyePath.isEmpty) {
            canvas.drawPath(eyePath, eyePaint)
        }
    }

    private fun updateAndDrawEnergySparks(
        canvas: Canvas,
        dt: Float,
        w: Float,
        h: Float,
        minDim: Float,
        leftCx: Float,
        leftCy: Float,
        rightCx: Float,
        rightCy: Float,
        eyeColor: Int
    ) {
        val shouldSpawn = energySparksEnabled &&
            isChargingNow &&
            !rig.isBatteryFull &&
            rig.mood != EyeRig.Mood.SLEEPY_DOZE &&
            rig.mood != EyeRig.Mood.GOODBYE

        if (shouldSpawn) {
            sparkSpawnTimer -= dt
            if (sparkSpawnTimer <= 0f) {
                sparkSpawnTimer = if (rig.mood == EyeRig.Mood.EATING_ENERGY) 0.11f else 0.28f
                val slot = sparkActive.indexOfFirst { !it }
                if (slot >= 0) {
                    sparkActive[slot] = true
                    sparkNormX[slot] = (Random.nextFloat() - 0.5f) * 0.32f
                    sparkNormY[slot] = 0.46f
                    sparkPhase[slot] = Random.nextFloat() * 6.28f
                    sparkLife[slot] = 0f
                    sparkMaxLife[slot] = if (rig.mood == EyeRig.Mood.EATING_ENERGY) 0.75f else 1.25f
                    sparkToLeftEye[slot] = Random.nextBoolean()
                }
            }
        }

        val cr = Color.red(eyeColor)
        val cg = Color.green(eyeColor)
        val cb = Color.blue(eyeColor)

        for (i in 0 until MAX_SPARKS) {
            if (!sparkActive[i]) continue
            sparkLife[i] += dt
            val p = (sparkLife[i] / sparkMaxLife[i]).coerceIn(0f, 1f)
            if (p >= 1f) {
                sparkActive[i] = false
                continue
            }

            val startX = w * 0.5f + sparkNormX[i] * minDim
            val startY = h * 0.5f + sparkNormY[i] * minDim
            val destX = if (sparkToLeftEye[i]) leftCx else rightCx
            val destY = if (sparkToLeftEye[i]) leftCy else rightCy

            val smoothP = p * p * (3f - 2f * p)
            val sway = sin(p * PI.toFloat() * 2f + sparkPhase[i]) * (1f - p) * minDim * 0.045f
            val sx = lerp(startX, destX, smoothP) + sway
            val sy = lerp(startY, destY, smoothP)

            val fade = sin(p * PI.toFloat()).coerceIn(0f, 1f)
            val radius = minDim * (0.014f * (1f - p * 0.35f))
            val alpha = (175f * fade * rig.brightnessDim.value).toInt().coerceIn(0, 220)

            fxPaint.color = Color.argb(alpha, minOf(255, cr + 45), minOf(255, cg + 45), minOf(255, cb + 45))
            canvas.drawCircle(sx, sy, radius, fxPaint)
        }
    }

    private fun drawThermalSweatDrop(
        canvas: Canvas,
        rightRect: RectF,
        minDim: Float,
        blend: Float
    ) {
        val cycle = (rig.totalTimeSec * 0.75f) % 1f
        val dropSlide = cycle * minDim * 0.055f
        val fade = sin(cycle * PI.toFloat()).coerceIn(0f, 1f) * blend.coerceIn(0f, 1f)
        if (fade <= 0.05f) return

        val cx = rightRect.right + minDim * 0.036f
        val topY = rightRect.top - minDim * 0.015f + dropSlide
        val r = minDim * 0.022f

        fxPath.reset()
        fxPath.moveTo(cx, topY - r * 1.45f)
        fxPath.quadTo(cx + r * 1.15f, topY, cx + r * 0.85f, topY + r * 0.55f)
        fxPath.quadTo(cx, topY + r * 1.25f, cx - r * 0.85f, topY + r * 0.55f)
        fxPath.quadTo(cx - r * 1.15f, topY, cx, topY - r * 1.45f)
        fxPath.close()

        fxPaint.color = Color.argb((205f * fade).toInt().coerceIn(0, 230), 135, 232, 255)
        canvas.drawPath(fxPath, fxPaint)
    }

    private fun drawBondStarSparkles(
        canvas: Canvas,
        leftRect: RectF,
        rightRect: RectF,
        minDim: Float,
        eyeColor: Int
    ) {
        val t = rig.totalTimeSec
        drawFourPointStar(
            canvas = canvas,
            cx = leftRect.left - minDim * 0.035f,
            cy = leftRect.top - minDim * 0.025f,
            size = minDim * 0.034f * (0.65f + 0.35f * abs(sin(t * 5.2f))),
            color = Color.argb(215, 255, 245, 175)
        )
        drawFourPointStar(
            canvas = canvas,
            cx = rightRect.right + minDim * 0.038f,
            cy = rightRect.top - minDim * 0.018f,
            size = minDim * 0.038f * (0.65f + 0.35f * abs(cos(t * 4.7f))),
            color = Color.argb(225, 255, 250, 200)
        )
        if (rig.bondLevel >= 3) {
            drawFourPointStar(
                canvas = canvas,
                cx = (leftRect.centerX() + rightRect.centerX()) * 0.5f,
                cy = minOf(leftRect.top, rightRect.top) - minDim * 0.065f,
                size = minDim * 0.030f * (0.6f + 0.4f * abs(sin(t * 6.4f + 1f))),
                color = Color.argb(
                    210,
                    minOf(255, Color.red(eyeColor) + 60),
                    minOf(255, Color.green(eyeColor) + 60),
                    minOf(255, Color.blue(eyeColor) + 60)
                )
            )
        }
    }

    private fun drawFourPointStar(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        if (size <= 1f) return
        val inner = size * 0.26f
        fxPath.reset()
        fxPath.moveTo(cx, cy - size)
        fxPath.quadTo(cx + inner, cy - inner, cx + size, cy)
        fxPath.quadTo(cx + inner, cy + inner, cx, cy + size)
        fxPath.quadTo(cx - inner, cy + inner, cx - size, cy)
        fxPath.quadTo(cx - inner, cy - inner, cx, cy - size)
        fxPath.close()
        fxPaint.color = color
        canvas.drawPath(fxPath, fxPaint)
    }

    private fun drawBatteryOrbitalHud(
        canvas: Canvas,
        w: Float,
        h: Float,
        minDim: Float,
        eyeColor: Int
    ) {
        val fade = (batteryHudVisibleSec / 0.55f).coerceIn(0f, 1f) * rig.brightnessDim.value
        val cr = Color.red(eyeColor)
        val cg = Color.green(eyeColor)
        val cb = Color.blue(eyeColor)

        if (showBatteryRingSetting) {
            val inset = minDim * 0.028f
            arcRect.set(
                (w - minDim) * 0.5f + inset,
                (h - minDim) * 0.5f + inset,
                (w + minDim) * 0.5f - inset,
                (h + minDim) * 0.5f - inset
            )
            arcPaint.strokeWidth = minDim * 0.015f

            // Subtle background track
            arcPaint.color = Color.argb((34f * fade).toInt().coerceIn(0, 60), cr, cg, cb)
            canvas.drawArc(arcRect, 0f, 360f, false, arcPaint)

            // Active battery arc sweeping from 12 o'clock (-90°)
            val sweep = 360f * (batteryPct.coerceIn(0, 100) / 100f)
            arcPaint.color = Color.argb((195f * fade).toInt().coerceIn(0, 235), cr, cg, cb)
            canvas.drawArc(arcRect, -90f, sweep, false, arcPaint)

            // Crisp minimal percentage caption near 6h
            hudTextPaint.textSize = minDim * 0.052f
            hudTextPaint.color = Color.argb((205f * fade).toInt().coerceIn(0, 235), 220, 245, 255)
            val bolt = if (isChargingNow) " ⚡" else ""
            canvas.drawText(
                "$batteryPct%$bolt",
                w * 0.5f,
                h - minDim * 0.068f,
                hudTextPaint
            )
        }

        // Minimal Nightstand digital clock when docked sideways at 90°
        if (isSidewaysNightstand) {
            val timeStr = try {
                LocalTime.now().format(TIME_FORMATTER)
            } catch (_: Throwable) {
                ""
            }
            if (timeStr.isNotEmpty()) {
                hudTextPaint.textSize = minDim * 0.082f
                hudTextPaint.color = Color.argb((195f * fade).toInt().coerceIn(0, 225), cr, cg, cb)
                canvas.drawText(
                    timeStr,
                    w * 0.5f,
                    minDim * 0.225f,
                    hudTextPaint
                )
            }
        }
    }

    private fun drawSettingsGearButton(
        canvas: Canvas,
        w: Float,
        minDim: Float,
        eyeColor: Int
    ) {
        val fade = (gearVisibleSec / 0.65f).coerceIn(0f, 1f)
        val cx = w * 0.5f
        val cy = minDim * 0.098f
        val btnRadius = minDim * 0.056f
        val hitPad = minDim * 0.032f
        gearHitRect.set(cx - btnRadius - hitPad, cy - btnRadius - hitPad, cx + btnRadius + hitPad, cy + btnRadius + hitPad)

        // Subtle dark translucent pill
        fxPaint.color = Color.argb((88f * fade).toInt().coerceIn(0, 120), 28, 36, 46)
        canvas.drawCircle(cx, cy, btnRadius, fxPaint)

        // Crisp vector gear icon (ring + 6 teeth)
        val iconAlpha = (185f * fade).toInt().coerceIn(0, 220)
        gearStrokePaint.color = Color.argb(
            iconAlpha,
            minOf(255, Color.red(eyeColor) + 55),
            minOf(255, Color.green(eyeColor) + 55),
            minOf(255, Color.blue(eyeColor) + 55)
        )
        gearStrokePaint.strokeWidth = minDim * 0.0085f

        val innerR = btnRadius * 0.34f
        val outerToothR = btnRadius * 0.56f
        canvas.drawCircle(cx, cy, innerR, gearStrokePaint)
        for (k in 0 until 6) {
            val ang = (k * PI / 3.0)
            val cosA = cos(ang).toFloat()
            val sinA = sin(ang).toFloat()
            canvas.drawLine(
                cx + cosA * (innerR * 1.05f),
                cy + sinA * (innerR * 1.05f),
                cx + cosA * outerToothR,
                cy + sinA * outerToothR,
                gearStrokePaint
            )
        }
    }

    private fun computeEyeColor(): Int {
        val baseInt = eyeTheme.resolveBaseColor(batteryPct)
        val warmInt = eyeTheme.resolveWarmColor(batteryPct)

        var r = Color.red(baseInt).toFloat()
        var g = Color.green(baseInt).toFloat()
        var b = Color.blue(baseInt).toFloat()

        val warm = rig.warmthBlend.value.coerceIn(0f, 1f)
        if (warm > 0.001f) {
            r = lerp(r, Color.red(warmInt).toFloat(), warm)
            g = lerp(g, Color.green(warmInt).toFloat(), warm)
            b = lerp(b, Color.blue(warmInt).toFloat(), warm)
        }

        val hungry = rig.hungryBlend.value.coerceIn(0f, 1f)
        if (hungry > 0.001f) {
            r = lerp(r, 255f, hungry)
            g = lerp(g, 148f, hungry)
            b = lerp(b, 77f, hungry)
        }

        val overheat = rig.overheatBlend.value.coerceIn(0f, 1f)
        if (overheat > 0.001f) {
            r = lerp(r, 255f, overheat)
            g = lerp(g, 108f, overheat)
            b = lerp(b, 92f, overheat)
        }

        val lullaby = rig.lullabyBlend.value.coerceIn(0f, 1f)
        if (lullaby > 0.001f) {
            r = lerp(r, 168f, lullaby)
            g = lerp(g, 198f, lullaby)
            b = lerp(b, 255f, lullaby)
        }

        val full = rig.fullChargeBlend.value.coerceIn(0f, 1f)
        if (full > 0.001f) {
            r = lerp(r, 124f, full)
            g = lerp(g, 255f, full)
            b = lerp(b, 155f, full)
        }

        val sick = rig.sickGreenBlend.value.coerceIn(0f, 1f)
        if (sick > 0.001f) {
            r = lerp(r, 142f, sick)
            g = lerp(g, 255f, sick)
            b = lerp(b, 66f, sick)
        }

        val grumpy = rig.grumpyBlend.value.coerceIn(0f, 1f)
        if (grumpy > 0.001f) {
            r = lerp(r, 255f, grumpy)
            g = lerp(g, 120f, grumpy)
            b = lerp(b, 104f, grumpy)
        }

        val dim = rig.brightnessDim.value.coerceIn(0.25f, 1.1f)
        return Color.rgb(
            (r * dim).toInt().coerceIn(0, 255),
            (g * dim).toInt().coerceIn(0, 255),
            (b * dim).toInt().coerceIn(0, 255)
        )
    }

    private fun drawOverlaySetupHint(canvas: Canvas, w: Float, h: Float, minDim: Float) {
        hintPaint.textSize = minDim * 0.050f
        val pillW = minDim * 0.56f
        val pillH = minDim * 0.11f
        val top = h - minDim * 0.18f
        hintRect.set((w - pillW) * 0.5f, top, (w + pillW) * 0.5f, top + pillH)
        canvas.drawRoundRect(hintRect, pillH * 0.5f, pillH * 0.5f, hintPillPaint)
        canvas.drawText(
            context.getString(R.string.enable_auto_open),
            w * 0.5f,
            hintRect.centerY() + hintPaint.textSize * 0.35f,
            hintPaint
        )
    }

    fun pulseHaptic(durationMs: Long, amplitude: Int) {
        if (!hapticsEnabled) return
        try {
            val v = vibrator ?: return
            if (!v.hasVibrator()) return
            v.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
        } catch (_: Throwable) {
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
