package com.elkaddiri.rgaith.game

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

enum class RaceMode(val labelAr: String, val labelEn: String) {
    RALLY("رالي 12", "RALLY"),
    TIME_TRIAL("ضد الزمن", "TIME TRIAL"),
    FREE_HUNT("صيد الكنوز", "FREE HUNT");

    fun next(): RaceMode = values()[(ordinal + 1) % values().size]
}

enum class DifficultyLevel(
    val labelAr: String,
    val labelEn: String,
    val aiSpeedMult: Float,
    val rewardMult: Float
) {
    EASY("سهل", "EASY", 0.87f, 1.0f),
    MEDIUM("متوسط", "PRO", 1.00f, 1.25f),
    HARD("محترف", "ELITE", 1.11f, 1.50f);

    fun next(): DifficultyLevel = values()[(ordinal + 1) % values().size]
}

enum class TimeOfDay(val labelAr: String, val labelEn: String) {
    AUTO("تلقائي", "AUTO"),
    DAY("نهار", "DAY"),
    SUNSET("غروب", "SUNSET"),
    NIGHT("ليل", "NIGHT");

    fun next(): TimeOfDay = values()[(ordinal + 1) % values().size]
}

enum class WeatherMode(val labelAr: String, val labelEn: String) {
    CLEAR("صحو", "CLEAR"),
    RAIN("مطر", "RAIN"),
    SANDSTORM("عاصفة", "SANDSTORM");

    fun next(): WeatherMode = values()[(ordinal + 1) % values().size]
}

enum class UpgradeType(
    val labelAr: String,
    val descAr: String,
    val icon: String
) {
    ENGINE("المحرك والعزم", "+سرعة قصوى وتسارع أقوى", "🏎️"),
    TURBO("النيترو والتوربو", "+شحن أسرع وسرعة دفع", "🚀"),
    TIRES("إطارات الرالي", "+تماسك خارج المسار وانعطاف", "🛞"),
    SUSPENSION("التعليق والقفزات", "+امتصاص الصدمات وثبات الهبوط", "🔩")
}

enum class DefenderLivery(
    val labelAr: String,
    val cost: Int,
    val r: Float,
    val g: Float,
    val b: Float,
    val swatchArgb: Int
) {
    KESWICK_GREEN("أخضر كيسويك", 0, 0.18f, 0.36f, 0.23f, Color.rgb(46, 92, 59)),
    CAMEL_SAND("رملي داكار", 220, 0.86f, 0.64f, 0.16f, Color.rgb(219, 163, 41)),
    SAHARA_RED("ياقوتي صحراوي", 380, 0.68f, 0.13f, 0.10f, Color.rgb(174, 33, 26)),
    OBSIDIAN_BLACK("أسود ملكي", 550, 0.11f, 0.12f, 0.14f, Color.rgb(34, 36, 40)),
    ATLAS_WHITE("أبيض الأطلس", 720, 0.87f, 0.87f, 0.83f, Color.rgb(222, 222, 212)),
    ROYAL_COBALT("أزرق ملكي", 950, 0.10f, 0.28f, 0.68f, Color.rgb(26, 72, 174))
}

data class UpgradeModifiers(
    val engineLevel: Int = 0,
    val turboLevel: Int = 0,
    val tiresLevel: Int = 0,
    val suspensionLevel: Int = 0
) {
    val topSpeedBonusMs: Float get() = engineLevel * 2.4f
    val accelMult: Float get() = 1f + engineLevel * 0.08f
    val nitroDrainMult: Float get() = (1f - turboLevel * 0.09f).coerceAtLeast(0.50f)
    val nitroRegenMult: Float get() = 1f + turboLevel * 0.16f
    val nitroSpeedBonusMs: Float get() = turboLevel * 2.6f
    val offRoadGripBonus: Float get() = tiresLevel * 0.025f
    val steerGripMult: Float get() = 1f + tiresLevel * 0.06f
    val suspensionMult: Float get() = 1f + suspensionLevel * 0.09f
}

data class GarageSnapshot(
    val engineLevel: Int = 0,
    val turboLevel: Int = 0,
    val tiresLevel: Int = 0,
    val suspensionLevel: Int = 0,
    val activeLivery: DefenderLivery = DefenderLivery.KESWICK_GREEN,
    val unlockedLiveriesMask: Int = 1,
    val useKmh: Boolean = true,
    val raceMode: RaceMode = RaceMode.RALLY,
    val difficulty: DifficultyLevel = DifficultyLevel.MEDIUM,
    val timeOfDay: TimeOfDay = TimeOfDay.AUTO,
    val weatherMode: WeatherMode = WeatherMode.CLEAR,
    val raceLaps: Int = 3
) {
    fun levelFor(type: UpgradeType): Int = when (type) {
        UpgradeType.ENGINE -> engineLevel
        UpgradeType.TURBO -> turboLevel
        UpgradeType.TIRES -> tiresLevel
        UpgradeType.SUSPENSION -> suspensionLevel
    }

    fun isLiveryUnlocked(livery: DefenderLivery): Boolean =
        (unlockedLiveriesMask and (1 shl livery.ordinal)) != 0
}

/**
 * Persistent vehicle garage (upgrades & paint liveries) and race setup preferences
 * for GHAITH (غيث — com.elkaddiri.rgaith).
 */
class GarageManager(context: Context, private val rewards: RewardsManager) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("ghaith_garage", Context.MODE_PRIVATE)

    private var engineLevel = prefs.getInt(KEY_ENGINE, 0).coerceIn(0, MAX_LEVEL)
    private var turboLevel = prefs.getInt(KEY_TURBO, 0).coerceIn(0, MAX_LEVEL)
    private var tiresLevel = prefs.getInt(KEY_TIRES, 0).coerceIn(0, MAX_LEVEL)
    private var suspensionLevel = prefs.getInt(KEY_SUSP, 0).coerceIn(0, MAX_LEVEL)
    private var activeLiveryIdx = prefs.getInt(KEY_LIVERY, 0).coerceIn(0, DefenderLivery.values().lastIndex)
    private var unlockedLiveriesMask = prefs.getInt(KEY_UNLOCKED_LIVERIES, 1) or 1

    private var useKmh = prefs.getBoolean(KEY_USE_KMH, true)
    private var raceModeIdx = prefs.getInt(KEY_MODE, 0).coerceIn(0, RaceMode.values().lastIndex)
    private var difficultyIdx = prefs.getInt(KEY_DIFF, DifficultyLevel.MEDIUM.ordinal).coerceIn(0, DifficultyLevel.values().lastIndex)
    private var timeOfDayIdx = prefs.getInt(KEY_TIME, 0).coerceIn(0, TimeOfDay.values().lastIndex)
    private var weatherIdx = prefs.getInt(KEY_WEATHER, 0).coerceIn(0, WeatherMode.values().lastIndex)
    private var raceLaps = prefs.getInt(KEY_LAPS, 3).let { if (it in intArrayOf(2, 3, 5)) it else 3 }

    fun upgradeCost(currentLevel: Int): Int {
        if (currentLevel >= MAX_LEVEL) return 0
        return UPGRADE_COSTS[currentLevel]
    }

    @Synchronized
    fun buyOrNextUpgrade(type: UpgradeType): Boolean {
        val cur = when (type) {
            UpgradeType.ENGINE -> engineLevel
            UpgradeType.TURBO -> turboLevel
            UpgradeType.TIRES -> tiresLevel
            UpgradeType.SUSPENSION -> suspensionLevel
        }
        if (cur >= MAX_LEVEL) return false
        val cost = upgradeCost(cur)
        if (!rewards.spendCoins(cost)) return false
        when (type) {
            UpgradeType.ENGINE -> engineLevel++
            UpgradeType.TURBO -> turboLevel++
            UpgradeType.TIRES -> tiresLevel++
            UpgradeType.SUSPENSION -> suspensionLevel++
        }
        rewards.recordGarageUpgrade(engineLevel + turboLevel + tiresLevel + suspensionLevel)
        saveLocked()
        return true
    }

    @Synchronized
    fun selectOrBuyLivery(livery: DefenderLivery): Boolean {
        val bit = 1 shl livery.ordinal
        if ((unlockedLiveriesMask and bit) == 0) {
            if (!rewards.spendCoins(livery.cost)) return false
            unlockedLiveriesMask = unlockedLiveriesMask or bit
            rewards.recordGarageUpgrade(engineLevel + turboLevel + tiresLevel + suspensionLevel + Integer.bitCount(unlockedLiveriesMask) - 1)
        }
        activeLiveryIdx = livery.ordinal
        saveLocked()
        return true
    }

    @Synchronized
    fun toggleSpeedUnit(): Boolean {
        useKmh = !useKmh
        saveLocked()
        return useKmh
    }

    @Synchronized
    fun cycleRaceMode(): RaceMode {
        raceModeIdx = (raceModeIdx + 1) % RaceMode.values().size
        saveLocked()
        return RaceMode.values()[raceModeIdx]
    }

    @Synchronized
    fun cycleDifficulty(): DifficultyLevel {
        difficultyIdx = (difficultyIdx + 1) % DifficultyLevel.values().size
        saveLocked()
        return DifficultyLevel.values()[difficultyIdx]
    }

    @Synchronized
    fun cycleTimeOfDay(): TimeOfDay {
        timeOfDayIdx = (timeOfDayIdx + 1) % TimeOfDay.values().size
        saveLocked()
        return TimeOfDay.values()[timeOfDayIdx]
    }

    @Synchronized
    fun cycleWeather(): WeatherMode {
        weatherIdx = (weatherIdx + 1) % WeatherMode.values().size
        saveLocked()
        return WeatherMode.values()[weatherIdx]
    }

    @Synchronized
    fun cycleLaps(): Int {
        raceLaps = when (raceLaps) {
            2 -> 3
            3 -> 5
            else -> 2
        }
        saveLocked()
        return raceLaps
    }

    @Synchronized
    fun getModifiers(): UpgradeModifiers = UpgradeModifiers(
        engineLevel = engineLevel,
        turboLevel = turboLevel,
        tiresLevel = tiresLevel,
        suspensionLevel = suspensionLevel
    )

    @Synchronized
    fun getSnapshot(): GarageSnapshot = GarageSnapshot(
        engineLevel = engineLevel,
        turboLevel = turboLevel,
        tiresLevel = tiresLevel,
        suspensionLevel = suspensionLevel,
        activeLivery = DefenderLivery.values()[activeLiveryIdx],
        unlockedLiveriesMask = unlockedLiveriesMask,
        useKmh = useKmh,
        raceMode = RaceMode.values()[raceModeIdx],
        difficulty = DifficultyLevel.values()[difficultyIdx],
        timeOfDay = TimeOfDay.values()[timeOfDayIdx],
        weatherMode = WeatherMode.values()[weatherIdx],
        raceLaps = raceLaps
    )

    private fun saveLocked() {
        prefs.edit()
            .putInt(KEY_ENGINE, engineLevel)
            .putInt(KEY_TURBO, turboLevel)
            .putInt(KEY_TIRES, tiresLevel)
            .putInt(KEY_SUSP, suspensionLevel)
            .putInt(KEY_LIVERY, activeLiveryIdx)
            .putInt(KEY_UNLOCKED_LIVERIES, unlockedLiveriesMask)
            .putBoolean(KEY_USE_KMH, useKmh)
            .putInt(KEY_MODE, raceModeIdx)
            .putInt(KEY_DIFF, difficultyIdx)
            .putInt(KEY_TIME, timeOfDayIdx)
            .putInt(KEY_WEATHER, weatherIdx)
            .putInt(KEY_LAPS, raceLaps)
            .apply()
    }

    companion object {
        const val MAX_LEVEL = 5
        val UPGRADE_COSTS = intArrayOf(120, 240, 420, 680, 1000)

        private const val KEY_ENGINE = "upg_engine"
        private const val KEY_TURBO = "upg_turbo"
        private const val KEY_TIRES = "upg_tires"
        private const val KEY_SUSP = "upg_suspension"
        private const val KEY_LIVERY = "active_livery"
        private const val KEY_UNLOCKED_LIVERIES = "unlocked_liveries"
        private const val KEY_USE_KMH = "use_kmh"
        private const val KEY_MODE = "race_mode"
        private const val KEY_DIFF = "difficulty"
        private const val KEY_TIME = "time_of_day"
        private const val KEY_WEATHER = "weather_mode"
        private const val KEY_LAPS = "race_laps"
    }
}
