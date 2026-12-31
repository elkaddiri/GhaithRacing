package com.elkaddiri.rgaith.gl

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/**
 * Lightweight GPU point-sprite particle system for tire dust plumes,
 * oasis water splashes, and nitro exhaust flames.
 */
class ParticleSystem(private val maxParticles: Int = 520) {
    private val px = FloatArray(maxParticles)
    private val py = FloatArray(maxParticles)
    private val pz = FloatArray(maxParticles)
    private val vx = FloatArray(maxParticles)
    private val vy = FloatArray(maxParticles)
    private val vz = FloatArray(maxParticles)
    private val life = FloatArray(maxParticles)
    private val maxLife = FloatArray(maxParticles)
    private val size = FloatArray(maxParticles)
    private val cr = FloatArray(maxParticles)
    private val cg = FloatArray(maxParticles)
    private val cb = FloatArray(maxParticles)
    private val ca = FloatArray(maxParticles)

    private var cursor = 0
    private val vertexData = FloatArray(maxParticles * 8) // pos3, size1, color4
    private val buffer = ByteBuffer.allocateDirect(vertexData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val rng = Random(991)

    private var vao = 0
    private var vbo = 0

    fun initGL() {
        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vao = vaos[0]
        vbo = vbos[0]
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertexData.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val stride = 8 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, stride, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 16)
        GLES30.glBindVertexArray(0)
    }

    fun emitDust(
        x: Float, y: Float, z: Float, intensity: Float,
        dustR: Float = 0.85f, dustG: Float = 0.60f, dustB: Float = 0.36f
    ) {
        val i = cursor
        cursor = (cursor + 1) % maxParticles
        px[i] = x + (rng.nextFloat() - 0.5f) * 0.45f
        py[i] = y + 0.15f + rng.nextFloat() * 0.25f
        pz[i] = z + (rng.nextFloat() - 0.5f) * 0.45f
        vx[i] = (rng.nextFloat() - 0.5f) * 2.2f
        vy[i] = 1.1f + rng.nextFloat() * 2.0f * intensity
        vz[i] = (rng.nextFloat() - 0.5f) * 2.2f
        val l = 0.52f + rng.nextFloat() * 0.42f
        life[i] = l
        maxLife[i] = l
        size[i] = 2.0f + rng.nextFloat() * 2.5f * intensity
        cr[i] = dustR
        cg[i] = dustG
        cb[i] = dustB
        ca[i] = 0.20f * intensity
    }

    fun emitWaterSplash(x: Float, y: Float, z: Float, intensity: Float) {
        val i = cursor
        cursor = (cursor + 1) % maxParticles
        px[i] = x + (rng.nextFloat() - 0.5f) * 0.55f
        py[i] = y + 0.1f
        pz[i] = z + (rng.nextFloat() - 0.5f) * 0.55f
        vx[i] = (rng.nextFloat() - 0.5f) * 4.8f
        vy[i] = 2.8f + rng.nextFloat() * 3.5f * intensity
        vz[i] = (rng.nextFloat() - 0.5f) * 4.8f
        val l = 0.35f + rng.nextFloat() * 0.32f
        life[i] = l
        maxLife[i] = l
        size[i] = 1.8f + rng.nextFloat() * 2.2f
        cr[i] = 0.94f
        cg[i] = 0.88f
        cb[i] = 0.78f
        ca[i] = 0.62f * intensity
    }

    fun emitNitro(x: Float, y: Float, z: Float, dirX: Float, dirZ: Float) {
        val i = cursor
        cursor = (cursor + 1) % maxParticles
        px[i] = x + (rng.nextFloat() - 0.5f) * 0.16f
        py[i] = y
        pz[i] = z + (rng.nextFloat() - 0.5f) * 0.16f
        vx[i] = -dirX * 8f + (rng.nextFloat() - 0.5f) * 1.2f
        vy[i] = 0.4f + rng.nextFloat() * 0.7f
        vz[i] = -dirZ * 8f + (rng.nextFloat() - 0.5f) * 1.2f
        val l = 0.16f + rng.nextFloat() * 0.12f
        life[i] = l
        maxLife[i] = l
        size[i] = 1.9f + rng.nextFloat() * 1.6f
        cr[i] = 1.0f
        cg[i] = 0.52f + rng.nextFloat() * 0.3f
        cb[i] = 0.12f
        ca[i] = 0.85f
    }

    /**
     * Color-matched crystalline sparkle explosion when collecting a diamond pickup!
     */
    fun emitGemBurst(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, count: Int = 22) {
        for (k in 0 until count) {
            val i = cursor
            cursor = (cursor + 1) % maxParticles
            val ang = rng.nextFloat() * (Math.PI.toFloat() * 2f)
            val spd = 2.8f + rng.nextFloat() * 6.8f
            px[i] = x + (rng.nextFloat() - 0.5f) * 0.4f
            py[i] = y + (rng.nextFloat() - 0.5f) * 0.4f
            pz[i] = z + (rng.nextFloat() - 0.5f) * 0.4f
            vx[i] = kotlin.math.cos(ang) * spd
            vy[i] = 2.4f + rng.nextFloat() * 5.2f
            vz[i] = kotlin.math.sin(ang) * spd
            val l = 0.40f + rng.nextFloat() * 0.45f
            life[i] = l
            maxLife[i] = l
            size[i] = 1.6f + rng.nextFloat() * 2.4f
            // Blend half pure white sparks with half rich gem color!
            val whiteMix = if (k % 3 == 0) 0.72f else 0.12f
            cr[i] = r + (1f - r) * whiteMix
            cg[i] = g + (1f - g) * whiteMix
            cb[i] = b + (1f - b) * whiteMix
            ca[i] = 0.95f
        }
    }

    fun emitLandingBurst(
        x: Float, y: Float, z: Float,
        dustR: Float = 0.85f, dustG: Float = 0.60f, dustB: Float = 0.36f
    ) {
        for (k in 0 until 16) {
            val i = cursor
            cursor = (cursor + 1) % maxParticles
            val ang = (k / 16f) * (Math.PI.toFloat() * 2f) + rng.nextFloat() * 0.2f
            val spd = 3.5f + rng.nextFloat() * 3.8f
            px[i] = x + kotlin.math.cos(ang) * 1.1f
            py[i] = y + 0.15f
            pz[i] = z + kotlin.math.sin(ang) * 1.1f
            vx[i] = kotlin.math.cos(ang) * spd
            vy[i] = 1.6f + rng.nextFloat() * 2.2f
            vz[i] = kotlin.math.sin(ang) * spd
            val l = 0.50f + rng.nextFloat() * 0.35f
            life[i] = l
            maxLife[i] = l
            size[i] = 2.6f + rng.nextFloat() * 2.0f
            cr[i] = dustR
            cg[i] = dustG
            cb[i] = dustB
            ca[i] = 0.36f
        }
    }

    fun emitRainDrop(camX: Float, camY: Float, camZ: Float, fwdX: Float, fwdZ: Float) {
        val i = cursor
        cursor = (cursor + 1) % maxParticles
        val ahead = 4f + rng.nextFloat() * 22f
        val side = (rng.nextFloat() - 0.5f) * 24f
        val rx = -fwdZ
        val rz = fwdX
        px[i] = camX + fwdX * ahead + rx * side
        py[i] = camY + 5.5f + rng.nextFloat() * 7.5f
        pz[i] = camZ + fwdZ * ahead + rz * side
        vx[i] = -1.6f
        vy[i] = -24f - rng.nextFloat() * 6f
        vz[i] = -0.8f
        val l = 0.38f + rng.nextFloat() * 0.22f
        life[i] = l
        maxLife[i] = l
        size[i] = 0.9f + rng.nextFloat() * 0.5f
        cr[i] = 0.78f
        cg[i] = 0.88f
        cb[i] = 0.98f
        ca[i] = 0.42f
    }

    fun emitSandstorm(camX: Float, camY: Float, camZ: Float, fwdX: Float, fwdZ: Float) {
        val i = cursor
        cursor = (cursor + 1) % maxParticles
        val ahead = 6f + rng.nextFloat() * 26f
        val side = (rng.nextFloat() - 0.5f) * 28f
        val rx = -fwdZ
        val rz = fwdX
        px[i] = camX + fwdX * ahead + rx * side
        py[i] = camY - 0.4f + rng.nextFloat() * 5.2f
        pz[i] = camZ + fwdZ * ahead + rz * side
        vx[i] = rx * 14f + (rng.nextFloat() - 0.5f) * 4f
        vy[i] = 0.4f + rng.nextFloat() * 1.6f
        vz[i] = rz * 14f + (rng.nextFloat() - 0.5f) * 4f
        val l = 0.45f + rng.nextFloat() * 0.35f
        life[i] = l
        maxLife[i] = l
        size[i] = 2.8f + rng.nextFloat() * 2.6f
        cr[i] = 0.88f
        cg[i] = 0.68f
        cb[i] = 0.40f
        ca[i] = 0.22f
    }

    fun update(dt: Float) {
        for (i in 0 until maxParticles) {
            if (life[i] <= 0f) continue
            life[i] -= dt
            if (life[i] <= 0f) continue
            px[i] += vx[i] * dt
            py[i] += vy[i] * dt
            pz[i] += vz[i] * dt
            vy[i] -= 1.2f * dt
            vx[i] *= (1f - 1.2f * dt)
            vz[i] *= (1f - 1.2f * dt)
            size[i] += 2.2f * dt
        }
    }

    fun draw(
        shader: ShaderProgram,
        viewProj: FloatArray,
        screenHeight: Float,
        camX: Float, camY: Float, camZ: Float,
        sunX: Float, sunY: Float, sunZ: Float
    ) {
        var count = 0
        for (i in 0 until maxParticles) {
            if (life[i] <= 0f) continue
            val t = life[i] / maxLife[i]
            val base = count * 8
            vertexData[base] = px[i]
            vertexData[base + 1] = py[i]
            vertexData[base + 2] = pz[i]
            vertexData[base + 3] = size[i]
            vertexData[base + 4] = cr[i]
            vertexData[base + 5] = cg[i]
            vertexData[base + 6] = cb[i]
            vertexData[base + 7] = ca[i] * t
            count++
        }
        if (count == 0) return

        shader.use()
        shader.setMat4("uViewProj", viewProj)
        shader.setFloat("uScreenScale", screenHeight * 0.45f)
        shader.setVec3("uCamPos", camX, camY, camZ)
        shader.setVec3("uSunDir", sunX, sunY, sunZ)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        buffer.clear()
        buffer.put(vertexData, 0, count * 8).position(0)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, count * 8 * 4, buffer)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, count)

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    fun release() {
        if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
        if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
    }
}
