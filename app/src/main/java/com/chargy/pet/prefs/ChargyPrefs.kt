package com.chargy.pet.prefs

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import java.time.LocalDate
import java.time.LocalTime

/**
 * Device-protected preferences & bond progression store for Chargy.
 *
 * Uses createDeviceProtectedStorageContext() so BootReceiver (directBootAware = true)
 * can read auto-open preferences safely even before the watch lockscreen PIN is entered.
 */
object ChargyPrefs {

    private const val PREFS_NAME = "chargy_watch_prefs"

    private const val KEY_EYE_THEME = "eye_color_theme"
    private const val KEY_AUTO_OPEN = "auto_open_on_charge"
    private const val KEY_SHOW_BATTERY_RING = "show_battery_ring"
    private const val KEY_ENERGY_SPARKS = "energy_sparks_enabled"
    private const val KEY_SOUND_ENABLED = "sound_enabled"
    private const val KEY_VOICE_ENABLED = "voice_listening_enabled"
    private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
    private const val KEY_HEART_RATE_SYNC = "heart_rate_sync_enabled"
    private const val KEY_AMBIENT_LIGHT = "ambient_light_enabled"
    private const val KEY_NIGHTSTAND_MODE = "nightstand_mode_enabled"
    private const val KEY_QUIET_HOURS = "quiet_hours_enabled"
    private const val KEY_DOZE_TIMEOUT_SEC = "doze_timeout_sec"

    // Progressive Bond / Affection tracking
    private const val KEY_BOND_POINTS = "bond_points"
    private const val KEY_STREAK_DAYS = "bond_streak_days"
    private const val KEY_LAST_EPOCH_DAY = "bond_last_epoch_day"
    private const val KEY_TOTAL_PETS = "bond_total_pets"
    private const val KEY_TOTAL_CHARGES = "bond_total_charges"

    val DOZE_OPTIONS_SEC = intArrayOf(15, 30, 60, 0) // 0 = Never doze

    enum class EyeColorTheme(
        val id: String,
        val displayName: String,
        val baseColor: Int,
        val warmColor: Int,
        val isDynamicBattery: Boolean = false
    ) {
        ICE_CYAN(
            id = "ICE_CYAN",
            displayName = "Ice Cyan",
            baseColor = Color.rgb(92, 244, 255),
            warmColor = Color.rgb(125, 255, 214)
        ),
        BATTERY_DYNAMIC(
            id = "BATTERY_DYNAMIC",
            displayName = "Battery Dynamic",
            baseColor = Color.rgb(92, 244, 255),
            warmColor = Color.rgb(125, 255, 214),
            isDynamicBattery = true
        ),
        SAKURA_PINK(
            id = "SAKURA_PINK",
            displayName = "Sakura Pink",
            baseColor = Color.rgb(255, 133, 192),
            warmColor = Color.rgb(255, 186, 224)
        ),
        SOLAR_AMBER(
            id = "SOLAR_AMBER",
            displayName = "Solar Amber",
            baseColor = Color.rgb(255, 209, 102),
            warmColor = Color.rgb(255, 232, 165)
        ),
        NEON_VIOLET(
            id = "NEON_VIOLET",
            displayName = "Neon Violet",
            baseColor = Color.rgb(179, 136, 255),
            warmColor = Color.rgb(216, 186, 255)
        ),
        EMERALD_MINT(
            id = "EMERALD_MINT",
            displayName = "Emerald Mint",
            baseColor = Color.rgb(82, 255, 184),
            warmColor = Color.rgb(162, 255, 222)
        ),
        CRIMSON_CORAL(
            id = "CRIMSON_CORAL",
            displayName = "Crimson Coral",
            baseColor = Color.rgb(255, 107, 107),
            warmColor = Color.rgb(255, 168, 138)
        );

        fun resolveBaseColor(batteryPct: Int): Int {
            if (!isDynamicBattery) return baseColor
            val pct = batteryPct.coerceIn(0, 100)
            return when {
                pct <= 20 -> lerpRgb(
                    Color.rgb(255, 112, 77),  // Low coral-orange
                    Color.rgb(255, 184, 77),  // Warm amber
                    pct / 20f
                )
                pct <= 55 -> lerpRgb(
                    Color.rgb(255, 184, 77),  // Warm amber
                    Color.rgb(92, 244, 255),  // Signature Ice Cyan
                    (pct - 20) / 35f
                )
                pct <= 90 -> lerpRgb(
                    Color.rgb(92, 244, 255),  // Signature Ice Cyan
                    Color.rgb(82, 255, 184),  // Emerald Mint
                    (pct - 55) / 35f
                )
                else -> lerpRgb(
                    Color.rgb(82, 255, 184),  // Emerald Mint
                    Color.rgb(124, 255, 155), // Full bright mint
                    (pct - 90) / 10f
                )
            }
        }

        fun resolveWarmColor(batteryPct: Int): Int {
            if (!isDynamicBattery) return warmColor
            val dynBase = resolveBaseColor(batteryPct)
            return lerpRgb(dynBase, Color.rgb(190, 255, 230), 0.42f)
        }

        companion object {
            fun fromId(id: String?): EyeColorTheme {
                return entries.firstOrNull { it.id == id } ?: ICE_CYAN
            }

            private fun lerpRgb(c1: Int, c2: Int, t: Float): Int {
                val clamped = t.coerceIn(0f, 1f)
                val r = Color.red(c1) + ((Color.red(c2) - Color.red(c1)) * clamped).toInt()
                val g = Color.green(c1) + ((Color.green(c2) - Color.green(c1)) * clamped).toInt()
                val b = Color.blue(c1) + ((Color.blue(c2) - Color.blue(c1)) * clamped).toInt()
                return Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
            }
        }
    }

    enum class TimeMood {
        MORNING_STRETCH,
        DAYTIME,
        LATE_NIGHT_SLEEPY
    }

    data class BondInfo(
        val level: Int,
        val title: String,
        val points: Int,
        val currentFloor: Int,
        val nextTarget: Int,
        val streakDays: Int,
        val totalPets: Int,
        val totalCharges: Int
    ) {
        val progressFraction: Float
            get() {
                if (nextTarget <= currentFloor) return 1f
                return ((points - currentFloor).toFloat() / (nextTarget - currentFloor).toFloat())
                    .coerceIn(0f, 1f)
            }
    }

    private fun prefs(context: Context): SharedPreferences {
        val appCtx = context.applicationContext ?: context
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        return dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getEyeTheme(context: Context): EyeColorTheme =
        EyeColorTheme.fromId(prefs(context).getString(KEY_EYE_THEME, EyeColorTheme.ICE_CYAN.id))

    fun setEyeTheme(context: Context, theme: EyeColorTheme) {
        prefs(context).edit().putString(KEY_EYE_THEME, theme.id).apply()
    }

    fun isAutoOpenEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_OPEN, true)

    fun setAutoOpenEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_OPEN, enabled).apply()
    }

    fun isShowBatteryRingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_BATTERY_RING, true)

    fun setShowBatteryRingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_BATTERY_RING, enabled).apply()
    }

    fun isEnergySparksEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENERGY_SPARKS, true)

    fun setEnergySparksEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENERGY_SPARKS, enabled).apply()
    }

    fun isSoundEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SOUND_ENABLED, true)

    fun setSoundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply()
    }

    fun isVoiceListeningEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VOICE_ENABLED, true)

    fun setVoiceListeningEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_VOICE_ENABLED, enabled).apply()
    }

    fun isHapticsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTICS_ENABLED, true)

    fun setHapticsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTICS_ENABLED, enabled).apply()
    }

    fun isHeartRateSyncEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HEART_RATE_SYNC, true)

    fun setHeartRateSyncEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HEART_RATE_SYNC, enabled).apply()
    }

    fun isAmbientLightEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AMBIENT_LIGHT, true)

    fun setAmbientLightEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AMBIENT_LIGHT, enabled).apply()
    }

    fun isNightstandModeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NIGHTSTAND_MODE, true)

    fun setNightstandModeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NIGHTSTAND_MODE, enabled).apply()
    }

    fun isQuietHoursEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_QUIET_HOURS, true)

    fun setQuietHoursEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_QUIET_HOURS, enabled).apply()
    }

    fun getDozeTimeoutSec(context: Context): Int =
        prefs(context).getInt(KEY_DOZE_TIMEOUT_SEC, 30)

    fun setDozeTimeoutSec(context: Context, seconds: Int) {
        prefs(context).edit().putInt(KEY_DOZE_TIMEOUT_SEC, seconds).apply()
    }

    fun cycleDozeTimeoutSec(context: Context): Int {
        val current = getDozeTimeoutSec(context)
        val idx = DOZE_OPTIONS_SEC.indexOf(current)
        val next = DOZE_OPTIONS_SEC[(idx + 1) % DOZE_OPTIONS_SEC.size]
        setDozeTimeoutSec(context, next)
        return next
    }

    fun formatDozeTimeout(seconds: Int): String {
        return if (seconds <= 0) "Never" else "${seconds}s"
    }

    // -------------------------------------------------------------------------
    // Time-of-Day & Quiet Night Logic
    // -------------------------------------------------------------------------

    fun currentTimeMood(): TimeMood {
        val hour = try {
            LocalTime.now().hour
        } catch (_: Throwable) {
            12
        }
        return when {
            hour >= 23 || hour < 6 -> TimeMood.LATE_NIGHT_SLEEPY
            hour in 6..9 -> TimeMood.MORNING_STRETCH
            else -> TimeMood.DAYTIME
        }
    }

    fun isQuietNightActive(context: Context): Boolean {
        return isQuietHoursEnabled(context) && currentTimeMood() == TimeMood.LATE_NIGHT_SLEEPY
    }

    // -------------------------------------------------------------------------
    // Progressive Bond / Affection System
    // -------------------------------------------------------------------------

    fun recordAffection(
        context: Context,
        points: Int,
        petSession: Boolean = false,
        chargeSession: Boolean = false
    ): BondInfo {
        val p = prefs(context)
        val today = try {
            LocalDate.now().toEpochDay()
        } catch (_: Throwable) {
            0L
        }
        val prevDay = p.getLong(KEY_LAST_EPOCH_DAY, -1L)
        var streak = p.getInt(KEY_STREAK_DAYS, 0)
        var streakBonus = 0

        if (today > 0L) {
            when {
                prevDay < 0L -> {
                    streak = 1
                    streakBonus = 3
                }
                today == prevDay + 1L -> {
                    streak += 1
                    streakBonus = 5
                }
                today > prevDay + 1L -> {
                    streak = 1
                }
            }
        }

        val newPoints = (p.getInt(KEY_BOND_POINTS, 0) + points + streakBonus).coerceAtLeast(0)
        val newPets = p.getInt(KEY_TOTAL_PETS, 0) + (if (petSession) 1 else 0)
        val newCharges = p.getInt(KEY_TOTAL_CHARGES, 0) + (if (chargeSession) 1 else 0)

        p.edit()
            .putInt(KEY_BOND_POINTS, newPoints)
            .putInt(KEY_STREAK_DAYS, streak.coerceAtLeast(1))
            .putLong(KEY_LAST_EPOCH_DAY, if (today > 0L) today else prevDay)
            .putInt(KEY_TOTAL_PETS, newPets)
            .putInt(KEY_TOTAL_CHARGES, newCharges)
            .apply()

        return getBondInfo(context)
    }

    fun getBondInfo(context: Context): BondInfo {
        val p = prefs(context)
        val pts = p.getInt(KEY_BOND_POINTS, 0)
        val streak = p.getInt(KEY_STREAK_DAYS, 1).coerceAtLeast(1)
        val pets = p.getInt(KEY_TOTAL_PETS, 0)
        val charges = p.getInt(KEY_TOTAL_CHARGES, 0)

        return when {
            pts < 30 -> BondInfo(1, "Curious Spark", pts, 0, 30, streak, pets, charges)
            pts < 100 -> BondInfo(2, "Cozy Buddy", pts, 30, 100, streak, pets, charges)
            pts < 250 -> BondInfo(3, "Star Companion", pts, 100, 250, streak, pets, charges)
            else -> BondInfo(4, "Soulmate", pts, 250, 250, streak, pets, charges)
        }
    }
}
