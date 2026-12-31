package com.elkaddiri.rgaith.gl

import android.opengl.GLES30
import com.elkaddiri.rgaith.game.DesertTrack
import com.elkaddiri.rgaith.game.TrackType
import com.elkaddiri.rgaith.math.MathUtil
import com.elkaddiri.rgaith.math.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class GpuMesh(
    val vao: Int,
    val vbo: Int,
    val vertexCount: Int,
    val mode: Int = GLES30.GL_TRIANGLES
) {
    fun draw() {
        if (vertexCount <= 0 || vao == 0) return
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(mode, 0, vertexCount)
    }

    fun release() {
        if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
        if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
    }
}

private class FloatList(initialCapacity: Int = 8192) {
    var data = FloatArray(initialCapacity)
    var size = 0

    fun add(v: Float) {
        if (size == data.size) {
            data = data.copyOf(data.size * 2)
        }
        data[size++] = v
    }

    fun addPosNormUvCol(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        add(x); add(y); add(z)
        add(nx); add(ny); add(nz)
        add(u); add(v)
        add(r); add(g); add(b); add(a)
    }

    fun addPosNormCol(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        add(x); add(y); add(z)
        add(nx); add(ny); add(nz)
        add(r); add(g); add(b); add(a)
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

object MeshBuilder {

    private fun uploadInterleaved(data: FloatArray, strideFloats: Int, attribs: List<Int>): GpuMesh {
        if (data.isEmpty() || strideFloats <= 0) {
            return GpuMesh(0, 0, 0)
        }
        val vao = IntArray(1)
        val vbo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glBindVertexArray(vao[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])

        val buf = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(data).position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)

        val strideBytes = strideFloats * 4
        var offsetBytes = 0
        for ((index, count) in attribs.withIndex()) {
            GLES30.glEnableVertexAttribArray(index)
            GLES30.glVertexAttribPointer(index, count, GLES30.GL_FLOAT, false, strideBytes, offsetBytes)
            offsetBytes += count * 4
        }
        GLES30.glBindVertexArray(0)
        return GpuMesh(vao[0], vbo[0], data.size / strideFloats)
    }

    private fun pushTri(
        out: FloatList,
        p1: Vec3, p2: Vec3, p3: Vec3,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val n = p2.sub(p1).cross(p3.sub(p1)).normalized()
        out.addPosNormCol(p1.x, p1.y, p1.z, n.x, n.y, n.z, r, g, b, a)
        out.addPosNormCol(p2.x, p2.y, p2.z, n.x, n.y, n.z, r, g, b, a)
        out.addPosNormCol(p3.x, p3.y, p3.z, n.x, n.y, n.z, r, g, b, a)
    }

    private fun pushSmoothQuad(
        out: FloatList,
        p00: Vec3, p10: Vec3, p11: Vec3, p01: Vec3,
        n00: Vec3, n10: Vec3, n11: Vec3, n01: Vec3,
        r: Float, g: Float, b: Float, a: Float
    ) {
        out.addPosNormCol(p00.x, p00.y, p00.z, n00.x, n00.y, n00.z, r, g, b, a)
        out.addPosNormCol(p10.x, p10.y, p10.z, n10.x, n10.y, n10.z, r, g, b, a)
        out.addPosNormCol(p11.x, p11.y, p11.z, n11.x, n11.y, n11.z, r, g, b, a)

        out.addPosNormCol(p00.x, p00.y, p00.z, n00.x, n00.y, n00.z, r, g, b, a)
        out.addPosNormCol(p11.x, p11.y, p11.z, n11.x, n11.y, n11.z, r, g, b, a)
        out.addPosNormCol(p01.x, p01.y, p01.z, n01.x, n01.y, n01.z, r, g, b, a)
    }

    private fun pushBox(
        out: FloatList,
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
        val v000 = Vec3(cx - hx, cy - hy, cz - hz)
        val v100 = Vec3(cx + hx, cy - hy, cz - hz)
        val v110 = Vec3(cx + hx, cy + hy, cz - hz)
        val v010 = Vec3(cx - hx, cy + hy, cz - hz)
        val v001 = Vec3(cx - hx, cy - hy, cz + hz)
        val v101 = Vec3(cx + hx, cy - hy, cz + hz)
        val v111 = Vec3(cx + hx, cy + hy, cz + hz)
        val v011 = Vec3(cx - hx, cy + hy, cz + hz)

        pushTri(out, v001, v101, v111, r, g, b, a); pushTri(out, v001, v111, v011, r, g, b, a)
        pushTri(out, v100, v000, v010, r, g, b, a); pushTri(out, v100, v010, v110, r, g, b, a)
        pushTri(out, v011, v111, v110, r, g, b, a); pushTri(out, v011, v110, v010, r, g, b, a)
        pushTri(out, v000, v100, v101, r, g, b, a); pushTri(out, v000, v101, v001, r, g, b, a)
        pushTri(out, v101, v100, v110, r, g, b, a); pushTri(out, v101, v110, v111, r, g, b, a)
        pushTri(out, v000, v001, v011, r, g, b, a); pushTri(out, v000, v011, v010, r, g, b, a)
    }

    private fun pushRotatedBox(
        out: FloatList,
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        pitchRad: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val cp = cos(pitchRad); val sp = sin(pitchRad)
        fun rot(lx: Float, ly: Float, lz: Float) = Vec3(
            cx + lx,
            cy + ly * cp - lz * sp,
            cz + ly * sp + lz * cp
        )
        val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
        val v000 = rot(-hx, -hy, -hz); val v100 = rot(hx, -hy, -hz)
        val v110 = rot(hx, hy, -hz);   val v010 = rot(-hx, hy, -hz)
        val v001 = rot(-hx, -hy, hz);  val v101 = rot(hx, -hy, hz)
        val v111 = rot(hx, hy, hz);    val v011 = rot(-hx, hy, hz)
        pushTri(out, v001, v101, v111, r, g, b, a); pushTri(out, v001, v111, v011, r, g, b, a)
        pushTri(out, v100, v000, v010, r, g, b, a); pushTri(out, v100, v010, v110, r, g, b, a)
        pushTri(out, v011, v111, v110, r, g, b, a); pushTri(out, v011, v110, v010, r, g, b, a)
        pushTri(out, v000, v100, v101, r, g, b, a); pushTri(out, v000, v101, v001, r, g, b, a)
        pushTri(out, v101, v100, v110, r, g, b, a); pushTri(out, v101, v110, v111, r, g, b, a)
        pushTri(out, v000, v001, v011, r, g, b, a); pushTri(out, v000, v011, v010, r, g, b, a)
    }

    private fun pushTube(
        out: FloatList,
        p0: Vec3, p1: Vec3, r0: Float, r1: Float, segs: Int,
        r: Float, g: Float, b: Float, a: Float,
        capEnds: Boolean = true
    ) {
        val axis = p1.sub(p0).normalized()
        val ref = if (abs(axis.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        val u = axis.cross(ref).normalized()
        val v = axis.cross(u).normalized()
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * 2f * PI.toFloat()
            val a1 = ((i + 1).toFloat() / segs) * 2f * PI.toFloat()
            val d0 = u.mul(cos(a0)).add(v.mul(sin(a0)))
            val d1 = u.mul(cos(a1)).add(v.mul(sin(a1)))
            val q0 = p0.add(d0.mul(r0))
            val q1 = p1.add(d0.mul(r1))
            val q2 = p1.add(d1.mul(r1))
            val q3 = p0.add(d1.mul(r0))
            pushSmoothQuad(out, q0, q1, q2, q3, d0, d0, d1, d1, r, g, b, a)
            if (capEnds) {
                pushTri(out, p0, q3, q0, r * 0.85f, g * 0.85f, b * 0.85f, a)
                pushTri(out, p1, q1, q2, r * 0.85f, g * 0.85f, b * 0.85f, a)
            }
        }
    }

    private fun pushCylinder(
        out: FloatList,
        cx: Float, cy: Float, cz: Float,
        radius: Float, length: Float, segments: Int,
        axis: Char,
        r: Float, g: Float, b: Float, a: Float
    ) {
        val half = length * 0.5f
        val p0: Vec3; val p1: Vec3
        when (axis) {
            'x' -> { p0 = Vec3(cx - half, cy, cz); p1 = Vec3(cx + half, cy, cz) }
            'y' -> { p0 = Vec3(cx, cy - half, cz); p1 = Vec3(cx, cy + half, cz) }
            else -> { p0 = Vec3(cx, cy, cz - half); p1 = Vec3(cx, cy, cz + half) }
        }
        pushTube(out, p0, p1, radius, radius, segments, r, g, b, a)
    }

    /**
     * Sculpted lofted cross-section hull for realistic curved fastback muscle car bodywork.
     */
    private data class HullSlice(
        val z: Float,
        val bottomY: Float,
        val midY: Float,
        val shoulderY: Float,
        val roofY: Float,
        val halfBotW: Float,
        val halfMidW: Float,
        val halfShoulderW: Float,
        val halfRoofW: Float
    )

    private fun pushLoftedCarHull(out: FloatList, slices: List<HullSlice>, r: Float, g: Float, b: Float, a: Float) {
        fun ringOf(s: HullSlice): List<Vec3> = listOf(
            Vec3(0f, s.bottomY, s.z),                          // 0 bottom center
            Vec3(s.halfBotW, s.bottomY, s.z),                  // 1 bottom right
            Vec3(s.halfMidW, s.midY, s.z),                     // 2 side bulge right
            Vec3(s.halfShoulderW, s.shoulderY, s.z),           // 3 shoulder right
            Vec3(s.halfRoofW, s.roofY, s.z),                   // 4 roof right
            Vec3(0f, s.roofY + 0.04f, s.z),                    // 5 roof center crown
            Vec3(-s.halfRoofW, s.roofY, s.z),                  // 6 roof left
            Vec3(-s.halfShoulderW, s.shoulderY, s.z),          // 7 shoulder left
            Vec3(-s.halfMidW, s.midY, s.z),                    // 8 side bulge left
            Vec3(-s.halfBotW, s.bottomY, s.z)                  // 9 bottom left
        )

        val rings = slices.map { ringOf(it) }
        val ringLen = 10
        for (i in 0 until rings.size - 1) {
            val r0 = rings[i]
            val r1 = rings[i + 1]
            for (k in 0 until ringLen) {
                val kn = (k + 1) % ringLen
                val a0 = r0[k]; val b0 = r0[kn]
                val a1 = r1[k]; val b1 = r1[kn]
                val n = b0.sub(a0).cross(a1.sub(a0)).normalized()
                // Slightly smooth normals laterally on curves for metallic car-paint highlights!
                val c0 = Vec3(0f, (a0.y + b0.y) * 0.5f, a0.z)
                val na = a0.sub(c0).normalized().mul(0.55f).add(n.mul(0.45f)).normalized()
                val nb = b0.sub(c0).normalized().mul(0.55f).add(n.mul(0.45f)).normalized()
                pushSmoothQuad(out, a0, b0, b1, a1, na, nb, nb, na, r, g, b, a)
            }
        }
        // Cap rear (first slice) and front (last slice)
        val first = rings.first()
        val fCenter = Vec3(0f, (slices.first().bottomY + slices.first().shoulderY) * 0.5f, slices.first().z)
        for (k in 0 until ringLen) {
            val kn = (k + 1) % ringLen
            pushTri(out, fCenter, first[kn], first[k], r, g, b, a)
        }
        val last = rings.last()
        val lCenter = Vec3(0f, (slices.last().bottomY + slices.last().shoulderY) * 0.5f, slices.last().z)
        for (k in 0 until ringLen) {
            val kn = (k + 1) % ringLen
            pushTri(out, lCenter, last[k], last[kn], r, g, b, a)
        }
    }

    /**
     * Full-screen NDC quad for HDR bloom + ACES filmic post-processing pass.
     */
    fun buildFullscreenQuad(): GpuMesh {
        val data = floatArrayOf(
            -1f, -1f,  1f, -1f,  1f,  1f,
            -1f, -1f,  1f,  1f, -1f,  1f
        )
        return uploadInterleaved(data, 2, listOf(2))
    }

    /**
     * Sky dome sphere
     */
    fun buildSkyDome(radius: Float = 960f): GpuMesh = uploadInterleaved(buildSkyDomeFloats(radius), 3, listOf(3))

    internal fun buildSkyDomeFloats(radius: Float = 960f): FloatArray {
        val out = FloatList(8000)
        val rings = 20
        val sectors = 28
        for (i in 0 until rings) {
            val phi0 = (i.toFloat() / rings) * PI.toFloat()
            val phi1 = ((i + 1).toFloat() / rings) * PI.toFloat()
            for (j in 0 until sectors) {
                val th0 = (j.toFloat() / sectors) * 2f * PI.toFloat()
                val th1 = ((j + 1).toFloat() / sectors) * 2f * PI.toFloat()
                fun pt(p: Float, t: Float) = Vec3(
                    radius * sin(p) * cos(t),
                    radius * cos(p),
                    radius * sin(p) * sin(t)
                )
                val v0 = pt(phi0, th0); val v1 = pt(phi1, th0)
                val v2 = pt(phi1, th1); val v3 = pt(phi0, th1)
                for (v in listOf(v0, v2, v1, v0, v3, v2)) {
                    out.add(v.x); out.add(v.y); out.add(v.z)
                }
            }
        }
        return out.toArray()
    }

    /**
     * Rich desert canyon terrain + towering stratified sandstone cliffs +
     * distant monument mesas + boulders + race start/finish gantry arch + trail stakes & scrub!
     */
    fun buildCanyonTerrain(track: DesertTrack): GpuMesh =
        uploadInterleaved(buildTerrainFloats(track), 12, listOf(3, 3, 2, 4))

    internal fun buildTerrainFloats(track: DesertTrack): FloatArray {
        val out = FloatList(if (track.type.isOpenWorld) 1_150_000 else 720_000)
        val segs = track.segmentCount
        val roadInteriorFracs = floatArrayOf(-0.72f, -0.44f, -0.16f, 0.16f, 0.44f, 0.72f)
        val flankRings = floatArrayOf(0f, 2.4f, 6.8f, 15.5f, 29.0f, 48.0f, 74.0f)

        fun pushSmoothTerrainQuad(
            pA0: Vec3, pA1: Vec3, pB0: Vec3, pB1: Vec3,
            nA0: Vec3, nA1: Vec3, nB0: Vec3, nB1: Vec3,
            uvA0: Pair<Float, Float>, uvA1: Pair<Float, Float>,
            uvB0: Pair<Float, Float>, uvB1: Pair<Float, Float>,
            colA: FloatArray, colB: FloatArray
        ) {
            out.addPosNormUvCol(pA0.x, pA0.y, pA0.z, nA0.x, nA0.y, nA0.z, uvA0.first, uvA0.second, colA[0], colA[1], colA[2], colA[3])
            out.addPosNormUvCol(pB0.x, pB0.y, pB0.z, nB0.x, nB0.y, nB0.z, uvB0.first, uvB0.second, colB[0], colB[1], colB[2], colB[3])
            out.addPosNormUvCol(pA1.x, pA1.y, pA1.z, nA1.x, nA1.y, nA1.z, uvA1.first, uvA1.second, colA[0], colA[1], colA[2], colA[3])

            out.addPosNormUvCol(pB0.x, pB0.y, pB0.z, nB0.x, nB0.y, nB0.z, uvB0.first, uvB0.second, colB[0], colB[1], colB[2], colB[3])
            out.addPosNormUvCol(pB1.x, pB1.y, pB1.z, nB1.x, nB1.y, nB1.z, uvB1.first, uvB1.second, colB[0], colB[1], colB[2], colB[3])
            out.addPosNormUvCol(pA1.x, pA1.y, pA1.z, nA1.x, nA1.y, nA1.z, uvA1.first, uvA1.second, colA[0], colA[1], colA[2], colA[3])
        }

        val roadColCenter = track.type.roadColCenter
        val roadColEdge = track.type.roadColEdge
        val cliffColLow = track.type.cliffColLow
        val cliffColHigh = track.type.cliffColHigh

        fun cliffHeight(sVal: Float, lat: Float, side: Int, ring: Int): Float {
            val base = track.getGroundHeight(sVal, lat)
            if (ring == 0) return base
            val ridge = MathUtil.ridgedNoise(sVal * 0.030f + side * 7.3f, ring * 1.45f, 4)
            val mesa = MathUtil.fbm(sVal * 0.014f, side * 3.1f + ring * 0.6f, 4)
            val step = (kotlin.math.floor((ridge * 3.8f)) / 3.8f) * 0.35f + ridge * 0.65f
            return when (track.type) {
                TrackType.DESERT -> {
                    val dune = sin(sVal * 0.025f + side * 1.2f) * 0.5f + 0.5f
                    base + when (ring) {
                        1 -> 0.8f + mesa * 2.8f
                        2 -> 2.8f + dune * 7.5f + mesa * 4.5f
                        3 -> 6.0f + dune * 13.5f + mesa * 7.0f
                        4 -> 8.5f + dune * 18.0f + mesa * 8.0f
                        5 -> 7.5f + dune * 16.0f + mesa * 6.5f
                        else -> 5.0f + mesa * 11.0f
                    }
                }
                TrackType.MOUNTAINS -> {
                    base + when (ring) {
                        1 -> 2.4f + ridge * 6.5f
                        2 -> 10.5f + ridge * 18.5f + mesa * 6.5f
                        3 -> 21.0f + ridge * 30.0f + mesa * 12.0f
                        4 -> 30.0f + ridge * 36.0f + mesa * 16.0f
                        5 -> 26.0f + ridge * 31.0f + mesa * 14.0f
                        else -> 18.0f + ridge * 24.0f
                    }
                }
                TrackType.OFFROAD -> {
                    base + when (ring) {
                        1 -> 1.2f + ridge * 3.0f
                        2 -> 4.2f + mesa * 8.0f + ridge * 3.8f
                        3 -> 8.0f + mesa * 13.0f + ridge * 5.0f
                        4 -> 11.5f + mesa * 17.0f
                        5 -> 9.5f + mesa * 14.0f
                        else -> 6.5f + mesa * 10.0f
                    }
                }
                TrackType.COASTAL -> {
                    if (side > 0) {
                        when (ring) {
                            1 -> base - 0.8f
                            2 -> -3.4f
                            3 -> -5.5f
                            else -> -7.5f
                        }
                    } else {
                        base + when (ring) {
                            1 -> 2.0f + step * 4.8f
                            2 -> 8.5f + step * 14.0f + mesa * 5.5f
                            3 -> 17.5f + step * 24.0f + mesa * 9.0f
                            4 -> 22.0f + step * 26.0f + mesa * 10.0f
                            5 -> 19.0f + ridge * 20.0f
                            else -> 14.0f + ridge * 14.0f
                        }
                    }
                }
                TrackType.CANYON -> {
                    base + when (ring) {
                        1 -> 1.5f + step * 4.0f
                        2 -> 7.8f + step * 13.5f + mesa * 5.5f
                        3 -> 16.5f + step * 23.0f + mesa * 9.5f
                        4 -> 23.0f + step * 27.0f + mesa * 13.0f
                        5 -> 19.5f + step * 22.0f + mesa * 11.0f
                        else -> 14.0f + ridge * 16.0f
                    }
                }
                TrackType.SAVANNA -> {
                    base + when (ring) {
                        1 -> 0.12f + mesa * 0.8f
                        2 -> 0.5f + mesa * 1.8f
                        3 -> 1.2f + mesa * 3.2f
                        4 -> 2.4f + mesa * 5.0f
                        5 -> 2.6f + mesa * 4.8f
                        else -> 2.2f + mesa * 4.0f
                    }
                }
                TrackType.OPEN_ERG -> {
                    val megaDune = sin(sVal * 0.017f + side * 0.9f) * 0.5f + 0.5f
                    base + when (ring) {
                        1 -> 0.22f + megaDune * 1.4f
                        2 -> 1.2f + megaDune * 4.2f + mesa * 2.1f
                        3 -> 3.4f + megaDune * 9.0f + mesa * 4.0f
                        4 -> 5.8f + megaDune * 14.0f + mesa * 5.5f
                        5 -> 5.0f + megaDune * 11.5f + mesa * 4.5f
                        else -> 4.0f + mesa * 8.0f
                    }
                }
                TrackType.OASIS_VALLEY -> {
                    base + when (ring) {
                        1 -> 0.35f + mesa * 1.5f
                        2 -> 1.8f + mesa * 4.0f
                        3 -> 5.0f + mesa * 8.5f + ridge * 2.6f
                        4 -> 9.5f + ridge * 13.0f
                        5 -> 8.5f + ridge * 11.0f
                        else -> 7.0f + mesa * 9.0f
                    }
                }
                TrackType.FOREST -> {
                    base + when (ring) {
                        1 -> 1.0f + mesa * 2.6f
                        2 -> 4.0f + mesa * 7.8f + ridge * 3.2f
                        3 -> 8.8f + mesa * 13.5f + ridge * 5.2f
                        4 -> 13.5f + ridge * 17.0f
                        5 -> 11.5f + ridge * 14.0f
                        else -> 8.5f + mesa * 11.0f
                    }
                }
                TrackType.VOLCANIC -> {
                    base + when (ring) {
                        1 -> 1.8f + ridge * 5.6f
                        2 -> 9.2f + ridge * 17.5f + step * 4.5f
                        3 -> 19.5f + ridge * 28.5f + step * 8.0f
                        4 -> 27.5f + ridge * 34.0f
                        5 -> 23.0f + ridge * 28.0f
                        else -> 16.0f + ridge * 20.0f
                    }
                }
            }
        }

        // Unified 20-column monotonic cross-section (Left Flank 6..1, Left Curb 0, Road 6 interior, Right Curb 0, Right Flank 1..6)
        val cols = 20
        val posGrid = Array(segs) { Array(cols) { Vec3(0f, 0f, 0f) } }
        val normGrid = Array(segs) { Array(cols) { Vec3(0f, 0f, 0f) } }
        val uCols = FloatArray(cols)
        val colColors = Array(cols) { roadColCenter }

        for (k in 0 until cols) {
            when {
                k <= 5 -> {
                    val ring = 6 - k
                    uCols[k] = -ring * 0.60f
                    colColors[k] = if (ring == 1) cliffColLow else cliffColHigh
                }
                k == 6 -> {
                    uCols[k] = 0.0f
                    colColors[k] = roadColEdge
                }
                k in 7..12 -> {
                    val f = roadInteriorFracs[k - 7]
                    uCols[k] = (f + 1.0f) * 0.5f
                    colColors[k] = roadColCenter
                }
                k == 13 -> {
                    uCols[k] = 1.0f
                    colColors[k] = roadColEdge
                }
                else -> {
                    val ring = k - 13
                    uCols[k] = 1.0f + ring * 0.60f
                    colColors[k] = if (track.type == TrackType.COASTAL) roadColEdge else if (ring == 1) cliffColLow else cliffColHigh
                }
            }
        }

        for (i in 0 until segs) {
            val s = track.sampleAtIndex(i)
            for (k in 0 until cols) {
                val lat = when {
                    k <= 5 -> -(s.halfWidth + flankRings[6 - k])
                    k == 6 -> -s.halfWidth
                    k in 7..12 -> roadInteriorFracs[k - 7] * s.halfWidth
                    k == 13 -> s.halfWidth
                    else -> s.halfWidth + flankRings[k - 13]
                }
                val wx = s.center.x + s.right.x * lat
                val wz = s.center.z + s.right.z * lat
                val wy = when {
                    k in 6..13 -> track.getGroundHeight(s.s, lat)
                    k <= 5 -> if (track.type.isOpenWorld) track.getWorldGroundHeight(wx, wz, s) else cliffHeight(s.s, lat, -1, 6 - k)
                    else -> if (track.type.isOpenWorld) track.getWorldGroundHeight(wx, wz, s) else cliffHeight(s.s, lat, 1, k - 13)
                }
                posGrid[i][k] = Vec3(wx, wy, wz)
            }
        }

        // Accumulate area-weighted closed-loop vertex normals across all neighbor quads (zero faceting!)
        for (i in 0 until segs) {
            val iNext = (i + 1) % segs
            for (k in 0 until cols - 1) {
                val pA0 = posGrid[i][k]
                val pB0 = posGrid[i][k + 1]
                val pA1 = posGrid[iNext][k]
                val pB1 = posGrid[iNext][k + 1]

                val n1 = pB0.sub(pA0).cross(pA1.sub(pA0))
                val n2 = pB1.sub(pB0).cross(pA1.sub(pB0))

                normGrid[i][k] = normGrid[i][k].add(n1)
                normGrid[i][k + 1] = normGrid[i][k + 1].add(n1).add(n2)
                normGrid[iNext][k] = normGrid[iNext][k].add(n1).add(n2)
                normGrid[iNext][k + 1] = normGrid[iNext][k + 1].add(n2)
            }
        }
        for (i in 0 until segs) {
            for (k in 0 until cols) {
                val n = normGrid[i][k]
                normGrid[i][k] = if (n.length() > 1e-6f) n.normalized() else Vec3(0f, 1f, 0f)
            }
        }

        // Emit smooth-normal track road + flanks
        for (i in 0 until segs) {
            val iNext = (i + 1) % segs
            val v0 = i * 0.72f
            val v1 = (i + 1) * 0.72f
            for (k in 0 until cols - 1) {
                pushSmoothTerrainQuad(
                    posGrid[i][k], posGrid[iNext][k], posGrid[i][k + 1], posGrid[iNext][k + 1],
                    normGrid[i][k], normGrid[iNext][k], normGrid[i][k + 1], normGrid[iNext][k + 1],
                    uCols[k] to v0, uCols[k] to v1, uCols[k + 1] to v0, uCols[k + 1] to v1,
                    colColors[k], colColors[k + 1]
                )
            }
        }

        // High-resolution 1.76km x 1.76km smooth-normal open-world terrain basin for desert, savanna & oasis!
        if (track.type.isOpenWorld) {
            val gridN = 76
            val halfSpan = 880f
            val stepG = (halfSpan * 2f) / gridN
            val gx = FloatArray(gridN + 1) { -halfSpan + it * stepG }
            val gy = Array(gridN + 1) { FloatArray(gridN + 1) }
            val gn = Array(gridN + 1) { Array(gridN + 1) { Vec3(0f, 1f, 0f) } }
            for (iz in 0..gridN) {
                val wz = gx[iz]
                for (ix in 0..gridN) {
                    val wx = gx[ix]
                    val ns = track.findNearestSample(wx, wz)
                    val absLat = abs(track.signedLateral(ns, wx, wz))
                    val rawH = track.getOpenFloorHeight(wx, wz)
                    val roadClear = MathUtil.smoothstep(ns.halfWidth + 24f, ns.halfWidth + 76f, absLat)
                    gy[iz][ix] = MathUtil.lerp(rawH - 3.8f, rawH, roadClear)
                }
            }
            for (iz in 0..gridN) {
                val zPrev = (iz - 1).coerceAtLeast(0)
                val zNext = (iz + 1).coerceAtMost(gridN)
                val zSpan = stepG * (zNext - zPrev).coerceAtLeast(1)
                for (ix in 0..gridN) {
                    val xPrev = (ix - 1).coerceAtLeast(0)
                    val xNext = (ix + 1).coerceAtMost(gridN)
                    val xSpan = stepG * (xNext - xPrev).coerceAtLeast(1)
                    val nx = (gy[iz][xPrev] - gy[iz][xNext]) / xSpan
                    val nz = (gy[zPrev][ix] - gy[zNext][ix]) / zSpan
                    gn[iz][ix] = Vec3(nx, 1.0f, nz).normalized()
                }
            }
            val cLow = track.type.cliffColLow
            val cHigh = track.type.cliffColHigh
            for (iz in 0 until gridN) {
                val z0 = gx[iz]; val z1 = gx[iz + 1]
                for (ix in 0 until gridN) {
                    val x0 = gx[ix]; val x1 = gx[ix + 1]
                    val p00 = Vec3(x0, gy[iz][ix], z0)
                    val p10 = Vec3(x1, gy[iz][ix + 1], z0)
                    val p01 = Vec3(x0, gy[iz + 1][ix], z1)
                    val p11 = Vec3(x1, gy[iz + 1][ix + 1], z1)
                    val u0 = ix * 0.45f; val u1 = (ix + 1) * 0.45f
                    val v0g = iz * 0.45f; val v1g = (iz + 1) * 0.45f
                    pushSmoothTerrainQuad(
                        p00, p10, p01, p11,
                        gn[iz][ix], gn[iz][ix + 1], gn[iz + 1][ix], gn[iz + 1][ix + 1],
                        u0 to v0g, u1 to v0g, u0 to v1g, u1 to v1g,
                        cLow, cHigh
                    )
                }
            }
        }

        // Distant grounded horizon massifs & mountain ranges
        val mesaRng = Random(1337 + track.type.ordinal * 91)
        val farCount = when (track.type) {
            TrackType.COASTAL -> 14
            TrackType.SAVANNA, TrackType.OPEN_ERG -> 12
            else -> 24
        }
        for (m in 0 until farCount) {
            val ang = if (track.type == TrackType.COASTAL) {
                (m.toFloat() / farCount) * PI.toFloat() + PI.toFloat() * 0.5f
            } else {
                (m / farCount.toFloat()) * 2f * PI.toFloat() + mesaRng.nextFloat() * 0.14f
            }
            val dist = if (track.type == TrackType.SAVANNA || track.type == TrackType.OPEN_ERG) {
                720f + mesaRng.nextFloat() * 200f
            } else {
                540f + mesaRng.nextFloat() * 220f
            }
            val mx = cos(ang) * dist
            val mz = sin(ang) * dist
            val mRad = 44f + mesaRng.nextFloat() * 72f
            val mH = when (track.type) {
                TrackType.MOUNTAINS -> 76f + mesaRng.nextFloat() * 94f
                TrackType.VOLCANIC -> 68f + mesaRng.nextFloat() * 86f
                TrackType.DESERT, TrackType.OPEN_ERG -> 24f + mesaRng.nextFloat() * 34f
                TrackType.SAVANNA -> 18f + mesaRng.nextFloat() * 26f
                TrackType.OFFROAD, TrackType.FOREST -> 36f + mesaRng.nextFloat() * 48f
                else -> 44f + mesaRng.nextFloat() * 68f
            }
            addMesa(out, mx, -28f, mz, mRad, mH, track.type, mesaRng)
        }

        // Safety steel guardrails along sharp mountain, coastal & canyon outer bends
        if (track.type == TrackType.MOUNTAINS || track.type == TrackType.COASTAL || track.type == TrackType.CANYON || track.type == TrackType.FOREST) {
            for (i in 0 until segs step 2) {
                val s0 = track.sampleAtIndex(i)
                val s1 = track.sampleAtIndex(i + 2)
                if (s0.waterDepth > 0.05f || s1.waterDepth > 0.05f) continue
                val turn = s0.right.dot(s1.forward)
                val railRight = turn < -0.052f
                val railLeft = turn > 0.052f
                if (railRight) {
                    val lat0 = s0.halfWidth + 0.55f; val lat1 = s1.halfWidth + 0.55f
                    val p0 = Vec3(s0.center.x + s0.right.x * lat0, track.getGroundHeight(s0.s, lat0), s0.center.z + s0.right.z * lat0)
                    val p1 = Vec3(s1.center.x + s1.right.x * lat1, track.getGroundHeight(s1.s, lat1), s1.center.z + s1.right.z * lat1)
                    addGuardRailSegment(out, p0, p1, s0.right, true)
                }
                if (railLeft) {
                    val lat0 = -(s0.halfWidth + 0.55f); val lat1 = -(s1.halfWidth + 0.55f)
                    val p0 = Vec3(s0.center.x + s0.right.x * lat0, track.getGroundHeight(s0.s, lat0), s0.center.z + s0.right.z * lat0)
                    val p1 = Vec3(s1.center.x + s1.right.x * lat1, track.getGroundHeight(s1.s, lat1), s1.center.z + s1.right.z * lat1)
                    addGuardRailSegment(out, p0, p1, s0.right, false)
                }
            }
        }

        // Biome-specific roadside props: boulders, river rocks, pine trees, acacia trees, oasis palms, scrub & track-aligned markers
        val rng = Random(4209 + track.type.ordinal * 77)
        for (i in 0 until segs step 3) {
            val s = track.sampleAtIndex(i)
            val isWater = s.waterDepth > 0.05f
            val boulderCount = if (isWater) 3 else when (track.type) {
                TrackType.DESERT, TrackType.OPEN_ERG, TrackType.SAVANNA -> 1
                else -> 2
            }
            for (b in 0 until boulderCount) {
                val side = if (track.type == TrackType.COASTAL && !isWater) -1f else if (rng.nextBoolean()) 1f else -1f
                val lat = if (isWater) {
                    (rng.nextFloat() * 1.72f - 0.86f) * s.halfWidth
                } else {
                    side * (s.halfWidth + 0.7f + rng.nextFloat() * 5.2f)
                }
                val r = if (isWater) (0.28f + rng.nextFloat() * 0.56f) else (0.55f + rng.nextFloat() * 2.4f)
                val cx = s.center.x + s.right.x * lat
                val cy = track.getGroundHeight(s.s, lat) + r * 0.25f
                val cz = s.center.z + s.right.z * lat
                addBoulder(out, cx, cy, cz, r, rng)
            }

            // Atlas Mountains, Off-Road & dense Forest: 3D Pine / Cedar trees along shoulders
            if (!isWater && (track.type == TrackType.MOUNTAINS || track.type == TrackType.OFFROAD || track.type == TrackType.FOREST)) {
                val stepFreq = if (track.type == TrackType.FOREST) 3 else 6
                if (i % stepFreq == 0) {
                    for (side in intArrayOf(-1, 1)) {
                        val lat = side * (s.halfWidth + 1.8f + rng.nextFloat() * 7.5f)
                        val tx = s.center.x + s.right.x * lat
                        val ty = track.getGroundHeight(s.s, lat)
                        val tz = s.center.z + s.right.z * lat
                        addPineTree(out, tx, ty, tz, 3.0f + rng.nextFloat() * 3.2f, track.type == TrackType.MOUNTAINS, rng)
                    }
                }
            }

            // Open Wilderness / Savanna: Iconic flat-topped 3D Acacia Trees scattered wide across plains
            if (!isWater && track.type == TrackType.SAVANNA && i % 9 == 0) {
                val side = if (rng.nextBoolean()) 1f else -1f
                val lat = side * (s.halfWidth + 3.2f + rng.nextFloat() * 14.0f)
                val tx = s.center.x + s.right.x * lat
                val ty = track.getGroundHeight(s.s, lat)
                val tz = s.center.z + s.right.z * lat
                addAcaciaTree(out, tx, ty, tz, 3.8f + rng.nextFloat() * 2.2f, rng)
            }

            // Sahara Desert, Open Erg, Oasis Valley & Coastal: Date Palm Trees
            if ((track.type == TrackType.DESERT && (isWater || i % 24 == 0)) ||
                (track.type == TrackType.OPEN_ERG && i % 36 == 0) ||
                (track.type == TrackType.OASIS_VALLEY && (isWater || i % 6 == 0)) ||
                (track.type == TrackType.COASTAL && i % 18 == 0)) {
                val side = if (track.type == TrackType.COASTAL) -1 else if (rng.nextBoolean()) 1 else -1
                val lat = side * (s.halfWidth + 2.2f + rng.nextFloat() * 4.8f)
                val px = s.center.x + s.right.x * lat
                val py = track.getGroundHeight(s.s, lat)
                val pz = s.center.z + s.right.z * lat
                addPalmTree(out, px, py, pz, 4.6f + rng.nextFloat() * 2.4f, rng)
            }

            // Dry scrub & lush grass tufts along shoulders
            val scrubFreq = if (track.type == TrackType.SAVANNA || track.type == TrackType.OASIS_VALLEY) 3 else 6
            if (!isWater && i % scrubFreq == 0 && track.type != TrackType.VOLCANIC) {
                for (side in intArrayOf(-1, 1)) {
                    if (track.type == TrackType.COASTAL && side > 0) continue
                    val lat = side * (s.halfWidth + 0.5f + rng.nextFloat() * 3.5f)
                    val bx = s.center.x + s.right.x * lat
                    val by = track.getGroundHeight(s.s, lat)
                    val bz = s.center.z + s.right.z * lat
                    addScrubBush(out, bx, by, bz, 0.50f + rng.nextFloat() * 0.68f, track.type, rng)
                }
            }

            // Track-aligned timber rally stakes with crisp red/white chevron reflectors
            if (i % 15 == 0) {
                for (side in intArrayOf(-1, 1)) {
                    val lat = side * (s.halfWidth - 0.45f)
                    val px = s.center.x + s.right.x * lat
                    val py = track.getGroundHeight(s.s, lat)
                    val pz = s.center.z + s.right.z * lat
                    addTerrainPropOrientedBox(out, px, py + 0.72f, pz, s.right, s.forward, 0.07f, 0.72f, 0.07f, 0.34f, 0.23f, 0.14f)
                    addTerrainPropOrientedBox(out, px, py + 1.18f, pz, s.right, s.forward, 0.18f, 0.08f, 0.045f, 0.95f, 0.95f, 0.93f)
                    addTerrainPropOrientedBox(out, px, py + 1.36f, pz, s.right, s.forward, 0.18f, 0.09f, 0.045f, 0.88f, 0.14f, 0.10f)
                }
            }
        }

        // Track-aligned Steel Truss Start-Finish Gantry Arch at segment 0
        addStartFinishArch(out, track)

        // Scatter natural open-world trees, palms, rocks & scrub across the vast interior & outer dunes
        if (track.type.isOpenWorld) {
            val openRng = Random(9181 + track.type.ordinal * 113)
            val propCount = when (track.type) {
                TrackType.SAVANNA -> 115
                TrackType.OASIS_VALLEY -> 92
                else -> 72
            }
            for (k in 0 until propCount) {
                val wx = (openRng.nextFloat() - 0.5f) * 1240f
                val wz = (openRng.nextFloat() - 0.5f) * 1240f
                val ns = track.findNearestSample(wx, wz)
                val absLat = abs(track.signedLateral(ns, wx, wz))
                if (absLat < ns.halfWidth + 22f) continue
                val wy = track.getWorldGroundHeight(wx, wz, ns)
                when (track.type) {
                    TrackType.SAVANNA -> {
                        val pick = openRng.nextFloat()
                        when {
                            pick < 0.34f -> addAcaciaTree(out, wx, wy, wz, 4.2f + openRng.nextFloat() * 2.8f, openRng)
                            pick < 0.78f -> addScrubBush(out, wx, wy, wz, 0.75f + openRng.nextFloat() * 0.95f, track.type, openRng)
                            else -> addBoulder(out, wx, wy + 0.35f, wz, 1.0f + openRng.nextFloat() * 2.2f, openRng)
                        }
                    }
                    TrackType.OASIS_VALLEY -> {
                        val pick = openRng.nextFloat()
                        when {
                            pick < 0.42f -> addPalmTree(out, wx, wy, wz, 5.2f + openRng.nextFloat() * 2.8f, openRng)
                            pick < 0.76f -> addScrubBush(out, wx, wy, wz, 0.65f + openRng.nextFloat() * 0.85f, track.type, openRng)
                            else -> addBoulder(out, wx, wy + 0.3f, wz, 0.9f + openRng.nextFloat() * 2.0f, openRng)
                        }
                    }
                    else -> { // DESERT / OPEN_ERG
                        val pick = openRng.nextFloat()
                        when {
                            pick < 0.22f -> addPalmTree(out, wx, wy, wz, 4.8f + openRng.nextFloat() * 2.4f, openRng)
                            pick < 0.58f -> addBoulder(out, wx, wy + 0.3f, wz, 0.9f + openRng.nextFloat() * 2.6f, openRng)
                            else -> addScrubBush(out, wx, wy, wz, 0.55f + openRng.nextFloat() * 0.7f, track.type, openRng)
                        }
                    }
                }
            }
        }

        return out.toArray()
    }

    private fun addTerrainPropTube(
        out: FloatList,
        p0: Vec3, p1: Vec3, r0: Float, r1: Float, segs: Int,
        r: Float, g: Float, b: Float, a: Float = -1.0f,
        capEnds: Boolean = false
    ) {
        val axisVec = p1.sub(p0)
        if (axisVec.length() < 1e-4f) return
        val axis = axisVec.normalized()
        val ref = if (abs(axis.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        val u = axis.cross(ref).normalized()
        val v = axis.cross(u).normalized()
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * 2f * PI.toFloat()
            val a1 = ((i + 1).toFloat() / segs) * 2f * PI.toFloat()
            val d0 = u.mul(cos(a0)).add(v.mul(sin(a0)))
            val d1 = u.mul(cos(a1)).add(v.mul(sin(a1)))
            val q0 = p0.add(d0.mul(r0))
            val q1 = p1.add(d0.mul(r1))
            val q2 = p1.add(d1.mul(r1))
            val q3 = p0.add(d1.mul(r0))
            out.addPosNormUvCol(q0.x, q0.y, q0.z, d0.x, d0.y, d0.z, 0f, 0f, r, g, b, a)
            out.addPosNormUvCol(q1.x, q1.y, q1.z, d0.x, d0.y, d0.z, 0f, 1f, r, g, b, a)
            out.addPosNormUvCol(q2.x, q2.y, q2.z, d1.x, d1.y, d1.z, 1f, 1f, r, g, b, a)
            out.addPosNormUvCol(q0.x, q0.y, q0.z, d0.x, d0.y, d0.z, 0f, 0f, r, g, b, a)
            out.addPosNormUvCol(q2.x, q2.y, q2.z, d1.x, d1.y, d1.z, 1f, 1f, r, g, b, a)
            out.addPosNormUvCol(q3.x, q3.y, q3.z, d1.x, d1.y, d1.z, 1f, 0f, r, g, b, a)
            if (capEnds) {
                val nBot = axis.mul(-1f)
                out.addPosNormUvCol(p0.x, p0.y, p0.z, nBot.x, nBot.y, nBot.z, 0f, 0f, r * 0.85f, g * 0.85f, b * 0.85f, a)
                out.addPosNormUvCol(q3.x, q3.y, q3.z, nBot.x, nBot.y, nBot.z, 1f, 0f, r * 0.85f, g * 0.85f, b * 0.85f, a)
                out.addPosNormUvCol(q0.x, q0.y, q0.z, nBot.x, nBot.y, nBot.z, 0f, 1f, r * 0.85f, g * 0.85f, b * 0.85f, a)
                out.addPosNormUvCol(p1.x, p1.y, p1.z, axis.x, axis.y, axis.z, 0f, 0f, r * 0.85f, g * 0.85f, b * 0.85f, a)
                out.addPosNormUvCol(q1.x, q1.y, q1.z, axis.x, axis.y, axis.z, 1f, 0f, r * 0.85f, g * 0.85f, b * 0.85f, a)
                out.addPosNormUvCol(q2.x, q2.y, q2.z, axis.x, axis.y, axis.z, 0f, 1f, r * 0.85f, g * 0.85f, b * 0.85f, a)
            }
        }
    }

    private fun addTerrainPropOrientedBox(
        out: FloatList,
        cx: Float, cy: Float, cz: Float,
        right: Vec3, fwd: Vec3,
        halfW: Float, halfH: Float, halfD: Float,
        r: Float, g: Float, b: Float, a: Float = -1.0f
    ) {
        fun pt(sx: Float, sy: Float, sz: Float) = Vec3(
            cx + right.x * sx + fwd.x * sz,
            cy + sy,
            cz + right.z * sx + fwd.z * sz
        )
        val p000 = pt(-halfW, -halfH, -halfD); val p100 = pt(halfW, -halfH, -halfD)
        val p110 = pt(halfW,  halfH, -halfD); val p010 = pt(-halfW, halfH, -halfD)
        val p001 = pt(-halfW, -halfH,  halfD); val p101 = pt(halfW, -halfH,  halfD)
        val p111 = pt(halfW,  halfH,  halfD); val p011 = pt(-halfW, halfH,  halfD)
        fun t(p1: Vec3, p2: Vec3, p3: Vec3) {
            val n = p2.sub(p1).cross(p3.sub(p1)).normalized()
            out.addPosNormUvCol(p1.x, p1.y, p1.z, n.x, n.y, n.z, 0f, 0f, r, g, b, a)
            out.addPosNormUvCol(p2.x, p2.y, p2.z, n.x, n.y, n.z, 0f, 0f, r, g, b, a)
            out.addPosNormUvCol(p3.x, p3.y, p3.z, n.x, n.y, n.z, 0f, 0f, r, g, b, a)
        }
        t(p001, p101, p111); t(p001, p111, p011)
        t(p100, p000, p010); t(p100, p010, p110)
        t(p011, p111, p110); t(p011, p110, p010)
        t(p000, p100, p101); t(p000, p101, p001)
        t(p101, p100, p110); t(p101, p110, p111)
        t(p000, p001, p011); t(p000, p011, p010)
    }

    private fun addAcaciaTree(out: FloatList, cx: Float, cy: Float, cz: Float, height: Float, rng: Random) {
        // Multi-segment gnarled tubular trunk splitting into 3 umbrella limbs & layered canopy pads
        val leanX = (rng.nextFloat() - 0.5f) * 0.9f
        val leanZ = (rng.nextFloat() - 0.5f) * 0.9f
        val pBase = Vec3(cx, cy - 0.15f, cz)
        val pMid = Vec3(cx + leanX * 0.45f, cy + height * 0.48f, cz + leanZ * 0.45f)
        val pFork = Vec3(cx + leanX * 0.72f, cy + height * 0.70f, cz + leanZ * 0.72f)
        addTerrainPropTube(out, pBase, pMid, 0.24f, 0.17f, 6, 0.34f, 0.23f, 0.14f)
        addTerrainPropTube(out, pMid, pFork, 0.17f, 0.12f, 6, 0.32f, 0.22f, 0.13f)

        val gR = 0.20f + rng.nextFloat() * 0.08f
        val gG = 0.40f + rng.nextFloat() * 0.10f
        val gB = 0.12f + rng.nextFloat() * 0.05f
        val padCount = 3
        val baseAng = rng.nextFloat() * 2f * PI.toFloat()
        for (p in 0 until padCount) {
            val pa = baseAng + p * 2.094f + (rng.nextFloat() - 0.5f) * 0.35f
            val reach = if (p == 0) 0.45f else height * (0.34f + rng.nextFloat() * 0.16f)
            val padY = cy + height * (0.86f + p * 0.06f)
            val padX = pFork.x + cos(pa) * reach
            val padZ = pFork.z + sin(pa) * reach
            val padCenter = Vec3(padX, padY, padZ)
            addTerrainPropTube(out, pFork, padCenter, 0.09f, 0.05f, 5, 0.30f, 0.20f, 0.12f)

            val padR = height * (0.42f + (2 - p) * 0.12f + rng.nextFloat() * 0.10f)
            val sides = 10
            val topCenter = Vec3(padX, padY + 0.46f, padZ)
            val botCenter = Vec3(padX, padY - 0.16f, padZ)
            val ring = Array(sides) { i ->
                val a = (i / sides.toFloat()) * 2f * PI.toFloat()
                val w = 0.82f + rng.nextFloat() * 0.34f
                Vec3(padX + cos(a) * padR * w, padY + (rng.nextFloat() - 0.5f) * 0.14f, padZ + sin(a) * padR * w)
            }
            for (i in 0 until sides) {
                val a = ring[i]
                val b = ring[(i + 1) % sides]
                val n1 = b.sub(a).cross(topCenter.sub(a)).normalized()
                out.addPosNormUvCol(a.x, a.y, a.z, n1.x, n1.y, n1.z, 0f, 0f, gR, gG, gB, -1.0f)
                out.addPosNormUvCol(b.x, b.y, b.z, n1.x, n1.y, n1.z, 0f, 0f, gR, gG, gB, -1.0f)
                out.addPosNormUvCol(topCenter.x, topCenter.y, topCenter.z, n1.x, n1.y, n1.z, 0f, 0f, gR * 1.24f, gG * 1.20f, gB * 1.05f, -1.0f)

                val n2 = a.sub(b).cross(botCenter.sub(b)).normalized()
                out.addPosNormUvCol(b.x, b.y, b.z, n2.x, n2.y, n2.z, 0f, 0f, gR * 0.60f, gG * 0.62f, gB * 0.58f, -1.0f)
                out.addPosNormUvCol(a.x, a.y, a.z, n2.x, n2.y, n2.z, 0f, 0f, gR * 0.60f, gG * 0.62f, gB * 0.58f, -1.0f)
                out.addPosNormUvCol(botCenter.x, botCenter.y, botCenter.z, n2.x, n2.y, n2.z, 0f, 0f, gR * 0.52f, gG * 0.54f, gB * 0.50f, -1.0f)
            }
        }
    }

    private fun addPineTree(out: FloatList, cx: Float, cy: Float, cz: Float, height: Float, snowy: Boolean, rng: Random) {
        // Tapered tubular cedar bark trunk + 5 jagged multi-branch conifer needle tiers
        addTerrainPropTube(
            out,
            Vec3(cx, cy - 0.18f, cz),
            Vec3(cx, cy + height * 0.72f, cz),
            0.22f, 0.06f, 7,
            0.29f, 0.19f, 0.11f
        )
        val gR = 0.08f + rng.nextFloat() * 0.05f
        val gG = 0.28f + rng.nextFloat() * 0.12f
        val gB = 0.10f + rng.nextFloat() * 0.05f
        val sides = 10
        for (tier in 0..4) {
            val frac = tier / 4.0f
            val baseY = cy + height * (0.18f + frac * 0.58f)
            val tierH = height * (0.31f - frac * 0.09f)
            val rad = height * (0.31f - frac * 0.175f)
            val tip = Vec3(cx, baseY + tierH, cz)
            val angleOff = tier * 0.42f + rng.nextFloat() * 0.25f
            val shade = 0.82f + frac * 0.28f
            val isFrost = snowy && tier >= 3
            val r = if (isFrost) 0.86f else gR * shade
            val g = if (isFrost) 0.91f else gG * shade
            val b = if (isFrost) 0.96f else gB * shade
            val ring = Array(sides) { i ->
                val a = (i / sides.toFloat()) * 2f * PI.toFloat() + angleOff
                val jag = if (i % 2 == 0) (1.06f + rng.nextFloat() * 0.16f) else (0.76f + rng.nextFloat() * 0.14f)
                val droop = if (i % 2 == 0) -0.06f * height * (1f - frac * 0.5f) else 0.02f * height
                Vec3(cx + cos(a) * rad * jag, baseY + droop, cz + sin(a) * rad * jag)
            }
            for (i in 0 until sides) {
                val p0 = ring[i]
                val p1 = ring[(i + 1) % sides]
                val n = p1.sub(p0).cross(tip.sub(p0)).normalized()
                val tipMul = if (isFrost) 1.06f else 1.22f
                out.addPosNormUvCol(p0.x, p0.y, p0.z, n.x, n.y, n.z, 0f, 0f, r * 0.88f, g * 0.88f, b * 0.88f, -1.0f)
                out.addPosNormUvCol(p1.x, p1.y, p1.z, n.x, n.y, n.z, 0f, 0f, r * 0.88f, g * 0.88f, b * 0.88f, -1.0f)
                out.addPosNormUvCol(tip.x, tip.y, tip.z, n.x, n.y, n.z, 0f, 0f, (r * tipMul).coerceAtMost(1f), (g * tipMul).coerceAtMost(1f), (b * tipMul).coerceAtMost(1f), -1.0f)
            }
        }
    }

    private fun addPalmTree(out: FloatList, cx: Float, cy: Float, cz: Float, height: Float, rng: Random) {
        // Curved 6-segment circular ringed palm trunk + coconut cluster + 12 arched 3-segment fronds
        val leanX = (rng.nextFloat() - 0.5f) * 1.35f
        val leanZ = (rng.nextFloat() - 0.5f) * 1.35f
        val segs = 6
        var prevPt = Vec3(cx, cy - 0.12f, cz)
        var prevRad = 0.22f
        for (i in 1..segs) {
            val t = i.toFloat() / segs
            val curPt = Vec3(cx + leanX * t * t, cy + height * t, cz + leanZ * t * t)
            val curRad = MathUtil.lerp(0.20f, 0.105f, t)
            val barkTone = if (i % 2 == 0) 0.90f else 1.06f
            addTerrainPropTube(out, prevPt, curPt, prevRad, curRad, 7, 0.42f * barkTone, 0.28f * barkTone, 0.16f * barkTone)
            prevPt = curPt
            prevRad = curRad
        }
        // Small coconut cluster right beneath crown
        for (c in 0 until 4) {
            val ca = c * 1.57f + rng.nextFloat() * 0.4f
            addTerrainPropBox(out, prevPt.x + cos(ca) * 0.16f, prevPt.y - 0.14f, prevPt.z + sin(ca) * 0.16f, 0.14f, 0.16f, 0.14f, 0.28f, 0.18f, 0.08f)
        }
        val fronds = 12
        for (f in 0 until fronds) {
            val ang = (f / fronds.toFloat()) * 2f * PI.toFloat() + rng.nextFloat() * 0.16f
            val len = 2.35f + rng.nextFloat() * 0.95f
            val liftY = if (f % 3 == 0) 0.65f else 0.42f
            val midDrop = if (f % 2 == 0) -0.25f else 0.05f
            val tipDrop = if (f % 2 == 0) -1.05f else -0.52f
            val sx = -sin(ang); val sz = cos(ang)
            val dx = cos(ang); val dz = sin(ang)

            val pMid1 = Vec3(prevPt.x + dx * (len * 0.38f), prevPt.y + liftY, prevPt.z + dz * (len * 0.38f))
            val pMid2 = Vec3(prevPt.x + dx * (len * 0.72f), prevPt.y + midDrop, prevPt.z + dz * (len * 0.72f))
            val pTip = Vec3(prevPt.x + dx * len, prevPt.y + tipDrop, prevPt.z + dz * len)

            val b0 = Vec3(prevPt.x + sx * 0.14f, prevPt.y, prevPt.z + sz * 0.14f)
            val b1 = Vec3(prevPt.x - sx * 0.14f, prevPt.y, prevPt.z - sz * 0.14f)
            val m10 = Vec3(pMid1.x + sx * 0.30f, pMid1.y - 0.08f, pMid1.z + sz * 0.30f)
            val m11 = Vec3(pMid1.x - sx * 0.30f, pMid1.y - 0.08f, pMid1.z - sz * 0.30f)
            val m20 = Vec3(pMid2.x + sx * 0.22f, pMid2.y - 0.10f, pMid2.z + sz * 0.22f)
            val m21 = Vec3(pMid2.x - sx * 0.22f, pMid2.y - 0.10f, pMid2.z - sz * 0.22f)

            val gr = 0.15f + rng.nextFloat() * 0.08f
            val gg = 0.43f + rng.nextFloat() * 0.14f
            val gb = 0.13f + rng.nextFloat() * 0.04f

            fun frondQuad(a0: Vec3, a1: Vec3, c0: Vec3, c1: Vec3, shadeA: Float, shadeC: Float) {
                val n = a1.sub(a0).cross(c0.sub(a0)).normalized()
                out.addPosNormUvCol(a0.x, a0.y, a0.z, n.x, n.y, n.z, 0f, 0f, gr * shadeA, gg * shadeA, gb * shadeA, -1.0f)
                out.addPosNormUvCol(a1.x, a1.y, a1.z, n.x, n.y, n.z, 0f, 0f, gr * shadeA, gg * shadeA, gb * shadeA, -1.0f)
                out.addPosNormUvCol(c0.x, c0.y, c0.z, n.x, n.y, n.z, 0f, 0f, gr * shadeC, gg * shadeC, gb * shadeC, -1.0f)
                out.addPosNormUvCol(a1.x, a1.y, a1.z, n.x, n.y, n.z, 0f, 0f, gr * shadeA, gg * shadeA, gb * shadeA, -1.0f)
                out.addPosNormUvCol(c1.x, c1.y, c1.z, n.x, n.y, n.z, 0f, 0f, gr * shadeC, gg * shadeC, gb * shadeC, -1.0f)
                out.addPosNormUvCol(c0.x, c0.y, c0.z, n.x, n.y, n.z, 0f, 0f, gr * shadeC, gg * shadeC, gb * shadeC, -1.0f)
            }
            frondQuad(b0, b1, m10, m11, 0.82f, 1.0f)
            frondQuad(m10, m11, m20, m21, 1.0f, 1.12f)
            val nt = m21.sub(m20).cross(pTip.sub(m20)).normalized()
            out.addPosNormUvCol(m20.x, m20.y, m20.z, nt.x, nt.y, nt.z, 0f, 0f, gr * 1.10f, gg * 1.10f, gb * 1.05f, -1.0f)
            out.addPosNormUvCol(m21.x, m21.y, m21.z, nt.x, nt.y, nt.z, 0f, 0f, gr * 1.10f, gg * 1.10f, gb * 1.05f, -1.0f)
            out.addPosNormUvCol(pTip.x, pTip.y, pTip.z, nt.x, nt.y, nt.z, 0f, 0f, gr * 1.26f, gg * 1.22f, gb * 1.08f, -1.0f)
        }
    }

    private fun addTerrainPropBox(
        out: FloatList, cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float
    ) {
        val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
        val v000 = Vec3(cx - hx, cy - hy, cz - hz); val v100 = Vec3(cx + hx, cy - hy, cz - hz)
        val v110 = Vec3(cx + hx, cy + hy, cz - hz); val v010 = Vec3(cx - hx, cy + hy, cz - hz)
        val v001 = Vec3(cx - hx, cy - hy, cz + hz); val v101 = Vec3(cx + hx, cy - hy, cz + hz)
        val v111 = Vec3(cx + hx, cy + hy, cz + hz); val v011 = Vec3(cx - hx, cy + hy, cz + hz)
        fun t(p1: Vec3, p2: Vec3, p3: Vec3) {
            val n = p2.sub(p1).cross(p3.sub(p1)).normalized()
            out.addPosNormUvCol(p1.x, p1.y, p1.z, n.x, n.y, n.z, 0f, 0f, r, g, b, -1.0f)
            out.addPosNormUvCol(p2.x, p2.y, p2.z, n.x, n.y, n.z, 0f, 0f, r, g, b, -1.0f)
            out.addPosNormUvCol(p3.x, p3.y, p3.z, n.x, n.y, n.z, 0f, 0f, r, g, b, -1.0f)
        }
        t(v001, v101, v111); t(v001, v111, v011)
        t(v100, v000, v010); t(v100, v010, v110)
        t(v011, v111, v110); t(v011, v110, v010)
        t(v000, v100, v101); t(v000, v101, v001)
        t(v101, v100, v110); t(v101, v110, v111)
        t(v000, v001, v011); t(v000, v011, v010)
    }

    private fun addStartFinishArch(out: FloatList, track: DesertTrack) {
        // Track-aligned steel space-frame rally gantry truss towers + banner + starting lights
        val s = track.sampleAtIndex(0)
        val span = s.halfWidth + 1.0f
        val baseY = s.center.y
        val topY = baseY + 8.4f
        val colSteel = floatArrayOf(0.32f, 0.34f, 0.36f)
        val colFoot = floatArrayOf(0.48f, 0.48f, 0.46f)

        val lx = s.center.x - s.right.x * span; val lz = s.center.z - s.right.z * span
        val rx = s.center.x + s.right.x * span; val rz = s.center.z + s.right.z * span

        // Concrete tower footings + 4-chord brushed-steel truss legs on both sides
        for (pair in arrayOf(lx to lz, rx to rz)) {
            val px = pair.first; val pz = pair.second
            addTerrainPropOrientedBox(out, px, baseY + 0.35f, pz, s.right, s.forward, 0.72f, 0.42f, 0.72f, colFoot[0], colFoot[1], colFoot[2])
            for (dx in floatArrayOf(-0.42f, 0.42f)) {
                for (dz in floatArrayOf(-0.42f, 0.42f)) {
                    val cx = px + s.right.x * dx + s.forward.x * dz
                    val cz = pz + s.right.z * dx + s.forward.z * dz
                    addTerrainPropTube(out, Vec3(cx, baseY + 0.3f, cz), Vec3(cx, topY + 0.6f, cz), 0.09f, 0.08f, 6, colSteel[0], colSteel[1], colSteel[2])
                }
            }
            for (h in floatArrayOf(1.6f, 3.8f, 6.0f, 8.2f)) {
                val pF1 = Vec3(px + s.right.x * 0.42f + s.forward.x * 0.42f, baseY + h, pz + s.right.z * 0.42f + s.forward.z * 0.42f)
                val pF2 = Vec3(px - s.right.x * 0.42f + s.forward.x * 0.42f, baseY + h, pz - s.right.z * 0.42f + s.forward.z * 0.42f)
                val pB1 = Vec3(px + s.right.x * 0.42f - s.forward.x * 0.42f, baseY + h, pz + s.right.z * 0.42f - s.forward.z * 0.42f)
                val pB2 = Vec3(px - s.right.x * 0.42f - s.forward.x * 0.42f, baseY + h, pz - s.right.z * 0.42f - s.forward.z * 0.42f)
                addTerrainPropTube(out, pF1, pF2, 0.055f, 0.055f, 5, colSteel[0], colSteel[1], colSteel[2])
                addTerrainPropTube(out, pB1, pB2, 0.055f, 0.055f, 5, colSteel[0], colSteel[1], colSteel[2])
                addTerrainPropTube(out, pF1, pB1, 0.055f, 0.055f, 5, colSteel[0], colSteel[1], colSteel[2])
                addTerrainPropTube(out, pF2, pB2, 0.055f, 0.055f, 5, colSteel[0], colSteel[1], colSteel[2])
            }
        }

        // Overhead steel bridge truss chords + segmented checkered & emerald/gold GHAITH banner
        addTerrainPropTube(out, Vec3(lx, topY + 0.65f, lz), Vec3(rx, topY + 0.65f, rz), 0.11f, 0.11f, 6, colSteel[0], colSteel[1], colSteel[2])
        addTerrainPropTube(out, Vec3(lx, topY - 0.65f, lz), Vec3(rx, topY - 0.65f, rz), 0.11f, 0.11f, 6, colSteel[0], colSteel[1], colSteel[2])
        val segs = 14
        val halfSegW = (span / segs) * 0.96f
        for (i in 0 until segs) {
            val t = (i + 0.5f) / segs
            val cx = MathUtil.lerp(lx, rx, t)
            val cz = MathUtil.lerp(lz, rz, t)
            val isCenter = (i in 5..8)
            val isRed = (i % 2 == 0)
            val cr = if (isCenter) 0.12f else if (isRed) 0.86f else 0.96f
            val cg = if (isCenter) 0.48f else if (isRed) 0.14f else 0.95f
            val cb = if (isCenter) 0.24f else if (isRed) 0.11f else 0.92f
            addTerrainPropOrientedBox(out, cx, topY, cz, s.right, s.forward, halfSegW, 0.50f, 0.24f, cr, cg, cb)
            if (isCenter) {
                // Gold emblem stripe across center header
                addTerrainPropOrientedBox(out, cx, topY + 0.36f, cz, s.right, s.forward, halfSegW * 0.95f, 0.08f, 0.26f, 0.92f, 0.72f, 0.18f)
            }
        }
        // Hanging 5-pod starting signal gantry housing
        addTerrainPropOrientedBox(out, s.center.x, topY - 0.92f, s.center.z, s.right, s.forward, 1.45f, 0.24f, 0.18f, 0.10f, 0.11f, 0.12f)
        for (p in -2..2) {
            val px = s.center.x + s.right.x * (p * 0.52f)
            val pz = s.center.z + s.right.z * (p * 0.52f)
            addTerrainPropOrientedBox(out, px, topY - 0.92f, pz, s.right, s.forward, 0.12f, 0.12f, 0.20f, 0.88f, 0.14f, 0.08f)
        }
    }

    private fun addGuardRailSegment(
        out: FloatList,
        p0: Vec3, p1: Vec3,
        right: Vec3,
        isOuterRight: Boolean
    ) {
        val fwd = p1.sub(p0).normalized()
        val rVec = if (isOuterRight) right else right.mul(-1f)
        // Weathered galvanized steel I-post at segment start + horizontal dual W-beam rail
        addTerrainPropOrientedBox(out, p0.x, p0.y + 0.42f, p0.z, rVec, fwd, 0.06f, 0.46f, 0.07f, 0.32f, 0.34f, 0.36f)
        val mid = Vec3((p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f + 0.64f, (p0.z + p1.z) * 0.5f)
        val halfLen = p1.sub(p0).length() * 0.52f
        addTerrainPropOrientedBox(out, mid.x, mid.y, mid.z, rVec, fwd, 0.04f, 0.16f, halfLen, 0.68f, 0.70f, 0.72f)
        addTerrainPropOrientedBox(out, p0.x, p0.y + 0.66f, p0.z, rVec, fwd, 0.065f, 0.07f, 0.08f, 0.90f, 0.22f, 0.12f)
    }

    private fun addScrubBush(out: FloatList, cx: Float, cy: Float, cz: Float, scale: Float, type: TrackType, rng: Random) {
        val (baseR, baseG, baseB) = when (type) {
            TrackType.FOREST, TrackType.OASIS_VALLEY -> Triple(0.13f, 0.42f, 0.13f)
            TrackType.OFFROAD, TrackType.MOUNTAINS -> Triple(0.18f, 0.40f, 0.15f)
            TrackType.SAVANNA -> Triple(0.36f, 0.44f, 0.16f)
            TrackType.DESERT, TrackType.OPEN_ERG -> Triple(0.44f, 0.40f, 0.19f)
            else -> Triple(0.26f, 0.36f, 0.17f)
        }
        val branches = 8
        for (b in 0 until branches) {
            val ang = (b / branches.toFloat()) * 2f * PI.toFloat() + rng.nextFloat() * 0.45f
            val h = scale * (0.58f + rng.nextFloat() * 0.68f)
            val spread = scale * (0.38f + rng.nextFloat() * 0.28f)
            val tip = Vec3(cx + cos(ang) * spread, cy + h, cz + sin(ang) * spread)
            val b0 = Vec3(cx - sin(ang) * 0.18f * scale, cy, cz + cos(ang) * 0.18f * scale)
            val b1 = Vec3(cx + sin(ang) * 0.18f * scale, cy, cz - cos(ang) * 0.18f * scale)
            val n = b1.sub(b0).cross(tip.sub(b0)).normalized()
            val gr = baseR + rng.nextFloat() * 0.08f
            val gg = baseG + rng.nextFloat() * 0.10f
            val gb = baseB + rng.nextFloat() * 0.05f
            out.addPosNormUvCol(b0.x, b0.y, b0.z, n.x, n.y, n.z, 0f, 0f, gr * 0.80f, gg * 0.80f, gb * 0.80f, -1.0f)
            out.addPosNormUvCol(b1.x, b1.y, b1.z, n.x, n.y, n.z, 0f, 0f, gr * 0.80f, gg * 0.80f, gb * 0.80f, -1.0f)
            out.addPosNormUvCol(tip.x, tip.y, tip.z, n.x, n.y, n.z, 0f, 0f, (gr * 1.24f).coerceAtMost(1f), (gg * 1.22f).coerceAtMost(1f), (gb * 1.06f).coerceAtMost(1f), -1.0f)
        }
    }

    private fun addMesa(out: FloatList, cx: Float, baseY: Float, cz: Float, rad: Float, height: Float, type: TrackType, rng: Random) {
        // Multi-tiered grounded horizon mountain massif / geological sandstone butte (14-sided smooth rings)
        val sides = 14
        val isAlpine = (type == TrackType.MOUNTAINS || type == TrackType.VOLCANIC || type == TrackType.FOREST)
        val isRolling = (type == TrackType.SAVANNA || type == TrackType.OPEN_ERG || type == TrackType.DESERT)
        val effH = if (isRolling) height * 0.58f else height
        val radTaper = if (isAlpine) 0.24f else if (isRolling) 0.42f else 0.62f

        val ringAngles = FloatArray(sides) { (it / sides.toFloat()) * 2f * PI.toFloat() }
        val ringWobble = FloatArray(sides) { 0.78f + rng.nextFloat() * 0.44f }

        val skirtY = baseY - 12f
        val midY = baseY + effH * 0.36f
        val topY = baseY + effH

        val ring0 = Array(sides) { i -> Vec3(cx + cos(ringAngles[i]) * rad * 1.95f * ringWobble[i], skirtY, cz + sin(ringAngles[i]) * rad * 1.95f * ringWobble[i]) }
        val ring1 = Array(sides) { i -> Vec3(cx + cos(ringAngles[i]) * rad * 1.24f * ringWobble[i], midY + (rng.nextFloat() - 0.5f) * effH * 0.08f, cz + sin(ringAngles[i]) * rad * 1.24f * ringWobble[i]) }
        val ring2 = Array(sides) { i -> Vec3(cx + cos(ringAngles[i]) * rad * radTaper * ringWobble[i], topY + (rng.nextFloat() - 0.5f) * effH * 0.14f, cz + sin(ringAngles[i]) * rad * radTaper * ringWobble[i]) }
        val apex = Vec3(cx, topY + (if (isAlpine) effH * 0.18f else 1.8f), cz)

        fun mesaRingNorm(p: Vec3, yTilt: Float): Vec3 =
            Vec3(p.x - cx, rad * yTilt, p.z - cz).normalized()

        fun pushMesaBand(low: Array<Vec3>, high: Array<Vec3>, tiltLow: Float, tiltHigh: Float) {
            for (i in 0 until sides) {
                val j = (i + 1) % sides
                val n0 = mesaRingNorm(low[i], tiltLow); val n1 = mesaRingNorm(low[j], tiltLow)
                val n2 = mesaRingNorm(high[i], tiltHigh); val n3 = mesaRingNorm(high[j], tiltHigh)
                out.addPosNormUvCol(low[i].x, low[i].y, low[i].z, n0.x, n0.y, n0.z, 0f, 0f, 0.52f, 0.24f, 0.15f, 1.0f)
                out.addPosNormUvCol(low[j].x, low[j].y, low[j].z, n1.x, n1.y, n1.z, 1f, 0f, 0.52f, 0.24f, 0.15f, 1.0f)
                out.addPosNormUvCol(high[i].x, high[i].y, high[i].z, n2.x, n2.y, n2.z, 0f, 1f, 0.62f, 0.29f, 0.18f, 1.0f)

                out.addPosNormUvCol(low[j].x, low[j].y, low[j].z, n1.x, n1.y, n1.z, 1f, 0f, 0.52f, 0.24f, 0.15f, 1.0f)
                out.addPosNormUvCol(high[j].x, high[j].y, high[j].z, n3.x, n3.y, n3.z, 1f, 1f, 0.62f, 0.29f, 0.18f, 1.0f)
                out.addPosNormUvCol(high[i].x, high[i].y, high[i].z, n2.x, n2.y, n2.z, 0f, 1f, 0.62f, 0.29f, 0.18f, 1.0f)
            }
        }

        pushMesaBand(ring0, ring1, 0.55f, 0.38f)
        pushMesaBand(ring1, ring2, 0.38f, 0.30f)
        for (i in 0 until sides) {
            val j = (i + 1) % sides
            val n2 = mesaRingNorm(ring2[i], 0.55f); val n3 = mesaRingNorm(ring2[j], 0.55f)
            out.addPosNormUvCol(ring2[i].x, ring2[i].y, ring2[i].z, n2.x, n2.y, n2.z, 0f, 0f, 0.66f, 0.34f, 0.20f, 1.0f)
            out.addPosNormUvCol(ring2[j].x, ring2[j].y, ring2[j].z, n3.x, n3.y, n3.z, 1f, 0f, 0.66f, 0.34f, 0.20f, 1.0f)
            out.addPosNormUvCol(apex.x, apex.y, apex.z, 0f, 1f, 0f, 0.5f, 0.5f, 0.68f, 0.35f, 0.21f, 1.0f)
        }
    }

    private fun addBoulder(out: FloatList, cx: Float, cy: Float, cz: Float, radius: Float, rng: Random) {
        // Multi-tiered geodesic stratified rock (32 sculpted triangles receiving triplanar biome rock strata!)
        val sx = radius * (0.85f + rng.nextFloat() * 0.55f)
        val sy = radius * (0.48f + rng.nextFloat() * 0.42f)
        val sz = radius * (0.85f + rng.nextFloat() * 0.55f)
        val sides = 8
        val bot = Vec3(cx, cy - sy * 0.85f, cz)
        val top = Vec3(cx + (rng.nextFloat() - 0.5f) * sx * 0.16f, cy + sy * 1.02f, cz + (rng.nextFloat() - 0.5f) * sz * 0.16f)

        val lowRing = Array(sides) { i ->
            val a = (i / sides.toFloat()) * 2f * PI.toFloat()
            val w = 0.72f + rng.nextFloat() * 0.46f
            Vec3(cx + cos(a) * sx * w, cy - sy * (0.14f + rng.nextFloat() * 0.20f), cz + sin(a) * sz * w)
        }
        val highRing = Array(sides) { i ->
            val a = ((i + 0.35f) / sides.toFloat()) * 2f * PI.toFloat()
            val w = 0.46f + rng.nextFloat() * 0.36f
            Vec3(cx + cos(a) * sx * w, cy + sy * (0.52f + rng.nextFloat() * 0.26f), cz + sin(a) * sz * w)
        }

        for (i in 0 until sides) {
            val j = (i + 1) % sides
            val nLower = lowRing[j].sub(lowRing[i]).cross(highRing[i].sub(lowRing[i])).normalized()
            out.addPosNormUvCol(lowRing[i].x, lowRing[i].y, lowRing[i].z, nLower.x, nLower.y, nLower.z, 0f, 0f, 0.54f, 0.24f, 0.14f, 1.0f)
            out.addPosNormUvCol(lowRing[j].x, lowRing[j].y, lowRing[j].z, nLower.x, nLower.y, nLower.z, 1f, 0f, 0.54f, 0.24f, 0.14f, 1.0f)
            out.addPosNormUvCol(highRing[i].x, highRing[i].y, highRing[i].z, nLower.x, nLower.y, nLower.z, 0f, 1f, 0.62f, 0.29f, 0.18f, 1.0f)

            val nUpper = lowRing[j].sub(highRing[i]).cross(highRing[j].sub(highRing[i])).normalized().let {
                if (it.dot(Vec3(highRing[j].x - cx, highRing[j].y - cy, highRing[j].z - cz)) < 0f) it.mul(-1f) else it
            }
            out.addPosNormUvCol(lowRing[j].x, lowRing[j].y, lowRing[j].z, nUpper.x, nUpper.y, nUpper.z, 1f, 0f, 0.54f, 0.24f, 0.14f, 1.0f)
            out.addPosNormUvCol(highRing[j].x, highRing[j].y, highRing[j].z, nUpper.x, nUpper.y, nUpper.z, 1f, 1f, 0.62f, 0.29f, 0.18f, 1.0f)
            out.addPosNormUvCol(highRing[i].x, highRing[i].y, highRing[i].z, nUpper.x, nUpper.y, nUpper.z, 0f, 1f, 0.62f, 0.29f, 0.18f, 1.0f)

            val nCap = highRing[j].sub(highRing[i]).cross(top.sub(highRing[i])).normalized()
            out.addPosNormUvCol(highRing[i].x, highRing[i].y, highRing[i].z, nCap.x, nCap.y, nCap.z, 0f, 0f, 0.65f, 0.32f, 0.19f, 1.0f)
            out.addPosNormUvCol(highRing[j].x, highRing[j].y, highRing[j].z, nCap.x, nCap.y, nCap.z, 1f, 0f, 0.65f, 0.32f, 0.19f, 1.0f)
            out.addPosNormUvCol(top.x, top.y, top.z, nCap.x, nCap.y, nCap.z, 0.5f, 1f, 0.68f, 0.34f, 0.20f, 1.0f)

            val nBot = lowRing[i].sub(lowRing[j]).cross(bot.sub(lowRing[j])).normalized()
            out.addPosNormUvCol(lowRing[j].x, lowRing[j].y, lowRing[j].z, nBot.x, nBot.y, nBot.z, 0f, 0f, 0.42f, 0.18f, 0.10f, 1.0f)
            out.addPosNormUvCol(lowRing[i].x, lowRing[i].y, lowRing[i].z, nBot.x, nBot.y, nBot.z, 1f, 0f, 0.42f, 0.18f, 0.10f, 1.0f)
            out.addPosNormUvCol(bot.x, bot.y, bot.z, nBot.x, nBot.y, nBot.z, 0.5f, 1f, 0.40f, 0.16f, 0.09f, 1.0f)
        }
    }

    /**
     * Oasis shallow water surface spanning the dipped canyon river crossing.
     */
    fun buildWaterSurface(track: DesertTrack): GpuMesh =
        uploadInterleaved(buildWaterFloats(track), 5, listOf(3, 2))

    internal fun buildWaterFloats(track: DesertTrack): FloatArray {
        val out = FloatList(18000)
        val wy = track.getWaterSurfaceY()
        val segs = track.segmentCount
        val crossCols = 6
        for (i in 0 until segs) {
            val s0 = track.sampleAtIndex(i)
            val s1 = track.sampleAtIndex(i + 1)
            val isCoastal = (track.type == TrackType.COASTAL)
            if (!isCoastal && s0.waterDepth <= 0.01f && s1.waterDepth <= 0.01f) continue
            val w0Left = -(s0.halfWidth + 5.5f)
            val w0Right = if (isCoastal) (s0.halfWidth + 240f) else (s0.halfWidth + 5.5f)
            val w1Left = -(s1.halfWidth + 5.5f)
            val w1Right = if (isCoastal) (s1.halfWidth + 240f) else (s1.halfWidth + 5.5f)
            val v0 = i * 0.5f; val v1 = (i + 1) * 0.5f
            for (c in 0 until crossCols) {
                val u0 = c.toFloat() / crossCols; val u1 = (c + 1).toFloat() / crossCols
                val l0a = MathUtil.lerp(w0Left, w0Right, u0); val l0b = MathUtil.lerp(w0Left, w0Right, u1)
                val l1a = MathUtil.lerp(w1Left, w1Right, u0); val l1b = MathUtil.lerp(w1Left, w1Right, u1)
                out.add(s0.center.x + s0.right.x * l0a); out.add(wy); out.add(s0.center.z + s0.right.z * l0a); out.add(u0); out.add(v0)
                out.add(s0.center.x + s0.right.x * l0b); out.add(wy); out.add(s0.center.z + s0.right.z * l0b); out.add(u1); out.add(v0)
                out.add(s1.center.x + s1.right.x * l1a); out.add(wy); out.add(s1.center.z + s1.right.z * l1a); out.add(u0); out.add(v1)

                out.add(s0.center.x + s0.right.x * l0b); out.add(wy); out.add(s0.center.z + s0.right.z * l0b); out.add(u1); out.add(v0)
                out.add(s1.center.x + s1.right.x * l1b); out.add(wy); out.add(s1.center.z + s1.right.z * l1b); out.add(u1); out.add(v1)
                out.add(s1.center.x + s1.right.x * l1a); out.add(wy); out.add(s1.center.z + s1.right.z * l1a); out.add(u0); out.add(v1)
            }
        }
        return out.toArray()
    }

    /**
     * Authentic Classic Land Rover Defender 110 (1983–2016) Station Wagon:
     *  - Heritage Keswick Olive-Green aluminum body with Limestone Cream Safari Tropical Roof
     *  - Black riveted wheel-arch flares, rear rubber mud flaps, galvanized steel crossmember & red tow shackles
     *  - Iconic 3-piece round Defender taillight clusters (Red brake, Amber blinker, White reverse)
     *  - Off-center rear spare tire on swing-away carrier (leaving screen-left clear for license plate 2234-A-9!)
     *  - Heavy-duty expedition roof rack with twin red jerry cans, desert sand ladders, cargo box & side ladder
     *  - Front winch bull-bar bumper, classic heritage grille, round halogen headlamps & A-pillar air snorkel
     *  - Rear live axle/differential, twin rugged exhaust pipes & rear-left flagpole for tattered red flag
     */
    fun buildPlayerCarBody(): GpuMesh = uploadInterleaved(buildPlayerCarFloats(), 10, listOf(3, 3, 4))

    internal fun buildPlayerCarFloats(): FloatArray {
        val out = FloatList(58000)

        // Authentic classic Defender 110 palette
        val green = floatArrayOf(0.18f, 0.36f, 0.23f, 0.95f)       // Classic Keswick / Coniston Olive Green Metallic
        val greenDark = floatArrayOf(0.13f, 0.27f, 0.17f, 0.92f)
        val creamRoof = floatArrayOf(0.86f, 0.82f, 0.72f, 0.90f)   // Iconic Limestone Cream Safari Roof
        val blackTrim = floatArrayOf(0.10f, 0.11f, 0.11f, 0.48f)   // Matte flares, snorkel, gaskets, rack
        val glass = floatArrayOf(0.05f, 0.08f, 0.10f, 0.75f)       // Deep obsidian sky-mirror tinted glass
        val steel = floatArrayOf(0.68f, 0.70f, 0.70f, 0.72f)       // Galvanized crossmember / hinges / checker plate
        val jerryRed = floatArrayOf(0.78f, 0.14f, 0.09f, 0.90f)
        val lampRed = floatArrayOf(1.0f, 0.07f, 0.02f, 0.0f)
        val lampAmber = floatArrayOf(1.0f, 0.56f, 0.04f, 0.0f)
        val lampWhite = floatArrayOf(0.95f, 0.96f, 1.0f, 0.0f)

        // --- 1. Lower boxy aluminum chassis & tub (extended 110 wheelbase) ---
        pushBox(out, 0f, 0.88f, -0.08f, 1.98f, 0.74f, 4.56f, green[0], green[1], green[2], green[3])
        // Waist beltline molding + lower sill trim strip along both flanks
        for (sx in floatArrayOf(-1.00f, 1.00f)) {
            pushBox(out, sx, 1.24f, -0.22f, 0.05f, 0.06f, 4.28f, greenDark[0], greenDark[1], greenDark[2], greenDark[3])
            pushBox(out, sx, 0.58f, -0.06f, 0.04f, 0.05f, 2.50f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            // Extruded door handles & exposed aluminum hinges (front & rear doors)
            pushBox(out, sx * 1.015f, 1.12f, 0.18f, 0.045f, 0.05f, 0.18f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, sx * 1.015f, 1.12f, -0.78f, 0.045f, 0.05f, 0.18f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            for (hz in floatArrayOf(0.98f, 0.02f)) {
                pushBox(out, sx * 1.01f, 1.18f, hz, 0.04f, 0.055f, 0.09f, steel[0], steel[1], steel[2], steel[3])
                pushBox(out, sx * 1.01f, 0.78f, hz, 0.04f, 0.055f, 0.09f, steel[0], steel[1], steel[2], steel[3])
            }
            // Side vertical door shut lines & front wing intake louver vent
            pushBox(out, sx * 0.998f, 0.92f, 1.02f, 0.02f, 0.64f, 0.022f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, sx * 0.998f, 0.92f, 0.04f, 0.02f, 0.64f, 0.022f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, sx * 0.998f, 0.92f, -0.92f, 0.02f, 0.64f, 0.022f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, sx * 1.005f, 1.08f, 1.56f, 0.03f, 0.14f, 0.28f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        }

        // Underbody dark steel ladder chassis frame rails + tubular sill rock sliders
        pushBox(out, -0.62f, 0.48f, -0.08f, 0.16f, 0.18f, 4.42f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, 0.62f, 0.48f, -0.08f, 0.16f, 0.18f, 4.42f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-1.05f, 0.50f, -1.05f), Vec3(-1.05f, 0.50f, 1.02f), 0.048f, 0.048f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(1.05f, 0.50f, -1.05f), Vec3(1.05f, 0.50f, 1.02f), 0.048f, 0.048f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // --- 2. Upright Station Wagon Greenhouse (110 cabin) ---
        pushBox(out, 0f, 1.60f, -0.62f, 1.90f, 0.72f, 3.42f, green[0], green[1], green[2], green[3])
        pushBox(out, 0f, 1.96f, -0.62f, 1.84f, 0.08f, 3.40f, creamRoof[0], creamRoof[1], creamRoof[2], creamRoof[3])

        // Iconic Limestone Cream / Off-White Tropical Safari Roof (double-skin rounded cap)
        val roofSlices = listOf(
            HullSlice(-2.34f, 1.94f, 2.02f, 2.09f, 2.13f, 0.94f, 0.90f, 0.80f, 0.60f),
            HullSlice(-0.62f, 1.94f, 2.03f, 2.11f, 2.15f, 0.94f, 0.90f, 0.80f, 0.60f),
            HullSlice(1.02f,  1.94f, 2.02f, 2.09f, 2.13f, 0.94f, 0.90f, 0.80f, 0.60f)
        )
        pushLoftedCarHull(out, roofSlices, creamRoof[0], creamRoof[1], creamRoof[2], creamRoof[3])

        // Framed sky-mirror tinted glass windows with authentic black rubber seals & Alpine skylights
        // Rear cargo window + narrow rear quarter panes
        pushBox(out, 0.0f, 1.64f, -2.338f, 1.24f, 0.54f, 0.045f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, 0.0f, 1.64f, -2.345f, 1.16f, 0.48f, 0.045f, glass[0], glass[1], glass[2], glass[3])
        pushBox(out, -0.78f, 1.64f, -2.338f, 0.28f, 0.48f, 0.045f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -0.78f, 1.64f, -2.345f, 0.23f, 0.43f, 0.045f, glass[0], glass[1], glass[2], glass[3])
        pushBox(out,  0.78f, 1.64f, -2.338f, 0.28f, 0.48f, 0.045f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out,  0.78f, 1.64f, -2.345f, 0.23f, 0.43f, 0.045f, glass[0], glass[1], glass[2], glass[3])
        // Alpine curved roof corner skylights
        pushRotatedBox(out, -0.84f, 2.02f, -1.42f, 0.045f, 0.16f, 1.42f, 0f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushRotatedBox(out,  0.84f, 2.02f, -1.42f, 0.045f, 0.16f, 1.42f, 0f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushRotatedBox(out, -0.845f, 2.02f, -1.42f, 0.045f, 0.12f, 1.34f, 0f, glass[0], glass[1], glass[2], glass[3])
        pushRotatedBox(out,  0.845f, 2.02f, -1.42f, 0.045f, 0.12f, 1.34f, 0f, glass[0], glass[1], glass[2], glass[3])
        // Side station wagon windows + rubber gaskets
        for (side in floatArrayOf(-0.956f, 0.956f)) {
            val gSide = side * 1.008f
            pushBox(out, side, 1.64f, -1.46f, 0.036f, 0.52f, 1.40f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, gSide, 1.64f, -1.46f, 0.036f, 0.46f, 1.32f, glass[0], glass[1], glass[2], glass[3])
            pushBox(out, side, 1.64f, -0.18f, 0.036f, 0.52f, 0.92f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, gSide, 1.64f, -0.18f, 0.036f, 0.46f, 0.84f, glass[0], glass[1], glass[2], glass[3])
            pushBox(out, side, 1.64f,  0.66f, 0.036f, 0.52f, 0.62f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, gSide, 1.64f,  0.66f, 0.036f, 0.46f, 0.54f, glass[0], glass[1], glass[2], glass[3])
        }
        // Almost-flat iconic front windshield with exposed external bulkhead hinges & wiper blades
        pushRotatedBox(out, 0f, 1.63f, 1.115f, 1.76f, 0.56f, 0.045f, -0.22f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushRotatedBox(out, 0f, 1.63f, 1.124f, 1.68f, 0.49f, 0.045f, -0.22f, glass[0], glass[1], glass[2], glass[3])
        pushBox(out, -0.78f, 1.30f, 1.16f, 0.09f, 0.08f, 0.08f, steel[0], steel[1], steel[2], steel[3])
        pushBox(out,  0.78f, 1.30f, 1.16f, 0.09f, 0.08f, 0.08f, steel[0], steel[1], steel[2], steel[3])
        pushRotatedBox(out, -0.34f, 1.44f, 1.16f, 0.44f, 0.024f, 0.024f, 0f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushRotatedBox(out,  0.34f, 1.44f, 1.16f, 0.44f, 0.024f, 0.024f, 0f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // --- 3. Rear Door Details (seen 100% of the time!) ---
        pushBox(out, 0.0f, 1.24f, -2.365f, 1.10f, 0.03f, 0.02f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -0.58f, 1.44f, -2.38f, 0.14f, 0.06f, 0.05f, steel[0], steel[1], steel[2], steel[3])
        pushBox(out, -0.58f, 0.86f, -2.38f, 0.14f, 0.06f, 0.05f, steel[0], steel[1], steel[2], steel[3])
        pushBox(out, 0.42f, 1.28f, -2.39f, 0.16f, 0.07f, 0.06f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushRotatedBox(out, 0.18f, 1.48f, -2.38f, 0.46f, 0.03f, 0.03f, 0f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // Screen-LEFT (+X) recessed black backing frame + overhead light bar for license plate 2234-A-9!
        pushBox(out, 0.48f, 0.96f, -2.38f, 0.78f, 0.26f, 0.04f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, 0.48f, 1.11f, -2.41f, 0.24f, 0.05f, 0.07f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // Screen-RIGHT (-X) Full-Size Beadlock Off-Road Spare Tire mounted on heavy swing-away carrier!
        val spareX = -0.44f
        val spareY = 1.28f
        val spareZ = -2.52f
        pushBox(out, -0.68f, 1.10f, -2.40f, 0.52f, 0.08f, 0.10f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushCylinder(out, spareX, spareY, spareZ, 0.44f, 0.28f, 20, 'z', 0.11f, 0.11f, 0.11f, 0.20f)
        for (i in 0 until 16) {
            val a = (i / 16f) * 2f * PI.toFloat()
            val tx = spareX + cos(a) * 0.445f
            val ty = spareY + sin(a) * 0.445f
            pushBox(out, tx, ty, spareZ, 0.068f, 0.068f, 0.27f, 0.16f, 0.15f, 0.14f, 0.20f)
        }
        // Matching beadlock steel spare rim, bolts & 5 spokes
        pushCylinder(out, spareX, spareY, spareZ - 0.125f, 0.25f, 0.05f, 18, 'z', 0.24f, 0.26f, 0.28f, 0.72f)
        pushCylinder(out, spareX, spareY, spareZ - 0.142f, 0.25f, 0.025f, 18, 'z', steel[0], steel[1], steel[2], steel[3])
        pushCylinder(out, spareX, spareY, spareZ - 0.16f, 0.085f, 0.05f, 12, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (i in 0 until 5) {
            val a = (i / 5f) * 2f * PI.toFloat()
            pushTube(out, Vec3(spareX, spareY, spareZ - 0.148f), Vec3(spareX + cos(a) * 0.21f, spareY + sin(a) * 0.21f, spareZ - 0.145f), 0.024f, 0.020f, 6, steel[0], steel[1], steel[2], steel[3])
        }

        // Iconic Classic Defender 3-Piece Round Taillight Clusters
        for (sx in floatArrayOf(-0.88f, 0.88f)) {
            pushCylinder(out, sx, 0.86f, -2.37f, 0.082f, 0.06f, 14, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, sx, 0.86f, -2.40f, 0.066f, 0.04f, 14, 'z', lampRed[0], lampRed[1], lampRed[2], lampRed[3])
            pushCylinder(out, sx, 1.04f, -2.37f, 0.064f, 0.06f, 12, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, sx, 1.04f, -2.40f, 0.050f, 0.04f, 12, 'z', lampAmber[0], lampAmber[1], lampAmber[2], lampAmber[3])
            pushCylinder(out, sx, 0.70f, -2.37f, 0.058f, 0.06f, 12, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, sx, 0.70f, -2.40f, 0.045f, 0.04f, 12, 'z', lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])
        }

        // Galvanized Heavy Steel Rear Crossmember Bumper + Twin Red Recovery D-Ring Shackles + Step
        pushBox(out, 0f, 0.56f, -2.41f, 2.04f, 0.20f, 0.18f, steel[0], steel[1], steel[2], steel[3])
        pushBox(out, 0f, 0.55f, -2.51f, 0.54f, 0.06f, 0.16f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -0.62f, 0.51f, -2.52f, 0.11f, 0.14f, 0.09f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])
        pushBox(out, 0.62f, 0.51f, -2.52f, 0.11f, 0.14f, 0.09f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])

        // Heavy Rubber Mud Flaps behind rear tires
        pushBox(out, -1.04f, 0.36f, -2.04f, 0.42f, 0.40f, 0.035f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, 1.04f, 0.36f, -2.04f, 0.42f, 0.40f, 0.035f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // --- 4. Heavy-Duty Expedition Roof Rack, Jerry Cans, Sand Ladders, LED Bar & Side Ladder ---
        val rY = 2.24f
        pushTube(out, Vec3(-0.88f, rY, -2.24f), Vec3(-0.88f, rY, 0.88f), 0.030f, 0.030f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(0.88f, rY, -2.24f), Vec3(0.88f, rY, 0.88f), 0.030f, 0.030f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-0.88f, rY, -2.24f), Vec3(0.88f, rY, -2.24f), 0.030f, 0.030f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-0.88f, rY, 0.88f), Vec3(0.88f, rY, 0.88f), 0.030f, 0.030f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (lz in floatArrayOf(-2.05f, -1.25f, -0.45f, 0.35f, 0.80f)) {
            pushBox(out, -0.90f, 2.13f, lz, 0.05f, 0.22f, 0.06f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, 0.90f, 2.13f, lz, 0.05f, 0.22f, 0.06f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, 0f, 2.18f, lz, 1.76f, 0.03f, 0.05f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        }
        // Roof-front crisp 6-pod LED off-road light bar
        pushBox(out, 0f, 2.25f, 0.94f, 1.36f, 0.09f, 0.10f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (pod in 0 until 6) {
            val px = -0.52f + pod * 0.208f
            pushCylinder(out, px, 2.25f, 0.99f, 0.036f, 0.03f, 8, 'z', lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])
        }
        // Twin Red Expedition Jerry Cans + caps + Aluminum desert sand tracks w/ cleat ridges + Storage crate
        pushBox(out, 0.50f, 2.34f, -1.62f, 0.34f, 0.26f, 0.48f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])
        pushBox(out, 0.08f, 2.34f, -1.62f, 0.34f, 0.26f, 0.48f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])
        pushCylinder(out, 0.50f, 2.49f, -1.46f, 0.035f, 0.04f, 8, 'y', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushCylinder(out, 0.08f, 2.49f, -1.46f, 0.035f, 0.04f, 8, 'y', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -0.48f, 2.26f, -1.05f, 0.40f, 0.06f, 1.55f, steel[0], steel[1], steel[2], steel[3])
        for (cz in floatArrayOf(-1.60f, -1.25f, -0.90f, -0.55f)) {
            pushBox(out, -0.48f, 2.30f, cz, 0.38f, 0.025f, 0.06f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        }
        pushBox(out, 0.25f, 2.36f, -0.25f, 0.82f, 0.30f, 0.95f, 0.26f, 0.25f, 0.22f, 0.90f)
        pushBox(out, -0.62f, 2.18f, -2.26f, 0.14f, 0.09f, 0.08f, lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])
        pushBox(out, 0.62f, 2.18f, -2.26f, 0.14f, 0.09f, 0.08f, lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])

        // Side-mounted Expedition Access Ladder (right flank, -X)
        pushTube(out, Vec3(-1.05f, 0.72f, -1.88f), Vec3(-1.02f, 2.22f, -1.88f), 0.024f, 0.024f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-1.05f, 0.72f, -1.48f), Vec3(-1.02f, 2.22f, -1.48f), 0.024f, 0.024f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (ry in floatArrayOf(0.95f, 1.25f, 1.55f, 1.85f, 2.12f)) {
            pushTube(out, Vec3(-1.04f, ry, -1.88f), Vec3(-1.04f, ry, -1.48f), 0.018f, 0.018f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        }

        // --- 5. Sculpted Bonnet, Diamond-Plate Wing Guards, Heritage Grille & Winch Bull-Bar ---
        // Multi-step classic Defender center hood dome + cowl louvers
        pushBox(out, 0f, 1.27f, 1.66f, 1.18f, 0.06f, 1.08f, green[0], green[1], green[2], green[3])
        pushBox(out, 0f, 1.31f, 1.62f, 0.88f, 0.05f, 0.94f, greenDark[0], greenDark[1], greenDark[2], greenDark[3])
        pushBox(out, 0f, 1.275f, 1.16f, 0.68f, 0.02f, 0.14f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        // Aluminum diamond-plate wing top protectors on both front fenders
        for (wx in floatArrayOf(-0.77f, 0.77f)) {
            pushBox(out, wx, 1.268f, 1.66f, 0.36f, 0.025f, 0.98f, steel[0], steel[1], steel[2], steel[3])
            for (dz in floatArrayOf(1.28f, 1.48f, 1.68f, 1.88f, 2.04f)) {
                pushBox(out, wx, 1.284f, dz, 0.28f, 0.012f, 0.028f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            }
        }
        // Flat vertical heritage grille & silver Defender badge emblem
        pushBox(out, 0f, 0.90f, 2.22f, 0.96f, 0.44f, 0.05f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (gy in floatArrayOf(0.76f, 0.86f, 0.96f, 1.06f)) {
            pushBox(out, 0f, gy, 2.24f, 0.90f, 0.03f, 0.04f, steel[0], steel[1], steel[2], steel[3])
        }
        pushBox(out, -0.26f, 1.14f, 2.245f, 0.16f, 0.055f, 0.02f, greenDark[0], greenDark[1], greenDark[2], greenDark[3])
        // Classic round headlamps + amber front indicators
        for (fx in floatArrayOf(-0.68f, 0.68f)) {
            pushCylinder(out, fx, 0.94f, 2.22f, 0.145f, 0.07f, 14, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, fx, 0.94f, 2.25f, 0.115f, 0.05f, 14, 'z', lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])
            pushCylinder(out, fx + (if (fx > 0) 0.18f else -0.18f), 0.78f, 2.23f, 0.052f, 0.04f, 10, 'z', lampAmber[0], lampAmber[1], lampAmber[2], lampAmber[3])
        }
        // Heavy Steel Front Winch Bumper + Winch Drum + A-frame Bull-Bar + Auxiliary Spotlights
        pushBox(out, 0f, 0.56f, 2.34f, 2.08f, 0.22f, 0.24f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushCylinder(out, 0f, 0.68f, 2.36f, 0.085f, 0.42f, 10, 'x', steel[0], steel[1], steel[2], steel[3])
        pushBox(out, 0f, 0.66f, 2.47f, 0.14f, 0.08f, 0.05f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])
        pushTube(out, Vec3(-0.56f, 0.66f, 2.40f), Vec3(-0.42f, 1.18f, 2.36f), 0.038f, 0.038f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(0.56f, 0.66f, 2.40f), Vec3(0.42f, 1.18f, 2.36f), 0.038f, 0.038f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-0.42f, 1.18f, 2.36f), Vec3(0.42f, 1.18f, 2.36f), 0.038f, 0.038f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (spx in floatArrayOf(-0.22f, 0.22f)) {
            pushCylinder(out, spx, 1.08f, 2.38f, 0.095f, 0.07f, 12, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, spx, 1.08f, 2.41f, 0.078f, 0.04f, 12, 'z', lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])
        }

        // Raised Black Safari Air Snorkel running up right (-X) A-pillar
        pushBox(out, -1.03f, 1.24f, 1.44f, 0.09f, 0.12f, 0.56f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-1.02f, 1.26f, 1.16f), Vec3(-1.00f, 2.18f, 0.98f), 0.055f, 0.052f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -1.00f, 2.24f, 1.02f, 0.14f, 0.16f, 0.16f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // Classic Side Mirrors on tubular arms
        pushTube(out, Vec3(-0.98f, 1.40f, 0.90f), Vec3(-1.10f, 1.46f, 0.88f), 0.018f, 0.018f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3( 0.98f, 1.40f, 0.90f), Vec3( 1.10f, 1.46f, 0.88f), 0.018f, 0.018f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -1.11f, 1.50f, 0.88f, 0.13f, 0.23f, 0.07f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out,  1.11f, 1.50f, 0.88f, 0.13f, 0.23f, 0.07f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // --- 6. Black Riveted Wheel Arch Flares (Front & Rear) ---
        for (side in floatArrayOf(-1.02f, 1.02f)) {
            for (az in floatArrayOf(1.52f, -1.48f)) {
                pushBox(out, side, 1.03f, az, 0.20f, 0.10f, 0.96f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
                pushBox(out, side, 0.84f, az + 0.44f, 0.20f, 0.34f, 0.10f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
                pushBox(out, side, 0.84f, az - 0.44f, 0.20f, 0.34f, 0.10f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            }
        }

        // --- 7. Rear Solid Live Axle, Differential & Rugged Twin Exhausts ---
        pushTube(out, Vec3(-1.02f, 0.48f, -1.48f), Vec3(1.02f, 0.48f, -1.48f), 0.075f, 0.075f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushCylinder(out, 0.18f, 0.48f, -1.48f, 0.20f, 0.28f, 10, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (ex in floatArrayOf(0.56f, 0.72f)) {
            pushTube(out, Vec3(ex, 0.40f, -2.06f), Vec3(ex, 0.36f, -2.50f), 0.075f, 0.075f, 10, steel[0], steel[1], steel[2], steel[3])
            pushCylinder(out, ex, 0.36f, -2.50f, 0.052f, 0.05f, 8, 'z', 0.03f, 0.03f, 0.03f, 0.48f)
        }

        // --- 8. Tall Flagpole mounted on rear-left (+X) expedition roof rack corner ---
        pushTube(out, Vec3(0.88f, 2.22f, -2.20f), Vec3(0.90f, 3.05f, -2.24f), 0.030f, 0.024f, 6, 0.34f, 0.26f, 0.20f, 0.48f)
        pushTube(out, Vec3(0.90f, 3.05f, -2.24f), Vec3(0.92f, 3.72f, -2.32f), 0.024f, 0.018f, 6, 0.34f, 0.26f, 0.20f, 0.48f)

        return out.toArray()
    }

    /**
     * Builds UV-mapped rear and front license plate quads for the classic Defender 110 ("2234-A-9").
     * Rear plate sits screen-left (+X = +0.48) facing -Z, unobstructed by the spare wheel on screen-right (-X).
     * Winding & UVs are carefully verified so digits read left-to-right from the chase camera!
     */
    fun buildLicensePlatesMesh(): GpuMesh = uploadInterleaved(buildLicensePlatesFloats(), 8, listOf(3, 3, 2))

    internal fun buildLicensePlatesFloats(): FloatArray {
        val out = FloatList(120)

        // Rear plate (+X = screen-left when looking toward +Z from chase camera at -Z)
        val rcx = 0.48f; val rcy = 0.96f; val rz = -2.415f
        val rhw = 0.37f; val rhh = 0.11f
        // Top-left -> Bottom-left -> Bottom-right (normal = -Z)
        out.add(rcx + rhw); out.add(rcy + rhh); out.add(rz); out.add(0f); out.add(0f); out.add(-1f); out.add(0f); out.add(0f)
        out.add(rcx + rhw); out.add(rcy - rhh); out.add(rz); out.add(0f); out.add(0f); out.add(-1f); out.add(0f); out.add(1f)
        out.add(rcx - rhw); out.add(rcy - rhh); out.add(rz); out.add(0f); out.add(0f); out.add(-1f); out.add(1f); out.add(1f)
        // Top-left -> Bottom-right -> Top-right (normal = -Z)
        out.add(rcx + rhw); out.add(rcy + rhh); out.add(rz); out.add(0f); out.add(0f); out.add(-1f); out.add(0f); out.add(0f)
        out.add(rcx - rhw); out.add(rcy - rhh); out.add(rz); out.add(0f); out.add(0f); out.add(-1f); out.add(1f); out.add(1f)
        out.add(rcx - rhw); out.add(rcy + rhh); out.add(rz); out.add(0f); out.add(0f); out.add(-1f); out.add(1f); out.add(0f)

        // Front plate on steel winch bumper (facing +Z, screen-left = -X when viewing front)
        val fcx = 0.0f; val fcy = 0.56f; val fz = 2.475f
        val fhw = 0.34f; val fhh = 0.095f
        out.add(fcx - fhw); out.add(fcy + fhh); out.add(fz); out.add(0f); out.add(0f); out.add(1f); out.add(0f); out.add(0f)
        out.add(fcx - fhw); out.add(fcy - fhh); out.add(fz); out.add(0f); out.add(0f); out.add(1f); out.add(0f); out.add(1f)
        out.add(fcx + fhw); out.add(fcy - fhh); out.add(fz); out.add(0f); out.add(0f); out.add(1f); out.add(1f); out.add(1f)

        out.add(fcx - fhw); out.add(fcy + fhh); out.add(fz); out.add(0f); out.add(0f); out.add(1f); out.add(0f); out.add(0f)
        out.add(fcx + fhw); out.add(fcy - fhh); out.add(fz); out.add(0f); out.add(0f); out.add(1f); out.add(1f); out.add(1f)
        out.add(fcx + fhw); out.add(fcy + fhh); out.add(fz); out.add(0f); out.add(0f); out.add(1f); out.add(1f); out.add(0f)

        return out.toArray()
    }

    /**
     * Sculpted rival desert vehicles (6 distinct rally archetypes):
     *  0 = Armored Wasteland SUV (roof rack, spare tire, jerry can, exo-bars, flag pole)
     *  1 = Dark Fastback Muscle Coupe (sleek curved hull, rear spoiler, wide tires)
     *  2 = Rusty Desert Hot-Rod Buggy (exposed engine block, roll cage)
     *  3 = Dakar Heavy Raid Truck (tall orange/tan rally cargo rig, exhaust stacks, flagpole)
     *  4 = Baja Trophy Pickup Truck (crimson widebody pickup, bed roll-cage & dual rear spares)
     *  5 = Cobalt Dune Rail Buggy (open-cage sandrail, exposed rear V8, high wing spoiler)
     */
    fun buildRivalCarBody(archetype: Int): GpuMesh =
        uploadInterleaved(buildRivalCarFloats(archetype), 10, listOf(3, 3, 4))

    internal fun buildRivalCarFloats(archetype: Int): FloatArray {
        val out = FloatList(22000)
        val chrome = floatArrayOf(0.72f, 0.74f, 0.76f, 0.72f)
        val dark = floatArrayOf(0.11f, 0.12f, 0.13f, 0.48f)
        val glass = floatArrayOf(0.05f, 0.08f, 0.10f, 0.75f)
        val tail = floatArrayOf(1.0f, 0.09f, 0.03f, 0.0f)
        val amber = floatArrayOf(1.0f, 0.56f, 0.05f, 0.0f)
        val whiteLamp = floatArrayOf(0.95f, 0.96f, 1.0f, 0.0f)

        when (archetype) {
            0 -> {
                // Armored Desert Raid SUV (Slate Grey Metallic + Obsidian Glass + Safari Rack + Spare)
                val body = floatArrayOf(0.46f, 0.48f, 0.50f, 0.92f)
                val slices = listOf(
                    HullSlice(-2.22f, 0.48f, 1.05f, 1.72f, 1.92f, 1.02f, 1.12f, 1.05f, 0.94f),
                    HullSlice(-0.55f, 0.46f, 1.05f, 1.74f, 1.94f, 1.04f, 1.14f, 1.06f, 0.95f),
                    HullSlice(0.65f,  0.46f, 1.04f, 1.70f, 1.88f, 1.02f, 1.12f, 1.04f, 0.92f),
                    HullSlice(1.08f,  0.46f, 1.00f, 1.24f, 1.28f, 1.02f, 1.10f, 1.02f, 0.94f),
                    HullSlice(2.20f,  0.50f, 0.94f, 1.16f, 1.18f, 0.96f, 1.04f, 0.95f, 0.85f)
                )
                pushLoftedCarHull(out, slices, body[0], body[1], body[2], body[3])
                // Mirror glass cabin windows & windshield
                pushRotatedBox(out, 0f, 1.56f, 0.88f, 1.72f, 0.50f, 0.05f, -0.45f, glass[0], glass[1], glass[2], glass[3])
                pushBox(out, 0f, 1.52f, -2.23f, 1.48f, 0.44f, 0.04f, glass[0], glass[1], glass[2], glass[3])
                for (sx in floatArrayOf(-1.02f, 1.02f)) {
                    pushBox(out, sx, 1.52f, -0.60f, 0.04f, 0.42f, 2.25f, glass[0], glass[1], glass[2], glass[3])
                }
                // Roof cargo rack + LED lightbar
                pushTube(out, Vec3(-0.88f, 2.04f, -1.95f), Vec3(-0.88f, 2.04f, 0.45f), 0.035f, 0.035f, 6, dark[0], dark[1], dark[2], dark[3])
                pushTube(out, Vec3(0.88f, 2.04f, -1.95f), Vec3(0.88f, 2.04f, 0.45f), 0.035f, 0.035f, 6, dark[0], dark[1], dark[2], dark[3])
                pushBox(out, 0f, 1.98f, -0.75f, 1.78f, 0.08f, 2.40f, dark[0], dark[1], dark[2], dark[3])
                pushBox(out, 0f, 2.05f, 0.44f, 1.48f, 0.10f, 0.12f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                // Red jerry can + heavy bumper + mounted beadlock spare tire
                pushBox(out, -0.78f, 1.18f, -2.25f, 0.34f, 0.48f, 0.14f, 0.72f, 0.16f, 0.10f, 0.86f)
                pushBox(out, 0f, 0.56f, -2.30f, 2.28f, 0.22f, 0.22f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, 0f, 0.56f,  2.26f, 2.18f, 0.22f, 0.20f, dark[0], dark[1], dark[2], dark[3])
                pushCylinder(out, 0.12f, 1.24f, -2.34f, 0.46f, 0.26f, 16, 'z', 0.12f, 0.11f, 0.11f, 0.20f)
                pushCylinder(out, 0.12f, 1.24f, -2.47f, 0.23f, 0.06f, 12, 'z', chrome[0], chrome[1], chrome[2], chrome[3])
                // Taillights & Headlights
                for (lx in floatArrayOf(-0.84f, 0.84f)) {
                    pushCylinder(out, lx, 0.86f, -2.24f, 0.13f, 0.07f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
                    pushCylinder(out, lx * 0.90f, 0.88f, 2.21f, 0.12f, 0.06f, 10, 'z', whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                }
                pushTube(out, Vec3(-0.92f, 1.85f, -1.96f), Vec3(-0.96f, 3.45f, -2.06f), 0.036f, 0.025f, 6, 0.32f, 0.24f, 0.18f, 0.48f)
            }
            1 -> {
                // Dark Gloss Fastback Muscle Coupe (Obsidian Metallic + Mirror Fastback Glass)
                val body = floatArrayOf(0.14f, 0.16f, 0.20f, 0.95f)
                val slices = listOf(
                    HullSlice(-2.18f, 0.40f, 0.72f, 0.94f, 0.95f, 0.94f, 1.04f, 0.94f, 0.78f),
                    HullSlice(-1.28f, 0.38f, 0.78f, 1.04f, 1.22f, 1.00f, 1.10f, 0.96f, 0.76f),
                    HullSlice(0.10f,  0.38f, 0.76f, 1.02f, 1.38f, 0.96f, 1.02f, 0.90f, 0.72f),
                    HullSlice(0.85f,  0.38f, 0.74f, 0.98f, 1.00f, 0.96f, 1.04f, 0.94f, 0.84f),
                    HullSlice(2.15f,  0.42f, 0.68f, 0.86f, 0.88f, 0.90f, 0.96f, 0.84f, 0.70f)
                )
                pushLoftedCarHull(out, slices, body[0], body[1], body[2], body[3])
                // Swept windshield + fastback rear louver window + side glass
                pushRotatedBox(out, 0f, 1.22f, 0.56f, 1.54f, 0.44f, 0.04f, -0.82f, glass[0], glass[1], glass[2], glass[3])
                pushRotatedBox(out, 0f, 1.18f, -1.04f, 1.48f, 0.52f, 0.04f, 0.94f, glass[0], glass[1], glass[2], glass[3])
                for (sx in floatArrayOf(-0.88f, 0.88f)) {
                    pushBox(out, sx, 1.12f, -0.35f, 0.04f, 0.28f, 1.32f, glass[0], glass[1], glass[2], glass[3])
                }
                pushBox(out, 0f, 1.06f, -2.04f, 1.88f, 0.07f, 0.26f, dark[0], dark[1], dark[2], dark[3])
                pushBox(out, 0f, 0.50f, -2.22f, 2.08f, 0.16f, 0.16f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, -0.68f, 0.76f, -2.20f, 0.48f, 0.12f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, 0.68f, 0.76f, -2.20f, 0.48f, 0.12f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, -0.66f, 0.76f,  2.16f, 0.36f, 0.10f, 0.05f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                pushBox(out,  0.66f, 0.76f,  2.16f, 0.36f, 0.10f, 0.05f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
            }
            2 -> {
                // Terracotta Rally Raid Buggy (Copper Orange + Exposed Chrome Engine + Roll Cage)
                val body = floatArrayOf(0.74f, 0.28f, 0.12f, 0.94f)
                val slices = listOf(
                    HullSlice(-1.88f, 0.44f, 0.74f, 0.96f, 0.98f, 0.84f, 0.92f, 0.84f, 0.68f),
                    HullSlice(-0.45f, 0.42f, 0.76f, 1.00f, 1.44f, 0.82f, 0.90f, 0.80f, 0.62f),
                    HullSlice(0.65f,  0.42f, 0.72f, 0.92f, 0.96f, 0.72f, 0.78f, 0.68f, 0.56f),
                    HullSlice(1.92f,  0.48f, 0.68f, 0.84f, 0.86f, 0.54f, 0.58f, 0.50f, 0.42f)
                )
                pushLoftedCarHull(out, slices, body[0], body[1], body[2], body[3])
                pushRotatedBox(out, 0f, 1.24f, 0.30f, 1.32f, 0.42f, 0.04f, -0.68f, glass[0], glass[1], glass[2], glass[3])
                pushBox(out, 0f, 0.96f, 1.25f, 0.68f, 0.34f, 0.72f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, 0f, 0.58f, -1.96f, 1.88f, 0.15f, 0.15f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushCylinder(out, -0.60f, 0.78f, -1.92f, 0.11f, 0.06f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
                pushCylinder(out, 0.60f, 0.78f, -1.92f, 0.11f, 0.06f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
                pushCylinder(out, -0.44f, 0.80f, 1.94f, 0.10f, 0.05f, 10, 'z', whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                pushCylinder(out,  0.44f, 0.80f, 1.94f, 0.10f, 0.05f, 10, 'z', whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
            }
            3 -> {
                // Dakar Heavy Raid Truck (Orange Metallic Cab + Sahara Tan Box + Stacks + Mirror Glass)
                val cabOrange = floatArrayOf(0.86f, 0.38f, 0.10f, 0.94f)
                val boxTan = floatArrayOf(0.78f, 0.68f, 0.50f, 0.90f)
                pushBox(out, 0f, 0.78f, 0f, 2.26f, 0.32f, 4.92f, dark[0], dark[1], dark[2], dark[3])
                pushBox(out, 0f, 1.98f, -0.78f, 2.38f, 2.12f, 3.24f, boxTan[0], boxTan[1], boxTan[2], boxTan[3])
                pushBox(out, 0f, 1.48f, -0.78f, 2.41f, 0.34f, 3.22f, cabOrange[0], cabOrange[1], cabOrange[2], cabOrange[3])
                pushBox(out, 0f, 1.92f, -2.42f, 1.92f, 1.56f, 0.05f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, 0f, 0.66f, -2.50f, 2.38f, 0.24f, 0.22f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushTube(out, Vec3(-1.12f, 0.92f, 0.92f), Vec3(-1.12f, 3.20f, 0.92f), 0.075f, 0.075f, 8, chrome[0], chrome[1], chrome[2], chrome[3])
                pushTube(out, Vec3(1.12f, 0.92f, 0.92f), Vec3(1.12f, 3.20f, 0.92f), 0.075f, 0.075f, 8, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, 0f, 1.76f, 1.70f, 2.28f, 1.64f, 1.48f, cabOrange[0], cabOrange[1], cabOrange[2], cabOrange[3])
                // Mirror glass windshield & cab side windows
                pushBox(out, 0f, 2.12f, 2.45f, 1.98f, 0.56f, 0.05f, glass[0], glass[1], glass[2], glass[3])
                pushBox(out, -1.15f, 2.10f, 1.72f, 0.04f, 0.50f, 1.04f, glass[0], glass[1], glass[2], glass[3])
                pushBox(out,  1.15f, 2.10f, 1.72f, 0.04f, 0.50f, 1.04f, glass[0], glass[1], glass[2], glass[3])
                // Headlights + Taillights + Clearance lights
                pushBox(out, -0.82f, 1.18f, 2.45f, 0.36f, 0.16f, 0.05f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                pushBox(out,  0.82f, 1.18f, 2.45f, 0.36f, 0.16f, 0.05f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                pushBox(out, -0.84f, 0.96f, -2.48f, 0.38f, 0.16f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, 0.84f, 0.96f, -2.48f, 0.38f, 0.16f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, -1.04f, 2.94f, -2.42f, 0.18f, 0.12f, 0.06f, amber[0], amber[1], amber[2], amber[3])
                pushBox(out, 1.04f, 2.94f, -2.42f, 0.18f, 0.12f, 0.06f, amber[0], amber[1], amber[2], amber[3])
                pushTube(out, Vec3(1.06f, 2.86f, -2.36f), Vec3(1.08f, 4.10f, -2.44f), 0.036f, 0.025f, 6, 0.32f, 0.24f, 0.18f, 0.48f)
            }
            4 -> {
                // Baja Trophy Pickup Truck (Crimson Metallic + Sky-Mirror Cab Glass + LED Bar + Bed Spares)
                val bodyRed = floatArrayOf(0.76f, 0.13f, 0.11f, 0.95f)
                val sandBed = floatArrayOf(0.84f, 0.74f, 0.54f, 0.90f)
                pushBox(out, 0f, 0.82f, 0f, 2.18f, 0.64f, 4.48f, bodyRed[0], bodyRed[1], bodyRed[2], bodyRed[3])
                pushBox(out, -1.12f, 0.88f, -1.36f, 0.16f, 0.42f, 1.24f, sandBed[0], sandBed[1], sandBed[2], sandBed[3])
                pushBox(out, 1.12f, 0.88f, -1.36f, 0.16f, 0.42f, 1.24f, sandBed[0], sandBed[1], sandBed[2], sandBed[3])
                pushBox(out, 0f, 1.44f, 0.36f, 1.88f, 0.62f, 1.56f, bodyRed[0], bodyRed[1], bodyRed[2], bodyRed[3])
                // Mirror glass rear window + windshield + side windows
                pushBox(out, 0f, 1.46f, -0.43f, 1.56f, 0.42f, 0.05f, glass[0], glass[1], glass[2], glass[3])
                pushRotatedBox(out, 0f, 1.46f, 1.18f, 1.62f, 0.46f, 0.05f, -0.35f, glass[0], glass[1], glass[2], glass[3])
                pushBox(out, -0.95f, 1.46f, 0.38f, 0.04f, 0.40f, 1.14f, glass[0], glass[1], glass[2], glass[3])
                pushBox(out,  0.95f, 1.46f, 0.38f, 0.04f, 0.40f, 1.14f, glass[0], glass[1], glass[2], glass[3])
                // Roof LED bar & front headlights
                pushBox(out, 0f, 1.80f, 0.92f, 1.38f, 0.12f, 0.14f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                pushBox(out, -0.78f, 0.92f, 2.25f, 0.34f, 0.16f, 0.05f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                pushBox(out,  0.78f, 0.92f, 2.25f, 0.34f, 0.16f, 0.05f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                // Open bed floor + roll cage + twin spares + taillights
                pushBox(out, 0f, 0.92f, -1.34f, 1.78f, 0.14f, 1.66f, dark[0], dark[1], dark[2], dark[3])
                pushTube(out, Vec3(-0.84f, 1.72f, -0.44f), Vec3(-0.84f, 1.06f, -2.14f), 0.040f, 0.040f, 6, dark[0], dark[1], dark[2], dark[3])
                pushTube(out, Vec3(0.84f, 1.72f, -0.44f), Vec3(0.84f, 1.06f, -2.14f), 0.040f, 0.040f, 6, dark[0], dark[1], dark[2], dark[3])
                pushCylinder(out, -0.42f, 1.26f, -1.48f, 0.42f, 0.28f, 14, 'x', 0.12f, 0.11f, 0.11f, 0.20f)
                pushCylinder(out, 0.42f, 1.26f, -1.48f, 0.42f, 0.28f, 14, 'x', 0.12f, 0.11f, 0.11f, 0.20f)
                pushBox(out, 0f, 0.56f, -2.28f, 2.22f, 0.20f, 0.18f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, -0.92f, 0.88f, -2.25f, 0.22f, 0.30f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, 0.92f, 0.88f, -2.25f, 0.22f, 0.30f, 0.06f, tail[0], tail[1], tail[2], tail[3])
            }
            else -> {
                // Cobalt Blue Rally Sand Rail (Clearcoat Metallic Blue + Racing Wing + Exposed V8 + LED Lights)
                val blue = floatArrayOf(0.12f, 0.38f, 0.78f, 0.95f)
                val yellow = floatArrayOf(0.95f, 0.74f, 0.14f, 0.92f)
                val slices = listOf(
                    HullSlice(-1.82f, 0.46f, 0.72f, 0.94f, 0.96f, 0.80f, 0.88f, 0.78f, 0.62f),
                    HullSlice(-0.35f, 0.44f, 0.74f, 0.98f, 1.04f, 0.84f, 0.92f, 0.80f, 0.64f),
                    HullSlice(0.88f,  0.46f, 0.70f, 0.90f, 0.94f, 0.68f, 0.74f, 0.62f, 0.50f),
                    HullSlice(1.94f,  0.52f, 0.66f, 0.80f, 0.82f, 0.46f, 0.50f, 0.42f, 0.34f)
                )
                pushLoftedCarHull(out, slices, blue[0], blue[1], blue[2], blue[3])
                pushTube(out, Vec3(-0.66f, 0.94f, -0.78f), Vec3(-0.56f, 1.56f, -0.32f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(0.66f, 0.94f, -0.78f), Vec3(0.56f, 1.56f, -0.32f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(-0.56f, 1.56f, -0.32f), Vec3(-0.56f, 1.56f, 0.48f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(0.56f, 1.56f, -0.32f), Vec3(0.56f, 1.56f, 0.48f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(-0.56f, 1.56f, 0.48f), Vec3(-0.64f, 0.90f, 1.04f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(0.56f, 1.56f, 0.48f), Vec3(0.64f, 0.90f, 1.04f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushBox(out, 0f, 1.59f, 0.36f, 1.02f, 0.09f, 0.10f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                pushBox(out, -0.58f, 1.38f, -1.68f, 0.06f, 0.48f, 0.24f, dark[0], dark[1], dark[2], dark[3])
                pushBox(out, 0.58f, 1.38f, -1.68f, 0.06f, 0.48f, 0.24f, dark[0], dark[1], dark[2], dark[3])
                pushRotatedBox(out, 0f, 1.62f, -1.72f, 1.68f, 0.06f, 0.36f, -0.22f, yellow[0], yellow[1], yellow[2], yellow[3])
                pushBox(out, 0f, 1.04f, -1.26f, 0.72f, 0.36f, 0.80f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushTube(out, Vec3(-0.34f, 0.88f, -1.70f), Vec3(-0.34f, 0.82f, -2.06f), 0.07f, 0.07f, 8, chrome[0], chrome[1], chrome[2], chrome[3])
                pushTube(out, Vec3(0.34f, 0.88f, -1.70f), Vec3(0.34f, 0.82f, -2.06f), 0.07f, 0.07f, 8, chrome[0], chrome[1], chrome[2], chrome[3])
                pushCylinder(out, -0.60f, 0.80f, -1.86f, 0.11f, 0.06f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
                pushCylinder(out, 0.60f, 0.80f, -1.86f, 0.11f, 0.06f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
            }
        }
        return out.toArray()
    }

    /**
     * AAA Off-Road Expedition Tire & Beadlock Wheel: rounded sidewall carcass, 20 staggered lugs,
     * deep-dish gunmetal 5-Y-spoke rim, silver beadlock ring w/ bolts, and internal brake rotor + red caliper.
     */
    fun buildWheel(): GpuMesh = uploadInterleaved(buildWheelFloats(), 10, listOf(3, 3, 4))

    internal fun buildWheelFloats(): FloatArray {
        val out = FloatList(22000)
        val rubberDark = floatArrayOf(0.11f, 0.11f, 0.11f, 0.20f)
        val rubberTread = floatArrayOf(0.15f, 0.14f, 0.13f, 0.20f)
        val gunmetal = floatArrayOf(0.24f, 0.26f, 0.28f, 0.72f)
        val silverAlloy = floatArrayOf(0.76f, 0.78f, 0.80f, 0.72f)
        val brakeRotor = floatArrayOf(0.56f, 0.58f, 0.60f, 0.72f)
        val brakeCaliper = floatArrayOf(0.78f, 0.12f, 0.08f, 0.72f)

        // Rounded tire sidewall & barrel profile along X axle
        val segs = 24
        val profX = floatArrayOf(-0.185f, -0.225f, -0.178f, 0.0f, 0.178f, 0.225f, 0.185f)
        val profR = floatArrayOf( 0.268f,  0.405f,  0.476f, 0.484f, 0.476f, 0.405f, 0.268f)
        // Approximate cross-section outward radial normal components (nx, nr)
        val profNx = floatArrayOf(-0.92f, -0.82f, -0.36f, 0.0f, 0.36f, 0.82f, 0.92f)
        val profNr = floatArrayOf( 0.39f,  0.57f,  0.93f, 1.0f, 0.93f, 0.57f, 0.39f)

        for (p in 0 until profX.size - 1) {
            for (i in 0 until segs) {
                val a0 = (i / segs.toFloat()) * 2f * PI.toFloat()
                val a1 = ((i + 1) / segs.toFloat()) * 2f * PI.toFloat()
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)

                val p00 = Vec3(profX[p],     c0 * profR[p],     s0 * profR[p])
                val p01 = Vec3(profX[p],     c1 * profR[p],     s1 * profR[p])
                val p10 = Vec3(profX[p + 1], c0 * profR[p + 1], s0 * profR[p + 1])
                val p11 = Vec3(profX[p + 1], c1 * profR[p + 1], s1 * profR[p + 1])

                val n00 = Vec3(profNx[p],     c0 * profNr[p],     s0 * profNr[p]).normalized()
                val n01 = Vec3(profNx[p],     c1 * profNr[p],     s1 * profNr[p]).normalized()
                val n10 = Vec3(profNx[p + 1], c0 * profNr[p + 1], s0 * profNr[p + 1]).normalized()
                val n11 = Vec3(profNx[p + 1], c1 * profNr[p + 1], s1 * profNr[p + 1]).normalized()

                val col = if (p in 2..3) rubberDark else rubberTread
                pushSmoothQuad(out, p00, p01, p11, p10, n00, n01, n11, n10, col[0], col[1], col[2], col[3])
            }
        }

        // 20 Staggered deep-lug all-terrain tread blocks (outer shoulders + alternating center blocks)
        val lugCount = 20
        for (i in 0 until lugCount) {
            val a = (i / lugCount.toFloat()) * 2f * PI.toFloat()
            val cy = cos(a) * 0.488f
            val cz = sin(a) * 0.488f
            pushBox(out, -0.145f, cy, cz, 0.115f, 0.056f, 0.072f, rubberTread[0], rubberTread[1], rubberTread[2], rubberTread[3])
            pushBox(out,  0.145f, cy, cz, 0.115f, 0.056f, 0.072f, rubberTread[0], rubberTread[1], rubberTread[2], rubberTread[3])

            val ca = a + 0.155f
            val mOff = if (i % 2 == 0) 0.036f else -0.036f
            pushBox(out, mOff, cos(ca) * 0.490f, sin(ca) * 0.490f, 0.088f, 0.052f, 0.076f, rubberDark[0], rubberDark[1], rubberDark[2], rubberDark[3])
        }

        // Deep-dish gunmetal rim barrel & center hub
        pushCylinder(out, 0f, 0f, 0f, 0.272f, 0.37f, 20, 'x', gunmetal[0], gunmetal[1], gunmetal[2], gunmetal[3])
        pushCylinder(out, 0f, 0f, 0f, 0.095f, 0.45f, 14, 'x', silverAlloy[0], silverAlloy[1], silverAlloy[2], silverAlloy[3])
        pushCylinder(out, 0f, 0f, 0f, 0.058f, 0.47f, 12, 'x', gunmetal[0], gunmetal[1], gunmetal[2], gunmetal[3])

        // Beadlock rings on both faces + 12 perimeter beadlock bolts
        for (sideX in floatArrayOf(-0.195f, 0.195f)) {
            pushCylinder(out, sideX, 0f, 0f, 0.275f, 0.028f, 20, 'x', silverAlloy[0], silverAlloy[1], silverAlloy[2], silverAlloy[3])
            pushCylinder(out, sideX * 0.94f, 0f, 0f, 0.228f, 0.032f, 20, 'x', gunmetal[0], gunmetal[1], gunmetal[2], gunmetal[3])
            for (b in 0 until 12) {
                val ba = (b / 12f) * 2f * PI.toFloat()
                pushCylinder(out, sideX + (if (sideX > 0) 0.012f else -0.012f), cos(ba) * 0.252f, sin(ba) * 0.252f, 0.011f, 0.014f, 6, 'x', silverAlloy[0], silverAlloy[1], silverAlloy[2], silverAlloy[3])
            }
            // 5 sculpted Y-spokes + lug nuts
            val faceX = sideX * 1.06f
            for (i in 0 until 5) {
                val a = (i / 5f) * 2f * PI.toFloat()
                val stemEnd = Vec3(faceX, cos(a) * 0.145f, sin(a) * 0.145f)
                pushTube(out, Vec3(faceX, 0f, 0f), stemEnd, 0.026f, 0.028f, 6, silverAlloy[0], silverAlloy[1], silverAlloy[2], silverAlloy[3])
                pushTube(out, stemEnd, Vec3(sideX, cos(a - 0.24f) * 0.240f, sin(a - 0.24f) * 0.240f), 0.020f, 0.022f, 6, silverAlloy[0], silverAlloy[1], silverAlloy[2], silverAlloy[3])
                pushTube(out, stemEnd, Vec3(sideX, cos(a + 0.24f) * 0.240f, sin(a + 0.24f) * 0.240f), 0.020f, 0.022f, 6, silverAlloy[0], silverAlloy[1], silverAlloy[2], silverAlloy[3])
                pushCylinder(out, faceX * 1.05f, cos(a + 0.628f) * 0.068f, sin(a + 0.628f) * 0.068f, 0.013f, 0.018f, 6, 'x', silverAlloy[0], silverAlloy[1], silverAlloy[2], silverAlloy[3])
            }
        }

        // Internal ventilated steel brake disc & red anodized brake caliper
        pushCylinder(out, 0f, 0f, 0f, 0.195f, 0.18f, 16, 'x', brakeRotor[0], brakeRotor[1], brakeRotor[2], brakeRotor[3])
        pushBox(out, 0f, 0.155f, -0.115f, 0.22f, 0.095f, 0.075f, brakeCaliper[0], brakeCaliper[1], brakeCaliper[2], brakeCaliper[3])

        return out.toArray()
    }

    /**
     * Subdivided flag cloth grid anchored at (0, 0, 0) trailing along -Z.
     */
    fun buildFlagCloth(cols: Int = 18, rows: Int = 10, width: Float = 1.72f, height: Float = 0.96f): GpuMesh =
        uploadInterleaved(buildFlagClothFloats(cols, rows, width, height), 5, listOf(3, 2))

    internal fun buildFlagClothFloats(cols: Int = 18, rows: Int = 10, width: Float = 1.72f, height: Float = 0.96f): FloatArray {
        val out = FloatList(cols * rows * 6 * 5)
        for (r in 0 until rows) {
            val v0 = r.toFloat() / rows
            val v1 = (r + 1).toFloat() / rows
            val y0 = (v0 - 0.5f) * height
            val y1 = (v1 - 0.5f) * height
            for (c in 0 until cols) {
                val u0 = c.toFloat() / cols
                val u1 = (c + 1).toFloat() / cols
                val z0 = -u0 * width
                val z1 = -u1 * width
                out.add(0f); out.add(y0); out.add(z0); out.add(u0); out.add(v0)
                out.add(0f); out.add(y0); out.add(z1); out.add(u1); out.add(v0)
                out.add(0f); out.add(y1); out.add(z1); out.add(u1); out.add(v1)
                out.add(0f); out.add(y0); out.add(z0); out.add(u0); out.add(v0)
                out.add(0f); out.add(y1); out.add(z1); out.add(u1); out.add(v1)
                out.add(0f); out.add(y1); out.add(z0); out.add(u0); out.add(v1)
            }
        }
        return out.toArray()
    }

    /**
     * Brilliant-cut 8-sided faceted 3D diamond gem (flat facet normals for crisp crystal glints!).
     * Layout: pos(3), normal(3).
     */
    fun buildDiamond(): GpuMesh = uploadInterleaved(buildDiamondFloats(), 6, listOf(3, 3))

    internal fun buildDiamondFloats(): FloatArray {
        val out = FloatList(8 * 6 * 3 * 6)
        val sides = 8
        val tableY = 0.56f
        val tableR = 0.42f
        val girdleTopY = 0.22f
        val girdleBotY = 0.12f
        val girdleR = 0.70f
        val culet = Vec3(0f, -0.82f, 0f)
        val tableCenter = Vec3(0f, tableY, 0f)

        fun pushFacet(p1: Vec3, p2: Vec3, p3: Vec3) {
            val n = p2.sub(p1).cross(p3.sub(p1)).normalized()
            out.add(p1.x); out.add(p1.y); out.add(p1.z); out.add(n.x); out.add(n.y); out.add(n.z)
            out.add(p2.x); out.add(p2.y); out.add(p2.z); out.add(n.x); out.add(n.y); out.add(n.z)
            out.add(p3.x); out.add(p3.y); out.add(p3.z); out.add(n.x); out.add(n.y); out.add(n.z)
        }

        val tbl = Array(sides) { i ->
            val a = (i.toFloat() / sides) * 2f * PI.toFloat()
            Vec3(cos(a) * tableR, tableY, sin(a) * tableR)
        }
        val gTop = Array(sides) { i ->
            val a = ((i.toFloat() + 0.5f) / sides) * 2f * PI.toFloat()
            Vec3(cos(a) * girdleR, girdleTopY, sin(a) * girdleR)
        }
        val gBot = Array(sides) { i ->
            val a = ((i.toFloat() + 0.5f) / sides) * 2f * PI.toFloat()
            Vec3(cos(a) * girdleR, girdleBotY, sin(a) * girdleR)
        }

        for (i in 0 until sides) {
            val j = (i + 1) % sides
            pushFacet(tableCenter, tbl[j], tbl[i])
            pushFacet(tbl[i], tbl[j], gTop[i])
            pushFacet(tbl[j], gTop[j], gTop[i])
            pushFacet(gTop[i], gTop[j], gBot[i])
            pushFacet(gTop[j], gBot[j], gBot[i])
            pushFacet(gBot[i], gBot[j], culet)
        }
        return out.toArray()
    }

    /**
     * Flat thin glowing ring placed beneath collectible diamonds for instant readability at high speed.
     * Layout: pos(3), normal(3).
     */
    fun buildDiamondHalo(innerR: Float = 0.72f, outerR: Float = 0.96f, segs: Int = 20): GpuMesh =
        uploadInterleaved(buildDiamondHaloFloats(innerR, outerR, segs), 6, listOf(3, 3))

    internal fun buildDiamondHaloFloats(innerR: Float = 0.72f, outerR: Float = 0.96f, segs: Int = 20): FloatArray {
        val out = FloatList(segs * 6 * 6)
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * 2f * PI.toFloat()
            val a1 = ((i + 1).toFloat() / segs) * 2f * PI.toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val i0 = Vec3(c0 * innerR, 0f, s0 * innerR)
            val o0 = Vec3(c0 * outerR, 0f, s0 * outerR)
            val i1 = Vec3(c1 * innerR, 0f, s1 * innerR)
            val o1 = Vec3(c1 * outerR, 0f, s1 * outerR)
            for (v in listOf(i0, o1, o0, i0, i1, o1)) {
                out.add(v.x); out.add(v.y); out.add(v.z)
                out.add(0f); out.add(1f); out.add(0f)
            }
        }
        return out.toArray()
    }
}
