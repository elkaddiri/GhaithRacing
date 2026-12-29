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
import com.elkaddiri.rgaith.game.HudSnapshot
import com.elkaddiri.rgaith.game.RaceState
import com.elkaddiri.rgaith.gl.CameraMode
import com.elkaddiri.rgaith.math.MathUtil
import com.elkaddiri.rgaith.sensors.SensorHudInfo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Clean desert racing HUD matching the iconic reference screenshots:
 *  - Bottom-left bold ordinal rank ("3rd", "4th", "6th")
 *  - Bottom-right crisp speedometer ("108 mph")
 *  - Top lap counter, nitro bar, live tilt sensor arc, compass readout, SENS toggle, CAL & CAM buttons
 *  - Responsive multi-touch steering + nitro/brake buttons (always available as override)
 *  - Title screen with live hardware sensor summary, countdown, pause & finish overlays
 */
class HudOverlayView(context: Context) : View(context) {

    var onStartRace: (() -> Unit)? = null
    var onTogglePause: (() -> Unit)? = null
    var onToggleMute: (() -> Boolean)? = null
    var onToggleSensors: (() -> Boolean)? = null
    var onCalibrateSensors: (() -> Unit)? = null
    var onCycleCamera: (() -> CameraMode)? = null
    var onPrevTrack: (() -> Unit)? = null
    var onNextTrack: (() -> Unit)? = null
    var onSteerChanged: ((Float) -> Unit)? = null
    var onBoostChanged: ((Boolean) -> Unit)? = null
    var onBrakeChanged: ((Boolean) -> Unit)? = null

    private var snap = HudSnapshot(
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

    private val primaryBtnRect = RectF()
    private val pauseBtnRect = RectF()
    private val muteBtnRect = RectF()
    private val sensBtnRect = RectF()
    private val calBtnRect = RectF()
    private val camBtnRect = RectF()
    private val titleSensBtnRect = RectF()
    private val aboutBtnRect = RectF()
    private val creditsCardRect = RectF()
    private val creditsCloseRect = RectF()
    private val creditsEmailRect = RectF()
    private val trackBarRect = RectF()
    private val trackPrevRect = RectF()
    private val trackNextRect = RectF()
    private val steerModeToggleRect = RectF()
    private val leftSteerRect = RectF()
    private val rightSteerRect = RectF()
    private val boostBtnRect = RectF()
    private val brakeBtnRect = RectF()
    private val wheelArcRect = RectF()
    private val tmpRect = RectF()

    private var showCredits = false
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

    fun updateSnapshot(newSnap: HudSnapshot, newSensors: SensorHudInfo = sensorInfo) {
        snap = newSnap
        sensorInfo = newSensors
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

        // Smooth self-centering spring return for the steering wheel when released
        if (snap.state != RaceState.RACING) {
            if (wheelPointerId != -1 || abs(activeSteer) > 0f) {
                wheelPointerId = -1
                wheelAngleRad = 0f
                if (activeSteer != 0f) {
                    activeSteer = 0f
                    onSteerChanged?.invoke(0f)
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

        wheelRadius = 64f * dp
        wheelCx = 86f * dp
        wheelCy = h - 158f * dp
        steerModeToggleRect.set(16f * dp, h - 262f * dp, 92f * dp, h - 234f * dp)

        leftSteerRect.set(14 * dp, h - 216 * dp, 82 * dp, h - 108 * dp)
        rightSteerRect.set(92 * dp, h - 216 * dp, 160 * dp, h - 108 * dp)
        boostBtnRect.set(w - 116 * dp, h - 218 * dp, w - 16 * dp, h - 116 * dp)
        brakeBtnRect.set(w - 196 * dp, h - 192 * dp, w - 126 * dp, h - 122 * dp)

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
                drawModal(
                    canvas, w, h, dp,
                    "${MathUtil.ordinal(snap.rank)} PLACE",
                    "RACE AGAIN",
                    "Time: ${formatTime(snap.raceTimeSec)}"
                )
            }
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
        canvas.drawText("com.elkaddiri.rgaith · v1.0.5", w * 0.5f, h * 0.970f, subPaint)
        subPaint.color = Color.argb(235, 255, 224, 178)

        // Interactive Track Biome Selector Bar right above RACE button!
        val tbW = minOf(w - 44f * dp, 290f * dp)
        val tbH = 48f * dp
        trackBarRect.set((w - tbW) * 0.5f, h * 0.655f, (w + tbW) * 0.5f, h * 0.655f + tbH)
        trackPrevRect.set(trackBarRect.left, trackBarRect.top, trackBarRect.left + 58f * dp, trackBarRect.bottom)
        trackNextRect.set(trackBarRect.right - 58f * dp, trackBarRect.top, trackBarRect.right, trackBarRect.bottom)

        fillPaint.color = Color.argb(145, 26, 13, 8)
        canvas.drawRoundRect(trackBarRect, 24f * dp, 24f * dp, fillPaint)
        strokePaint.color = Color.argb(175, 255, 214, 148)
        canvas.drawRoundRect(trackBarRect, 24f * dp, 24f * dp, strokePaint)

        titlePaint.textSize = 20f * dp
        val arrowY = trackBarRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
        canvas.drawText("◀", trackPrevRect.centerX(), arrowY, titlePaint)
        canvas.drawText("▶", trackNextRect.centerX(), arrowY, titlePaint)

        val curTrack = snap.trackType
        titlePaint.textSize = 15.5f * dp
        canvas.drawText("${curTrack.labelAr} · ${curTrack.labelEn}", w * 0.5f, trackBarRect.top + 22f * dp, titlePaint)

        // Compact 5-dot biome index indicator
        val dotGap = 12f * dp
        val startDotX = w * 0.5f - (4 * dotGap) * 0.5f
        for (i in 0 until 5) {
            fillPaint.color = if (i == curTrack.ordinal) Color.rgb(255, 198, 92) else Color.argb(110, 255, 232, 196)
            canvas.drawCircle(startDotX + i * dotGap, trackBarRect.bottom - 11f * dp, if (i == curTrack.ordinal) 3.8f * dp else 2.5f * dp, fillPaint)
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

        if (showCredits) {
            drawCreditsModal(canvas, w, h, dp)
        }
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
        // Bottom-left rank (bold ordinal + subtle total racer count, e.g. 7th /12)
        rankPaint.textSize = 44f * dp
        val rankStr = MathUtil.ordinal(snap.rank)
        canvas.drawText(rankStr, 22f * dp, h - 32f * dp, rankPaint)
        val rankW = rankPaint.measureText(rankStr)
        labelPaint.textSize = 17f * dp
        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("/${snap.totalCars}", 26f * dp + rankW, h - 34f * dp, labelPaint)

        // Bottom-right speed readout
        speedPaint.textSize = 22f * dp
        canvas.drawText("${snap.speedMph} mph", w - 22f * dp, h - 34f * dp, speedPaint)

        // Top-left lap & time pill
        labelPaint.textSize = 15f * dp
        labelPaint.textAlign = Paint.Align.LEFT
        tmpRect.set(16f * dp, 24f * dp, 168f * dp, 66f * dp)
        fillPaint.color = Color.argb(105, 25, 12, 6)
        canvas.drawRoundRect(tmpRect, 14f * dp, 14f * dp, fillPaint)
        canvas.drawText("LAP ${snap.lap}/${snap.totalLaps}", 28f * dp, 50f * dp, labelPaint)
        labelPaint.textSize = 12f * dp
        canvas.drawText(formatTime(snap.raceTimeSec), 104f * dp, 50f * dp, labelPaint)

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

        // When hardware sensors are ON: show CAL zero button, compass azimuth, and live tilt bar!
        if (sensorInfo.enabled) {
            fillPaint.color = Color.argb(115, 25, 12, 6)
            canvas.drawRoundRect(calBtnRect, 10f * dp, 10f * dp, fillPaint)
            titlePaint.textSize = 11f * dp
            val cy = calBtnRect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            canvas.drawText("CAL ⌖", calBtnRect.centerX(), cy, titlePaint)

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

            // Live compass + active boost trigger badge
            subPaint.textSize = 10.5f * dp
            val extra = buildString {
                if (sensorInfo.hasMagnet || sensorInfo.hasRotation) {
                    append("${compassCardinal(sensorInfo.compassDeg)} ${sensorInfo.compassDeg}°")
                }
                if (sensorInfo.shakeBoostActive) append("  ⚡SHAKE")
                if (sensorInfo.proxBoostActive) append("  ✋PROX")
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
                canvas, boostBtnRect, "NITRO", activeBoost,
                if (snap.isBoosting) Color.argb(175, 255, 118, 28) else Color.argb(95, 230, 88, 30), dp,
                textSizeSp = 15f
            )
            drawTouchButton(canvas, brakeBtnRect, "BRK", activeBrake, Color.argb(75, 180, 45, 35), dp, textSizeSp = 13f)
        }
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

        subPaint.textSize = 11.5f * dp
        subPaint.color = Color.argb(200, 255, 224, 178)
        canvas.drawText("من تطوير مراد الكديري · لفائدة غيث", w * 0.5f, h * 0.68f, subPaint)
        subPaint.color = Color.argb(235, 255, 224, 178)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val x = event.x
            val y = event.y
            when (snap.state) {
                RaceState.TITLE -> {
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
                    if (aboutBtnRect.contains(x, y)) {
                        showCredits = true
                        invalidate()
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
                        onStartRace?.invoke()
                        return true
                    }
                }
                RaceState.FINISHED -> {
                    if (primaryBtnRect.contains(x, y)) {
                        onStartRace?.invoke()
                        return true
                    }
                }
                RaceState.PAUSED -> {
                    if (primaryBtnRect.contains(x, y)) {
                        onTogglePause?.invoke()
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
                    if (camBtnRect.contains(x, y)) {
                        currentCamMode = onCycleCamera?.invoke() ?: currentCamMode.next()
                        camBannerUntilMs = System.currentTimeMillis() + 1500L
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
            val actionIdx = event.actionIndex
            val actionPtrId = event.getPointerId(actionIdx)

            // Handle dedicated wheel grab/release cleanly for simultaneous wheel + nitro/brake
            if (useSteeringWheel) {
                when (action) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                        if (wheelPointerId == -1) {
                            val gx = event.getX(actionIdx)
                            val gy = event.getY(actionIdx)
                            if (!boostBtnRect.contains(gx, gy) && !brakeBtnRect.contains(gx, gy) &&
                                !steerModeToggleRect.contains(gx, gy)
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
