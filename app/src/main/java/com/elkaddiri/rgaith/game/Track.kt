package com.elkaddiri.rgaith.game

import com.elkaddiri.rgaith.math.MathUtil
import com.elkaddiri.rgaith.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class TrackType(
    val id: String,
    val labelAr: String,
    val labelEn: String,
    val halfWidthBase: Float,
    val fogDensity: Float,
    val baseFogBoost: Float,
    val sunElevBase: Float,
    val snowCap: Float,           // 0 = none, 1 = strong alpine snow caps on high rock
    val roadColCenter: FloatArray,
    val roadColEdge: FloatArray,
    val cliffColLow: FloatArray,
    val cliffColHigh: FloatArray,
    val rockTintLow: FloatArray,
    val rockTintHigh: FloatArray,
    val skyHorizon: FloatArray,
    val skyMid: FloatArray,
    val skyZenith: FloatArray,
    val fogColor: FloatArray,
    val fogSunColor: FloatArray,
    val waterTint: FloatArray,
    val dustColor: FloatArray,
    val ledgeDustColor: FloatArray,
    val sunColor: FloatArray = floatArrayOf(1.0f, 0.96f, 0.88f),
    val isOpenWorld: Boolean = false,
    val offTrackMargin: Float = 5.5f,
    val grassAmount: Float = 0.0f,
    val sandRipple: Float = 0.0f
) {
    CANYON(
        id = "canyon",
        labelAr = "كانيون",
        labelEn = "CANYON",
        halfWidthBase = 11.8f,
        fogDensity = 0.0014f,
        baseFogBoost = 0.03f,
        sunElevBase = 0.38f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.84f, 0.58f, 0.38f, 0.0f),
        roadColEdge = floatArrayOf(0.74f, 0.44f, 0.25f, 0.14f),
        cliffColLow = floatArrayOf(0.68f, 0.34f, 0.20f, 0.92f),
        cliffColHigh = floatArrayOf(0.62f, 0.27f, 0.15f, 1.0f),
        rockTintLow = floatArrayOf(0.66f, 0.32f, 0.18f),
        rockTintHigh = floatArrayOf(0.94f, 0.68f, 0.44f),
        skyHorizon = floatArrayOf(0.92f, 0.78f, 0.62f),
        skyMid = floatArrayOf(0.42f, 0.64f, 0.88f),
        skyZenith = floatArrayOf(0.10f, 0.30f, 0.68f),
        fogColor = floatArrayOf(0.74f, 0.72f, 0.68f),
        fogSunColor = floatArrayOf(1.05f, 0.90f, 0.68f),
        waterTint = floatArrayOf(0.06f, 0.26f, 0.26f),
        dustColor = floatArrayOf(0.78f, 0.54f, 0.34f),
        ledgeDustColor = floatArrayOf(0.76f, 0.48f, 0.28f),
        sunColor = floatArrayOf(1.0f, 0.93f, 0.80f),
        isOpenWorld = false,
        offTrackMargin = 6.5f,
        grassAmount = 0.05f,
        sandRipple = 0.45f
    ),
    MOUNTAINS(
        id = "mountains",
        labelAr = "جبال الأطلس",
        labelEn = "MOUNTAINS",
        halfWidthBase = 10.6f,
        fogDensity = 0.0011f,
        baseFogBoost = 0.02f,
        sunElevBase = 0.44f,
        snowCap = 1.0f,
        roadColCenter = floatArrayOf(0.58f, 0.56f, 0.52f, 0.0f),
        roadColEdge = floatArrayOf(0.38f, 0.44f, 0.30f, 0.18f),
        cliffColLow = floatArrayOf(0.40f, 0.44f, 0.48f, 0.92f),
        cliffColHigh = floatArrayOf(0.66f, 0.70f, 0.76f, 1.0f),
        rockTintLow = floatArrayOf(0.42f, 0.46f, 0.52f),
        rockTintHigh = floatArrayOf(0.80f, 0.84f, 0.90f),
        skyHorizon = floatArrayOf(0.76f, 0.86f, 0.98f),
        skyMid = floatArrayOf(0.34f, 0.58f, 0.90f),
        skyZenith = floatArrayOf(0.08f, 0.24f, 0.62f),
        fogColor = floatArrayOf(0.66f, 0.78f, 0.92f),
        fogSunColor = floatArrayOf(1.02f, 0.98f, 0.92f),
        waterTint = floatArrayOf(0.05f, 0.24f, 0.36f),
        dustColor = floatArrayOf(0.70f, 0.68f, 0.64f),
        ledgeDustColor = floatArrayOf(0.92f, 0.95f, 0.99f),
        sunColor = floatArrayOf(1.0f, 0.98f, 0.95f),
        isOpenWorld = false,
        offTrackMargin = 6.5f,
        grassAmount = 0.35f,
        sandRipple = 0.0f
    ),
    DESERT(
        id = "desert",
        labelAr = "الصحراء",
        labelEn = "DESERT",
        halfWidthBase = 15.8f,
        fogDensity = 0.0015f,
        baseFogBoost = 0.04f,
        sunElevBase = 0.42f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.92f, 0.74f, 0.46f, 0.0f),
        roadColEdge = floatArrayOf(0.88f, 0.64f, 0.34f, 0.08f),
        cliffColLow = floatArrayOf(0.90f, 0.64f, 0.32f, 0.55f),
        cliffColHigh = floatArrayOf(0.84f, 0.56f, 0.26f, 0.68f),
        rockTintLow = floatArrayOf(0.86f, 0.58f, 0.30f),
        rockTintHigh = floatArrayOf(0.98f, 0.78f, 0.48f),
        skyHorizon = floatArrayOf(0.90f, 0.84f, 0.72f),
        skyMid = floatArrayOf(0.38f, 0.64f, 0.92f),
        skyZenith = floatArrayOf(0.10f, 0.32f, 0.72f),
        fogColor = floatArrayOf(0.82f, 0.78f, 0.70f),
        fogSunColor = floatArrayOf(1.08f, 0.94f, 0.72f),
        waterTint = floatArrayOf(0.06f, 0.32f, 0.30f),
        dustColor = floatArrayOf(0.88f, 0.70f, 0.42f),
        ledgeDustColor = floatArrayOf(0.92f, 0.72f, 0.42f),
        sunColor = floatArrayOf(1.0f, 0.95f, 0.82f),
        isOpenWorld = true,
        offTrackMargin = 580f,
        grassAmount = 0.0f,
        sandRipple = 1.0f
    ),
    OFFROAD(
        id = "offroad",
        labelAr = "طرق وعرة",
        labelEn = "OFF-ROAD",
        halfWidthBase = 9.8f,
        fogDensity = 0.0012f,
        baseFogBoost = 0.02f,
        sunElevBase = 0.42f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.50f, 0.36f, 0.24f, 0.0f),
        roadColEdge = floatArrayOf(0.32f, 0.44f, 0.18f, 0.18f),
        cliffColLow = floatArrayOf(0.24f, 0.42f, 0.18f, 0.76f),
        cliffColHigh = floatArrayOf(0.34f, 0.36f, 0.24f, 0.92f),
        rockTintLow = floatArrayOf(0.30f, 0.40f, 0.22f),
        rockTintHigh = floatArrayOf(0.58f, 0.54f, 0.38f),
        skyHorizon = floatArrayOf(0.76f, 0.86f, 0.84f),
        skyMid = floatArrayOf(0.36f, 0.62f, 0.82f),
        skyZenith = floatArrayOf(0.10f, 0.28f, 0.58f),
        fogColor = floatArrayOf(0.62f, 0.74f, 0.68f),
        fogSunColor = floatArrayOf(1.00f, 0.96f, 0.84f),
        waterTint = floatArrayOf(0.10f, 0.22f, 0.16f),
        dustColor = floatArrayOf(0.52f, 0.38f, 0.24f),
        ledgeDustColor = floatArrayOf(0.26f, 0.44f, 0.16f),
        sunColor = floatArrayOf(1.0f, 0.97f, 0.90f),
        isOpenWorld = false,
        offTrackMargin = 20f,
        grassAmount = 0.78f,
        sandRipple = 0.0f
    ),
    COASTAL(
        id = "coastal",
        labelAr = "الساحل",
        labelEn = "COASTAL",
        halfWidthBase = 12.2f,
        fogDensity = 0.0010f,
        baseFogBoost = 0.01f,
        sunElevBase = 0.44f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.86f, 0.78f, 0.60f, 0.0f),
        roadColEdge = floatArrayOf(0.72f, 0.62f, 0.44f, 0.12f),
        cliffColLow = floatArrayOf(0.58f, 0.50f, 0.38f, 0.88f),
        cliffColHigh = floatArrayOf(0.48f, 0.40f, 0.30f, 1.0f),
        rockTintLow = floatArrayOf(0.64f, 0.56f, 0.44f),
        rockTintHigh = floatArrayOf(0.90f, 0.84f, 0.70f),
        skyHorizon = floatArrayOf(0.78f, 0.88f, 0.98f),
        skyMid = floatArrayOf(0.32f, 0.62f, 0.94f),
        skyZenith = floatArrayOf(0.06f, 0.28f, 0.72f),
        fogColor = floatArrayOf(0.68f, 0.80f, 0.92f),
        fogSunColor = floatArrayOf(1.04f, 0.98f, 0.88f),
        waterTint = floatArrayOf(0.02f, 0.28f, 0.42f),
        dustColor = floatArrayOf(0.82f, 0.74f, 0.58f),
        ledgeDustColor = floatArrayOf(0.32f, 0.48f, 0.20f),
        sunColor = floatArrayOf(1.0f, 0.98f, 0.94f),
        isOpenWorld = false,
        offTrackMargin = 24f,
        grassAmount = 0.32f,
        sandRipple = 0.55f
    ),
    SAVANNA(
        id = "savanna",
        labelAr = "البراري المفتوحة",
        labelEn = "WILDERNESS",
        halfWidthBase = 17.8f,
        fogDensity = 0.0011f,
        baseFogBoost = 0.02f,
        sunElevBase = 0.44f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.74f, 0.56f, 0.34f, 0.0f),
        roadColEdge = floatArrayOf(0.42f, 0.52f, 0.20f, 0.12f),
        cliffColLow = floatArrayOf(0.36f, 0.50f, 0.18f, 0.42f),
        cliffColHigh = floatArrayOf(0.56f, 0.56f, 0.22f, 0.52f),
        rockTintLow = floatArrayOf(0.42f, 0.50f, 0.20f),
        rockTintHigh = floatArrayOf(0.74f, 0.68f, 0.32f),
        skyHorizon = floatArrayOf(0.84f, 0.88f, 0.90f),
        skyMid = floatArrayOf(0.36f, 0.64f, 0.92f),
        skyZenith = floatArrayOf(0.08f, 0.30f, 0.70f),
        fogColor = floatArrayOf(0.74f, 0.80f, 0.80f),
        fogSunColor = floatArrayOf(1.04f, 0.98f, 0.84f),
        waterTint = floatArrayOf(0.06f, 0.28f, 0.22f),
        dustColor = floatArrayOf(0.74f, 0.58f, 0.34f),
        ledgeDustColor = floatArrayOf(0.38f, 0.54f, 0.18f),
        sunColor = floatArrayOf(1.0f, 0.96f, 0.86f),
        isOpenWorld = true,
        offTrackMargin = 620f,
        grassAmount = 0.88f,
        sandRipple = 0.10f
    ),
    OPEN_ERG(
        id = "open_erg",
        labelAr = "الصحراء الكبرى",
        labelEn = "OPEN ERG",
        halfWidthBase = 19.6f,
        fogDensity = 0.0014f,
        baseFogBoost = 0.03f,
        sunElevBase = 0.38f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.95f, 0.72f, 0.40f, 0.0f),
        roadColEdge = floatArrayOf(0.90f, 0.62f, 0.30f, 0.06f),
        cliffColLow = floatArrayOf(0.92f, 0.62f, 0.28f, 0.34f),
        cliffColHigh = floatArrayOf(0.86f, 0.52f, 0.22f, 0.44f),
        rockTintLow = floatArrayOf(0.88f, 0.58f, 0.26f),
        rockTintHigh = floatArrayOf(1.00f, 0.76f, 0.42f),
        skyHorizon = floatArrayOf(0.94f, 0.80f, 0.64f),
        skyMid = floatArrayOf(0.38f, 0.62f, 0.90f),
        skyZenith = floatArrayOf(0.08f, 0.28f, 0.68f),
        fogColor = floatArrayOf(0.84f, 0.76f, 0.64f),
        fogSunColor = floatArrayOf(1.10f, 0.92f, 0.66f),
        waterTint = floatArrayOf(0.06f, 0.28f, 0.26f),
        dustColor = floatArrayOf(0.90f, 0.68f, 0.36f),
        ledgeDustColor = floatArrayOf(0.92f, 0.66f, 0.32f),
        sunColor = floatArrayOf(1.0f, 0.93f, 0.78f),
        isOpenWorld = true,
        offTrackMargin = 620f,
        grassAmount = 0.0f,
        sandRipple = 1.0f
    ),
    OASIS_VALLEY(
        id = "oasis",
        labelAr = "وادي الواحة",
        labelEn = "OASIS",
        halfWidthBase = 13.4f,
        fogDensity = 0.0011f,
        baseFogBoost = 0.02f,
        sunElevBase = 0.44f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.86f, 0.72f, 0.48f, 0.0f),
        roadColEdge = floatArrayOf(0.30f, 0.54f, 0.20f, 0.14f),
        cliffColLow = floatArrayOf(0.22f, 0.48f, 0.18f, 0.52f),
        cliffColHigh = floatArrayOf(0.72f, 0.50f, 0.28f, 0.82f),
        rockTintLow = floatArrayOf(0.28f, 0.50f, 0.22f),
        rockTintHigh = floatArrayOf(0.86f, 0.68f, 0.42f),
        skyHorizon = floatArrayOf(0.80f, 0.88f, 0.92f),
        skyMid = floatArrayOf(0.32f, 0.64f, 0.92f),
        skyZenith = floatArrayOf(0.06f, 0.28f, 0.68f),
        fogColor = floatArrayOf(0.70f, 0.80f, 0.82f),
        fogSunColor = floatArrayOf(1.04f, 0.98f, 0.84f),
        waterTint = floatArrayOf(0.03f, 0.34f, 0.36f),
        dustColor = floatArrayOf(0.82f, 0.70f, 0.46f),
        ledgeDustColor = floatArrayOf(0.24f, 0.50f, 0.16f),
        sunColor = floatArrayOf(1.0f, 0.96f, 0.88f),
        isOpenWorld = true,
        offTrackMargin = 540f,
        grassAmount = 0.68f,
        sandRipple = 0.35f
    ),
    FOREST(
        id = "forest",
        labelAr = "الغابة الكثيفة",
        labelEn = "FOREST",
        halfWidthBase = 10.8f,
        fogDensity = 0.0013f,
        baseFogBoost = 0.02f,
        sunElevBase = 0.44f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.46f, 0.34f, 0.22f, 0.0f),
        roadColEdge = floatArrayOf(0.18f, 0.40f, 0.14f, 0.16f),
        cliffColLow = floatArrayOf(0.14f, 0.38f, 0.14f, 0.72f),
        cliffColHigh = floatArrayOf(0.22f, 0.36f, 0.18f, 0.88f),
        rockTintLow = floatArrayOf(0.22f, 0.42f, 0.18f),
        rockTintHigh = floatArrayOf(0.44f, 0.52f, 0.30f),
        skyHorizon = floatArrayOf(0.72f, 0.86f, 0.86f),
        skyMid = floatArrayOf(0.32f, 0.60f, 0.78f),
        skyZenith = floatArrayOf(0.08f, 0.26f, 0.54f),
        fogColor = floatArrayOf(0.58f, 0.74f, 0.68f),
        fogSunColor = floatArrayOf(0.98f, 0.98f, 0.86f),
        waterTint = floatArrayOf(0.04f, 0.24f, 0.22f),
        dustColor = floatArrayOf(0.48f, 0.38f, 0.26f),
        ledgeDustColor = floatArrayOf(0.16f, 0.40f, 0.12f),
        sunColor = floatArrayOf(0.96f, 0.99f, 0.92f),
        isOpenWorld = false,
        offTrackMargin = 18f,
        grassAmount = 0.95f,
        sandRipple = 0.0f
    ),
    VOLCANIC(
        id = "volcanic",
        labelAr = "الأرض البركانية",
        labelEn = "VOLCANIC",
        halfWidthBase = 12.6f,
        fogDensity = 0.0018f,
        baseFogBoost = 0.06f,
        sunElevBase = 0.28f,
        snowCap = 0f,
        roadColCenter = floatArrayOf(0.28f, 0.25f, 0.23f, 0.0f),
        roadColEdge = floatArrayOf(0.44f, 0.22f, 0.14f, 0.18f),
        cliffColLow = floatArrayOf(0.18f, 0.15f, 0.14f, 0.95f),
        cliffColHigh = floatArrayOf(0.34f, 0.17f, 0.12f, 1.0f),
        rockTintLow = floatArrayOf(0.20f, 0.17f, 0.16f),
        rockTintHigh = floatArrayOf(0.68f, 0.28f, 0.14f),
        skyHorizon = floatArrayOf(0.98f, 0.46f, 0.22f),
        skyMid = floatArrayOf(0.44f, 0.24f, 0.26f),
        skyZenith = floatArrayOf(0.08f, 0.09f, 0.18f),
        fogColor = floatArrayOf(0.48f, 0.26f, 0.18f),
        fogSunColor = floatArrayOf(1.22f, 0.62f, 0.28f),
        waterTint = floatArrayOf(0.68f, 0.18f, 0.04f),
        dustColor = floatArrayOf(0.34f, 0.28f, 0.24f),
        ledgeDustColor = floatArrayOf(0.78f, 0.26f, 0.08f),
        sunColor = floatArrayOf(1.0f, 0.72f, 0.48f),
        isOpenWorld = false,
        offTrackMargin = 6.5f,
        grassAmount = 0.0f,
        sandRipple = 0.18f
    );

    fun next(): TrackType {
        val vals = values()
        return vals[(ordinal + 1) % vals.size]
    }

    fun prev(): TrackType {
        val vals = values()
        return vals[(ordinal - 1 + vals.size) % vals.size]
    }
}

data class TrackSample(
    val s: Float,
    val center: Vec3,
    val forward: Vec3,
    val right: Vec3,
    val up: Vec3,
    val yaw: Float,
    val halfWidth: Float,
    val waterDepth: Float,
    val fogFactor: Float
)

/**
 * Closed-loop procedural 3D circuit supporting 10 rich open-world & rally biomes.
 */
class DesertTrack(val type: TrackType = TrackType.CANYON, val segmentCount: Int = 440) {
    val samples = ArrayList<TrackSample>(segmentCount)
    val totalLength: Float
    val halfWidthBase: Float = type.halfWidthBase

    init {
        val rawPoints = ArrayList<Vec3>(segmentCount)
        val rawWater = FloatArray(segmentCount)
        val rawFog = FloatArray(segmentCount)

        for (i in 0 until segmentCount) {
            val t = i.toFloat() / segmentCount.toFloat()
            val angle = t * (2.0 * PI).toFloat()

            val rx: Float
            val rz: Float
            var y: Float
            var waterMask: Float
            val fogMask: Float

            when (type) {
                TrackType.CANYON -> {
                    rx = 240f + 58f * sin(angle * 2f) + 26f * cos(angle * 3f + 0.6f)
                    rz = 320f + 46f * cos(angle * 2f - 0.3f) + 32f * sin(angle * 4f)
                    y = 6.5f * sin(angle * 3f + 0.2f) + 4.2f * cos(angle * 5f - 0.5f) + 2.5f * sin(angle * 7f)
                    waterMask = 1f - MathUtil.smoothstep(0.038f, 0.068f, abs(t - 0.41f))
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.2f, waterMask)
                    fogMask = 1f - MathUtil.smoothstep(0.06f, 0.13f, abs(t - 0.16f))
                }
                TrackType.MOUNTAINS -> {
                    // Dramatic twisting alpine switchbacks & big climbs
                    rx = 250f + 82f * sin(angle * 3f + 0.4f) + 34f * cos(angle * 5f)
                    rz = 300f + 72f * cos(angle * 2f) + 42f * sin(angle * 4f - 0.5f)
                    y = 18.0f * sin(angle * 2f) + 9.5f * cos(angle * 4f + 0.3f) + 4.0f * sin(angle * 7f)
                    waterMask = 1f - MathUtil.smoothstep(0.032f, 0.056f, abs(t - 0.52f))
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.15f, waterMask)
                    fogMask = 0.25f + 0.75f * (1f - MathUtil.smoothstep(0.08f, 0.16f, abs(t - 0.25f)))
                }
                TrackType.DESERT -> {
                    // Huge flowing Sahara sand dune loop
                    rx = 290f + 44f * sin(angle * 2f - 0.4f) + 22f * cos(angle * 3f)
                    rz = 340f + 50f * cos(angle * 2f) + 28f * sin(angle * 3f + 0.9f)
                    y = 10.5f * sin(angle * 4f) + 6.0f * cos(angle * 6f + 0.5f) + 3.0f * sin(angle * 10f)
                    waterMask = 1f - MathUtil.smoothstep(0.025f, 0.048f, abs(t - 0.64f))
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.18f, waterMask)
                    fogMask = 0.45f + 0.55f * (0.5f + 0.5f * sin(angle * 2f))
                }
                TrackType.OFFROAD -> {
                    // Tight technical winding muddy rally trail with 3 deep water/mud crossings!
                    rx = 210f + 62f * sin(angle * 3f) + 36f * cos(angle * 5f + 0.7f)
                    rz = 270f + 54f * cos(angle * 3f - 0.4f) + 28f * sin(angle * 6f)
                    y = 7.0f * sin(angle * 4f + 0.3f) + 4.8f * cos(angle * 7f) + 2.4f * sin(angle * 11f)
                    val w1 = 1f - MathUtil.smoothstep(0.028f, 0.050f, abs(t - 0.22f))
                    val w2 = 1f - MathUtil.smoothstep(0.030f, 0.052f, abs(t - 0.54f))
                    val w3 = 1f - MathUtil.smoothstep(0.026f, 0.046f, abs(t - 0.80f))
                    waterMask = maxOf(w1, w2, w3)
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.22f, waterMask)
                    fogMask = 0.35f + 0.45f * waterMask
                }
                TrackType.COASTAL -> {
                    // Sweeping coastal cliff road right above the shimmering turquoise sea
                    rx = 260f + 48f * sin(angle * 2f + 0.2f) + 24f * cos(angle * 3f)
                    rz = 310f + 42f * cos(angle * 2f - 0.5f) + 18f * sin(angle * 4f)
                    y = 2.8f + 3.2f * sin(angle * 3f) + 1.8f * cos(angle * 5f)
                    // Gentle beach splash stretch where waves wash onto the road!
                    waterMask = 1f - MathUtil.smoothstep(0.045f, 0.085f, abs(t - 0.36f))
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.1f, waterMask)
                    fogMask = 0.15f + 0.35f * (0.5f + 0.5f * cos(angle * 2f))
                }
                TrackType.SAVANNA -> {
                    // Wide open fast wilderness loop with long sweeping curves across golden plains
                    rx = 320f + 56f * sin(angle * 2f + 0.3f) + 18f * cos(angle * 3f)
                    rz = 365f + 48f * cos(angle * 2f - 0.2f) + 22f * sin(angle * 4f)
                    y = 3.2f * sin(angle * 2f) + 2.0f * cos(angle * 5f) + 0.9f * sin(angle * 8f)
                    waterMask = 1f - MathUtil.smoothstep(0.030f, 0.058f, abs(t - 0.46f))
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.15f, waterMask)
                    fogMask = 0.18f + 0.25f * (0.5f + 0.5f * sin(angle * 3f))
                }
                TrackType.OPEN_ERG -> {
                    // Vast borderless open Sahara sand sea with smooth rolling mega-dunes!
                    rx = 345f + 62f * sin(angle * 2f - 0.5f) + 24f * cos(angle * 3f)
                    rz = 390f + 58f * cos(angle * 2f) + 32f * sin(angle * 3f + 0.6f)
                    y = 12.5f * sin(angle * 3f) + 7.5f * cos(angle * 5f + 0.4f) + 3.2f * sin(angle * 8f)
                    waterMask = 0f // Pure endless arid sand erg!
                    fogMask = 0.38f + 0.42f * (0.5f + 0.5f * cos(angle * 2f))
                }
                TrackType.OASIS_VALLEY -> {
                    // Lush desert valley dipping through 4 sparkling emerald oasis pools!
                    rx = 265f + 52f * sin(angle * 2f + 0.5f) + 28f * cos(angle * 4f)
                    rz = 325f + 46f * cos(angle * 2f) + 26f * sin(angle * 5f)
                    y = 4.5f * sin(angle * 3f) + 2.6f * cos(angle * 6f)
                    val o1 = 1f - MathUtil.smoothstep(0.025f, 0.048f, abs(t - 0.18f))
                    val o2 = 1f - MathUtil.smoothstep(0.028f, 0.052f, abs(t - 0.42f))
                    val o3 = 1f - MathUtil.smoothstep(0.026f, 0.048f, abs(t - 0.67f))
                    val o4 = 1f - MathUtil.smoothstep(0.024f, 0.046f, abs(t - 0.87f))
                    waterMask = maxOf(o1, o2, o3, o4)
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.12f, waterMask)
                    fogMask = 0.22f + 0.36f * waterMask
                }
                TrackType.FOREST -> {
                    // Winding woodland rally circuit through rolling green hills & streams
                    rx = 230f + 72f * sin(angle * 3f - 0.3f) + 32f * cos(angle * 5f)
                    rz = 290f + 58f * cos(angle * 2f + 0.4f) + 34f * sin(angle * 4f)
                    y = 9.0f * sin(angle * 3f) + 5.2f * cos(angle * 6f + 0.2f) + 2.2f * sin(angle * 9f)
                    val f1 = 1f - MathUtil.smoothstep(0.028f, 0.052f, abs(t - 0.31f))
                    val f2 = 1f - MathUtil.smoothstep(0.026f, 0.050f, abs(t - 0.72f))
                    waterMask = maxOf(f1, f2)
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.16f, waterMask)
                    fogMask = 0.35f + 0.42f * (0.5f + 0.5f * sin(angle * 2f))
                }
                TrackType.VOLCANIC -> {
                    // Dramatic basalt ridge circuit with steep drops over fiery lava-tinted basins
                    rx = 255f + 66f * sin(angle * 3f + 0.6f) + 30f * cos(angle * 4f)
                    rz = 315f + 54f * cos(angle * 3f - 0.2f) + 28f * sin(angle * 5f)
                    y = 11.0f * sin(angle * 3f - 0.4f) + 6.5f * cos(angle * 5f) + 3.2f * sin(angle * 8f)
                    waterMask = 1f - MathUtil.smoothstep(0.032f, 0.060f, abs(t - 0.56f))
                    if (waterMask > 0f) y = MathUtil.lerp(y, -3.20f, waterMask)
                    fogMask = 0.48f + 0.44f * waterMask
                }
            }

            rawPoints.add(Vec3(rx * sin(angle), y, rz * cos(angle)))
            rawWater[i] = waterMask
            rawFog[i] = fogMask
        }

        var accumS = 0f
        for (i in 0 until segmentCount) {
            val prev = rawPoints[(i - 1 + segmentCount) % segmentCount]
            val curr = rawPoints[i]
            val next = rawPoints[(i + 1) % segmentCount]
            if (i > 0) accumS += curr.sub(prev).length()

            val forward = next.sub(prev).normalized()
            val worldUp = Vec3(0f, 1f, 0f)
            val right = forward.cross(worldUp).normalized()
            val up = right.cross(forward).normalized()
            val yaw = atan2(forward.x, forward.z)

            val wVar = when (type) {
                TrackType.DESERT -> 2.8f * sin(i * 0.07f) + 1.2f * cos(i * 0.17f)
                TrackType.OFFROAD -> 1.1f * sin(i * 0.12f) + 0.6f * cos(i * 0.27f)
                else -> 1.6f * sin(i * 0.09f) + 0.8f * cos(i * 0.21f)
            }
            val hw = halfWidthBase + wVar + rawWater[i] * 2.8f

            samples.add(
                TrackSample(
                    s = accumS,
                    center = curr,
                    forward = forward,
                    right = right,
                    up = up,
                    yaw = yaw,
                    halfWidth = hw,
                    waterDepth = rawWater[i] * 0.55f,
                    fogFactor = rawFog[i]
                )
            )
        }

        val last = rawPoints[segmentCount - 1]
        val first = rawPoints[0]
        totalLength = accumS + first.sub(last).length()
    }

    fun sampleAtIndex(idx: Int): TrackSample {
        val m = ((idx % segmentCount) + segmentCount) % segmentCount
        return samples[m]
    }

    fun sampleAtS(s: Float): TrackSample {
        var ws = s % totalLength
        if (ws < 0f) ws += totalLength
        val approxIdx = ((ws / totalLength) * segmentCount).toInt().coerceIn(0, segmentCount - 1)
        var idx = approxIdx
        while (idx < segmentCount - 1 && samples[idx + 1].s <= ws) idx++
        while (idx > 0 && samples[idx].s > ws) idx--

        val a = samples[idx]
        val b = samples[(idx + 1) % segmentCount]
        val segLen = if (idx == segmentCount - 1) (totalLength - a.s) else (b.s - a.s)
        val t = if (segLen > 1e-4f) MathUtil.clamp((ws - a.s) / segLen, 0f, 1f) else 0f

        val center = Vec3(
            MathUtil.lerp(a.center.x, b.center.x, t),
            MathUtil.lerp(a.center.y, b.center.y, t),
            MathUtil.lerp(a.center.z, b.center.z, t)
        )
        val forward = Vec3(
            MathUtil.lerp(a.forward.x, b.forward.x, t),
            MathUtil.lerp(a.forward.y, b.forward.y, t),
            MathUtil.lerp(a.forward.z, b.forward.z, t)
        ).normalized()
        val right = forward.cross(Vec3(0f, 1f, 0f)).normalized()
        val up = right.cross(forward).normalized()
        val yaw = atan2(forward.x, forward.z)

        return TrackSample(
            s = ws,
            center = center,
            forward = forward,
            right = right,
            up = up,
            yaw = yaw,
            halfWidth = MathUtil.lerp(a.halfWidth, b.halfWidth, t),
            waterDepth = MathUtil.lerp(a.waterDepth, b.waterDepth, t),
            fogFactor = MathUtil.lerp(a.fogFactor, b.fogFactor, t)
        )
    }

    /**
     * Terrain surface height relative to track center and lateral offset.
     */
    fun getGroundHeight(s: Float, lateral: Float): Float {
        val sample = sampleAtS(s)
        val absLat = abs(lateral)
        val roadFlat = MathUtil.smoothstep(sample.halfWidth * 0.72f, sample.halfWidth + 4.0f, absLat)
        val bumpAmp = when (type) {
            TrackType.OFFROAD -> 0.88f
            TrackType.MOUNTAINS, TrackType.VOLCANIC -> 0.48f
            TrackType.DESERT, TrackType.OPEN_ERG -> 0.34f
            TrackType.SAVANNA, TrackType.OASIS_VALLEY -> 0.22f
            else -> 0.35f
        }
        val bump = (MathUtil.valueNoise(s * 0.09f, lateral * 0.16f) - 0.5f) * bumpAmp * (1f - roadFlat * 0.45f)
        val washboard = if (type == TrackType.OFFROAD) sin(s * 0.9f) * 0.12f * (1f - roadFlat) else 0f
        val shoulderRise = when (type) {
            TrackType.SAVANNA -> MathUtil.smoothstep(sample.halfWidth, sample.halfWidth + 18f, absLat) * 0.7f
            TrackType.OPEN_ERG -> MathUtil.smoothstep(sample.halfWidth, sample.halfWidth + 16f, absLat) * 1.4f
            TrackType.OASIS_VALLEY -> MathUtil.smoothstep(sample.halfWidth, sample.halfWidth + 12f, absLat) * 1.8f
            TrackType.DESERT -> MathUtil.smoothstep(sample.halfWidth, sample.halfWidth + 14f, absLat) * 2.2f
            TrackType.COASTAL -> if (lateral > 0f) -MathUtil.smoothstep(sample.halfWidth * 0.85f, sample.halfWidth + 12f, lateral) * 2.8f
                else MathUtil.smoothstep(sample.halfWidth, sample.halfWidth + 8f, absLat) * 4.4f
            else -> MathUtil.smoothstep(sample.halfWidth, sample.halfWidth + 8f, absLat) * 3.8f
        }
        val bank = if (type == TrackType.COASTAL && lateral > 0f) 0f
            else sqrt(kotlin.math.max(0f, absLat - sample.halfWidth - 2f)) * 0.65f * roadFlat
        return sample.center.y + bump + washboard + shoulderRise + bank
    }

    fun getWaterSurfaceY(): Float = when (type) {
        TrackType.COASTAL -> -2.55f
        else -> -2.72f
    }

    fun getWorldPosition(s: Float, lateral: Float): Vec3 {
        val sample = sampleAtS(s)
        return Vec3(
            sample.center.x + sample.right.x * lateral,
            getGroundHeight(s, lateral),
            sample.center.z + sample.right.z * lateral
        )
    }

    /**
     * Finds the closest track sample to any world (x, z) coordinate with continuous segment interpolation
     * so open-world terrain and suspension never experience discrete segment steps.
     */
    fun findNearestSample(x: Float, z: Float): TrackSample {
        var bestIdx = 0
        var bestDist2 = Float.MAX_VALUE
        for (i in 0 until segmentCount) {
            val c = samples[i].center
            val dx = x - c.x
            val dz = z - c.z
            val d2 = dx * dx + dz * dz
            if (d2 < bestDist2) {
                bestDist2 = d2
                bestIdx = i
            }
        }
        val curr = samples[bestIdx]
        val prev = samples[(bestIdx - 1 + segmentCount) % segmentCount]
        val next = samples[(bestIdx + 1) % segmentCount]
        val toNextX = next.center.x - curr.center.x
        val toNextZ = next.center.z - curr.center.z
        val len2Next = toNextX * toNextX + toNextZ * toNextZ
        val dotNext = (x - curr.center.x) * toNextX + (z - curr.center.z) * toNextZ
        if (dotNext >= 0f && len2Next > 1e-4f) {
            val frac = (dotNext / len2Next).coerceIn(0f, 1f)
            val segS = if (bestIdx == segmentCount - 1) (totalLength - curr.s) else (next.s - curr.s)
            return sampleAtS(curr.s + segS * frac)
        }
        val toPrevX = prev.center.x - curr.center.x
        val toPrevZ = prev.center.z - curr.center.z
        val len2Prev = toPrevX * toPrevX + toPrevZ * toPrevZ
        val dotPrev = (x - curr.center.x) * toPrevX + (z - curr.center.z) * toPrevZ
        if (dotPrev > 0f && len2Prev > 1e-4f) {
            val frac = (dotPrev / len2Prev).coerceIn(0f, 1f)
            val prevS = if (bestIdx == 0) (totalLength - prev.s) else (curr.s - prev.s)
            return sampleAtS(curr.s - prevS * frac)
        }
        return curr
    }

    /**
     * Signed lateral offset from the given track sample centerline (+ = screen-right).
     */
    fun signedLateral(sample: TrackSample, x: Float, z: Float): Float {
        return (x - sample.center.x) * sample.right.x + (z - sample.center.z) * sample.right.z
    }

    /**
     * Seamless continuous rolling dunes / plains height across the entire 1.8km x 1.8km open basin.
     */
    fun getOpenFloorHeight(x: Float, z: Float): Float {
        return when (type) {
            TrackType.SAVANNA -> {
                val swell = sin(x * 0.008f) * cos(z * 0.009f) * 2.2f
                val bump = (MathUtil.fbm(x * 0.015f, z * 0.015f, 3) - 0.5f) * 4.5f
                swell + bump - 1.2f
            }
            TrackType.OPEN_ERG -> {
                val wave1 = sin(x * 0.014f + z * 0.009f) * 5.2f
                val wave2 = cos(z * 0.018f - x * 0.006f) * 3.4f
                val ridge = (MathUtil.ridgedNoise(x * 0.007f, z * 0.007f, 3) - 0.35f) * 6.5f
                wave1 + wave2 + ridge + 0.5f
            }
            TrackType.DESERT -> {
                val wave1 = sin(x * 0.016f - z * 0.008f) * 4.4f
                val wave2 = cos(z * 0.015f + x * 0.007f) * 2.8f
                val ridge = (MathUtil.fbm(x * 0.011f, z * 0.011f, 3) - 0.4f) * 6.0f
                wave1 + wave2 + ridge + 0.2f
            }
            TrackType.OASIS_VALLEY -> {
                val wave = sin(x * 0.012f) * cos(z * 0.011f) * 2.4f
                val bump = (MathUtil.fbm(x * 0.013f, z * 0.013f, 3) - 0.5f) * 5.5f
                wave + bump - 0.8f
            }
            else -> 0f
        }
    }

    /**
     * Exact unified 3D ground height used by both the open-world terrain mesh and the vehicle suspension
     * so tires stay solidly grounded whether on the track road or roaming freely anywhere off-track.
     */
    fun getWorldGroundHeight(x: Float, z: Float, nearestHint: TrackSample? = null): Float {
        val ns = nearestHint ?: findNearestSample(x, z)
        val lat = signedLateral(ns, x, z)
        val absLat = abs(lat)
        if (!type.isOpenWorld) {
            return getGroundHeight(ns.s, lat)
        }
        val floorH = getOpenFloorHeight(x, z)
        if (absLat <= ns.halfWidth + 2.5f) {
            return getGroundHeight(ns.s, lat)
        }
        val roadShoulderH = getGroundHeight(ns.s, lat.coerceIn(-(ns.halfWidth + 2.5f), ns.halfWidth + 2.5f))
        val blend = MathUtil.smoothstep(ns.halfWidth + 2.5f, ns.halfWidth + 46f, absLat)
        return MathUtil.lerp(roadShoulderH, floorH, blend)
    }

    /**
     * Smooth analytic surface normal for silky terrain, hills, and dunes with zero triangle faceting.
     */
    fun getWorldGroundNormal(x: Float, z: Float, nearestHint: TrackSample? = null): Vec3 {
        val eps = 1.6f
        val ns = nearestHint ?: findNearestSample(x, z)
        val hL = getWorldGroundHeight(x - eps, z, ns)
        val hR = getWorldGroundHeight(x + eps, z, ns)
        val hD = getWorldGroundHeight(x, z - eps, ns)
        val hU = getWorldGroundHeight(x, z + eps, ns)
        return Vec3(hL - hR, 2f * eps, hD - hU).normalized()
    }
}
