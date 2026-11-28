package com.chargy.pet.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.chargy.pet.R
import com.chargy.pet.audio.HummingSynthesizer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Full-screen 60fps custom Canvas view rendering Chargy's two super-expressive eyes
 * on pure AMOLED black (#000000).
 *
 * Uses pure vector boolean geometry (Path.Op.DIFFERENCE) per eye — zero saveLayer FBOs,
 * zero PorterDuff masks, and zero rectangular clip boxes!
 */
class PetView(
    context: Context,
    private val synthesizer: HummingSynthesizer
) : View(context) {

    val rig = EyeRig()

    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val leftEyeRect = RectF()
    private val rightEyeRect = RectF()
    private val tempRect = RectF()
    private val eyePath = Path()
    private val cutPath = Path()

    private var lastFrameNanos = 0L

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

    // Optional setup banner if opened manually without overlay permission
    var showOverlayHint: Boolean = false
    var onOverlayHintTapped: (() -> Unit)? = null
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 140, 230, 245)
        textAlign = Paint.Align.CENTER
    }
    private val hintPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(38, 92, 244, 255)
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
                if (showOverlayHint && hintRect.contains(e.x, e.y)) {
                    onOverlayHintTapped?.invoke()
                    return true
                }
                handleSingleTap(e.x, e.y)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                consecutivePokes = 0
                rig.onDoubleTap()
                synthesizer.playDoubleTapJoy()
                pulseHaptic(18L, 110)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!isPettingGesture) {
                    isHoldGesture = true
                    val (nx, ny) = toNormalizedCoords(e.x, e.y)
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
        setBackgroundColor(Color.BLACK)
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(event)

        val now = SystemClock.elapsedRealtime()
        val minDim = min(width, height).coerceAtLeast(200).toFloat()
        val petThresholdPx = minDim * 0.11f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                lastMoveTimeMs = now
                cumulativeDragPx = 0f
                isPettingGesture = false
                isHoldGesture = false
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                val stepDist = hypot(dx, dy)
                cumulativeDragPx += stepDist

                val dtMs = (now - lastMoveTimeMs).coerceAtLeast(1L)
                val velNorm = ((dx / dtMs) * 12f).coerceIn(-1.5f, 1.5f)
                lastTouchX = event.x
                lastTouchY = event.y
                lastMoveTimeMs = now

                val (nx, ny) = toNormalizedCoords(event.x, event.y)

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

        canvas.restore()

        if (showOverlayHint) {
            drawOverlaySetupHint(canvas, w, h, minDim)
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
        val humBoost = 1f + rig.liveHumEnvelope * 0.35f
        val alpha = (52f * openFactor * rig.brightnessDim.value * humBoost).toInt().coerceIn(0, 110)
        val centerGlow = Color.argb(
            alpha,
            Color.red(eyeColor),
            Color.green(eyeColor),
            Color.blue(eyeColor)
        )
        glowPaint.shader = RadialGradient(
            cx,
            cy,
            radius * humBoost,
            intArrayOf(centerGlow, Color.TRANSPARENT),
            floatArrayOf(0.15f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * humBoost, glowPaint)
    }

    /**
     * Pure vector boolean sculpting (Path.Op.DIFFERENCE) — zero offscreen layers,
     * zero PorterDuff blending, and zero flat rectangular chops!
     */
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

        // 1. Subtract curved upper eyelid from this eye's path only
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

        // 2. Subtract smooth oval lower eyelid -> happy crescent arc (◠)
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

    private fun computeEyeColor(): Int {
        // Signature Ice Cyan: #5CF4FF
        var r = 92f
        var g = 244f
        var b = 255f

        val warm = rig.warmthBlend.value.coerceIn(0f, 1f)
        if (warm > 0.001f) {
            r = lerp(r, 125f, warm)
            g = lerp(g, 255f, warm)
            b = lerp(b, 214f, warm)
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
        hintPaint.textSize = minDim * 0.052f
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
        try {
            val v = vibrator ?: return
            if (!v.hasVibrator()) return
            v.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
        } catch (_: Throwable) {
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
