package com.elkaddiri.rgaith.game

import android.content.Context
import android.content.SharedPreferences
import com.elkaddiri.rgaith.gl.CameraMode
import java.util.Calendar

data class AchievementDef(
    val id: String,
    val icon: String,
    val titleAr: String,
    val titleEn: String,
    val descAr: String,
    val coinReward: Int
)

data class DriverRank(
    val titleAr: String,
    val titleEn: String,
    val minCoins: Int,
    val nextCoins: Int?
)

data class RaceStats(
    val trackType: TrackType,
    val overtakes: Int,
    val waterCrossings: Int,
    val boostSec: Float,
    val maxSpeedMph: Int,
    val usedSensors: Boolean,
    val usedWheel: Boolean,
    val gemsCollected: Int = 0,
    val gemCoins: Int = 0,
    val jumpsCount: Int = 0,
    val maxAirSec: Float = 0f,
    val driftSec: Float = 0f,
    val skillBonusCoins: Int = 0,
    val difficultyMult: Float = 1.0f
)

data class RaceRewardSummary(
    val rank: Int,
    val medal: String,
    val positionPrize: Int,
    val overtakeBonus: Int,
    val waterBonus: Int,
    val recordBonus: Int,
    val controlBonus: Int,
    val gemCount: Int,
    val gemBonus: Int,
    val skillBonus: Int = 0,
    val achievementBonus: Int,
    val totalEarned: Int,
    val isNewRecord: Boolean,
    val newlyUnlocked: List<AchievementDef>,
    val newTotalCoins: Int,
    val driverRank: DriverRank
)

data class RewardsSnapshot(
    val totalCoins: Int = 0,
    val totalRaces: Int = 0,
    val totalWins: Int = 0,
    val totalPodiums: Int = 0,
    val goldMedals: Int = 0,
    val silverMedals: Int = 0,
    val bronzeMedals: Int = 0,
    val maxSpeedMph: Int = 0,
    val bestRank: Int = 0,
    val winStreak: Int = 0,
    val totalGems: Int = 0,
    val unlockedIds: Set<String> = emptySet(),
    val driverRank: DriverRank = RewardsManager.RANK_TIERS.first(),
    val tracksWonCount: Int = 0,
    val tracksPlayedCount: Int = 0,
    val camerasUsedCount: Int = 1,
    val dailyBonusJustClaimed: Int = 0
)

/**
 * Persistent awards, trophies, achievements, daily login bonus & coin progression
 * for GHAITH (غيث — com.elkaddiri.rgaith).
 */
class RewardsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("ghaith_rewards", Context.MODE_PRIVATE)

    @Volatile
    var lastRaceSummary: RaceRewardSummary? = null
        private set

    var onAchievementUnlocked: ((AchievementDef) -> Unit)? = null

    private var totalCoins = prefs.getInt(KEY_COINS, 0)
    private var totalRaces = prefs.getInt(KEY_RACES, 0)
    private var totalWins = prefs.getInt(KEY_WINS, 0)
    private var totalPodiums = prefs.getInt(KEY_PODIUMS, 0)
    private var goldMedals = prefs.getInt(KEY_GOLD, 0)
    private var silverMedals = prefs.getInt(KEY_SILVER, 0)
    private var bronzeMedals = prefs.getInt(KEY_BRONZE, 0)
    private var totalOvertakes = prefs.getInt(KEY_OVERTAKES, 0)
    private var totalWater = prefs.getInt(KEY_WATER, 0)
    private var totalBoostSec = prefs.getFloat(KEY_BOOST_SEC, 0f)
    private var totalGems = prefs.getInt(KEY_GEMS, 0)
    private var goldPlusGems = prefs.getInt(KEY_GOLD_PLUS_GEMS, 0)
    private var royalDiamonds = prefs.getInt(KEY_ROYAL_DIAMONDS, 0)
    private var maxSpeedMph = prefs.getInt(KEY_MAX_MPH, 0)
    private var bestRank = prefs.getInt(KEY_BEST_RANK, 0)
    private var winStreak = prefs.getInt(KEY_WIN_STREAK, 0)
    private var dailyStreak = prefs.getInt(KEY_DAILY_STREAK, 0)
    private var lastDailyDay = prefs.getInt(KEY_LAST_DAY, 0)
    private var tracksPlayedMask = prefs.getInt(KEY_TRACKS_PLAYED, 1) // starts on CANYON
    private var tracksWonMask = prefs.getInt(KEY_TRACKS_WON, 0)
    private var camerasUsedMask = prefs.getInt(KEY_CAMS_USED, 1) // starts on CHASE
    private val unlockedIds: MutableSet<String> =
        prefs.getStringSet(KEY_UNLOCKED, emptySet())?.toMutableSet() ?: mutableSetOf()
    private var dailyBonusJustClaimed = 0

    @Synchronized
    fun claimDailyBonusIfEligible(): Int {
        val today = currentDayKey()
        if (lastDailyDay == today) {
            dailyBonusJustClaimed = 0
            return 0
        }
        val yesterday = dayKeyOffset(-1)
        dailyStreak = if (lastDailyDay == yesterday) (dailyStreak + 1).coerceAtMost(7) else 1
        lastDailyDay = today
        val bonus = 150 + (dailyStreak - 1) * 35 // +150 up to +360
        totalCoins += bonus
        dailyBonusJustClaimed = bonus
        saveLocked()
        return bonus
    }

    @Synchronized
    fun consumeDailyBonusFlag() {
        dailyBonusJustClaimed = 0
    }

    @Synchronized
    fun getBestTimeForTrack(track: TrackType): Float =
        prefs.getFloat("best_time_${track.name}", 0f)

    @Synchronized
    fun recordTrackSelected(track: TrackType) {
        tracksPlayedMask = tracksPlayedMask or (1 shl track.ordinal)
        saveLocked()
    }

    @Synchronized
    fun recordCameraUsed(mode: CameraMode) {
        val bit = 1 shl mode.ordinal
        if ((camerasUsedMask and bit) == 0) {
            camerasUsedMask = camerasUsedMask or bit
            if (Integer.bitCount(camerasUsedMask) >= CameraMode.values().size) {
                unlockAchievementLocked("CAMERA_PRO")
            }
            saveLocked()
        }
    }

    @Synchronized
    fun recordLiveSpeed(mph: Int) {
        if (mph > maxSpeedMph) {
            maxSpeedMph = mph
            if (mph >= 118) {
                unlockAchievementLocked("SPEED_DEMON")
            }
            saveLocked()
        }
    }

    @Synchronized
    fun getCoins(): Int = totalCoins

    @Synchronized
    fun spendCoins(amount: Int): Boolean {
        if (amount <= 0) return true
        if (totalCoins < amount) return false
        totalCoins -= amount
        saveLocked()
        return true
    }

    @Synchronized
    fun recordGarageUpgrade(totalUpgradesAndPaints: Int) {
        if (totalUpgradesAndPaints >= 1) {
            unlockAchievementLocked("GARAGE_PRO")
            saveLocked()
        }
    }

    @Synchronized
    fun recordGemCollected(tier: GemTier) {
        totalCoins += tier.coinValue
        totalGems++
        if (tier.ordinal >= GemTier.GOLD.ordinal) goldPlusGems++
        if (tier == GemTier.DIAMOND) royalDiamonds++

        if (totalGems >= 10) unlockAchievementLocked("GEM_COLLECTOR")
        if (goldPlusGems >= 5) unlockAchievementLocked("GOLD_RUSH")
        if (royalDiamonds >= 1) unlockAchievementLocked("ROYAL_DIAMOND")
        saveLocked()
    }

    @Synchronized
    fun recordRaceFinished(rank: Int, raceTimeSec: Float, stats: RaceStats): RaceRewardSummary {
        val newUnlocks = ArrayList<AchievementDef>()

        totalRaces++
        tracksPlayedMask = tracksPlayedMask or (1 shl stats.trackType.ordinal)
        totalOvertakes += stats.overtakes
        totalWater += stats.waterCrossings
        totalBoostSec += stats.boostSec
        if (stats.maxSpeedMph > maxSpeedMph) maxSpeedMph = stats.maxSpeedMph
        if (bestRank == 0 || rank < bestRank) bestRank = rank

        var medal = "🏁"
        when (rank) {
            1 -> {
                totalWins++
                totalPodiums++
                goldMedals++
                winStreak++
                tracksWonMask = tracksWonMask or (1 shl stats.trackType.ordinal)
                medal = "🥇"
            }
            2 -> {
                totalPodiums++
                silverMedals++
                winStreak = 0
                medal = "🥈"
            }
            3 -> {
                totalPodiums++
                bronzeMedals++
                winStreak = 0
                medal = "🥉"
            }
            else -> winStreak = 0
        }

        // Per-track personal best check
        val prevBest = prefs.getFloat("best_time_${stats.trackType.name}", 0f)
        val isNewRecord = (raceTimeSec > 0f && (prevBest == 0f || raceTimeSec < prevBest))
        if (isNewRecord) {
            prefs.edit().putFloat("best_time_${stats.trackType.name}", raceTimeSec).apply()
        }

        // Race reward coin calculation (gem coins were already credited live when picked up!)
        val basePos = when (rank) {
            1 -> 300
            2 -> 220
            3 -> 160
            4 -> 125
            5 -> 105
            6 -> 90
            else -> 65
        }
        val positionPrize = (basePos * stats.difficultyMult).toInt()
        val overtakeBonus = (stats.overtakes.coerceAtMost(12)) * 15
        val waterBonus = (stats.waterCrossings.coerceAtMost(10)) * 10
        val recordBonus = if (isNewRecord) 45 else 0
        val controlBonus = if (stats.usedSensors) 30 else if (stats.usedWheel) 20 else 10
        val skillBonus = stats.skillBonusCoins

        totalCoins += positionPrize + overtakeBonus + waterBonus + recordBonus + controlBonus + skillBonus

        // Evaluate all achievement milestones
        fun tryUnlock(id: String, condition: Boolean) {
            if (condition && !unlockedIds.contains(id)) {
                unlockAchievementLocked(id, notify = false)?.let { newUnlocks.add(it) }
            }
        }

        tryUnlock("FIRST_RACE", totalRaces >= 1)
        tryUnlock("PODIUM_FINISH", rank <= 3)
        tryUnlock("FIRST_WIN", totalWins >= 1)
        tryUnlock("WIN_STREAK_3", winStreak >= 3)
        tryUnlock("SPEED_DEMON", maxSpeedMph >= 118)
        tryUnlock("NITRO_MASTER", totalBoostSec >= 15f)
        tryUnlock("WATER_SPLASH", totalWater >= 10)
        tryUnlock("ALL_TRACKS", Integer.bitCount(tracksPlayedMask) >= TrackType.values().size)
        tryUnlock("BIOME_CHAMP", Integer.bitCount(tracksWonMask) >= 3)
        tryUnlock("CAMERA_PRO", Integer.bitCount(camerasUsedMask) >= CameraMode.values().size)
        tryUnlock("OVERTAKE_10", totalOvertakes >= 10)
        tryUnlock("VETERAN_10", totalRaces >= 10)
        tryUnlock("GEM_COLLECTOR", totalGems >= 10)
        tryUnlock("GOLD_RUSH", goldPlusGems >= 5)
        tryUnlock("ROYAL_DIAMOND", royalDiamonds >= 1)
        tryUnlock("AIRBORNE_ACE", stats.maxAirSec >= 0.75f || stats.jumpsCount >= 3)
        tryUnlock("DRIFT_MASTER", stats.driftSec >= 4.0f)

        val achievementBonus = newUnlocks.sumOf { it.coinReward }
        saveLocked()

        val totalEarned = positionPrize + overtakeBonus + waterBonus + recordBonus + controlBonus + skillBonus + stats.gemCoins + achievementBonus
        val summary = RaceRewardSummary(
            rank = rank,
            medal = medal,
            positionPrize = positionPrize,
            overtakeBonus = overtakeBonus,
            waterBonus = waterBonus,
            recordBonus = recordBonus,
            controlBonus = controlBonus,
            gemCount = stats.gemsCollected,
            gemBonus = stats.gemCoins,
            skillBonus = skillBonus,
            achievementBonus = achievementBonus,
            totalEarned = totalEarned,
            isNewRecord = isNewRecord,
            newlyUnlocked = newUnlocks,
            newTotalCoins = totalCoins,
            driverRank = computeRank(totalCoins)
        )
        lastRaceSummary = summary
        return summary
    }

    private fun unlockAchievementLocked(id: String, notify: Boolean = true): AchievementDef? {
        if (unlockedIds.contains(id)) return null
        val def = ACHIEVEMENTS.firstOrNull { it.id == id } ?: return null
        unlockedIds.add(id)
        totalCoins += def.coinReward
        if (notify) {
            onAchievementUnlocked?.invoke(def)
        }
        return def
    }

    @Synchronized
    fun getSnapshot(): RewardsSnapshot = RewardsSnapshot(
        totalCoins = totalCoins,
        totalRaces = totalRaces,
        totalWins = totalWins,
        totalPodiums = totalPodiums,
        goldMedals = goldMedals,
        silverMedals = silverMedals,
        bronzeMedals = bronzeMedals,
        maxSpeedMph = maxSpeedMph,
        bestRank = bestRank,
        winStreak = winStreak,
        totalGems = totalGems,
        unlockedIds = unlockedIds.toSet(),
        driverRank = computeRank(totalCoins),
        tracksWonCount = Integer.bitCount(tracksWonMask),
        tracksPlayedCount = Integer.bitCount(tracksPlayedMask),
        camerasUsedCount = Integer.bitCount(camerasUsedMask),
        dailyBonusJustClaimed = dailyBonusJustClaimed
    )

    private fun saveLocked() {
        prefs.edit()
            .putInt(KEY_COINS, totalCoins)
            .putInt(KEY_RACES, totalRaces)
            .putInt(KEY_WINS, totalWins)
            .putInt(KEY_PODIUMS, totalPodiums)
            .putInt(KEY_GOLD, goldMedals)
            .putInt(KEY_SILVER, silverMedals)
            .putInt(KEY_BRONZE, bronzeMedals)
            .putInt(KEY_OVERTAKES, totalOvertakes)
            .putInt(KEY_WATER, totalWater)
            .putFloat(KEY_BOOST_SEC, totalBoostSec)
            .putInt(KEY_GEMS, totalGems)
            .putInt(KEY_GOLD_PLUS_GEMS, goldPlusGems)
            .putInt(KEY_ROYAL_DIAMONDS, royalDiamonds)
            .putInt(KEY_MAX_MPH, maxSpeedMph)
            .putInt(KEY_BEST_RANK, bestRank)
            .putInt(KEY_WIN_STREAK, winStreak)
            .putInt(KEY_DAILY_STREAK, dailyStreak)
            .putInt(KEY_LAST_DAY, lastDailyDay)
            .putInt(KEY_TRACKS_PLAYED, tracksPlayedMask)
            .putInt(KEY_TRACKS_WON, tracksWonMask)
            .putInt(KEY_CAMS_USED, camerasUsedMask)
            .putStringSet(KEY_UNLOCKED, HashSet(unlockedIds))
            .apply()
    }

    private fun computeRank(coins: Int): DriverRank {
        var current = RANK_TIERS.first()
        for (tier in RANK_TIERS) {
            if (coins >= tier.minCoins) current = tier
        }
        return current
    }

    private fun currentDayKey(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    }

    private fun dayKeyOffset(days: Int): Int {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, days)
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    }

    companion object {
        private const val KEY_COINS = "coins"
        private const val KEY_RACES = "races"
        private const val KEY_WINS = "wins"
        private const val KEY_PODIUMS = "podiums"
        private const val KEY_GOLD = "gold"
        private const val KEY_SILVER = "silver"
        private const val KEY_BRONZE = "bronze"
        private const val KEY_OVERTAKES = "overtakes"
        private const val KEY_WATER = "water"
        private const val KEY_BOOST_SEC = "boost_sec"
        private const val KEY_GEMS = "gems"
        private const val KEY_GOLD_PLUS_GEMS = "gold_plus_gems"
        private const val KEY_ROYAL_DIAMONDS = "royal_diamonds"
        private const val KEY_MAX_MPH = "max_mph"
        private const val KEY_BEST_RANK = "best_rank"
        private const val KEY_WIN_STREAK = "win_streak"
        private const val KEY_DAILY_STREAK = "daily_streak"
        private const val KEY_LAST_DAY = "last_day"
        private const val KEY_TRACKS_PLAYED = "tracks_played"
        private const val KEY_TRACKS_WON = "tracks_won"
        private const val KEY_CAMS_USED = "cams_used"
        private const val KEY_UNLOCKED = "unlocked_ids"

        val RANK_TIERS = listOf(
            DriverRank("مبتدئ", "ROOKIE", 0, 500),
            DriverRank("مغامر", "EXPLORER", 500, 1200),
            DriverRank("سائق رالي", "RALLY DRIVER", 1200, 2500),
            DriverRank("بطل الصحراء", "DESERT ACE", 2500, 4500),
            DriverRank("ملك الكانيون", "CANYON KING", 4500, 7500),
            DriverRank("أسطورة غيث", "GHAITH LEGEND", 7500, null)
        )

        val ACHIEVEMENTS = listOf(
            AchievementDef("FIRST_RACE", "🏁", "بداية الرحلة", "First Run", "أكمل أول سباق لك", 100),
            AchievementDef("PODIUM_FINISH", "🥉", "منصة التتويج", "Podium Finish", "أنهِ ضمن المراكز الـ 3 الأولى", 200),
            AchievementDef("FIRST_WIN", "🥇", "البطل الأول", "Champion", "حقق المركز الأول", 350),
            AchievementDef("WIN_STREAK_3", "🔥", "ثلاثية ذهبية", "Hat-Trick", "فز بـ 3 سباقات متتالية", 500),
            AchievementDef("SPEED_DEMON", "⚡", "سرعة البرق", "Speed Demon", "تجاوز سرعة 118 mph", 150),
            AchievementDef("NITRO_MASTER", "🚀", "سيد النيترو", "Nitro Master", "استخدم النيترو 15 ثانية إجمالاً", 180),
            AchievementDef("WATER_SPLASH", "💦", "عابر الواحة", "Splash Master", "اعبر المياه 10 مرات", 150),
            AchievementDef("ALL_TRACKS", "🗺️", "مستكشف المضامير", "Globe Trotter", "العب في جميع المضامير الـ 10", 500),
            AchievementDef("BIOME_CHAMP", "👑", "ملك التضاريس", "Terrain King", "فز في 3 مضامير مختلفة", 450),
            AchievementDef("CAMERA_PRO", "🎬", "المخرج المحترف", "Film Director", "جرّب جميع الكاميرات الـ 6", 180),
            AchievementDef("OVERTAKE_10", "💨", "متجاوز الخصوم", "Overtaker", "تجاوز 10 متسابقين", 200),
            AchievementDef("VETERAN_10", "🛡️", "سائق ديفندر خبير", "Defender Veteran", "أكمل 10 سباقات", 400),
            AchievementDef("GEM_COLLECTOR", "💎", "جامع الماسات", "Gem Collector", "التقط 10 ماسات أثناء السباق", 150),
            AchievementDef("GOLD_RUSH", "✨", "حمّى الذهب", "Gold Rush", "التقط 5 ماسات ذهبية أو أعلى", 250),
            AchievementDef("ROYAL_DIAMOND", "💠", "صائد الألماس الملكي", "Royal Hunter", "التقط الألماسة الملكية النادرة", 400),
            AchievementDef("GARAGE_PRO", "🔧", "مهندس الكراج", "Garage Tuner", "قم بأول ترقية أو طلاء لسيارتك", 150),
            AchievementDef("AIRBORNE_ACE", "🦅", "نسر الكثبان", "Airborne Ace", "حلّق في الهواء على الكثبان والمنحدرات", 220),
            AchievementDef("DRIFT_MASTER", "🔥", "ملك الانزلاق", "Drift King", "قم بانزلاق رالي لمدة 4 ثوانٍ في سباق واحد", 220)
        )
    }
}
