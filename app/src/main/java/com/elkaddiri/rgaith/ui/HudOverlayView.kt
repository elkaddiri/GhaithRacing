package com.elkaddiri.rgaith.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import com.elkaddiri.rgaith.game.AchievementDef
import com.elkaddiri.rgaith.game.DefenderLivery
import com.elkaddiri.rgaith.game.DifficultyLevel
import com.elkaddiri.rgaith.game.GarageManager
import com.elkaddiri.rgaith.game.GarageSnapshot
import com.elkaddiri.rgaith.game.GemTier
import com.elkaddiri.rgaith.game.HudSnapshot
import com.elkaddiri.rgaith.game.RaceMode
import com.elkaddiri.rgaith.game.RaceRewardSummary
import com.elkaddiri.rgaith.game.RaceState
import com.elkaddiri.rgaith.game.RewardsManager
import com.elkaddiri.rgaith.game.RewardsSnapshot
import com.elkaddiri.rgaith.game.TimeOfDay
import com.elkaddiri.rgaith.game.TrackType
import com.elkaddiri.rgaith.game.UpgradeType
import com.elkaddiri.rgaith.game.WeatherMode
import com.elkaddiri.rgaith.gl.CameraMode
import com.elkaddiri.rgaith.math.MathUtil
import com.elkaddiri.rgaith.sensors.SensorHudInfo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Clean desert racing HUD for GHAITH (غيث):
 *  - Bottom-left bold ordinal rank ("3rd", "4th", "6th")
 *  - Bottom-right crisp speedometer (km/h ↔ mph toggle) + 6-speed Gearbox & RPM tachometer
 *  - Top lap/hunt timer, nitro bar, live tilt sensor arc, compass readout, SENS, CAL, CAM & DRIFT
 *  - Live tactical Mini-Map radar with track outline, rivals, gems & player heading
 *  - Circular steering wheel with quick arrow toggle
 *  - Persistent Garage & Customization shop + Pre-race mode/difficulty/time/weather setup + Rewards
 */
class HudOverlayView(context: Context) : View(context) {

    var onStartRace: (() -> Unit)? = null
    var onReturnToTitle: (() -> Unit)? = null
    var onTogglePause: (() -> Unit)? = null
    var onToggleMute: (() -> Boolean)? = null
    var onToggleSensors: (() -> Boolean)? = null
    var onCalibrateSensors: (() -> Unit)? = null
    var onInvertSensorSteer: (() -> Boolean)? = null
    var onCycleCamera: (() -> CameraMode)? = null
    var onPrevTrack: (() -> Unit)? = null
    var onNextTrack: (() -> Unit)? = null
    var onSteerChanged: ((Float) -> Unit)? = null
    var onBoostChanged: ((Boolean) -> Unit)? = null
    var onBrakeChanged: ((Boolean) -> Unit)? = null
    var onDriftChanged: ((Boolean) -> Unit)? = null
    var onToggleSpeedUnit: (() -> Boolean)? = null
    var onCycleRaceMode: (() -> Unit)? = null
    var onCycleDifficulty: (() -> Unit)? = null
    var onCycleTimeOfDay: (() -> Unit)? = null
    var onCycleWeather: (() -> Unit)? = null
    var onCycleLaps: (() -> Unit)? = null
    var onUpgrade: ((UpgradeType) -> Boolean)? = null
    var onSelectLivery: ((DefenderLivery) -> Boolean)? = null

    @Volatile private var snap = HudSnapshot(
        state = RaceState.TITLE, rank = 7, totalCars = 12, speedMph = 0,
        lap = 1, totalLaps = 3, nitro = 1f, isBoosting = false,
        countdownValue = 0, raceTimeSec = 0f, bestTimeSec = 0f,
        inWater = false, fogBoost = 0f
    )
    private var sensorInfo = SensorHudInfo()
    private var isMuted = false

    private val rankPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setShadowLayer(12f, 0f, 3f, Color.argb(170, 0, 0, 0))
    }
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
        setShadowLayer(10f, 0f, 2f, Color.argb(170, 0, 0, 0))
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 255, 240, 215)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setShadowLayer(6f, 0f, 2f, Color.argb(150, 0, 0, 0))
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        setShadowLayer(18f, 0f, 6f, Color.argb(180, 60, 20, 5))
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 255, 224, 178)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
        setShadowLayer(8f, 0f, 2f, Color.argb(170, 0, 0, 0))
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val mapPath = android.graphics.Path()

    private val primaryBtnRect = RectF()
    private val pauseBtnRect = RectF()
    private val muteBtnRect = RectF()
    private val sensBtnRect = RectF()
    private val calBtnRect = RectF()
    private val invertBtnRect = RectF()
    private val camBtnRect = RectF()
    private val titleSensBtnRect = RectF()
    private val aboutBtnRect = RectF()
    private val creditsCardRect = RectF()
    private val creditsCloseRect = RectF()
    private val creditsEmailRect = RectF()
    private val rewardsBtnRect = RectF()
    private val garageBtnRect = RectF()
    private val modePillRect = RectF()
    private val diffPillRect = RectF()
    private val timePillRect = RectF()
    private val weatherPillRect = RectF()
    private val lapsPillRect = RectF()
    private val rewardsCardRect = RectF()
    private val rewardsCloseRect = RectF()
    private val rewardsPrevRect = RectF()
    private val rewardsNextRect = RectF()
    private val garageCardRect = RectF()
    private val garageCloseRect = RectF()
    private val garageUpgradeRects = Array(UpgradeType.values().size) { RectF() }
    private val garageLiveryRects = Array(DefenderLivery.values().size) { RectF() }
    private val finishRewardsBtnRect = RectF()
    private val finishTitleBtnRect = RectF()
    private val pauseTitleBtnRect = RectF()
    private val trackBarRect = RectF()
    private val trackPrevRect = RectF()
    private val trackNextRect = RectF()
    private val steerModeToggleRect = RectF()
    private val leftSteerRect = RectF()
    private val rightSteerRect = RectF()
    private val boostBtnRect = RectF()
    private val brakeBtnRect = RectF()
    private val driftBtnRect = RectF()
    private val speedBoxRect = RectF()
    private val wheelArcRect = RectF()
    private val tmpRect = RectF()
    private val returnArrowPath = android.graphics.Path()

    private var showCredits = false
    private var showRewardsModal = false
    private var showGarageModal = false
    private var rewardsPage = 0
    @Volatile private var rewardsSnap = RewardsSnapshot()
    @Volatile private var garageSnap = GarageSnapshot()
    @Volatile private var lastRaceSummary: RaceRewardSummary? = null
    @Volatile private var rewardToastText: String? = null
    @Volatile private var rewardToastUntilMs = 0L

    @Volatile private var gemPopupText: String? = null
    @Volatile private var gemPopupColor: Int = Color.rgb(255, 212, 72)
    @Volatile private var gemPopupUntilMs = 0L

    private var currentCamMode: CameraMode = CameraMode.CHASE
    private var camBannerUntilMs = 0L

    // Circular steering wheel (default touch control when not using sensors!)
    private var useSteeringWheel = true
    private var wheelCx = 0f
    private var wheelCy = 0f
    private var wheelRadius = 0f
    private var wheelPointerId = -1
    private var wheelLastTouchAngle = 0f
    private var wheelAngleRad = 0f
    private val maxWheelRad = 1.92f // ~110° lock each way
    private var lastDrawMs = 0L

    private var activeSteer = 0f
    private var activeBoost = false
    private var activeBrake = false
    private var activeDrift = false

    fun isUsingSteeringWheel(): Boolean = useSteeringWheel

    fun getCurrentState(): RaceState = snap.state

    /**
     * Dismiss open modals when user presses Android Back. Returns true if consumed.
     */
    fun handleBackPressed(): Boolean {
        if (showGarageModal) {
            showGarageModal = false
            invalidate()
            return true
        }
        if (showRewardsModal) {
            showRewardsModal = false
            invalidate()
            return true
        }
        if (showCredits) {
            showCredits = false
            invalidate()
            return true
        }
        return false
    }

    fun setTrackTypeImmediate(trackType: TrackType) {
        snap = snap.copy(trackType = trackType)
        postInvalidateOnAnimation()
    }

    fun updateSnapshot(newSnap: HudSnapshot, newSensors: SensorHudInfo = sensorInfo) {
        snap = newSnap
        sensorInfo = newSensors
        postInvalidateOnAnimation()
    }

    fun updateRewards(newRewards: RewardsSnapshot, summary: RaceRewardSummary? = lastRaceSummary) {
        rewardsSnap = newRewards
        lastRaceSummary = summary
        postInvalidateOnAnimation()
    }

    fun updateGarage(newGarage: GarageSnapshot) {
        garageSnap = newGarage
        postInvalidateOnAnimation()
    }

    fun showSkillPopup(label: String, coins: Int, color: Int = Color.rgb(255, 198, 72)) {
        gemPopupText = if (coins > 0) "$label  +$coins 🪙" else label
        gemPopupColor = color
        gemPopupUntilMs = System.currentTimeMillis() + 1450L
        postInvalidateOnAnimation()
    }

    fun showAchievementToast(def: AchievementDef) {
        rewardToastText = "${def.icon} استحقاق جديد: ${def.titleAr} (+${def.coinReward})"
        rewardToastUntilMs = System.currentTimeMillis() + 3400L
        postInvalidateOnAnimation()
    }

    fun showDailyBonusToast(coins: Int) {
        if (coins > 0) {
            rewardToastText = "🎁 مكافأة الدخول اليومي: +$coins عملة"
            rewardToastUntilMs = System.currentTimeMillis() + 4200L
            postInvalidateOnAnimation()
        }
    }

    fun showGemPopup(tier: GemTier) {
        val nitroPct = (tier.nitroBonus * 100f).toInt()
        gemPopupText = if (nitroPct >= 10) {
            "💎 ${tier.labelAr} +${tier.coinValue}  ⚡+$nitroPct%"
        } else {
            "💎 ${tier.labelAr} +${tier.coinValue}"
        }
        gemPopupColor = tier.argb
        gemPopupUntilMs = System.currentTimeMillis() + 1450L
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val nowMs = System.currentTimeMillis()
        val dt = if (lastDrawMs == 0L) 0.016f else ((nowMs - lastDrawMs) / 1000f).coerceIn(0.001f, 0.05f)
        lastDrawMs = nowMs

        // Smooth self-centering spring return for the steering wheel & clean release of stuck inputs
        if (snap.state != RaceState.RACING) {
            if (wheelPointerId != -1 || abs(activeSteer) > 0f || activeBoost || activeBrake) {
                wheelPointerId = -1
                wheelAngleRad = 0f
                if (activeSteer != 0f) {
                    activeSteer = 0f
                    onSteerChanged?.invoke(0f)
                }
                if (activeBoost) {
                    activeBoost = false
                    onBoostChanged?.invoke(false)
                }
                if (activeBrake) {
                    activeBrake = false
                    onBrakeChanged?.invoke(false)
                }
            }
        } else if (wheelPointerId == -1 && abs(wheelAngleRad) > 0.004f) {
            wheelAngleRad = MathUtil.lerp(wheelAngleRad, 0f, (dt * 11f).coerceAtMost(1f))
            if (abs(wheelAngleRad) <= 0.004f) wheelAngleRad = 0f
        }

        val dp = resources.displayMetrics.density

        // Compute interactive zones (sized cleanly for 360dp+ portrait screens with zero overlap)
        pauseBtnRect.set(w - 58 * dp, 24 * dp, w - 16 * dp, 66 * dp)
        muteBtnRect.set(w - 108 * dp, 24 * dp, w - 66 * dp, 66 * dp)
        sensBtnRect.set(w - 170 * dp, 24 * dp, w - 116 * dp, 66 * dp)
        calBtnRect.set(16 * dp, 72 * dp, 84 * dp, 102 * dp)
        camBtnRect.set(w - 98 * dp, 72 * dp, w - 16 * dp, 102 * dp)
        invertBtnRect.set(w - 98 * dp, 108 * dp, w - 16 * dp, 134 * dp)

        wheelRadius = 64f * dp
        wheelCx = 86f * dp
        wheelCy = h - 158f * dp
        steerModeToggleRect.set(16f * dp, h - 262f * dp, 92f * dp, h - 234f * dp)

        leftSteerRect.set(14 * dp, h - 216 * dp, 82 * dp, h - 108 * dp)
        rightSteerRect.set(92 * dp, h - 216 * dp, 160 * dp, h - 108 * dp)
        boostBtnRect.set(w - 116 * dp, h - 218 * dp, w - 16 * dp, h - 116 * dp)
        brakeBtnRect.set(w - 196 * dp, h - 192 * dp, w - 126 * dp, h - 122 * dp)
        driftBtnRect.set(w - 92 * dp, h - 274 * dp, w - 16 * dp, h - 226 * dp)
        speedBoxRect.set(w - 148 * dp, h - 88 * dp, w - 12 * dp, h - 16 * dp)

        when (snap.state) {
            RaceState.TITLE -> drawTitleOverlay(canvas, w, h, dp)
            RaceState.COUNTDOWN -> {
                drawRaceHud(canvas, w, h, dp)
                drawCountdown(canvas, w, h, dp)
            }
            RaceState.RACING -> drawRaceHud(canvas, w, h, dp)
            RaceState.PAUSED -> {
                drawRaceHud(canvas, w, h, dp)
                drawModal(canvas, w, h, dp, "PAUSED", "RESUME", "Best: ${formatTime(snap.bestTimeSec)}")
            }
            RaceState.FINISHED -> {
                drawRaceHud(canvas, w, h, dp)
                when {
                    showRewardsModal -> drawRewardsModal(canvas, w, h, dp)
                    showGarageModal -> drawGarageModal(canvas, w, h, dp)
                    else -> drawFinishModal(canvas, w, h, dp)
                }
            }
        }

        // Golden floating toast banner (daily login bonus / mid-race unlocked achievement!)
        if (!showRewardsModal && !showCredits && !showGarageModal) {
            drawRewardToast(canvas, w, h, dp)
        }
    }

    private fun drawTitleOverlay(canvas: Canvas, w: Float, h: Float, dp: Float) {
        // Subtle vignette so text pops against sunset desert sky
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.45f,
            Color.argb(110, 45, 18, 6), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h * 0.45f, fillPaint)
        fillPaint.shader = null

        // Top-left Rewards / Trophies & Coins pill
        rewardsBtnRect.set(16f * dp, 24f * dp, 168f * dp, 66f * dp)
        fillPaint.color = Color.argb(145, 42, 24, 8)
        canvas.drawRoundRect(rewardsBtnRect, 14f * dp, 14f * dp, fillPaint)
        strokePaint.color = Color.argb(180, 255, 206, 98)
        canvas.drawRoundRect(rewardsBtnRect, 14f * dp, 14f * dp, strokePaint)
        titlePaint.textSize = 12.5f * dp
        val rLabel = "🏆 ${rewardsSnap.totalCoins} · ${rewardsSnap.unlockedIds.size}/${RewardsManager.ACHIEVEMENTS.size}"
        val ry = rewardsBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText(rLabel, rewardsBtnRect.centerX(), ry, titlePaint)

        // Top-left Garage & Defender Customization pill directly below Rewards
        garageBtnRect.set(16f * dp, 74f * dp, 168f * dp, 110f * dp)
        fillPaint.color = Color.argb(155, 24, 48, 36)
        canvas.drawRoundRect(garageBtnRect, 13f * dp, 13f * dp, fillPaint)
        strokePaint.color = Color.argb(190, 140, 232, 168)
        canvas.drawRoundRect(garageBtnRect, 13f * dp, 13f * dp, strokePaint)
        titlePaint.textSize = 12f * dp
        val gy = garageBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("🔧 الكراج · GARAGE", garageBtnRect.centerX(), gy, titlePaint)

        titlePaint.textSize = 54f * dp
        canvas.drawText("GHAITH", w * 0.5f, h * 0.18f, titlePaint)

        subPaint.textSize = 26f * dp
        canvas.drawText("غيث", w * 0.5f, h * 0.228f, subPaint)

        subPaint.textSize = 14f * dp
        canvas.drawText("DESERT CANYON RACING 3D", w * 0.5f, h * 0.265f, subPaint)

        // Developer info icon button top-right on title screen
        aboutBtnRect.set(w - 58 * dp, 24 * dp, w - 16 * dp, 66 * dp)
        fillPaint.color = Color.argb(125, 25, 12, 6)
        canvas.drawRoundRect(aboutBtnRect, 14f * dp, 14f * dp, fillPaint)
        strokePaint.color = Color.argb(145, 255, 228, 180)
        canvas.drawRoundRect(aboutBtnRect, 14f * dp, 14f * dp, strokePaint)
        titlePaint.textSize = 20f * dp
        val iy = aboutBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("i", aboutBtnRect.centerX(), iy, titlePaint)

        // Subtitle credit line right beneath game tagline
        subPaint.textSize = 11.5f * dp
        subPaint.color = Color.argb(225, 255, 232, 192)
        canvas.drawText("من تطوير مراد الكديري  ·  لفائدة غيث", w * 0.5f, h * 0.298f, subPaint)

        // Pre-Race Setup Pills (Mode, Difficulty, Time-of-Day, Weather, Laps) above Track Selector
        val setupW = minOf(w - 28f * dp, 326f * dp)
        val setupLeft = (w - setupW) * 0.5f
        val setupRow1Top = minOf(h * 0.492f, h * 0.653f - 102f * dp)
        val gap = 8f * dp
        val halfSetupW = (setupW - gap) * 0.5f
        modePillRect.set(setupLeft, setupRow1Top, setupLeft + halfSetupW, setupRow1Top + 30f * dp)
        diffPillRect.set(modePillRect.right + gap, setupRow1Top, setupLeft + setupW, setupRow1Top + 30f * dp)

        val setupRow2Top = setupRow1Top + 38f * dp
        val thirdW = (setupW - gap * 2f) / 3f
        timePillRect.set(setupLeft, setupRow2Top, setupLeft + thirdW, setupRow2Top + 28f * dp)
        weatherPillRect.set(timePillRect.right + gap, setupRow2Top, timePillRect.right + gap + thirdW, setupRow2Top + 28f * dp)
        lapsPillRect.set(weatherPillRect.right + gap, setupRow2Top, setupLeft + setupW, setupRow2Top + 28f * dp)

        drawSetupPill(canvas, modePillRect, "🏁 ${garageSnap.raceMode.labelAr}", Color.argb(150, 44, 24, 12), Color.argb(185, 255, 196, 98), 11.5f * dp)
        val diffCol = when (garageSnap.difficulty) {
            DifficultyLevel.EASY -> Color.argb(150, 26, 86, 54)
            DifficultyLevel.MEDIUM -> Color.argb(150, 120, 74, 18)
            DifficultyLevel.HARD -> Color.argb(155, 128, 28, 28)
        }
        drawSetupPill(canvas, diffPillRect, "🎯 ${garageSnap.difficulty.labelAr}", diffCol, Color.argb(180, 255, 224, 178), 11.5f * dp)
        drawSetupPill(canvas, timePillRect, garageSnap.timeOfDay.labelAr, Color.argb(145, 22, 26, 52), Color.argb(165, 168, 204, 255), 10.5f * dp)
        drawSetupPill(canvas, weatherPillRect, garageSnap.weatherMode.labelAr, Color.argb(145, 28, 42, 48), Color.argb(165, 162, 225, 245), 10.5f * dp)
        val lapsText = if (garageSnap.raceMode == RaceMode.FREE_HUNT) "⏱ 90ث" else "🔄 ${garageSnap.raceLaps} لفات"
        drawSetupPill(canvas, lapsPillRect, lapsText, Color.argb(145, 38, 24, 14), Color.argb(165, 255, 214, 148), 10.5f * dp)

        // Sensor status & toggle pill on title screen
        val sw = 248f * dp
        val sh = 38f * dp
        titleSensBtnRect.set((w - sw) * 0.5f, h * 0.855f, (w + sw) * 0.5f, h * 0.855f + sh)
        fillPaint.color = if (sensorInfo.enabled) Color.argb(150, 28, 118, 92) else Color.argb(130, 50, 34, 24)
        canvas.drawRoundRect(titleSensBtnRect, 19f * dp, 19f * dp, fillPaint)
        strokePaint.color = Color.argb(165, 255, 232, 190)
        canvas.drawRoundRect(titleSensBtnRect, 19f * dp, 19f * dp, strokePaint)
        subPaint.textSize = 12f * dp
        val sLabel = if (sensorInfo.enabled) {
            "SENSORS ON (${sensorInfo.detectedCount}) · الحساسات مفعلة"
        } else {
            "SENSORS OFF · اللمس فقط"
        }
        val sy = titleSensBtnRect.centerY() - (subPaint.descent() + subPaint.ascent()) * 0.5f
        canvas.drawText(sLabel, titleSensBtnRect.centerX(), sy, subPaint)

        // Show compact detected hardware sensor chips on title screen
        val chips = buildList {
            if (sensorInfo.hasRotation) add("ROT")
            if (sensorInfo.hasGyro) add("GYRO")
            if (sensorInfo.hasAccel) add("ACCEL")
            if (sensorInfo.hasMagnet) add("MAG")
            if (sensorInfo.hasLight) add("LIGHT")
            if (sensorInfo.hasProximity) add("PROX")
        }
        if (chips.isNotEmpty()) {
            subPaint.textSize = 10f * dp
            subPaint.color = Color.argb(200, 255, 230, 190)
            canvas.drawText(chips.joinToString(" · "), w * 0.5f, titleSensBtnRect.bottom + 16f * dp, subPaint)
        }

        // Developer & package signature footer
        subPaint.textSize = 10.5f * dp
        subPaint.color = Color.argb(220, 255, 228, 186)
        canvas.drawText("Developed by Mourad El kaddiri · elkaddirimourad@gmail.com", w * 0.5f, h * 0.946f, subPaint)
        subPaint.textSize = 10f * dp
        subPaint.color = Color.argb(180, 255, 224, 178)
        canvas.drawText("com.elkaddiri.rgaith · v2.1.0", w * 0.5f, h * 0.970f, subPaint)
        subPaint.color = Color.argb(235, 255, 224, 178)

        // Interactive Track Biome Selector Bar right above RACE button (10 selectable biomes!)
        val tbW = minOf(w - 28f * dp, 326f * dp)
        val tbH = 50f * dp
        trackBarRect.set((w - tbW) * 0.5f, h * 0.653f, (w + tbW) * 0.5f, h * 0.653f + tbH)
        trackPrevRect.set(trackBarRect.left, trackBarRect.top, trackBarRect.left + 52f * dp, trackBarRect.bottom)
        trackNextRect.set(trackBarRect.right - 52f * dp, trackBarRect.top, trackBarRect.right, trackBarRect.bottom)

        val curTrack = snap.trackType
        if (curTrack.isOpenWorld) {
            val owW = 204f * dp
            val owH = 22f * dp
            tmpRect.set((w - owW) * 0.5f, trackBarRect.top - owH - 8f * dp, (w + owW) * 0.5f, trackBarRect.top - 8f * dp)
            fillPaint.color = Color.argb(170, 22, 108, 68)
            canvas.drawRoundRect(tmpRect, 11f * dp, 11f * dp, fillPaint)
            strokePaint.color = Color.argb(210, 146, 255, 192)
            canvas.drawRoundRect(tmpRect, 11f * dp, 11f * dp, strokePaint)
            titlePaint.textSize = 10.5f * dp
            val owy = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText("🌍 عالم مفتوح · حرية 360°", tmpRect.centerX(), owy, titlePaint)
        }

        fillPaint.color = Color.argb(145, 26, 13, 8)
        canvas.drawRoundRect(trackBarRect, 25f * dp, 25f * dp, fillPaint)
        strokePaint.color = Color.argb(175, 255, 214, 148)
        canvas.drawRoundRect(trackBarRect, 25f * dp, 25f * dp, strokePaint)

        titlePaint.textSize = 19f * dp
        val arrowY = trackBarRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("◀", trackPrevRect.centerX(), arrowY, titlePaint)
        canvas.drawText("▶", trackNextRect.centerX(), arrowY, titlePaint)

        titlePaint.textSize = 13.5f * dp
        canvas.drawText("${curTrack.labelAr} · ${curTrack.labelEn}", w * 0.5f, trackBarRect.top + 22f * dp, titlePaint)

        // Dynamic biome index dot indicator for all 10 tracks
        val totalTracks = TrackType.values().size
        val dotGap = 9.5f * dp
        val startDotX = w * 0.5f - ((totalTracks - 1) * dotGap) * 0.5f
        for (i in 0 until totalTracks) {
            fillPaint.color = if (i == curTrack.ordinal) Color.rgb(255, 198, 92) else Color.argb(105, 255, 232, 196)
            canvas.drawCircle(startDotX + i * dotGap, trackBarRect.bottom - 11f * dp, if (i == curTrack.ordinal) 3.4f * dp else 2.1f * dp, fillPaint)
        }

        // Large play button
        val bw = 216f * dp
        val bh = 62f * dp
        primaryBtnRect.set((w - bw) * 0.5f, h * 0.745f, (w + bw) * 0.5f, h * 0.745f + bh)
        fillPaint.shader = LinearGradient(
            primaryBtnRect.left, primaryBtnRect.top, primaryBtnRect.right, primaryBtnRect.bottom,
            Color.rgb(232, 95, 36), Color.rgb(186, 44, 24), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(primaryBtnRect, 31f * dp, 31f * dp, fillPaint)
        fillPaint.shader = null
        strokePaint.color = Color.argb(180, 255, 226, 170)
        canvas.drawRoundRect(primaryBtnRect, 31f * dp, 31f * dp, strokePaint)

        titlePaint.textSize = 24f * dp
        val ty = primaryBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("RACE", primaryBtnRect.centerX(), ty, titlePaint)

        when {
            showCredits -> drawCreditsModal(canvas, w, h, dp)
            showRewardsModal -> drawRewardsModal(canvas, w, h, dp)
            showGarageModal -> drawGarageModal(canvas, w, h, dp)
        }
    }

    private fun drawSetupPill(
        canvas: Canvas, rect: RectF, text: String, bgCol: Int, strokeCol: Int, textSizePx: Float
    ) {
        fillPaint.color = bgCol
        canvas.drawRoundRect(rect, rect.height() * 0.5f, rect.height() * 0.5f, fillPaint)
        strokePaint.color = strokeCol
        canvas.drawRoundRect(rect, rect.height() * 0.5f, rect.height() * 0.5f, strokePaint)
        titlePaint.textSize = textSizePx
        val ty = rect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText(text, rect.centerX(), ty, titlePaint)
    }

    private fun drawCreditsModal(canvas: Canvas, w: Float, h: Float, dp: Float) {
        fillPaint.color = Color.argb(185, 18, 8, 4)
        canvas.drawRect(0f, 0f, w, h, fillPaint)

        val cw = minOf(w - 40f * dp, 340f * dp)
        val ch = 365f * dp
        val left = (w - cw) * 0.5f
        val top = (h - ch) * 0.5f
        creditsCardRect.set(left, top, left + cw, top + ch)

        fillPaint.color = Color.argb(238, 38, 18, 10)
        canvas.drawRoundRect(creditsCardRect, 24f * dp, 24f * dp, fillPaint)
        strokePaint.color = Color.argb(190, 255, 198, 120)
        canvas.drawRoundRect(creditsCardRect, 24f * dp, 24f * dp, strokePaint)

        var y = top + 46f * dp
        titlePaint.textSize = 28f * dp
        canvas.drawText("GHAITH · غيث", w * 0.5f, y, titlePaint)

        y += 38f * dp
        subPaint.textSize = 13f * dp
        subPaint.color = Color.argb(210, 255, 206, 140)
        canvas.drawText("من تطوير", w * 0.5f, y, subPaint)
        y += 28f * dp
        titlePaint.textSize = 22f * dp
        canvas.drawText("مراد الكديري", w * 0.5f, y, titlePaint)

        y += 36f * dp
        subPaint.textSize = 12.5f * dp
        subPaint.color = Color.argb(210, 255, 206, 140)
        canvas.drawText("Developed by", w * 0.5f, y, subPaint)
        y += 24f * dp
        titlePaint.textSize = 20f * dp
        canvas.drawText("Mourad El kaddiri", w * 0.5f, y, titlePaint)

        y += 32f * dp
        val ew = cw - 36f * dp
        val eh = 34f * dp
        creditsEmailRect.set((w - ew) * 0.5f, y - 22f * dp, (w + ew) * 0.5f, y - 22f * dp + eh)
        fillPaint.color = Color.argb(115, 232, 95, 36)
        canvas.drawRoundRect(creditsEmailRect, 17f * dp, 17f * dp, fillPaint)
        subPaint.textSize = 13f * dp
        subPaint.color = Color.WHITE
        val ey = creditsEmailRect.centerY() - (subPaint.descent() + subPaint.ascent()) * 0.5f
        canvas.drawText("elkaddirimourad@gmail.com", w * 0.5f, ey, subPaint)

        y += 44f * dp
        subPaint.textSize = 13f * dp
        subPaint.color = Color.argb(210, 255, 206, 140)
        canvas.drawText("لفائدة", w * 0.5f, y, subPaint)
        y += 28f * dp
        titlePaint.textSize = 22f * dp
        canvas.drawText("غيث", w * 0.5f, y, titlePaint)

        val closeW = 160f * dp
        val closeH = 44f * dp
        creditsCloseRect.set((w - closeW) * 0.5f, top + ch - 16f * dp - closeH, (w + closeW) * 0.5f, top + ch - 16f * dp)
        fillPaint.color = Color.rgb(210, 78, 28)
        canvas.drawRoundRect(creditsCloseRect, 22f * dp, 22f * dp, fillPaint)
        titlePaint.textSize = 16f * dp
        val cly = creditsCloseRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("CLOSE · إغلاق", creditsCloseRect.centerX(), cly, titlePaint)
        subPaint.color = Color.argb(235, 255, 224, 178)
    }

    private fun drawRaceHud(canvas: Canvas, w: Float, h: Float, dp: Float) {
        // Bottom-left rank (bold ordinal + subtle total racer count, or Time-Trial/Hunt mode)
        if (snap.raceMode == RaceMode.RALLY) {
            rankPaint.textSize = 44f * dp
            val rankStr = MathUtil.ordinal(snap.rank)
            canvas.drawText(rankStr, 22f * dp, h - 32f * dp, rankPaint)
            val rankW = rankPaint.measureText(rankStr)
            labelPaint.textSize = 17f * dp
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("/${snap.totalCars}", 26f * dp + rankW, h - 34f * dp, labelPaint)
        } else {
            rankPaint.textSize = 24f * dp
            val modeTxt = if (snap.raceMode == RaceMode.TIME_TRIAL) "⏱ GHOST" else "💎 HUNT"
            canvas.drawText(modeTxt, 22f * dp, h - 36f * dp, rankPaint)
        }

        // Bottom-right 6-speed Gearbox + live RPM bar above tappable Speedometer
        val gearBgCol = if (snap.rpmNorm > 0.86f) Color.argb(185, 225, 52, 42) else Color.argb(150, 26, 16, 12)
        tmpRect.set(w - 134f * dp, h - 75f * dp, w - 106f * dp, h - 56f * dp)
        fillPaint.color = gearBgCol
        canvas.drawRoundRect(tmpRect, 6f * dp, 6f * dp, fillPaint)
        strokePaint.color = Color.argb(165, 255, 218, 152)
        canvas.drawRoundRect(tmpRect, 6f * dp, 6f * dp, strokePaint)
        titlePaint.textSize = 10.5f * dp
        val gty = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("G${snap.gear}", tmpRect.centerX(), gty, titlePaint)

        tmpRect.set(w - 100f * dp, h - 69f * dp, w - 22f * dp, h - 62f * dp)
        fillPaint.color = Color.argb(135, 20, 12, 8)
        canvas.drawRoundRect(tmpRect, 3.5f * dp, 3.5f * dp, fillPaint)
        val rpmFrac = snap.rpmNorm.coerceIn(0.05f, 1f)
        tmpRect.set(w - 100f * dp, h - 69f * dp, w - 100f * dp + 78f * dp * rpmFrac, h - 62f * dp)
        fillPaint.color = when {
            rpmFrac > 0.86f -> Color.rgb(255, 64, 52)
            rpmFrac > 0.65f -> Color.rgb(255, 182, 48)
            else -> Color.rgb(66, 224, 152)
        }
        canvas.drawRoundRect(tmpRect, 3.5f * dp, 3.5f * dp, fillPaint)

        // Bottom-right tappable speed readout (km/h <-> mph)
        speedPaint.textSize = 22f * dp
        val speedVal = if (garageSnap.useKmh) snap.speedKmh else snap.speedMph
        val unitLabel = if (garageSnap.useKmh) "km/h" else "mph"
        canvas.drawText("$speedVal $unitLabel", w - 22f * dp, h - 34f * dp, speedPaint)

        // Top-left lap / Free-Hunt countdown pill
        labelPaint.textSize = 15f * dp
        labelPaint.textAlign = Paint.Align.LEFT
        tmpRect.set(16f * dp, 24f * dp, 168f * dp, 66f * dp)
        if (snap.raceMode == RaceMode.FREE_HUNT) {
            val urgent = snap.huntRemainingSec < 15f && snap.state == RaceState.RACING
            fillPaint.color = if (urgent) Color.argb(165, 138, 28, 24) else Color.argb(115, 25, 18, 10)
            canvas.drawRoundRect(tmpRect, 14f * dp, 14f * dp, fillPaint)
            canvas.drawText("⏱ ${formatTime(snap.huntRemainingSec)}", 28f * dp, 50f * dp, labelPaint)
            labelPaint.textSize = 11.5f * dp
            canvas.drawText("💎 ${snap.gemsCollected}", 118f * dp, 50f * dp, labelPaint)
        } else {
            fillPaint.color = Color.argb(105, 25, 12, 6)
            canvas.drawRoundRect(tmpRect, 14f * dp, 14f * dp, fillPaint)
            val prefix = if (snap.raceMode == RaceMode.TIME_TRIAL) "TT" else "LAP"
            canvas.drawText("$prefix ${snap.lap}/${snap.totalLaps}", 28f * dp, 50f * dp, labelPaint)
            labelPaint.textSize = 12f * dp
            canvas.drawText(formatTime(snap.raceTimeSec), 104f * dp, 50f * dp, labelPaint)
        }

        // Subtle track name tag centered at very top edge
        subPaint.textSize = 11f * dp
        subPaint.color = Color.argb(225, 255, 236, 200)
        canvas.drawText("${snap.trackType.labelAr} · ${snap.trackType.labelEn}", w * 0.5f, 66f * dp, subPaint)

        // Top nitro bar centered
        val barW = 110f * dp
        val barH = 10f * dp
        val barX = (w - barW) * 0.5f
        val barY = 78f * dp
        tmpRect.set(barX, barY, barX + barW, barY + barH)
        fillPaint.color = Color.argb(120, 20, 10, 6)
        canvas.drawRoundRect(tmpRect, 5f * dp, 5f * dp, fillPaint)
        tmpRect.set(barX, barY, barX + barW * snap.nitro.coerceIn(0f, 1f), barY + barH)
        fillPaint.color = if (snap.isBoosting) Color.rgb(255, 165, 42) else Color.rgb(42, 168, 158)
        canvas.drawRoundRect(tmpRect, 5f * dp, 5f * dp, fillPaint)

        // Live Airborne / Drift status badge centered below Nitro/Tilt
        var nextCenterBadgeY = if (sensorInfo.enabled) 128f * dp else (barY + barH + 8f * dp)
        if ((snap.isAirborne || snap.isDrifting) && snap.state == RaceState.RACING) {
            val bw = 116f * dp
            val bh = 22f * dp
            tmpRect.set((w - bw) * 0.5f, nextCenterBadgeY, (w + bw) * 0.5f, nextCenterBadgeY + bh)
            fillPaint.color = if (snap.isAirborne) Color.argb(180, 26, 98, 152) else Color.argb(180, 184, 96, 18)
            canvas.drawRoundRect(tmpRect, 11f * dp, 11f * dp, fillPaint)
            strokePaint.color = if (snap.isAirborne) Color.rgb(142, 224, 255) else Color.rgb(255, 212, 92)
            canvas.drawRoundRect(tmpRect, 11f * dp, 11f * dp, strokePaint)
            titlePaint.textSize = 10.5f * dp
            val bty = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText(if (snap.isAirborne) "🦅 طيران 3D!" else "💨 انجراف!", tmpRect.centerX(), bty, titlePaint)
            nextCenterBadgeY += bh + 6f * dp
        }

        // Sleek off-track free-roam indicator + rotating compass arrow guiding back to track
        if (snap.isOffTrack && snap.state == RaceState.RACING) {
            val ow = 152f * dp
            val oh = 24f * dp
            val ox = (w - ow) * 0.5f
            val oy = nextCenterBadgeY
            tmpRect.set(ox, oy, ox + ow, oy + oh)
            fillPaint.color = if (snap.isOpenWorld) Color.argb(165, 18, 92, 62) else Color.argb(165, 138, 66, 18)
            canvas.drawRoundRect(tmpRect, 12f * dp, 12f * dp, fillPaint)
            strokePaint.color = if (snap.isOpenWorld) Color.argb(210, 148, 255, 198) else Color.argb(210, 255, 206, 120)
            canvas.drawRoundRect(tmpRect, 12f * dp, 12f * dp, strokePaint)

            // Rotating direction triangle on the left of the pill pointing back toward track ahead
            val ax = ox + 16f * dp
            val ay = tmpRect.centerY()
            canvas.save()
            canvas.rotate(snap.returnArrowDeg, ax, ay)
            returnArrowPath.reset()
            returnArrowPath.moveTo(ax, ay - 6.5f * dp)
            returnArrowPath.lineTo(ax - 5.2f * dp, ay + 5.0f * dp)
            returnArrowPath.lineTo(ax, ay + 2.2f * dp)
            returnArrowPath.lineTo(ax + 5.2f * dp, ay + 5.0f * dp)
            returnArrowPath.close()
            fillPaint.color = Color.rgb(255, 238, 152)
            canvas.drawPath(returnArrowPath, fillPaint)
            canvas.restore()

            titlePaint.textSize = 10.5f * dp
            val textY = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            val label = if (snap.isOpenWorld) "تجول حر · ${snap.offTrackDistM}م" else "خارج المسار · ${snap.offTrackDistM}م"
            canvas.drawText(label, ox + ow * 0.56f, textY, titlePaint)
        }

        // Top-right SENS toggle, mute & pause buttons
        fillPaint.color = if (sensorInfo.enabled) Color.argb(160, 28, 128, 96) else Color.argb(105, 25, 12, 6)
        canvas.drawRoundRect(sensBtnRect, 12f * dp, 12f * dp, fillPaint)
        titlePaint.textSize = 11.5f * dp
        val sty = sensBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("SENS", sensBtnRect.centerX(), sty, titlePaint)

        drawIconPill(canvas, muteBtnRect, if (isMuted) "🔇" else "🔊", dp)
        drawIconPill(canvas, pauseBtnRect, "❚❚", dp)

        // Camera angle switcher pill directly beneath MUTE/PAUSE (visible in countdown & racing)
        fillPaint.color = if (currentCamMode == CameraMode.CINEMATIC) {
            Color.argb(165, 204, 108, 32)
        } else {
            Color.argb(122, 25, 12, 6)
        }
        canvas.drawRoundRect(camBtnRect, 11f * dp, 11f * dp, fillPaint)
        strokePaint.color = Color.argb(140, 255, 228, 182)
        canvas.drawRoundRect(camBtnRect, 11f * dp, 11f * dp, strokePaint)
        titlePaint.textSize = 11f * dp
        val camTextY = camBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("CAM ${currentCamMode.ordinal + 1}/6", camBtnRect.centerX(), camTextY, titlePaint)

        // Brief fading banner when user switches camera angle
        val nowMs = System.currentTimeMillis()
        val remainMs = camBannerUntilMs - nowMs
        if (remainMs > 0L) {
            val alphaFrac = (remainMs / 450f).coerceIn(0f, 1f)
            val bgAlpha = (165 * alphaFrac).toInt()
            val fgAlpha = (255 * alphaFrac).toInt()
            val bw = 210f * dp
            val bh = 36f * dp
            val by = h * 0.19f
            tmpRect.set((w - bw) * 0.5f, by, (w + bw) * 0.5f, by + bh)
            fillPaint.color = Color.argb(bgAlpha, 28, 14, 8)
            canvas.drawRoundRect(tmpRect, 18f * dp, 18f * dp, fillPaint)
            strokePaint.color = Color.argb((170 * alphaFrac).toInt(), 255, 214, 146)
            canvas.drawRoundRect(tmpRect, 18f * dp, 18f * dp, strokePaint)
            val prevColor = titlePaint.color
            titlePaint.color = Color.argb(fgAlpha, 255, 244, 220)
            titlePaint.textSize = 13.5f * dp
            val bty = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText("${currentCamMode.labelAr} · ${currentCamMode.labelEn}", tmpRect.centerX(), bty, titlePaint)
            titlePaint.color = prevColor
        }

        // Live diamond counter pill (placed below CAL when sensors ON so zero overlap on 360dp screens!)
        val gemPillTop = if (sensorInfo.enabled) 108f * dp else 72f * dp
        tmpRect.set(16f * dp, gemPillTop, 114f * dp, gemPillTop + 26f * dp)
        fillPaint.color = Color.argb(122, 22, 16, 26)
        canvas.drawRoundRect(tmpRect, 13f * dp, 13f * dp, fillPaint)
        strokePaint.color = Color.argb(150, 145, 225, 255)
        canvas.drawRoundRect(tmpRect, 13f * dp, 13f * dp, strokePaint)
        titlePaint.textSize = 11f * dp
        val gpY = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("💎 ${snap.gemsCollected} · +${snap.gemCoins}", tmpRect.centerX(), gpY, titlePaint)

        // Live Mini-Map tactical radar directly beneath gem pill
        drawMiniMap(canvas, 16f * dp, gemPillTop + 32f * dp, 84f * dp, dp)

        // Color-matched floating pickup popup when a diamond is grabbed
        val gText = gemPopupText
        if (gText != null) {
            val gRemain = gemPopupUntilMs - nowMs
            if (gRemain <= 0L) {
                gemPopupText = null
            } else {
                val gAlpha = (gRemain / 400f).coerceIn(0f, 1f)
                val rise = (1f - (gRemain / 1450f).coerceIn(0f, 1f)) * 18f * dp
                val prevTitleCol = titlePaint.color
                titlePaint.textSize = 13.5f * dp
                val gw = (titlePaint.measureText(gText) + 34f * dp).coerceAtLeast(160f * dp)
                val gh = 32f * dp
                val gy = h * 0.305f - rise
                tmpRect.set((w - gw) * 0.5f, gy, (w + gw) * 0.5f, gy + gh)
                fillPaint.color = Color.argb((195 * gAlpha).toInt(), 22, 14, 10)
                canvas.drawRoundRect(tmpRect, 16f * dp, 16f * dp, fillPaint)
                strokePaint.color = Color.argb(
                    (230 * gAlpha).toInt(),
                    Color.red(gemPopupColor), Color.green(gemPopupColor), Color.blue(gemPopupColor)
                )
                canvas.drawRoundRect(tmpRect, 16f * dp, 16f * dp, strokePaint)
                titlePaint.color = Color.argb(
                    (255 * gAlpha).toInt(),
                    Color.red(gemPopupColor), Color.green(gemPopupColor), Color.blue(gemPopupColor)
                )
                val gemTextY = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
                canvas.drawText(gText, tmpRect.centerX(), gemTextY, titlePaint)
                titlePaint.color = prevTitleCol
            }
        }

        // When hardware sensors are ON: show CAL zero button, compass azimuth, and live tilt bar!
        if (sensorInfo.enabled) {
            fillPaint.color = Color.argb(115, 25, 12, 6)
            canvas.drawRoundRect(calBtnRect, 10f * dp, 10f * dp, fillPaint)
            titlePaint.textSize = 11f * dp
            val cy = calBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText("CAL ⌖", calBtnRect.centerX(), cy, titlePaint)

            // Quick 1-tap sensor steering direction invert toggle (⇄ عكس)
            fillPaint.color = if (sensorInfo.invertSteer) Color.argb(175, 204, 114, 28) else Color.argb(115, 25, 12, 6)
            canvas.drawRoundRect(invertBtnRect, 11f * dp, 11f * dp, fillPaint)
            strokePaint.color = if (sensorInfo.invertSteer) Color.argb(220, 255, 224, 140) else Color.argb(135, 255, 228, 182)
            canvas.drawRoundRect(invertBtnRect, 11f * dp, 11f * dp, strokePaint)
            titlePaint.textSize = 10.5f * dp
            val ivy = invertBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText(if (sensorInfo.invertSteer) "⇄ معكوس" else "⇄ عادي", invertBtnRect.centerX(), ivy, titlePaint)

            // Compact live tilt steering indicator bar right below Nitro bar
            val tiltW = 110f * dp
            val tiltH = 6f * dp
            val tiltX = (w - tiltW) * 0.5f
            val tiltY = 96f * dp
            tmpRect.set(tiltX, tiltY, tiltX + tiltW, tiltY + tiltH)
            fillPaint.color = Color.argb(95, 20, 10, 6)
            canvas.drawRoundRect(tmpRect, 3f * dp, 3f * dp, fillPaint)
            val dotX = tiltX + tiltW * (0.5f + sensorInfo.steerValue.coerceIn(-1f, 1f) * 0.45f)
            fillPaint.color = Color.rgb(255, 214, 120)
            canvas.drawCircle(dotX, tiltY + tiltH * 0.5f, 5f * dp, fillPaint)

            // Live compass + active boost / brake trigger badge
            subPaint.textSize = 10.5f * dp
            val extra = buildString {
                if (sensorInfo.hasMagnet || sensorInfo.hasRotation) {
                    append("${compassCardinal(sensorInfo.compassDeg)} ${sensorInfo.compassDeg}°")
                }
                if (sensorInfo.shakeBoostActive) append("  ⚡SHAKE")
                if (sensorInfo.proxBoostActive) append("  ✋PROX")
                if (sensorInfo.tiltBoostActive) append("  ⚡TILT")
                if (sensorInfo.brakeActive || snap.isBraking) append("  🛑BRAKE")
            }.trim()
            if (extra.isNotEmpty()) {
                canvas.drawText(extra, w * 0.5f, 118f * dp, subPaint)
            }
        }

        // Touch steering & pedal controls (circular steering wheel by default for sensor-free play!)
        if (snap.state == RaceState.RACING || snap.state == RaceState.COUNTDOWN) {
            // Compact toggle pill to switch between circular steering wheel (◎ مقود) and arrow keys (◀▶ أسهم)
            fillPaint.color = Color.argb(122, 25, 12, 6)
            canvas.drawRoundRect(steerModeToggleRect, 13f * dp, 13f * dp, fillPaint)
            strokePaint.color = Color.argb(145, 255, 226, 178)
            canvas.drawRoundRect(steerModeToggleRect, 13f * dp, 13f * dp, strokePaint)
            titlePaint.textSize = 10.5f * dp
            val togY = steerModeToggleRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            val togLabel = if (useSteeringWheel) "◀▶ أسهم" else "◎ مقود"
            canvas.drawText(togLabel, steerModeToggleRect.centerX(), togY, titlePaint)
        }

        if (snap.state == RaceState.RACING) {
            val touchAlphaScale = if (sensorInfo.enabled) 0.58f else 1.0f
            if (useSteeringWheel) {
                drawSteeringWheel(canvas, wheelCx, wheelCy, wheelRadius, wheelAngleRad, touchAlphaScale, dp)
            } else {
                drawTouchButton(canvas, leftSteerRect, "◀", activeSteer < -0.1f, Color.argb((72 * touchAlphaScale).toInt(), 255, 240, 215), dp)
                drawTouchButton(canvas, rightSteerRect, "▶", activeSteer > 0.1f, Color.argb((72 * touchAlphaScale).toInt(), 255, 240, 215), dp)
            }
            drawTouchButton(
                canvas, driftBtnRect, "DRIFT", activeDrift || snap.isDrifting,
                Color.argb(120, 224, 152, 34), dp, textSizeSp = 11.5f
            )
            drawTouchButton(
                canvas, boostBtnRect, "NITRO", activeBoost,
                if (snap.isBoosting) Color.argb(175, 255, 118, 28) else Color.argb(95, 230, 88, 30), dp,
                textSizeSp = 15f
            )
            drawTouchButton(canvas, brakeBtnRect, "BRK", activeBrake, Color.argb(75, 180, 45, 35), dp, textSizeSp = 13f)
        }
    }

    private fun drawMiniMap(canvas: Canvas, left: Float, top: Float, size: Float, dp: Float) {
        val pts = snap.trackOutlineXZ
        if (pts.size < 4) return

        tmpRect.set(left, top, left + size, top + size)
        fillPaint.color = Color.argb(135, 16, 12, 10)
        canvas.drawRoundRect(tmpRect, 14f * dp, 14f * dp, fillPaint)
        strokePaint.color = Color.argb(145, 255, 214, 156)
        canvas.drawRoundRect(tmpRect, 14f * dp, 14f * dp, strokePaint)

        var minX = snap.playerX
        var maxX = snap.playerX
        var minZ = snap.playerZ
        var maxZ = snap.playerZ
        var i = 0
        while (i + 1 < pts.size) {
            val x = pts[i]
            val z = pts[i + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (z < minZ) minZ = z
            if (z > maxZ) maxZ = z
            i += 2
        }
        val pad = 9f * dp
        val inner = size - pad * 2f
        val span = maxOf(maxX - minX, maxZ - minZ, 40f)
        val cxMid = (minX + maxX) * 0.5f
        val czMid = (minZ + maxZ) * 0.5f
        fun mapX(wx: Float): Float = left + size * 0.5f + ((wx - cxMid) / span) * inner
        fun mapY(wz: Float): Float = top + size * 0.5f - ((wz - czMid) / span) * inner

        mapPath.reset()
        mapPath.moveTo(mapX(pts[0]), mapY(pts[1]))
        var j = 2
        while (j + 1 < pts.size) {
            mapPath.lineTo(mapX(pts[j]), mapY(pts[j + 1]))
            j += 2
        }
        mapPath.close()
        val prevW = strokePaint.strokeWidth
        strokePaint.strokeWidth = 2.6f * dp
        strokePaint.color = Color.argb(180, 235, 218, 188)
        canvas.drawPath(mapPath, strokePaint)
        strokePaint.strokeWidth = prevW

        // Gems on radar
        val gPts = snap.gemsRadar
        var gi = 0
        while (gi + 2 < gPts.size) {
            val gx = mapX(gPts[gi])
            val gz = mapY(gPts[gi + 1])
            val ord = gPts[gi + 2].toInt().coerceIn(0, GemTier.values().size - 1)
            fillPaint.color = GemTier.values()[ord].argb
            canvas.drawCircle(gx, gz, 2.0f * dp, fillPaint)
            gi += 3
        }

        // Rival racers on radar
        val rPts = snap.rivalsXZ
        fillPaint.color = Color.rgb(255, 118, 68)
        var ri = 0
        while (ri + 1 < rPts.size) {
            canvas.drawCircle(mapX(rPts[ri]), mapY(rPts[ri + 1]), 2.6f * dp, fillPaint)
            ri += 2
        }

        // Player Defender 110 directional arrow
        val px = mapX(snap.playerX)
        val py = mapY(snap.playerZ)
        canvas.save()
        canvas.rotate(Math.toDegrees(snap.playerYaw.toDouble()).toFloat(), px, py)
        returnArrowPath.reset()
        returnArrowPath.moveTo(px, py - 5.2f * dp)
        returnArrowPath.lineTo(px - 3.8f * dp, py + 4.2f * dp)
        returnArrowPath.lineTo(px, py + 2.0f * dp)
        returnArrowPath.lineTo(px + 3.8f * dp, py + 4.2f * dp)
        returnArrowPath.close()
        fillPaint.color = Color.rgb(104, 255, 168)
        canvas.drawPath(returnArrowPath, fillPaint)
        canvas.restore()
    }

    /**
     * Tactile classic Land Rover Defender 110–inspired circular steering wheel.
     */
    private fun drawSteeringWheel(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        angleRad: Float,
        alphaScale: Float,
        dp: Float
    ) {
        val prevStrokeW = strokePaint.strokeWidth
        val prevCap = strokePaint.strokeCap
        val prevTitleColor = titlePaint.color

        val aFull = (235 * alphaScale).toInt().coerceIn(40, 255)
        val aMid = (165 * alphaScale).toInt().coerceIn(30, 255)
        val aSoft = (95 * alphaScale).toInt().coerceIn(20, 255)
        val grabbed = wheelPointerId != -1
        val rimWidth = 14f * dp
        val steerNorm = (angleRad / maxWheelRad).coerceIn(-1f, 1f)

        // Subtle dark circular backdrop plate for crisp visibility against bright dunes/water
        fillPaint.color = Color.argb((58 * alphaScale).toInt(), 18, 10, 6)
        canvas.drawCircle(cx, cy, radius + 9f * dp, fillPaint)

        // Static outer guide track & live glowing steering progress arc from 12 o'clock
        val arcR = radius + 12f * dp
        wheelArcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = 3.5f * dp
        strokePaint.color = Color.argb((75 * alphaScale).toInt(), 255, 232, 194)
        canvas.drawArc(wheelArcRect, -200f, 220f, false, strokePaint)
        if (abs(steerNorm) > 0.02f) {
            strokePaint.strokeWidth = 5f * dp
            strokePaint.color = Color.argb((225 * alphaScale).toInt(), 255, 168, 52)
            canvas.drawArc(wheelArcRect, -90f, steerNorm * 110f, false, strokePaint)
        }

        // Fixed top-center reference marker triangle
        fillPaint.color = Color.argb(aFull, 255, 210, 118)
        canvas.drawCircle(cx, cy - arcR, 3.2f * dp, fillPaint)

        // Rotated wheel body
        canvas.save()
        canvas.rotate(Math.toDegrees(angleRad.toDouble()).toFloat(), cx, cy)

        // Subtle outer rim drop shadow
        strokePaint.strokeCap = Paint.Cap.BUTT
        strokePaint.strokeWidth = rimWidth + 4f * dp
        strokePaint.color = Color.argb((88 * alphaScale).toInt(), 0, 0, 0)
        canvas.drawCircle(cx, cy + 2f * dp, radius, strokePaint)

        // Thick matte charcoal leather/rubber steering rim
        strokePaint.strokeWidth = rimWidth
        strokePaint.color = if (grabbed) {
            Color.argb(aFull, 44, 46, 48)
        } else {
            Color.argb(aFull, 28, 30, 32)
        }
        canvas.drawCircle(cx, cy, radius, strokePaint)

        // Outer & inner metallic bevel rings
        strokePaint.strokeWidth = 1.6f * dp
        strokePaint.color = Color.argb(if (grabbed) aFull else aMid, 255, 226, 180)
        canvas.drawCircle(cx, cy, radius + rimWidth * 0.5f - 1f * dp, strokePaint)
        strokePaint.color = Color.argb(aSoft, 200, 205, 202)
        canvas.drawCircle(cx, cy, radius - rimWidth * 0.5f + 1f * dp, strokePaint)

        // Three sturdy classic Defender-style off-road spokes (left, right, bottom)
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = 12f * dp
        strokePaint.color = Color.argb(aFull, 38, 40, 42)
        canvas.drawLine(cx - radius + 5f * dp, cy + 4f * dp, cx + radius - 5f * dp, cy + 4f * dp, strokePaint)
        canvas.drawLine(cx, cy + 4f * dp, cx, cy + radius - 5f * dp, strokePaint)

        // Brushed aluminum spoke inlay strips
        strokePaint.strokeWidth = 3.2f * dp
        strokePaint.color = Color.argb(aMid, 178, 184, 180)
        canvas.drawLine(cx - radius + 14f * dp, cy + 4f * dp, cx - 22f * dp, cy + 4f * dp, strokePaint)
        canvas.drawLine(cx + 22f * dp, cy + 4f * dp, cx + radius - 14f * dp, cy + 4f * dp, strokePaint)
        canvas.drawLine(cx, cy + 22f * dp, cx, cy + radius - 14f * dp, strokePaint)

        // Rotating amber-red rally 12 o'clock centering stripe on top of rim
        strokePaint.strokeCap = Paint.Cap.BUTT
        strokePaint.strokeWidth = rimWidth + 0.5f * dp
        strokePaint.color = Color.argb(aFull, 228, 86, 32)
        val stripeR = radius
        wheelArcRect.set(cx - stripeR, cy - stripeR, cx + stripeR, cy + stripeR)
        canvas.drawArc(wheelArcRect, -96f, 12f, false, strokePaint)

        // Classic Land Rover Keswick olive-green central horn boss
        fillPaint.color = Color.argb(aFull, 34, 36, 38)
        canvas.drawCircle(cx, cy + 2f * dp, 21f * dp, fillPaint)
        fillPaint.color = Color.argb(aFull, 48, 86, 58)
        canvas.drawCircle(cx, cy + 2f * dp, 16.5f * dp, fillPaint)
        strokePaint.strokeWidth = 1.6f * dp
        strokePaint.color = Color.argb(aMid, 228, 220, 198)
        canvas.drawCircle(cx, cy + 2f * dp, 16.5f * dp, strokePaint)

        titlePaint.textSize = 7.4f * dp
        titlePaint.color = Color.argb(aFull, 244, 236, 214)
        val badgeY = cy + 2f * dp - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("GHAITH", cx, badgeY, titlePaint)

        canvas.restore()

        // Restore shared paints
        strokePaint.strokeWidth = prevStrokeW
        strokePaint.strokeCap = prevCap
        titlePaint.color = prevTitleColor
    }

    private fun drawIconPill(canvas: Canvas, rect: RectF, symbol: String, dp: Float) {
        fillPaint.color = Color.argb(105, 25, 12, 6)
        canvas.drawRoundRect(rect, 12f * dp, 12f * dp, fillPaint)
        titlePaint.textSize = 16f * dp
        val ty = rect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText(symbol, rect.centerX(), ty, titlePaint)
    }

    private fun drawTouchButton(
        canvas: Canvas, rect: RectF, label: String, pressed: Boolean,
        baseColor: Int, dp: Float, textSizeSp: Float = 24f
    ) {
        fillPaint.color = if (pressed) Color.argb(180, 255, 185, 95) else baseColor
        canvas.drawRoundRect(rect, 22f * dp, 22f * dp, fillPaint)
        strokePaint.color = Color.argb(if (pressed) 220 else 110, 255, 235, 200)
        canvas.drawRoundRect(rect, 22f * dp, 22f * dp, strokePaint)
        titlePaint.textSize = textSizeSp * dp
        val ty = rect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText(label, rect.centerX(), ty, titlePaint)
    }

    private fun drawCountdown(canvas: Canvas, w: Float, h: Float, dp: Float) {
        titlePaint.textSize = 96f * dp
        val txt = if (snap.countdownValue > 0) snap.countdownValue.toString() else "GO!"
        canvas.drawText(txt, w * 0.5f, h * 0.44f, titlePaint)
    }

    private fun drawModal(
        canvas: Canvas, w: Float, h: Float, dp: Float,
        heading: String, buttonText: String, subText: String
    ) {
        fillPaint.color = Color.argb(145, 22, 10, 5)
        canvas.drawRect(0f, 0f, w, h, fillPaint)

        titlePaint.textSize = 42f * dp
        canvas.drawText(heading, w * 0.5f, h * 0.41f, titlePaint)

        subPaint.textSize = 18f * dp
        canvas.drawText(subText, w * 0.5f, h * 0.46f, subPaint)

        val bw = 220f * dp
        val bh = 60f * dp
        primaryBtnRect.set((w - bw) * 0.5f, h * 0.53f, (w + bw) * 0.5f, h * 0.53f + bh)
        fillPaint.color = Color.rgb(220, 82, 30)
        canvas.drawRoundRect(primaryBtnRect, 30f * dp, 30f * dp, fillPaint)
        strokePaint.color = Color.argb(190, 255, 225, 175)
        canvas.drawRoundRect(primaryBtnRect, 30f * dp, 30f * dp, strokePaint)

        titlePaint.textSize = 22f * dp
        val ty = primaryBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText(buttonText, primaryBtnRect.centerX(), ty, titlePaint)

        // Secondary Home button on pause modal so user can return to title screen anytime
        val hw = 184f * dp
        val hh = 44f * dp
        pauseTitleBtnRect.set((w - hw) * 0.5f, primaryBtnRect.bottom + 14f * dp, (w + hw) * 0.5f, primaryBtnRect.bottom + 14f * dp + hh)
        fillPaint.color = Color.argb(175, 42, 24, 14)
        canvas.drawRoundRect(pauseTitleBtnRect, 22f * dp, 22f * dp, fillPaint)
        strokePaint.color = Color.argb(155, 255, 225, 175)
        canvas.drawRoundRect(pauseTitleBtnRect, 22f * dp, 22f * dp, strokePaint)
        titlePaint.textSize = 14.5f * dp
        val hy = pauseTitleBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("الرئيسية · HOME", pauseTitleBtnRect.centerX(), hy, titlePaint)

        subPaint.textSize = 11.5f * dp
        subPaint.color = Color.argb(200, 255, 224, 178)
        canvas.drawText("من تطوير مراد الكديري · لفائدة غيث", w * 0.5f, pauseTitleBtnRect.bottom + 34f * dp, subPaint)
        subPaint.color = Color.argb(235, 255, 224, 178)
    }

    private fun drawRewardToast(canvas: Canvas, w: Float, h: Float, dp: Float) {
        val text = rewardToastText ?: return
        val remainMs = rewardToastUntilMs - System.currentTimeMillis()
        if (remainMs <= 0L) {
            rewardToastText = null
            return
        }
        val alphaFrac = (remainMs / 550f).coerceIn(0f, 1f)
        val prevTitleCol = titlePaint.color
        titlePaint.textSize = 13f * dp
        val tw = titlePaint.measureText(text)
        val bw = (tw + 38f * dp).coerceIn(190f * dp, w - 28f * dp)
        val bh = 38f * dp
        val by = if (snap.state == RaceState.TITLE) h * 0.325f else h * 0.255f
        tmpRect.set((w - bw) * 0.5f, by, (w + bw) * 0.5f, by + bh)
        fillPaint.color = Color.argb((210 * alphaFrac).toInt(), 58, 34, 8)
        canvas.drawRoundRect(tmpRect, 19f * dp, 19f * dp, fillPaint)
        strokePaint.color = Color.argb((220 * alphaFrac).toInt(), 255, 206, 78)
        canvas.drawRoundRect(tmpRect, 19f * dp, 19f * dp, strokePaint)
        titlePaint.color = Color.argb((255 * alphaFrac).toInt(), 255, 238, 176)
        val ty = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText(text, tmpRect.centerX(), ty, titlePaint)
        titlePaint.color = prevTitleCol
    }

    private fun drawFinishModal(canvas: Canvas, w: Float, h: Float, dp: Float) {
        fillPaint.color = Color.argb(175, 18, 8, 4)
        canvas.drawRect(0f, 0f, w, h, fillPaint)

        val summary = lastRaceSummary
        val medal = summary?.medal ?: when (snap.rank) {
            1 -> "🥇"; 2 -> "🥈"; 3 -> "🥉"; else -> "🏁"
        }

        val cw = minOf(w - 32f * dp, 344f * dp)
        val hasNewAch = (summary?.newlyUnlocked?.isNotEmpty() == true)
        val ch = minOf(h - 28f * dp, (if (hasNewAch) 480f else 434f) * dp)
        val left = (w - cw) * 0.5f
        val top = (h - ch) * 0.5f
        tmpRect.set(left, top, left + cw, top + ch)

        fillPaint.color = Color.argb(236, 36, 17, 8)
        canvas.drawRoundRect(tmpRect, 24f * dp, 24f * dp, fillPaint)
        strokePaint.color = Color.argb(200, 255, 204, 102)
        canvas.drawRoundRect(tmpRect, 24f * dp, 24f * dp, strokePaint)

        var y = top + 46f * dp
        titlePaint.textSize = 32f * dp
        canvas.drawText("$medal  ${MathUtil.ordinal(snap.rank)} PLACE", w * 0.5f, y, titlePaint)

        y += 26f * dp
        subPaint.textSize = 14.5f * dp
        val timeLine = if (summary?.isNewRecord == true) {
            "${formatTime(snap.raceTimeSec)}  ·  ★ رقم قياسي جديد!"
        } else {
            "الوقت: ${formatTime(snap.raceTimeSec)}  ·  ${snap.trackType.labelAr}"
        }
        subPaint.color = if (summary?.isNewRecord == true) Color.rgb(255, 214, 96) else Color.argb(230, 255, 224, 178)
        canvas.drawText(timeLine, w * 0.5f, y, subPaint)

        if (summary != null) {
            y += 18f * dp
            val rowLeft = left + 22f * dp
            val rowRight = left + cw - 22f * dp
            val rowBgTop = y
            val rowCount = if (summary.achievementBonus > 0) 5 else 4
            val rowBgBottom = rowBgTop + (rowCount * 23f + 46f) * dp
            tmpRect.set(rowLeft, rowBgTop, rowRight, rowBgBottom)
            fillPaint.color = Color.argb(120, 18, 9, 4)
            canvas.drawRoundRect(tmpRect, 14f * dp, 14f * dp, fillPaint)

            val prevAlign = labelPaint.textAlign
            var ry = rowBgTop + 22f * dp
            fun drawRow(label: String, valStr: String, col: Int = Color.argb(235, 255, 232, 190)) {
                labelPaint.textSize = 12.5f * dp
                labelPaint.color = col
                labelPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(label, rowRight - 14f * dp, ry, labelPaint)
                labelPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(valStr, rowLeft + 14f * dp, ry, labelPaint)
                ry += 22.5f * dp
            }

            drawRow("جائزة المركز", "+${summary.positionPrize}")
            val perfSum = summary.overtakeBonus + summary.waterBonus + summary.recordBonus
            drawRow("مكافأة الأداء والتجاوز", "+$perfSum")
            val ctrlSkillSum = summary.controlBonus + summary.skillBonus
            drawRow("مكافأة التحكم والمهارة", "+$ctrlSkillSum")
            drawRow("💎 الماسات الملتقطة (${summary.gemCount})", "+${summary.gemBonus}", Color.rgb(148, 236, 255))
            if (summary.achievementBonus > 0) {
                drawRow("استحقاقات جديدة (${summary.newlyUnlocked.size})", "+${summary.achievementBonus}", Color.rgb(255, 214, 96))
            }

            ry += 6f * dp
            titlePaint.textSize = 18.5f * dp
            val prevTC = titlePaint.color
            titlePaint.color = Color.rgb(255, 212, 86)
            canvas.drawText("المكافأة الإجمالية: +${summary.totalEarned} 🪙", w * 0.5f, ry, titlePaint)
            titlePaint.color = prevTC
            labelPaint.textAlign = prevAlign
            labelPaint.color = Color.argb(235, 255, 240, 215)

            y = rowBgBottom + 18f * dp
            if (hasNewAch) {
                val badges = summary.newlyUnlocked.take(2).joinToString("  ·  ") { "${it.icon} ${it.titleAr}" }
                subPaint.textSize = 12f * dp
                subPaint.color = Color.rgb(142, 240, 178)
                canvas.drawText("تم فتح: $badges", w * 0.5f, y + 6f * dp, subPaint)
                y += 30f * dp
            }

            subPaint.textSize = 11.5f * dp
            subPaint.color = Color.argb(225, 255, 224, 178)
            canvas.drawText("رصيدك: ${summary.newTotalCoins} 🪙  ·  ${summary.driverRank.titleAr}", w * 0.5f, y + 6f * dp, subPaint)
            y += 26f * dp
        } else {
            y += 96f * dp
        }

        // Primary RACE AGAIN button
        val bw = cw - 48f * dp
        val bh = 50f * dp
        primaryBtnRect.set((w - bw) * 0.5f, y, (w + bw) * 0.5f, y + bh)
        fillPaint.color = Color.rgb(220, 82, 30)
        canvas.drawRoundRect(primaryBtnRect, 25f * dp, 25f * dp, fillPaint)
        strokePaint.color = Color.argb(190, 255, 225, 175)
        canvas.drawRoundRect(primaryBtnRect, 25f * dp, 25f * dp, strokePaint)
        titlePaint.textSize = 19f * dp
        val pty = primaryBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("RACE AGAIN · سباق جديد", primaryBtnRect.centerX(), pty, titlePaint)

        // Secondary row: Trophies button + Home button
        val sy = primaryBtnRect.bottom + 10f * dp
        val halfW = (bw - 10f * dp) * 0.5f
        finishRewardsBtnRect.set(primaryBtnRect.left, sy, primaryBtnRect.left + halfW, sy + 40f * dp)
        finishTitleBtnRect.set(finishRewardsBtnRect.right + 10f * dp, sy, primaryBtnRect.right, sy + 40f * dp)

        fillPaint.color = Color.argb(195, 76, 48, 12)
        canvas.drawRoundRect(finishRewardsBtnRect, 20f * dp, 20f * dp, fillPaint)
        strokePaint.color = Color.argb(180, 255, 206, 98)
        canvas.drawRoundRect(finishRewardsBtnRect, 20f * dp, 20f * dp, strokePaint)
        titlePaint.textSize = 13.5f * dp
        val fry = finishRewardsBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("🏆 الجوائز", finishRewardsBtnRect.centerX(), fry, titlePaint)

        fillPaint.color = Color.argb(165, 42, 24, 14)
        canvas.drawRoundRect(finishTitleBtnRect, 20f * dp, 20f * dp, fillPaint)
        strokePaint.color = Color.argb(145, 255, 225, 175)
        canvas.drawRoundRect(finishTitleBtnRect, 20f * dp, 20f * dp, strokePaint)
        val fhy = finishTitleBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("الرئيسية", finishTitleBtnRect.centerX(), fhy, titlePaint)

        subPaint.textSize = 10.5f * dp
        subPaint.color = Color.argb(195, 255, 224, 178)
        canvas.drawText("من تطوير مراد الكديري · لفائدة غيث", w * 0.5f, top + ch - 14f * dp, subPaint)
        subPaint.color = Color.argb(235, 255, 224, 178)
    }

    private fun drawRewardsModal(canvas: Canvas, w: Float, h: Float, dp: Float) {
        fillPaint.color = Color.argb(195, 16, 7, 3)
        canvas.drawRect(0f, 0f, w, h, fillPaint)

        val cw = minOf(w - 24f * dp, 360f * dp)
        val ch = minOf(h - 48f * dp, 560f * dp)
        val left = (w - cw) * 0.5f
        val top = (h - ch) * 0.5f
        rewardsCardRect.set(left, top, left + cw, top + ch)

        fillPaint.color = Color.argb(242, 34, 17, 8)
        canvas.drawRoundRect(rewardsCardRect, 24f * dp, 24f * dp, fillPaint)
        strokePaint.color = Color.argb(200, 255, 206, 98)
        canvas.drawRoundRect(rewardsCardRect, 24f * dp, 24f * dp, strokePaint)

        var y = top + 36f * dp
        titlePaint.textSize = 22f * dp
        canvas.drawText("🏆 الجوائز والاستحقاقات", w * 0.5f, y, titlePaint)

        // Driver Rank & Coin Balance Banner
        val rank = rewardsSnap.driverRank
        y += 24f * dp
        subPaint.textSize = 13f * dp
        subPaint.color = Color.rgb(255, 214, 96)
        canvas.drawText(
            "${rank.titleAr} · ${rank.titleEn}   |   ${rewardsSnap.totalCoins} 🪙",
            w * 0.5f, y, subPaint
        )

        // Progress bar toward next rank
        y += 10f * dp
        val pbW = cw - 44f * dp
        val pbH = 7f * dp
        val pbX = left + 22f * dp
        tmpRect.set(pbX, y, pbX + pbW, y + pbH)
        fillPaint.color = Color.argb(120, 14, 7, 3)
        canvas.drawRoundRect(tmpRect, 4f * dp, 4f * dp, fillPaint)
        val frac = if (rank.nextCoins == null) 1f else {
            ((rewardsSnap.totalCoins - rank.minCoins).toFloat() / (rank.nextCoins - rank.minCoins).coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        tmpRect.set(pbX, y, pbX + pbW * frac, y + pbH)
        fillPaint.color = Color.rgb(255, 192, 54)
        canvas.drawRoundRect(tmpRect, 4f * dp, 4f * dp, fillPaint)

        // Compact Stats Strip
        y += 24f * dp
        subPaint.textSize = 11f * dp
        subPaint.color = Color.argb(228, 255, 232, 194)
        val statLine = "فوز ${rewardsSnap.totalWins} · سباق ${rewardsSnap.totalRaces} · ${rewardsSnap.maxSpeedMph} mph · 🥇${rewardsSnap.goldMedals} 🥈${rewardsSnap.silverMedals} 🥉${rewardsSnap.bronzeMedals}"
        canvas.drawText(statLine, w * 0.5f, y, subPaint)

        // Paginated 12 Achievements (6 per page!)
        val perPage = 6
        val totalPages = (RewardsManager.ACHIEVEMENTS.size + perPage - 1) / perPage
        rewardsPage = rewardsPage.coerceIn(0, totalPages - 1)
        val startIdx = rewardsPage * perPage
        val items = RewardsManager.ACHIEVEMENTS.subList(
            startIdx,
            minOf(startIdx + perPage, RewardsManager.ACHIEVEMENTS.size)
        )

        y += 14f * dp
        val availH = (top + ch - 114f * dp) - y
        val rowGap = 6f * dp
        val rowH = ((availH - rowGap * (perPage - 1)) / perPage).coerceIn(42f * dp, 56f * dp)
        val prevAlign = labelPaint.textAlign
        val prevTitleCol = titlePaint.color

        for (def in items) {
            val unlocked = rewardsSnap.unlockedIds.contains(def.id)
            tmpRect.set(left + 16f * dp, y, left + cw - 16f * dp, y + rowH)
            fillPaint.color = if (unlocked) Color.argb(150, 32, 74, 48) else Color.argb(105, 18, 10, 6)
            canvas.drawRoundRect(tmpRect, 12f * dp, 12f * dp, fillPaint)
            strokePaint.color = if (unlocked) Color.argb(180, 120, 232, 152) else Color.argb(75, 255, 224, 178)
            canvas.drawRoundRect(tmpRect, 12f * dp, 12f * dp, strokePaint)

            // Icon on right for Arabic RTL flow
            titlePaint.textSize = 20f * dp
            titlePaint.color = if (unlocked) Color.WHITE else Color.argb(130, 220, 205, 185)
            val iconY = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText(if (unlocked) def.icon else "🔒", tmpRect.right - 26f * dp, iconY, titlePaint)

            // Title & short description
            labelPaint.textAlign = Paint.Align.RIGHT
            labelPaint.textSize = 12.5f * dp
            labelPaint.color = if (unlocked) Color.WHITE else Color.argb(190, 226, 206, 176)
            canvas.drawText(def.titleAr, tmpRect.right - 50f * dp, tmpRect.top + rowH * 0.42f, labelPaint)
            labelPaint.textSize = 10f * dp
            labelPaint.color = if (unlocked) Color.argb(220, 198, 246, 212) else Color.argb(150, 220, 196, 166)
            canvas.drawText(def.descAr, tmpRect.right - 50f * dp, tmpRect.top + rowH * 0.78f, labelPaint)

            // Coin reward badge on left
            labelPaint.textAlign = Paint.Align.LEFT
            labelPaint.textSize = 11.5f * dp
            labelPaint.color = if (unlocked) Color.rgb(142, 244, 176) else Color.rgb(255, 208, 92)
            val badgeTxt = if (unlocked) "✓ +${def.coinReward}" else "+${def.coinReward} 🪙"
            canvas.drawText(badgeTxt, tmpRect.left + 12f * dp, tmpRect.centerY() + 4f * dp, labelPaint)

            y += rowH + rowGap
        }
        labelPaint.textAlign = prevAlign
        labelPaint.color = Color.argb(235, 255, 240, 215)
        titlePaint.color = prevTitleCol

        // Pagination row
        val pagY = top + ch - 96f * dp
        val pagW = 86f * dp
        rewardsPrevRect.set(left + 20f * dp, pagY, left + 20f * dp + pagW, pagY + 34f * dp)
        rewardsNextRect.set(left + cw - 20f * dp - pagW, pagY, left + cw - 20f * dp, pagY + 34f * dp)

        fillPaint.color = if (rewardsPage > 0) Color.argb(160, 74, 42, 16) else Color.argb(65, 30, 18, 10)
        canvas.drawRoundRect(rewardsPrevRect, 17f * dp, 17f * dp, fillPaint)
        fillPaint.color = if (rewardsPage < totalPages - 1) Color.argb(160, 74, 42, 16) else Color.argb(65, 30, 18, 10)
        canvas.drawRoundRect(rewardsNextRect, 17f * dp, 17f * dp, fillPaint)

        titlePaint.textSize = 12f * dp
        val pgy = rewardsPrevRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("◀ السابق", rewardsPrevRect.centerX(), pgy, titlePaint)
        canvas.drawText("التالي ▶", rewardsNextRect.centerX(), pgy, titlePaint)
        subPaint.textSize = 12f * dp
        subPaint.color = Color.argb(225, 255, 224, 178)
        canvas.drawText("${rewardsPage + 1} / $totalPages  (${rewardsSnap.unlockedIds.size}/${RewardsManager.ACHIEVEMENTS.size})", w * 0.5f, pgy, subPaint)

        // Close button
        val closeW = 176f * dp
        val closeH = 42f * dp
        rewardsCloseRect.set((w - closeW) * 0.5f, top + ch - 12f * dp - closeH, (w + closeW) * 0.5f, top + ch - 12f * dp)
        fillPaint.color = Color.rgb(210, 78, 28)
        canvas.drawRoundRect(rewardsCloseRect, 21f * dp, 21f * dp, fillPaint)
        titlePaint.textSize = 15.5f * dp
        val cly = rewardsCloseRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("CLOSE · إغلاق", rewardsCloseRect.centerX(), cly, titlePaint)
    }

    private fun drawGarageModal(canvas: Canvas, w: Float, h: Float, dp: Float) {
        fillPaint.color = Color.argb(198, 12, 16, 14)
        canvas.drawRect(0f, 0f, w, h, fillPaint)

        val cw = minOf(w - 22f * dp, 368f * dp)
        val ch = minOf(h - 32f * dp, 608f * dp)
        val left = (w - cw) * 0.5f
        val top = (h - ch) * 0.5f
        garageCardRect.set(left, top, left + cw, top + ch)

        fillPaint.color = Color.argb(244, 24, 30, 26)
        canvas.drawRoundRect(garageCardRect, 24f * dp, 24f * dp, fillPaint)
        strokePaint.color = Color.argb(200, 140, 232, 168)
        canvas.drawRoundRect(garageCardRect, 24f * dp, 24f * dp, strokePaint)

        var y = top + 34f * dp
        titlePaint.textSize = 20f * dp
        canvas.drawText("🔧 الكراج وتطوير ديفندر 110", w * 0.5f, y, titlePaint)

        y += 22f * dp
        subPaint.textSize = 12.5f * dp
        subPaint.color = Color.rgb(255, 214, 96)
        canvas.drawText("الرصيد: ${rewardsSnap.totalCoins} 🪙   ·   لوحة 2234-A-9", w * 0.5f, y, subPaint)

        val prevAlign = labelPaint.textAlign
        val prevLabelCol = labelPaint.color
        val prevTitleCol = titlePaint.color

        y += 14f * dp
        val rowH = minOf(52f * dp, (ch - 268f * dp) / 4f).coerceAtLeast(42f * dp)
        val rowGap = 6f * dp
        val types = UpgradeType.values()
        for (i in types.indices) {
            val type = types[i]
            val lv = garageSnap.levelFor(type)
            val maxed = lv >= GarageManager.MAX_LEVEL
            val cost = if (maxed) 0 else GarageManager.UPGRADE_COSTS[lv]
            val canAfford = !maxed && rewardsSnap.totalCoins >= cost

            val r = garageUpgradeRects[i]
            r.set(left + 14f * dp, y, left + cw - 14f * dp, y + rowH)
            fillPaint.color = if (maxed) Color.argb(150, 28, 72, 48) else Color.argb(135, 16, 20, 18)
            canvas.drawRoundRect(r, 12f * dp, 12f * dp, fillPaint)
            strokePaint.color = when {
                maxed -> Color.argb(190, 130, 236, 168)
                canAfford -> Color.argb(180, 255, 206, 98)
                else -> Color.argb(75, 200, 200, 195)
            }
            canvas.drawRoundRect(r, 12f * dp, 12f * dp, strokePaint)

            // Icon + title + desc on right
            titlePaint.textSize = 19f * dp
            titlePaint.color = Color.WHITE
            val iconY = r.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText(type.icon, r.right - 24f * dp, iconY, titlePaint)

            labelPaint.textAlign = Paint.Align.RIGHT
            labelPaint.textSize = 12f * dp
            labelPaint.color = Color.WHITE
            canvas.drawText("${type.labelAr} (Lv $lv/${GarageManager.MAX_LEVEL})", r.right - 44f * dp, r.top + 17f * dp, labelPaint)

            labelPaint.textSize = 10f * dp
            labelPaint.color = Color.argb(200, 210, 232, 218)
            canvas.drawText(type.descAr, r.right - 44f * dp, r.top + 31f * dp, labelPaint)

            // 5 progress pips under desc
            val pipW = 16f * dp
            val pipGap = 4f * dp
            val pipsRight = r.right - 44f * dp
            for (pIdx in 0 until GarageManager.MAX_LEVEL) {
                val pxRight = pipsRight - pIdx * (pipW + pipGap)
                tmpRect.set(pxRight - pipW, r.bottom - 9f * dp, pxRight, r.bottom - 5f * dp)
                fillPaint.color = if (pIdx < lv) Color.rgb(255, 198, 68) else Color.argb(95, 90, 100, 94)
                canvas.drawRoundRect(tmpRect, 2f * dp, 2f * dp, fillPaint)
            }

            // Left action price badge
            tmpRect.set(r.left + 8f * dp, r.top + 9f * dp, r.left + 82f * dp, r.bottom - 9f * dp)
            fillPaint.color = when {
                maxed -> Color.argb(175, 34, 118, 70)
                canAfford -> Color.argb(195, 206, 120, 24)
                else -> Color.argb(110, 48, 48, 46)
            }
            canvas.drawRoundRect(tmpRect, 9f * dp, 9f * dp, fillPaint)
            titlePaint.textSize = 11.5f * dp
            titlePaint.color = if (maxed || canAfford) Color.WHITE else Color.argb(150, 215, 210, 200)
            val bty = tmpRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText(if (maxed) "MAX ✓" else "$cost 🪙", tmpRect.centerX(), bty, titlePaint)

            y += rowH + rowGap
        }

        // Livery Paint section
        y += 12f * dp
        subPaint.textSize = 12f * dp
        subPaint.color = Color.argb(235, 190, 240, 208)
        canvas.drawText("🎨 طلاء الديفندر · DEFENDER LIVERIES", w * 0.5f, y, subPaint)

        y += 10f * dp
        val gridPad = 14f * dp
        val colGap = 8f * dp
        val colW = (cw - gridPad * 2f - colGap * 2f) / 3f
        val swH = minOf(56f * dp, (top + ch - 64f * dp - y - 8f * dp) * 0.5f).coerceAtLeast(44f * dp)
        val liveries = DefenderLivery.values()
        for (idx in liveries.indices) {
            val liv = liveries[idx]
            val colIdx = idx % 3
            val rowIdx = idx / 3
            val sl = left + gridPad + colIdx * (colW + colGap)
            val st = y + rowIdx * (swH + 8f * dp)
            val sr = garageLiveryRects[idx]
            sr.set(sl, st, sl + colW, st + swH)

            val equipped = garageSnap.activeLivery == liv
            val owned = garageSnap.isLiveryUnlocked(liv)
            fillPaint.color = if (equipped) Color.argb(165, 32, 82, 54) else Color.argb(125, 18, 22, 20)
            canvas.drawRoundRect(sr, 11f * dp, 11f * dp, fillPaint)
            strokePaint.color = when {
                equipped -> Color.rgb(122, 255, 174)
                owned -> Color.argb(170, 210, 232, 218)
                else -> Color.argb(100, 255, 206, 98)
            }
            canvas.drawRoundRect(sr, 11f * dp, 11f * dp, strokePaint)

            // Paint circle swatch
            fillPaint.color = liv.swatchArgb
            canvas.drawCircle(sr.centerX(), sr.top + 15f * dp, 8.5f * dp, fillPaint)
            strokePaint.color = Color.argb(170, 255, 255, 255)
            canvas.drawCircle(sr.centerX(), sr.top + 15f * dp, 8.5f * dp, strokePaint)

            subPaint.textSize = 9.5f * dp
            subPaint.color = Color.WHITE
            canvas.drawText(liv.labelAr, sr.centerX(), sr.top + 35f * dp, subPaint)

            subPaint.textSize = 9f * dp
            subPaint.color = when {
                equipped -> Color.rgb(142, 255, 182)
                owned -> Color.argb(210, 220, 235, 225)
                else -> Color.rgb(255, 212, 92)
            }
            val statusTxt = when {
                equipped -> "✓ مفعل"
                owned -> "اختيار"
                else -> "${liv.cost} 🪙"
            }
            canvas.drawText(statusTxt, sr.centerX(), sr.bottom - 6f * dp, subPaint)
        }

        labelPaint.textAlign = prevAlign
        labelPaint.color = prevLabelCol
        titlePaint.color = prevTitleCol

        val closeW = 176f * dp
        val closeH = 40f * dp
        garageCloseRect.set((w - closeW) * 0.5f, top + ch - 12f * dp - closeH, (w + closeW) * 0.5f, top + ch - 12f * dp)
        fillPaint.color = Color.rgb(210, 78, 28)
        canvas.drawRoundRect(garageCloseRect, 20f * dp, 20f * dp, fillPaint)
        titlePaint.textSize = 15f * dp
        val cly = garageCloseRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("CLOSE · إغلاق", garageCloseRect.centerX(), cly, titlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val x = event.x
            val y = event.y
            when (snap.state) {
                RaceState.TITLE -> {
                    if (showGarageModal) {
                        handleGarageModalTouch(x, y)
                        return true
                    }
                    if (showRewardsModal) {
                        handleRewardsModalTouch(x, y)
                        return true
                    }
                    if (showCredits) {
                        if (creditsEmailRect.contains(x, y)) {
                            try {
                                val intent = Intent(Intent.ACTION_SENDTO).apply {
                                    data = Uri.parse("mailto:elkaddirimourad@gmail.com")
                                    putExtra(Intent.EXTRA_SUBJECT, "GHAITH (غيث) — Desert Canyon Racing")
                                }
                                context.startActivity(intent)
                            } catch (_: Throwable) {
                            }
                            return true
                        }
                        if (creditsCloseRect.contains(x, y) || !creditsCardRect.contains(x, y)) {
                            showCredits = false
                            invalidate()
                        }
                        return true
                    }
                    if (rewardsBtnRect.contains(x, y)) {
                        showRewardsModal = true
                        invalidate()
                        return true
                    }
                    if (garageBtnRect.contains(x, y)) {
                        showGarageModal = true
                        invalidate()
                        return true
                    }
                    if (aboutBtnRect.contains(x, y)) {
                        showCredits = true
                        invalidate()
                        return true
                    }
                    if (modePillRect.contains(x, y)) {
                        onCycleRaceMode?.invoke()
                        return true
                    }
                    if (diffPillRect.contains(x, y)) {
                        onCycleDifficulty?.invoke()
                        return true
                    }
                    if (timePillRect.contains(x, y)) {
                        onCycleTimeOfDay?.invoke()
                        return true
                    }
                    if (weatherPillRect.contains(x, y)) {
                        onCycleWeather?.invoke()
                        return true
                    }
                    if (lapsPillRect.contains(x, y)) {
                        onCycleLaps?.invoke()
                        return true
                    }
                    if (trackPrevRect.contains(x, y)) {
                        onPrevTrack?.invoke()
                        return true
                    }
                    if (trackNextRect.contains(x, y)) {
                        onNextTrack?.invoke()
                        return true
                    }
                    if (titleSensBtnRect.contains(x, y)) {
                        val en = onToggleSensors?.invoke() ?: !sensorInfo.enabled
                        sensorInfo = sensorInfo.copy(enabled = en)
                        invalidate()
                        return true
                    }
                    if (primaryBtnRect.contains(x, y)) {
                        showRewardsModal = false
                        showCredits = false
                        showGarageModal = false
                        onStartRace?.invoke()
                        return true
                    }
                }
                RaceState.FINISHED -> {
                    if (showGarageModal) {
                        handleGarageModalTouch(x, y)
                        return true
                    }
                    if (showRewardsModal) {
                        handleRewardsModalTouch(x, y)
                        return true
                    }
                    if (primaryBtnRect.contains(x, y)) {
                        showRewardsModal = false
                        showCredits = false
                        showGarageModal = false
                        onStartRace?.invoke()
                        return true
                    }
                    if (finishRewardsBtnRect.contains(x, y)) {
                        showRewardsModal = true
                        invalidate()
                        return true
                    }
                    if (finishTitleBtnRect.contains(x, y)) {
                        onReturnToTitle?.invoke()
                        return true
                    }
                }
                RaceState.PAUSED -> {
                    if (primaryBtnRect.contains(x, y)) {
                        onTogglePause?.invoke()
                        return true
                    }
                    if (pauseTitleBtnRect.contains(x, y)) {
                        onReturnToTitle?.invoke()
                        return true
                    }
                }
                RaceState.RACING, RaceState.COUNTDOWN -> {
                    if (pauseBtnRect.contains(x, y)) {
                        onTogglePause?.invoke()
                        return true
                    }
                    if (muteBtnRect.contains(x, y)) {
                        isMuted = onToggleMute?.invoke() ?: isMuted
                        invalidate()
                        return true
                    }
                    if (sensBtnRect.contains(x, y)) {
                        val en = onToggleSensors?.invoke() ?: !sensorInfo.enabled
                        sensorInfo = sensorInfo.copy(enabled = en)
                        invalidate()
                        return true
                    }
                    if (sensorInfo.enabled && calBtnRect.contains(x, y)) {
                        onCalibrateSensors?.invoke()
                        return true
                    }
                    if (sensorInfo.enabled && invertBtnRect.contains(x, y)) {
                        val inv = onInvertSensorSteer?.invoke() ?: !sensorInfo.invertSteer
                        sensorInfo = sensorInfo.copy(invertSteer = inv)
                        invalidate()
                        return true
                    }
                    if (camBtnRect.contains(x, y)) {
                        currentCamMode = onCycleCamera?.invoke() ?: currentCamMode.next()
                        camBannerUntilMs = System.currentTimeMillis() + 1500L
                        invalidate()
                        return true
                    }
                    if (speedBoxRect.contains(x, y)) {
                        val kmh = onToggleSpeedUnit?.invoke() ?: !garageSnap.useKmh
                        garageSnap = garageSnap.copy(useKmh = kmh)
                        invalidate()
                        return true
                    }
                    if (steerModeToggleRect.contains(x, y)) {
                        useSteeringWheel = !useSteeringWheel
                        wheelPointerId = -1
                        wheelAngleRad = 0f
                        if (activeSteer != 0f) {
                            activeSteer = 0f
                            onSteerChanged?.invoke(0f)
                        }
                        invalidate()
                        return true
                    }
                }
            }
        }

        if (snap.state == RaceState.RACING) {
            var newSteer = if (useSteeringWheel) activeSteer else 0f
            var newBoost = false
            var newBrake = false
            var newDrift = false
            val actionIdx = event.actionIndex
            val actionPtrId = event.getPointerId(actionIdx)

            // Handle dedicated wheel grab/release cleanly for simultaneous wheel + nitro/brake/drift
            if (useSteeringWheel) {
                when (action) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                        if (wheelPointerId == -1) {
                            val gx = event.getX(actionIdx)
                            val gy = event.getY(actionIdx)
                            if (!boostBtnRect.contains(gx, gy) && !brakeBtnRect.contains(gx, gy) &&
                                !driftBtnRect.contains(gx, gy) && !steerModeToggleRect.contains(gx, gy)
                            ) {
                                val dist = hypot(gx - wheelCx, gy - wheelCy)
                                if (dist <= wheelRadius * 1.48f) {
                                    wheelPointerId = actionPtrId
                                    wheelLastTouchAngle = atan2(gy - wheelCy, gx - wheelCx)
                                }
                            }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        wheelPointerId = -1
                        newSteer = 0f
                    }
                    MotionEvent.ACTION_POINTER_UP -> {
                        if (actionPtrId == wheelPointerId) {
                            wheelPointerId = -1
                            newSteer = 0f
                        }
                    }
                }
            }

            val count = event.pointerCount
            for (i in 0 until count) {
                val isReleased = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL ||
                    (action == MotionEvent.ACTION_POINTER_UP && i == actionIdx))
                if (isReleased) continue
                val ptrId = event.getPointerId(i)
                val px = event.getX(i)
                val py = event.getY(i)

                if (useSteeringWheel && ptrId == wheelPointerId) {
                    val dx = px - wheelCx
                    val dy = py - wheelCy
                    val dist = hypot(dx, dy)
                    if (dist >= wheelRadius * 0.22f) {
                        val curAngle = atan2(dy, dx)
                        val delta = MathUtil.wrapAngle(curAngle - wheelLastTouchAngle)
                        wheelAngleRad = (wheelAngleRad + delta).coerceIn(-maxWheelRad, maxWheelRad)
                        wheelLastTouchAngle = curAngle
                    } else {
                        // Smooth horizontal fallback right over the center horn boss (prevents 180° flip!)
                        wheelAngleRad = ((dx / (wheelRadius * 0.85f)).coerceIn(-1f, 1f)) * maxWheelRad
                    }
                    val rawSteer = (wheelAngleRad / maxWheelRad).coerceIn(-1f, 1f)
                    newSteer = if (abs(rawSteer) < 0.03f) 0f else rawSteer
                } else if (driftBtnRect.contains(px, py)) {
                    newDrift = true
                } else if (boostBtnRect.contains(px, py)) {
                    newBoost = true
                } else if (brakeBtnRect.contains(px, py)) {
                    newBrake = true
                } else if (!useSteeringWheel) {
                    if (leftSteerRect.contains(px, py) || px < width * 0.28f) {
                        newSteer = -1f
                    } else if (rightSteerRect.contains(px, py) || (px >= width * 0.28f && px < width * 0.56f)) {
                        newSteer = 1f
                    }
                }
            }

            if (newSteer != activeSteer) {
                activeSteer = newSteer
                onSteerChanged?.invoke(newSteer)
            }
            if (newDrift != activeDrift) {
                activeDrift = newDrift
                onDriftChanged?.invoke(newDrift)
            }
            if (newBoost != activeBoost) {
                activeBoost = newBoost
                onBoostChanged?.invoke(newBoost)
            }
            if (newBrake != activeBrake) {
                activeBrake = newBrake
                onBrakeChanged?.invoke(newBrake)
            }
            invalidate()
            return true
        }
        return true
    }

    private fun handleGarageModalTouch(x: Float, y: Float) {
        val types = UpgradeType.values()
        for (i in types.indices) {
            if (garageUpgradeRects[i].contains(x, y)) {
                onUpgrade?.invoke(types[i])
                invalidate()
                return
            }
        }
        val liveries = DefenderLivery.values()
        for (i in liveries.indices) {
            if (garageLiveryRects[i].contains(x, y)) {
                onSelectLivery?.invoke(liveries[i])
                invalidate()
                return
            }
        }
        if (garageCloseRect.contains(x, y) || !garageCardRect.contains(x, y)) {
            showGarageModal = false
            invalidate()
        }
    }

    private fun handleRewardsModalTouch(x: Float, y: Float) {
        val totalPages = (RewardsManager.ACHIEVEMENTS.size + 5) / 6
        when {
            rewardsPrevRect.contains(x, y) && rewardsPage > 0 -> {
                rewardsPage--
                invalidate()
            }
            rewardsNextRect.contains(x, y) && rewardsPage < totalPages - 1 -> {
                rewardsPage++
                invalidate()
            }
            rewardsCloseRect.contains(x, y) || !rewardsCardRect.contains(x, y) -> {
                showRewardsModal = false
                invalidate()
            }
        }
    }

    private fun compassCardinal(deg: Int): String = when (((deg % 360) + 360) % 360) {
        in 23..67 -> "NE"
        in 68..112 -> "E"
        in 113..157 -> "SE"
        in 158..202 -> "S"
        in 203..247 -> "SW"
        in 248..292 -> "W"
        in 293..337 -> "NW"
        else -> "N"
    }

    private fun formatTime(sec: Float): String {
        if (sec <= 0f) return "0:00.0"
        val mins = (sec / 60f).toInt()
        val rem = sec - mins * 60f
        return String.format(Locale.US, "%d:%04.1f", mins, rem)
    }
}
