package com.chargy.pet

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.chargy.pet.audio.HummingSynthesizer
import com.chargy.pet.complication.ChargyComplicationService
import com.chargy.pet.prefs.ChargyPrefs
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Round-screen AMOLED Settings Activity for Samsung Galaxy Watch.
 *
 * Features:
 * - Live animated mini-Chargy preview that reacts as you switch color themes
 * - Progressive Bond / Affection level & streak card
 * - 7 Color themes including Battery Dynamic gradient
 * - Full control over auto-open on charger, battery HUD, sparks, audio, voice/sing-along,
 *   haptics, heart-rate sync, ambient light, 90° nightstand mode, quiet hours, and doze timer
 * - Native rotary bezel scrolling & Wear OS swipe-to-dismiss back navigation
 */
class SettingsActivity : Activity() {

    companion object {
        private const val REQ_MIC = 3101
        private const val REQ_BODY_SENSORS = 3102
    }

    private lateinit var previewSynthesizer: HummingSynthesizer
    private lateinit var miniPreview: MiniEyesPreviewView
    private lateinit var themeLabelView: TextView
    private val swatchViews = ArrayList<ColorSwatchView>()
    private var overlayBannerContainer: LinearLayout? = null

    private val vibrator: Vibrator? by lazy {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Throwable) {
            null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        previewSynthesizer = HummingSynthesizer().apply {
            soundEnabled = ChargyPrefs.isSoundEnabled(this@SettingsActivity)
            quietModeActive = ChargyPrefs.isQuietNightActive(this@SettingsActivity)
            start()
        }

        val dm = resources.displayMetrics
        val minScreenPx = min(dm.widthPixels, dm.heightPixels)
        val horizPad = (minScreenPx * 0.095f).toInt()
        val vertSafePad = (minScreenPx * 0.19f).toInt()

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isVerticalScrollBarEnabled = false
            isFocusable = true
            isFocusableInTouchMode = true
            clipToPadding = false
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(horizPad, vertSafePad, horizPad, vertSafePad)
        }

        // 1. Header Title
        val headerTitle = TextView(this).apply {
            text = getString(R.string.settings_title)
            setTextColor(Color.rgb(210, 228, 242))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.068f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        root.addView(headerTitle)

        // 2. Live Animated Mini-Chargy Eyes Preview
        val currentBattery = readBatteryPct()
        miniPreview = MiniEyesPreviewView(this, currentBattery).apply {
            theme = ChargyPrefs.getEyeTheme(this@SettingsActivity)
            setOnClickListener {
                triggerHappyBounce()
                tickHaptic()
                previewSynthesizer.playTapCurious()
            }
        }
        root.addView(
            miniPreview,
            LinearLayout.LayoutParams(
                (minScreenPx * 0.44f).toInt(),
                (minScreenPx * 0.22f).toInt()
            ).apply {
                topMargin = dp(6)
            }
        )

        themeLabelView = TextView(this).apply {
            text = ChargyPrefs.getEyeTheme(this@SettingsActivity).displayName
            setTextColor(Color.rgb(150, 210, 230))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.052f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        root.addView(
            themeLabelView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(8)
            }
        )

        // 3. Color Swatches Grid (2 clean centered rows for round watch ergonomics)
        val themes = ChargyPrefs.EyeColorTheme.entries
        val swatchSize = (minScreenPx * 0.145f).toInt().coerceAtLeast(dp(30))
        val swatchMargin = dp(4)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        themes.forEachIndexed { idx, themeOption ->
            val sv = ColorSwatchView(this, themeOption, currentBattery).apply {
                isSelectedSwatch = (themeOption == ChargyPrefs.getEyeTheme(this@SettingsActivity))
                setOnClickListener {
                    selectColorTheme(themeOption)
                }
            }
            swatchViews.add(sv)
            val lp = LinearLayout.LayoutParams(swatchSize, swatchSize).apply {
                setMargins(swatchMargin, swatchMargin, swatchMargin, swatchMargin)
            }
            if (idx < 4) row1.addView(sv, lp) else row2.addView(sv, lp)
        }
        root.addView(row1)
        root.addView(row2, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        // 4. Bond / Affection Status Card
        root.addView(buildBondCard(minScreenPx))

        // 5. Section: Charging & Display
        root.addView(buildSectionHeader("CHARGING & DISPLAY", minScreenPx))

        // Overlay permission warning banner (shown dynamically if auto-open is ON without overlay access)
        val overlayCard = buildActionCard(
            title = "Allow Display Over Apps",
            subtitle = "Needed to wake over charging ring",
            accentColor = Color.rgb(92, 244, 255),
            minScreenPx = minScreenPx
        ) {
            openOverlaySettings()
        }
        overlayBannerContainer = overlayCard
        root.addView(overlayCard)

        root.addView(
            buildToggleCard(
                title = "Auto-open on charger",
                subtitle = "Wake Chargy when plugged in",
                initialState = ChargyPrefs.isAutoOpenEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setAutoOpenEnabled(this, enabled)
                if (enabled) {
                    ChargingWatcherService.ensureRunning(this)
                } else {
                    ChargingWatcherService.stopWatcher(this)
                }
                refreshOverlayBanner()
            }
        )

        root.addView(
            buildToggleCard(
                title = "Battery ring on tap",
                subtitle = "Show orbital % arc briefly",
                initialState = ChargyPrefs.isShowBatteryRingEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setShowBatteryRingEnabled(this, enabled)
            }
        )

        root.addView(
            buildToggleCard(
                title = "Charging sparks",
                subtitle = "Luminous particles while charging",
                initialState = ChargyPrefs.isEnergySparksEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setEnergySparksEnabled(this, enabled)
            }
        )

        root.addView(
            buildCycleCard(
                title = "Doze timeout",
                subtitle = "Dim eyes while idle on charger",
                initialValueText = ChargyPrefs.formatDozeTimeout(ChargyPrefs.getDozeTimeoutSec(this)),
                minScreenPx = minScreenPx
            ) {
                val next = ChargyPrefs.cycleDozeTimeoutSec(this)
                ChargyPrefs.formatDozeTimeout(next)
            }
        )

        // 6. Section: Sound, Voice & Personality
        root.addView(buildSectionHeader("SOUND & VOICE", minScreenPx))

        root.addView(
            buildToggleCard(
                title = "Humming sound",
                subtitle = "Expressive formant voice",
                initialState = ChargyPrefs.isSoundEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setSoundEnabled(this, enabled)
                previewSynthesizer.soundEnabled = enabled
                if (enabled) previewSynthesizer.playTapCurious()
            }
        )

        root.addView(
            buildToggleCard(
                title = "Voice & Sing-along",
                subtitle = "Reply to questions & melodies",
                initialState = ChargyPrefs.isVoiceListeningEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setVoiceListeningEnabled(this, enabled)
                if (enabled && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                }
            }
        )

        root.addView(
            buildToggleCard(
                title = "Purr haptics",
                subtitle = "Subtle touch & purr vibrations",
                initialState = ChargyPrefs.isHapticsEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setHapticsEnabled(this, enabled)
            }
        )

        root.addView(
            buildToggleCard(
                title = "Quiet night hours",
                subtitle = "Whisper & dim (23:00 - 06:00)",
                initialState = ChargyPrefs.isQuietHoursEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setQuietHoursEnabled(this, enabled)
                previewSynthesizer.quietModeActive = ChargyPrefs.isQuietNightActive(this)
            }
        )

        // 7. Section: Watch Sensors
        root.addView(buildSectionHeader("WATCH SENSORS", minScreenPx))

        root.addView(
            buildToggleCard(
                title = "Nightstand 90° dock",
                subtitle = "Rotate eyes & clock sideways",
                initialState = ChargyPrefs.isNightstandModeEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setNightstandModeEnabled(this, enabled)
            }
        )

        root.addView(
            buildToggleCard(
                title = "Ambient light",
                subtitle = "Dilate in dark & squint in flash",
                initialState = ChargyPrefs.isAmbientLightEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setAmbientLightEnabled(this, enabled)
            }
        )

        root.addView(
            buildToggleCard(
                title = "Heart rate sync",
                subtitle = "Pulse with wrist BPM manually",
                initialState = ChargyPrefs.isHeartRateSyncEnabled(this),
                minScreenPx = minScreenPx
            ) { enabled ->
                ChargyPrefs.setHeartRateSyncEnabled(this, enabled)
                if (enabled && checkSelfPermission(Manifest.permission.BODY_SENSORS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.BODY_SENSORS), REQ_BODY_SENSORS)
                }
            }
        )

        // 8. Done Pill Button at Bottom
        val doneBtn = TextView(this).apply {
            text = "Done"
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.056f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.rgb(92, 244, 255))
            }
            setPadding(dp(22), dp(8), dp(22), dp(8))
            setOnClickListener {
                tickHaptic()
                finish()
            }
        }
        root.addView(
            doneBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        )

        scrollView.addView(root)
        setContentView(scrollView)
        scrollView.post { scrollView.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        refreshOverlayBanner()
    }

    override fun onDestroy() {
        previewSynthesizer.stop()
        super.onDestroy()
    }

    private fun refreshOverlayBanner() {
        val show = ChargyPrefs.isAutoOpenEnabled(this) && !Settings.canDrawOverlays(this)
        overlayBannerContainer?.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun selectColorTheme(theme: ChargyPrefs.EyeColorTheme) {
        ChargyPrefs.setEyeTheme(this, theme)
        miniPreview.theme = theme
        miniPreview.triggerHappyBounce()
        themeLabelView.text = theme.displayName
        val resolved = theme.resolveBaseColor(readBatteryPct())
        themeLabelView.setTextColor(resolved)

        swatchViews.forEach { sv ->
            sv.isSelectedSwatch = (sv.theme == theme)
            sv.invalidate()
        }
        tickHaptic()
        previewSynthesizer.playTapCurious()
        ChargyComplicationService.requestComplicationUpdate(this)
    }

    private fun buildBondCard(minScreenPx: Int): View {
        val bond = ChargyPrefs.getBondInfo(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.rgb(18, 24, 34))
                setStroke(dp(1), Color.argb(65, 92, 244, 255))
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }

        val titleRow = TextView(this).apply {
            text = "✦ Lv.${bond.level} · ${bond.title}"
            setTextColor(Color.rgb(255, 236, 165))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.052f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val statsRow = TextView(this).apply {
            text = "${bond.streakDays}d streak · ${bond.totalPets} pets · ${bond.points} pts"
            setTextColor(Color.rgb(155, 175, 195))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.042f)
        }

        val barTrack = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(Color.rgb(34, 44, 58))
            }
        }
        val barFill = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(Color.rgb(92, 244, 255))
            }
        }
        barTrack.post {
            val fillW = (barTrack.width * bond.progressFraction).toInt().coerceAtLeast(dp(6))
            barFill.layoutParams = FrameLayout.LayoutParams(fillW, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        barTrack.addView(barFill, FrameLayout.LayoutParams(dp(10), ViewGroup.LayoutParams.MATCH_PARENT))

        card.addView(titleRow)
        card.addView(statsRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2) })
        card.addView(barTrack, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(5)
        ).apply { topMargin = dp(6) })

        return card.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
    }

    private fun buildSectionHeader(title: String, minScreenPx: Int): View {
        return TextView(this).apply {
            text = title
            setTextColor(Color.rgb(112, 138, 162))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.042f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(5)
            }
        }
    }

    private fun buildToggleCard(
        title: String,
        subtitle: String,
        initialState: Boolean,
        minScreenPx: Int,
        onToggle: (Boolean) -> Unit
    ): View {
        var checked = initialState

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = createCardDrawable()
            setPadding(dp(12), dp(9), dp(10), dp(9))
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val titleTv = TextView(this).apply {
            text = title
            setTextColor(Color.rgb(235, 242, 250))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.052f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val subTv = TextView(this).apply {
            text = subtitle
            setTextColor(Color.rgb(142, 160, 178))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.040f)
        }
        textCol.addView(titleTv)
        textCol.addView(subTv)

        val pillIndicator = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.042f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(9), dp(4), dp(9), dp(4))
        }

        fun applyVisual() {
            pillIndicator.text = if (checked) "ON" else "OFF"
            pillIndicator.setTextColor(if (checked) Color.BLACK else Color.rgb(170, 185, 200))
            pillIndicator.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(if (checked) Color.rgb(92, 244, 255) else Color.rgb(38, 46, 58))
            }
        }
        applyVisual()

        card.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(
            pillIndicator,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        )

        card.setOnClickListener {
            checked = !checked
            applyVisual()
            tickHaptic()
            onToggle(checked)
        }

        return card.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
    }

    private fun buildCycleCard(
        title: String,
        subtitle: String,
        initialValueText: String,
        minScreenPx: Int,
        onCycle: () -> String
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = createCardDrawable()
            setPadding(dp(12), dp(9), dp(10), dp(9))
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val titleTv = TextView(this).apply {
            text = title
            setTextColor(Color.rgb(235, 242, 250))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.052f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val subTv = TextView(this).apply {
            text = subtitle
            setTextColor(Color.rgb(142, 160, 178))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.040f)
        }
        textCol.addView(titleTv)
        textCol.addView(subTv)

        val valueBadge = TextView(this).apply {
            text = initialValueText
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(92, 244, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.044f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.rgb(28, 42, 54))
            }
        }

        card.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(
            valueBadge,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        )

        card.setOnClickListener {
            valueBadge.text = onCycle()
            tickHaptic()
        }

        return card.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
    }

    private fun buildActionCard(
        title: String,
        subtitle: String,
        accentColor: Int,
        minScreenPx: Int,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.rgb(22, 34, 44))
                setStroke(dp(1), accentColor)
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(TextView(context).apply {
                text = title
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.050f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            })
            addView(TextView(context).apply {
                text = subtitle
                setTextColor(Color.rgb(185, 205, 220))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, minScreenPx * 0.040f)
            })
            setOnClickListener {
                tickHaptic()
                onClick()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
    }

    private fun createCardDrawable(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(Color.rgb(20, 25, 34))
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        } catch (_: Throwable) {
            try {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            } catch (_: Throwable) {
            }
        }
    }

    private fun readBatteryPct(): Int {
        return try {
            val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, 80) ?: 80
            val scale = (sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
            ((level * 100) / scale).coerceIn(0, 100)
        } catch (_: Throwable) {
            80
        }
    }

    private fun tickHaptic() {
        if (!ChargyPrefs.isHapticsEnabled(this)) return
        try {
            val v = vibrator ?: return
            if (v.hasVibrator()) {
                v.vibrate(VibrationEffect.createOneShot(12L, 80))
            }
        } catch (_: Throwable) {
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /**
     * Live 60fps Mini-Chargy Eyes header widget so the user immediately sees
     * Chargy's expressive eyes & glow in the selected color theme!
     */
    private class MiniEyesPreviewView(
        context: Context,
        private val batteryPct: Int
    ) : View(context) {

        var theme: ChargyPrefs.EyeColorTheme = ChargyPrefs.EyeColorTheme.ICE_CYAN
            set(value) {
                field = value
                invalidate()
            }

        private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val eyePath = Path()
        private val cutPath = Path()
        private val rect = RectF()
        private val cutRect = RectF()
        private var startNs = System.nanoTime()
        private var happyBounceTimer = 0f

        fun triggerHappyBounce() {
            happyBounceTimer = 0.85f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val nowNs = System.nanoTime()
            val t = (nowNs - startNs) / 1_000_000_000f
            if (happyBounceTimer > 0f) {
                happyBounceTimer = (happyBounceTimer - 0.016f).coerceAtLeast(0f)
            }

            val w = width.toFloat()
            val h = height.toFloat()
            val color = theme.resolveBaseColor(batteryPct)
            eyePaint.color = color

            val bounceOffset = if (happyBounceTimer > 0f) {
                -sin(happyBounceTimer * PI.toFloat() * 2.2f) * h * 0.10f
            } else {
                sin(t * 2.4f) * h * 0.03f
            }

            val eyeW = h * 0.44f
            val eyeH = h * 0.62f
            val gap = h * 0.36f
            val cy = h * 0.52f + bounceOffset

            for (side in -1..1 step 2) {
                val cx = w * 0.5f + side * gap
                glowPaint.shader = RadialGradient(
                    cx,
                    cy,
                    eyeH * 0.9f,
                    intArrayOf(
                        Color.argb(65, Color.red(color), Color.green(color), Color.blue(color)),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0.15f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, eyeH * 0.9f, glowPaint)

                rect.set(cx - eyeW * 0.5f, cy - eyeH * 0.5f, cx + eyeW * 0.5f, cy + eyeH * 0.5f)
                val r = eyeW * 0.48f
                eyePath.reset()
                eyePath.addRoundRect(rect, r, r, Path.Direction.CW)

                val happyAmt = if (happyBounceTimer > 0f) 0.52f else 0.24f
                cutRect.set(
                    rect.left - eyeW * 0.35f,
                    rect.bottom - eyeH * happyAmt,
                    rect.right + eyeW * 0.35f,
                    rect.bottom + eyeH * 0.9f
                )
                cutPath.reset()
                cutPath.addOval(cutRect, Path.Direction.CW)
                eyePath.op(cutPath, Path.Op.DIFFERENCE)

                canvas.drawPath(eyePath, eyePaint)
            }

            postInvalidateOnAnimation()
        }
    }

    /**
     * Circular color theme swatch button (renders a multi-stop gradient for Battery Dynamic!).
     */
    private class ColorSwatchView(
        context: Context,
        val theme: ChargyPrefs.EyeColorTheme,
        private val batteryPct: Int
    ) : View(context) {

        var isSelectedSwatch: Boolean = false
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f
            val cy = height * 0.5f
            val maxR = min(width, height) * 0.5f

            if (theme.isDynamicBattery) {
                fillPaint.shader = LinearGradient(
                    0f,
                    height.toFloat(),
                    width.toFloat(),
                    0f,
                    intArrayOf(
                        Color.rgb(255, 120, 77),
                        Color.rgb(92, 244, 255),
                        Color.rgb(82, 255, 184)
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else {
                fillPaint.shader = null
                fillPaint.color = theme.resolveBaseColor(batteryPct)
            }

            val innerR = if (isSelectedSwatch) maxR * 0.72f else maxR * 0.80f
            canvas.drawCircle(cx, cy, innerR, fillPaint)

            if (isSelectedSwatch) {
                ringPaint.strokeWidth = maxR * 0.13f
                canvas.drawCircle(cx, cy, maxR * 0.90f, ringPaint)
            }
        }
    }
}
