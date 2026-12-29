package com.elkaddiri.rgaith.game

import com.elkaddiri.rgaith.math.MathUtil
import com.elkaddiri.rgaith.math.Vec3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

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
 * Closed-loop desert canyon circuit with undulating hills, sweeping turns,
 * canyon rock walls, and a shallow oasis river crossing with water caustics.
 */
class DesertTrack(val segmentCount: Int = 360) {
    val samples = ArrayList<TrackSample>(segmentCount)
    val totalLength: Float
    val halfWidthBase = 11.5f

    init {
        val rawPoints = ArrayList<Vec3>(segmentCount)
        val rawWater = FloatArray(segmentCount)
        val rawFog = FloatArray(segmentCount)

        for (i in 0 until segmentCount) {
            val t = i.toFloat() / segmentCount.toFloat()
            val angle = t * (2.0 * PI).toFloat()

            // Large sweeping figure-like oval desert canyon loop (~1650m total)
            val rx = 240f + 58f * sin(angle * 2f) + 26f * cos(angle * 3f + 0.6f)
            val rz = 320f + 46f * cos(angle * 2f - 0.3f) + 32f * sin(angle * 4f)
            val x = rx * sin(angle)
            val z = rz * cos(angle)

            // Undulating canyon floor elevation with gentle dips for the water crossing
            var y = 6.5f * sin(angle * 3f + 0.2f) + 4.2f * cos(angle * 5f - 0.5f) + 2.5f * sin(angle * 7f)

            // Oasis water crossing zone around t in [0.34, 0.48]
            val waterCenter = 0.41f
            val waterDist = kotlin.math.abs(t - waterCenter)
            val waterMask = 1f - MathUtil.smoothstep(0.038f, 0.068f, waterDist)
            if (waterMask > 0f) {
                y = MathUtil.lerp(y, -3.2f, waterMask)
            }
            rawWater[i] = waterMask

            // Extra volumetric dust fog zone in the sun-drenched canyon gorge around t in [0.06, 0.26]
            val fogCenter = 0.16f
            val fogDist = kotlin.math.abs(t - fogCenter)
            rawFog[i] = 1f - MathUtil.smoothstep(0.06f, 0.13f, fogDist)

            rawPoints.add(Vec3(x, y, z))
        }

        // Compute arc lengths and smooth frames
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

            // Slight width variation so canyon feels organic
            val wVar = 1.6f * sin(i * 0.09f) + 0.8f * cos(i * 0.21f)
            val hw = halfWidthBase + wVar + rawWater[i] * 3.0f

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
        val absLat = kotlin.math.abs(lateral)
        val roadFlat = MathUtil.smoothstep(sample.halfWidth * 0.72f, sample.halfWidth + 4.0f, absLat)
        val bump = (MathUtil.valueNoise(s * 0.08f, lateral * 0.14f) - 0.5f) * 0.35f * (1f - roadFlat * 0.5f)
        val shoulderRise = MathUtil.smoothstep(sample.halfWidth, sample.halfWidth + 8f, absLat) * 3.8f
        val bank = sqrt(kotlin.math.max(0f, absLat - sample.halfWidth - 2f)) * 0.65f * roadFlat
        return sample.center.y + bump + shoulderRise + bank
    }

    fun getWaterSurfaceY(): Float = -2.72f

    fun getWorldPosition(s: Float, lateral: Float): Vec3 {
        val sample = sampleAtS(s)
        val p = Vec3(
            sample.center.x + sample.right.x * lateral,
            getGroundHeight(s, lateral),
            sample.center.z + sample.right.z * lateral
        )
        return p
    }
}
