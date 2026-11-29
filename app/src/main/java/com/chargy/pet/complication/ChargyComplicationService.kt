package com.chargy.pet.complication

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.os.BatteryManager
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import com.chargy.pet.PetActivity
import com.chargy.pet.prefs.ChargyPrefs

/**
 * Wear OS Watch Face Complication displaying Chargy's expressive eyes directly on the watch face!
 *
 * Adapts Chargy's expression and color theme to live battery state (happy crescent when charging/high,
 * curious in mid-range, droopy hungry below 20%) and opens Chargy immediately when tapped.
 */
class ChargyComplicationService : ComplicationDataSourceService() {

    companion object {
        fun requestComplicationUpdate(context: Context) {
            try {
                val appCtx = context.applicationContext ?: context
                val cn = ComponentName(appCtx, ChargyComplicationService::class.java)
                ComplicationDataSourceUpdateRequester.create(appCtx, cn).requestUpdateAll()
            } catch (_: Throwable) {
            }
        }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        return buildComplicationData(
            context = this,
            type = type,
            batteryPct = 88,
            isCharging = true,
            includeTapAction = false
        )
    }

    override fun onComplicationRequest(
        request: ComplicationRequest,
        listener: ComplicationRequestListener
    ) {
        val (pct, charging) = readBatterySnapshot(this)
        val data = buildComplicationData(
            context = this,
            type = request.complicationType,
            batteryPct = pct,
            isCharging = charging,
            includeTapAction = true
        )
        listener.onComplicationData(data)
    }

    private fun readBatterySnapshot(context: Context): Pair<Int, Boolean> {
        return try {
            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, 80) ?: 80
            val scale = (sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
            val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val pct = ((level * 100) / scale).coerceIn(0, 100)
            val charging = plugged != 0 ||
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            pct to charging
        } catch (_: Throwable) {
            80 to false
        }
    }

    private fun buildComplicationData(
        context: Context,
        type: ComplicationType,
        batteryPct: Int,
        isCharging: Boolean,
        includeTapAction: Boolean
    ): ComplicationData? {
        val tapIntent = if (includeTapAction) {
            PendingIntent.getActivity(
                context,
                201,
                Intent(context, PetActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            null
        }

        val theme = ChargyPrefs.getEyeTheme(context)
        val bond = ChargyPrefs.getBondInfo(context)
        val eyeColor = if (!isCharging && batteryPct < 20) {
            Color.rgb(255, 148, 77)
        } else {
            theme.resolveBaseColor(batteryPct)
        }

        val bmp = renderMiniChargyBitmap(
            sizePx = 96,
            eyeColor = eyeColor,
            isHappy = isCharging || batteryPct >= 80,
            isHungry = !isCharging && batteryPct < 20,
            showStar = bond.level >= 2 && (isCharging || batteryPct >= 95)
        )
        val icon = Icon.createWithBitmap(bmp)
        val smallImage = SmallImage.Builder(icon, SmallImageType.ICON).build()
        val monoImage = MonochromaticImage.Builder(icon).build()
        val label = if (isCharging) "$batteryPct%⚡" else "$batteryPct%"
        val desc = PlainComplicationText.Builder("Chargy $label").build()

        return when (type) {
            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                smallImage = smallImage,
                contentDescription = desc
            ).setTapAction(tapIntent).build()

            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(label).build(),
                contentDescription = desc
            ).setMonochromaticImage(monoImage)
                .setSmallImage(smallImage)
                .setTapAction(tapIntent)
                .build()

            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                value = batteryPct.toFloat(),
                min = 0f,
                max = 100f,
                contentDescription = desc
            ).setText(PlainComplicationText.Builder(label).build())
                .setMonochromaticImage(monoImage)
                .setSmallImage(smallImage)
                .setTapAction(tapIntent)
                .build()

            else -> null
        }
    }

    private fun renderMiniChargyBitmap(
        sizePx: Int,
        eyeColor: Int,
        isHappy: Boolean,
        isHungry: Boolean,
        showStar: Boolean
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val s = sizePx.toFloat()

        // Circular dark badge background so eyes pop on any watch face
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 8, 12, 16)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.47f, bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                s * 0.5f,
                s * 0.5f,
                s * 0.42f,
                intArrayOf(
                    Color.argb(72, Color.red(eyeColor), Color.green(eyeColor), Color.blue(eyeColor)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.2f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.42f, glowPaint)

        val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = eyeColor
            style = Paint.Style.FILL
        }

        val eyeW = s * 0.21f
        val eyeH = s * 0.29f
        val gap = s * 0.145f
        val cy = s * 0.51f

        val eyePath = Path()
        val cutPath = Path()
        val rect = RectF()
        val cutRect = RectF()

        for (side in -1..1 step 2) {
            val isLeft = side < 0
            val cx = s * 0.5f + side * gap
            rect.set(cx - eyeW * 0.5f, cy - eyeH * 0.5f, cx + eyeW * 0.5f, cy + eyeH * 0.5f)
            val rad = eyeW * 0.48f
            eyePath.reset()
            eyePath.addRoundRect(rect, rad, rad, Path.Direction.CW)

            if (isHappy) {
                cutRect.set(
                    rect.left - eyeW * 0.35f,
                    rect.bottom - eyeH * 0.48f,
                    rect.right + eyeW * 0.35f,
                    rect.bottom + eyeH * 0.9f
                )
                cutPath.reset()
                cutPath.addOval(cutRect, Path.Direction.CW)
                eyePath.op(cutPath, Path.Op.DIFFERENCE)
            } else if (isHungry) {
                val closeY = rect.top + eyeH * 0.42f
                val slope = eyeH * 0.12f
                val leftY = if (isLeft) closeY + slope else closeY - slope
                val rightY = if (isLeft) closeY - slope else closeY + slope
                cutPath.reset()
                cutPath.moveTo(rect.left - eyeW, rect.top - eyeH)
                cutPath.lineTo(rect.right + eyeW, rect.top - eyeH)
                cutPath.lineTo(rect.right + eyeW, rightY)
                cutPath.lineTo(rect.left - eyeW, leftY)
                cutPath.close()
                eyePath.op(cutPath, Path.Op.DIFFERENCE)
            }

            canvas.drawPath(eyePath, eyePaint)
        }

        if (showStar) {
            val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(255, 245, 175)
                style = Paint.Style.FILL
            }
            val scx = s * 0.77f
            val scy = s * 0.25f
            val sr = s * 0.065f
            val si = sr * 0.28f
            val sp = Path().apply {
                moveTo(scx, scy - sr)
                quadTo(scx + si, scy - si, scx + sr, scy)
                quadTo(scx + si, scy + si, scx, scy + sr)
                quadTo(scx - si, scy + si, scx - sr, scy)
                quadTo(scx - si, scy - si, scx, scy - sr)
                close()
            }
            canvas.drawPath(sp, starPaint)
        }

        return bmp
    }
}
