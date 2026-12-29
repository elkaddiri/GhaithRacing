package com.elkaddiri.rgaith.math

import android.opengl.Matrix
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class Vec3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
    fun copyFrom(o: Vec3): Vec3 {
        x = o.x
        y = o.y
        z = o.z
        return this
    }

    fun set(nx: Float, ny: Float, nz: Float): Vec3 {
        x = nx
        y = ny
        z = nz
        return this
    }

    fun add(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    fun sub(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    fun mul(s: Float) = Vec3(x * s, y * s, z * s)
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSq(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSq())

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
    }

    fun normalizeInPlace(): Vec3 {
        val len = length()
        if (len > 1e-6f) {
            x /= len
            y /= len
            z /= len
        }
        return this
    }
}

object MathUtil {
    const val DEG_TO_RAD = (PI / 180.0).toFloat()
    const val RAD_TO_DEG = (180.0 / PI).toFloat()

    fun clamp(v: Float, lo: Float, hi: Float): Float = max(lo, min(hi, v))
    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = clamp((x - e0) / (e1 - e0), 0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun wrapAngle(rad: Float): Float {
        var a = rad
        while (a > PI) a -= (2.0 * PI).toFloat()
        while (a < -PI) a += (2.0 * PI).toFloat()
        return a
    }

    fun ordinal(rank: Int): String = when (rank) {
        1 -> "1st"
        2 -> "2nd"
        3 -> "3rd"
        else -> "${rank}th"
    }

    fun hash2D(ix: Int, iy: Int): Float {
        var n = ix * 374761393 + iy * 668265263
        n = (n xor (n shr 13)) * 1274126177
        return ((n xor (n shr 16)) and 0x7fffffff).toFloat() / 0x7fffffff.toFloat()
    }

    fun valueNoise(x: Float, y: Float): Float {
        val ix = kotlin.math.floor(x).toInt()
        val iy = kotlin.math.floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        val a = hash2D(ix, iy)
        val b = hash2D(ix + 1, iy)
        val c = hash2D(ix, iy + 1)
        val d = hash2D(ix + 1, iy + 1)
        return lerp(lerp(a, b, ux), lerp(c, d, ux), uy)
    }

    fun fbm(x: Float, y: Float, octaves: Int = 4): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        for (i in 0 until octaves) {
            sum += valueNoise(x * freq, y * freq) * amp
            norm += amp
            amp *= 0.5f
            freq *= 2.03f
        }
        return sum / max(norm, 1e-5f)
    }

    fun ridgedNoise(x: Float, y: Float, octaves: Int = 4): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var norm = 0f
        for (i in 0 until octaves) {
            val n = 1f - abs(valueNoise(x * freq, y * freq) * 2f - 1f)
            sum += n * n * amp
            norm += amp
            amp *= 0.5f
            freq *= 2.11f
        }
        return sum / max(norm, 1e-5f)
    }

    fun matIdentity(out: FloatArray) = Matrix.setIdentityM(out, 0)

    fun setTransform(
        out: FloatArray,
        px: Float, py: Float, pz: Float,
        yawRad: Float, pitchRad: Float = 0f, rollRad: Float = 0f,
        sx: Float = 1f, sy: Float = 1f, sz: Float = 1f
    ) {
        Matrix.setIdentityM(out, 0)
        Matrix.translateM(out, 0, px, py, pz)
        if (yawRad != 0f) Matrix.rotateM(out, 0, yawRad * RAD_TO_DEG, 0f, 1f, 0f)
        if (pitchRad != 0f) Matrix.rotateM(out, 0, pitchRad * RAD_TO_DEG, 1f, 0f, 0f)
        if (rollRad != 0f) Matrix.rotateM(out, 0, rollRad * RAD_TO_DEG, 0f, 0f, 1f)
        if (sx != 1f || sy != 1f || sz != 1f) Matrix.scaleM(out, 0, sx, sy, sz)
    }
}
