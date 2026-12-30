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
    fun buildSkyDome(radius: Float = 960f): GpuMesh {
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
        return uploadInterleaved(out.toArray(), 3, listOf(3))
    }

    /**
     * Rich desert canyon terrain + towering stratified sandstone cliffs +
     * distant monument mesas + boulders + race start/finish gantry arch + trail stakes & scrub!
     */
    fun buildCanyonTerrain(track: DesertTrack): GpuMesh {
        val out = FloatList(320_000)
        val segs = track.segmentCount
        val latFracs = floatArrayOf(-1f, -0.72f, -0.44f, -0.16f, 0.16f, 0.44f, 0.72f, 1f)
        val rockOutOffsets = floatArrayOf(0f, 3.2f, 9.0f, 20f, 38f, 64f)

        fun pushTerrainQuad(
            pA0: Vec3, pA1: Vec3, pB0: Vec3, pB1: Vec3,
            uvA0: Pair<Float, Float>, uvA1: Pair<Float, Float>,
            uvB0: Pair<Float, Float>, uvB1: Pair<Float, Float>,
            colA: FloatArray, colB: FloatArray
        ) {
            val n1 = pB0.sub(pA0).cross(pA1.sub(pA0)).normalized()
            val n2 = pB1.sub(pB0).cross(pA1.sub(pB0)).normalized()
            out.addPosNormUvCol(pA0.x, pA0.y, pA0.z, n1.x, n1.y, n1.z, uvA0.first, uvA0.second, colA[0], colA[1], colA[2], colA[3])
            out.addPosNormUvCol(pB0.x, pB0.y, pB0.z, n1.x, n1.y, n1.z, uvB0.first, uvB0.second, colB[0], colB[1], colB[2], colB[3])
            out.addPosNormUvCol(pA1.x, pA1.y, pA1.z, n1.x, n1.y, n1.z, uvA1.first, uvA1.second, colA[0], colA[1], colA[2], colA[3])

            out.addPosNormUvCol(pB0.x, pB0.y, pB0.z, n2.x, n2.y, n2.z, uvB0.first, uvB0.second, colB[0], colB[1], colB[2], colB[3])
            out.addPosNormUvCol(pB1.x, pB1.y, pB1.z, n2.x, n2.y, n2.z, uvB1.first, uvB1.second, colB[0], colB[1], colB[2], colB[3])
            out.addPosNormUvCol(pA1.x, pA1.y, pA1.z, n2.x, n2.y, n2.z, uvA1.first, uvA1.second, colA[0], colA[1], colA[2], colA[3])
        }

        val roadColCenter = track.type.roadColCenter
        val roadColEdge = track.type.roadColEdge
        val cliffColLow = track.type.cliffColLow
        val cliffColHigh = track.type.cliffColHigh

        for (i in 0 until segs) {
            val s0 = track.sampleAtIndex(i)
            val s1 = track.sampleAtIndex(i + 1)
            val v0 = i * 0.72f
            val v1 = (i + 1) * 0.72f

            // High-res track road strip
            for (k in 0 until latFracs.size - 1) {
                val fA = latFracs[k]; val fB = latFracs[k + 1]
                val l0A = fA * s0.halfWidth; val l0B = fB * s0.halfWidth
                val l1A = fA * s1.halfWidth; val l1B = fB * s1.halfWidth
                val pA0 = Vec3(s0.center.x + s0.right.x * l0A, track.getGroundHeight(s0.s, l0A), s0.center.z + s0.right.z * l0A)
                val pB0 = Vec3(s0.center.x + s0.right.x * l0B, track.getGroundHeight(s0.s, l0B), s0.center.z + s0.right.z * l0B)
                val pA1 = Vec3(s1.center.x + s1.right.x * l1A, track.getGroundHeight(s1.s, l1A), s1.center.z + s1.right.z * l1A)
                val pB1 = Vec3(s1.center.x + s1.right.x * l1B, track.getGroundHeight(s1.s, l1B), s1.center.z + s1.right.z * l1B)
                val cA = if (abs(fA) > 0.92f) roadColEdge else roadColCenter
                val cB = if (abs(fB) > 0.92f) roadColEdge else roadColCenter
                pushTerrainQuad(
                    pA0, pA1, pB0, pB1,
                    (fA + 1f) * 0.5f to v0, (fA + 1f) * 0.5f to v1,
                    (fB + 1f) * 0.5f to v0, (fB + 1f) * 0.5f to v1,
                    cA, cB
                )
            }

            // Sculpted biome terrain flanks: canyon walls / Atlas snow peaks / Sahara dunes / mud hills / coastal cliffs & beach
            for (side in intArrayOf(-1, 1)) {
                for (k in 0 until rockOutOffsets.size - 1) {
                    val oA = rockOutOffsets[k]; val oB = rockOutOffsets[k + 1]
                    val l0A = side * (s0.halfWidth + oA); val l0B = side * (s0.halfWidth + oB)
                    val l1A = side * (s1.halfWidth + oA); val l1B = side * (s1.halfWidth + oB)

                    fun cliffH(sVal: Float, lat: Float, ring: Int): Float {
                        val base = track.getGroundHeight(sVal, lat)
                        if (ring == 0) return base
                        val ridge = MathUtil.ridgedNoise(sVal * 0.030f + side * 7.3f, ring * 1.45f, 4)
                        val mesa = MathUtil.fbm(sVal * 0.014f, side * 3.1f + ring * 0.6f, 4)
                        val step = (kotlin.math.floor((ridge * 3.8f)) / 3.8f) * 0.35f + ridge * 0.65f
                        return when (track.type) {
                            TrackType.DESERT -> {
                                // Smooth sweeping golden Sahara erg dunes
                                val dune = sin(sVal * 0.025f + side * 1.2f) * 0.5f + 0.5f
                                base + when (ring) {
                                    1 -> 0.8f + mesa * 3.2f
                                    2 -> 3.0f + dune * 9.0f + mesa * 5.0f
                                    3 -> 6.5f + dune * 16.0f + mesa * 8.0f
                                    4 -> 8.5f + dune * 20.0f
                                    else -> 5.0f + mesa * 12.0f
                                }
                            }
                            TrackType.MOUNTAINS -> {
                                // Towering craggy alpine Atlas peaks (high enough for snow caps!)
                                base + when (ring) {
                                    1 -> 3.0f + ridge * 7.5f
                                    2 -> 13.0f + ridge * 22.0f + mesa * 8.0f
                                    3 -> 24.0f + ridge * 34.0f + mesa * 14.0f
                                    4 -> 32.0f + ridge * 38.0f + mesa * 18.0f
                                    else -> 18.0f + ridge * 24.0f
                                }
                            }
                            TrackType.OFFROAD -> {
                                // Rolling rugged dirt/moss hills & rocky banks
                                base + when (ring) {
                                    1 -> 1.4f + ridge * 3.5f
                                    2 -> 4.8f + mesa * 9.5f + ridge * 4.5f
                                    3 -> 9.0f + mesa * 15.0f
                                    4 -> 12.0f + mesa * 18.0f
                                    else -> 6.5f + mesa * 10.0f
                                }
                            }
                            TrackType.COASTAL -> {
                                // Dramatic sea cliffs on left (-1), flat sandy beach sloping under the turquoise ocean on right (+1)!
                                if (side > 0) {
                                    when (ring) {
                                        1 -> base - 0.8f
                                        2 -> -3.8f
                                        3 -> -6.0f
                                        else -> -7.5f
                                    }
                                } else {
                                    base + when (ring) {
                                        1 -> 2.4f + step * 5.5f
                                        2 -> 10.0f + step * 16.0f + mesa * 6.0f
                                        3 -> 20.0f + step * 26.0f + mesa * 10.0f
                                        4 -> 22.0f + step * 24.0f
                                        else -> 14.0f + ridge * 14.0f
                                    }
                                }
                            }
                            TrackType.CANYON -> {
                                base + when (ring) {
                                    1 -> 1.6f + step * 4.5f
                                    2 -> 9.0f + step * 15.0f + mesa * 6.5f
                                    3 -> 19.0f + step * 25.0f + mesa * 11.0f
                                    4 -> 24.0f + step * 28.0f + mesa * 14.0f
                                    else -> 14.0f + ridge * 16.0f
                                }
                            }
                            TrackType.SAVANNA -> {
                                // Wide open flat golden wilderness plains with soft low distant swells
                                base + when (ring) {
                                    1 -> 0.15f + mesa * 0.9f
                                    2 -> 0.6f + mesa * 2.1f
                                    3 -> 1.4f + mesa * 3.8f
                                    4 -> 2.8f + mesa * 5.8f
                                    else -> 2.2f + mesa * 4.2f
                                }
                            }
                            TrackType.OPEN_ERG -> {
                                // Endless open Sahara sand sea — vast sweeping dunes fading to the horizon!
                                val megaDune = sin(sVal * 0.017f + side * 0.9f) * 0.5f + 0.5f
                                base + when (ring) {
                                    1 -> 0.25f + megaDune * 1.6f
                                    2 -> 1.4f + megaDune * 4.8f + mesa * 2.4f
                                    3 -> 3.8f + megaDune * 10.5f + mesa * 4.5f
                                    4 -> 6.0f + megaDune * 15.0f + mesa * 6.0f
                                    else -> 4.0f + mesa * 8.0f
                                }
                            }
                            TrackType.OASIS_VALLEY -> {
                                // Gentle lush grassy oasis banks stepping back to low warm desert dunes
                                base + when (ring) {
                                    1 -> 0.4f + mesa * 1.8f
                                    2 -> 2.0f + mesa * 4.5f
                                    3 -> 5.8f + mesa * 10.0f + ridge * 3.0f
                                    4 -> 10.5f + ridge * 14.0f
                                    else -> 7.0f + mesa * 9.0f
                                }
                            }
                            TrackType.FOREST -> {
                                // Rolling lush forested hills framing the trail
                                base + when (ring) {
                                    1 -> 1.2f + mesa * 3.0f
                                    2 -> 4.6f + mesa * 9.0f + ridge * 3.8f
                                    3 -> 9.8f + mesa * 15.0f + ridge * 6.0f
                                    4 -> 14.0f + ridge * 18.0f
                                    else -> 8.5f + mesa * 11.0f
                                }
                            }
                            TrackType.VOLCANIC -> {
                                // Sharp jagged dark basalt ridges & volcanic crater walls
                                base + when (ring) {
                                    1 -> 2.0f + ridge * 6.5f
                                    2 -> 10.5f + ridge * 20.0f + step * 5.0f
                                    3 -> 22.0f + ridge * 32.0f + step * 9.0f
                                    4 -> 28.0f + ridge * 35.0f
                                    else -> 16.0f + ridge * 20.0f
                                }
                            }
                        }
                    }

                    val pA0x = s0.center.x + s0.right.x * l0A; val pA0z = s0.center.z + s0.right.z * l0A
                    val pB0x = s0.center.x + s0.right.x * l0B; val pB0z = s0.center.z + s0.right.z * l0B
                    val pA1x = s1.center.x + s1.right.x * l1A; val pA1z = s1.center.z + s1.right.z * l1A
                    val pB1x = s1.center.x + s1.right.x * l1B; val pB1z = s1.center.z + s1.right.z * l1B

                    fun yAt(sVal: Float, lat: Float, wx: Float, wz: Float, ring: Int): Float =
                        if (track.type.isOpenWorld) track.getWorldGroundHeight(wx, wz) else cliffH(sVal, lat, ring)

                    val pA0 = Vec3(pA0x, yAt(s0.s, l0A, pA0x, pA0z, k), pA0z)
                    val pB0 = Vec3(pB0x, yAt(s0.s, l0B, pB0x, pB0z, k + 1), pB0z)
                    val pA1 = Vec3(pA1x, yAt(s1.s, l1A, pA1x, pA1z, k), pA1z)
                    val pB1 = Vec3(pB1x, yAt(s1.s, l1B, pB1x, pB1z, k + 1), pB1z)

                    val cA = if (track.type == TrackType.COASTAL && side > 0) roadColEdge else if (k == 0) roadColEdge else if (k == 1) cliffColLow else cliffColHigh
                    val cB = if (track.type == TrackType.COASTAL && side > 0) roadColEdge else cliffColHigh
                    if (side > 0) {
                        pushTerrainQuad(pA0, pA1, pB0, pB1, k * 0.6f to v0, k * 0.6f to v1, (k + 1) * 0.6f to v0, (k + 1) * 0.6f to v1, cA, cB)
                    } else {
                        pushTerrainQuad(pB0, pB1, pA0, pA1, (k + 1) * 0.6f to v0, (k + 1) * 0.6f to v1, k * 0.6f to v0, k * 0.6f to v1, cB, cA)
                    }
                }
            }
        }

        // Seamless continuous 1.5km x 1.5km open-world terrain basin for free-roam desert, savanna & oasis!
        if (track.type.isOpenWorld) {
            val gridN = 48
            val halfSpan = 740f
            val stepG = (halfSpan * 2f) / gridN
            val gx = FloatArray(gridN + 1) { -halfSpan + it * stepG }
            val gy = Array(gridN + 1) { FloatArray(gridN + 1) }
            for (iz in 0..gridN) {
                val wz = gx[iz]
                for (ix in 0..gridN) {
                    val wx = gx[ix]
                    val ns = track.findNearestSample(wx, wz)
                    val absLat = abs(track.signedLateral(ns, wx, wz))
                    val rawH = track.getOpenFloorHeight(wx, wz)
                    // Gently tuck the outer floor beneath the road corridor so zero z-fighting occurs
                    val roadClear = MathUtil.smoothstep(ns.halfWidth + 22f, ns.halfWidth + 68f, absLat)
                    gy[iz][ix] = MathUtil.lerp(rawH - 3.6f, rawH, roadClear)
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
                    pushTerrainQuad(
                        p00, p10, p01, p11,
                        u0 to v0g, u1 to v0g, u0 to v1g, u1 to v1g,
                        cLow, cHigh
                    )
                }
            }
        }

        // Distant horizon formations (mesas, snow peaks, giant dunes, savanna outcrops)
        val mesaRng = Random(1337 + track.type.ordinal * 91)
        val farCount = when (track.type) {
            TrackType.COASTAL -> 12
            TrackType.SAVANNA, TrackType.OPEN_ERG -> 10
            else -> 22
        }
        for (m in 0 until farCount) {
            val ang = if (track.type == TrackType.COASTAL) {
                (m.toFloat() / farCount) * PI.toFloat() + PI.toFloat() * 0.5f
            } else {
                (m / farCount.toFloat()) * 2f * PI.toFloat() + mesaRng.nextFloat() * 0.14f
            }
            val dist = if (track.type == TrackType.SAVANNA || track.type == TrackType.OPEN_ERG) {
                640f + mesaRng.nextFloat() * 200f
            } else {
                500f + mesaRng.nextFloat() * 220f
            }
            val mx = cos(ang) * dist
            val mz = sin(ang) * dist
            val mRad = 36f + mesaRng.nextFloat() * 62f
            val mH = when (track.type) {
                TrackType.MOUNTAINS -> 68f + mesaRng.nextFloat() * 88f
                TrackType.VOLCANIC -> 62f + mesaRng.nextFloat() * 82f
                TrackType.DESERT, TrackType.OPEN_ERG -> 22f + mesaRng.nextFloat() * 30f
                TrackType.SAVANNA -> 18f + mesaRng.nextFloat() * 26f
                TrackType.OFFROAD, TrackType.FOREST -> 34f + mesaRng.nextFloat() * 44f
                else -> 42f + mesaRng.nextFloat() * 64f
            }
            addMesa(out, mx, -18f, mz, mRad, mH, mesaRng)
        }

        // Biome-specific roadside props: boulders, river rocks, pine trees, acacia trees, oasis palms, scrub & markers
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
                    side * (s.halfWidth + 0.6f + rng.nextFloat() * 5.0f)
                }
                val r = if (isWater) (0.28f + rng.nextFloat() * 0.56f) else (0.55f + rng.nextFloat() * 2.4f)
                val cx = s.center.x + s.right.x * lat
                val cy = track.getGroundHeight(s.s, lat) + r * 0.25f
                val cz = s.center.z + s.right.z * lat
                addBoulder(out, cx, cy, cz, r, rng)
            }

            // Atlas Mountains, Off-Road & dense Forest: 3D Pine / Cedar trees along shoulders!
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

            // Open Wilderness / Savanna: Iconic flat-topped 3D Acacia Trees scattered wide across the plains!
            if (!isWater && track.type == TrackType.SAVANNA && i % 9 == 0) {
                val side = if (rng.nextBoolean()) 1f else -1f
                val lat = side * (s.halfWidth + 3.2f + rng.nextFloat() * 14.0f)
                val tx = s.center.x + s.right.x * lat
                val ty = track.getGroundHeight(s.s, lat)
                val tz = s.center.z + s.right.z * lat
                addAcaciaTree(out, tx, ty, tz, 3.8f + rng.nextFloat() * 2.2f, rng)
            }

            // Sahara Desert, Open Erg, Oasis Valley & Coastal: Date Palm Trees!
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

            // Dry scrub tufts along dusty shoulders (denser in Savanna!)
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

            // Crisp weathered wooden course stakes with high-visibility red/white rally strips
            if (i % 15 == 0) {
                for (side in intArrayOf(-1, 1)) {
                    val lat = side * (s.halfWidth - 0.45f)
                    val px = s.center.x + s.right.x * lat
                    val py = track.getGroundHeight(s.s, lat)
                    val pz = s.center.z + s.right.z * lat
                    addTerrainPropBox(out, px, py + 0.72f, pz, 0.14f, 1.45f, 0.14f, 0.34f, 0.23f, 0.14f)
                    addTerrainPropBox(out, px, py + 1.18f, pz, 0.36f, 0.16f, 0.08f, 0.94f, 0.94f, 0.92f)
                    addTerrainPropBox(out, px, py + 1.36f, pz, 0.36f, 0.18f, 0.08f, 0.88f, 0.14f, 0.10f)
                }
            }
        }

        // Rustic weathered steel/timber Start-Finish Gantry Arch right at segment 0!
        addStartFinishArch(out, track)

        // Scatter natural open-world trees, palms, rocks & scrub across the vast interior & outer dunes
        if (track.type.isOpenWorld) {
            val openRng = Random(9181 + track.type.ordinal * 113)
            val propCount = when (track.type) {
                TrackType.SAVANNA -> 92
                TrackType.OASIS_VALLEY -> 76
                else -> 58
            }
            for (k in 0 until propCount) {
                val wx = (openRng.nextFloat() - 0.5f) * 1080f
                val wz = (openRng.nextFloat() - 0.5f) * 1080f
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

        return uploadInterleaved(out.toArray(), 12, listOf(3, 3, 2, 4))
    }

    private fun addAcaciaTree(out: FloatList, cx: Float, cy: Float, cz: Float, height: Float, rng: Random) {
        // Slanted weathered trunk + branching fork + wide natural savanna olive-green canopy
        val leanX = (rng.nextFloat() - 0.5f) * 0.9f
        val leanZ = (rng.nextFloat() - 0.5f) * 0.9f
        addTerrainPropBox(out, cx + leanX * 0.35f, cy + height * 0.38f, cz + leanZ * 0.35f, 0.34f, height * 0.78f, 0.34f, 0.33f, 0.22f, 0.13f)
        val topX = cx + leanX
        val topY = cy + height * 0.90f
        val topZ = cz + leanZ
        // Secondary diverging support branch
        addTerrainPropBox(out, cx + leanX * 0.75f + 0.55f, cy + height * 0.72f, cz + leanZ * 0.75f, 0.16f, height * 0.34f, 0.16f, 0.30f, 0.20f, 0.12f)
        addTerrainPropBox(out, cx + leanX * 0.75f - 0.48f, cy + height * 0.74f, cz + leanZ * 0.75f + 0.28f, 0.16f, height * 0.30f, 0.16f, 0.30f, 0.20f, 0.12f)
        val canopyR = height * (0.72f + rng.nextFloat() * 0.22f)
        val gR = 0.22f + rng.nextFloat() * 0.08f
        val gG = 0.42f + rng.nextFloat() * 0.10f
        val gB = 0.13f + rng.nextFloat() * 0.05f
        val sides = 8
        val topCenter = Vec3(topX, topY + 0.62f, topZ)
        val botCenter = Vec3(topX, topY - 0.22f, topZ)
        val ring = Array(sides) { i ->
            val a = (i / sides.toFloat()) * 2f * PI.toFloat()
            val w = 0.86f + rng.nextFloat() * 0.28f
            Vec3(topX + cos(a) * canopyR * w, topY + (rng.nextFloat() - 0.5f) * 0.20f, topZ + sin(a) * canopyR * w)
        }
        for (i in 0 until sides) {
            val a = ring[i]
            val b = ring[(i + 1) % sides]
            val n1 = b.sub(a).cross(topCenter.sub(a)).normalized()
            out.addPosNormUvCol(a.x, a.y, a.z, n1.x, n1.y, n1.z, 0f, 0f, gR, gG, gB, -1.0f)
            out.addPosNormUvCol(b.x, b.y, b.z, n1.x, n1.y, n1.z, 0f, 0f, gR, gG, gB, -1.0f)
            out.addPosNormUvCol(topCenter.x, topCenter.y, topCenter.z, n1.x, n1.y, n1.z, 0f, 0f, gR * 1.24f, gG * 1.20f, gB * 1.05f, -1.0f)

            val n2 = a.sub(b).cross(botCenter.sub(b)).normalized()
            out.addPosNormUvCol(b.x, b.y, b.z, n2.x, n2.y, n2.z, 0f, 0f, gR * 0.64f, gG * 0.66f, gB * 0.62f, -1.0f)
            out.addPosNormUvCol(a.x, a.y, a.z, n2.x, n2.y, n2.z, 0f, 0f, gR * 0.64f, gG * 0.66f, gB * 0.62f, -1.0f)
            out.addPosNormUvCol(botCenter.x, botCenter.y, botCenter.z, n2.x, n2.y, n2.z, 0f, 0f, gR * 0.56f, gG * 0.58f, gB * 0.54f, -1.0f)
        }
    }

    private fun addPineTree(out: FloatList, cx: Float, cy: Float, cz: Float, height: Float, snowy: Boolean, rng: Random) {
        // Textured bark trunk
        addTerrainPropBox(out, cx, cy + height * 0.17f, cz, 0.36f, height * 0.36f, 0.36f, 0.28f, 0.18f, 0.10f)
        // 4 full staggered Atlas cedar/pine evergreen tiers in vibrant natural forest greens
        val gR = 0.09f + rng.nextFloat() * 0.05f
        val gG = 0.30f + rng.nextFloat() * 0.12f
        val gB = 0.11f + rng.nextFloat() * 0.05f
        val sides = 6
        for (tier in 0..3) {
            val baseY = cy + height * (0.22f + tier * 0.185f)
            val tierH = height * (0.34f - tier * 0.045f)
            val rad = height * (0.31f - tier * 0.058f)
            val tip = Vec3(cx, baseY + tierH, cz)
            val angleOff = tier * 0.52f
            val shade = 0.86f + tier * 0.10f
            val r = if (snowy && tier == 3) 0.90f else gR * shade
            val g = if (snowy && tier == 3) 0.94f else gG * shade
            val b = if (snowy && tier == 3) 0.98f else gB * shade
            for (i in 0 until sides) {
                val a0 = (i / sides.toFloat()) * 2f * PI.toFloat() + angleOff
                val a1 = ((i + 1) / sides.toFloat()) * 2f * PI.toFloat() + angleOff
                val p0 = Vec3(cx + cos(a0) * rad, baseY, cz + sin(a0) * rad)
                val p1 = Vec3(cx + cos(a1) * rad, baseY, cz + sin(a1) * rad)
                val n = p1.sub(p0).cross(tip.sub(p0)).normalized()
                out.addPosNormUvCol(p0.x, p0.y, p0.z, n.x, n.y, n.z, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f, -1.0f)
                out.addPosNormUvCol(p1.x, p1.y, p1.z, n.x, n.y, n.z, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f, -1.0f)
                out.addPosNormUvCol(tip.x, tip.y, tip.z, n.x, n.y, n.z, 0f, 0f, (r * 1.18f).coerceAtMost(1f), (g * 1.18f).coerceAtMost(1f), (b * 1.14f).coerceAtMost(1f), -1.0f)
            }
        }
    }

    private fun addPalmTree(out: FloatList, cx: Float, cy: Float, cz: Float, height: Float, rng: Random) {
        val leanX = (rng.nextFloat() - 0.5f) * 1.2f
        val leanZ = (rng.nextFloat() - 0.5f) * 1.2f
        val segs = 5
        var prevX = cx; var prevY = cy; var prevZ = cz
        for (i in 1..segs) {
            val t = i.toFloat() / segs
            val nx = cx + leanX * t * t
            val ny = cy + height * t
            val nz = cz + leanZ * t * t
            val thick = MathUtil.lerp(0.36f, 0.22f, t)
            val barkTone = if (i % 2 == 0) 0.92f else 1.06f
            addTerrainPropBox(out, (prevX + nx) * 0.5f, (prevY + ny) * 0.5f, (prevZ + nz) * 0.5f, thick, (ny - prevY) + 0.14f, thick, 0.42f * barkTone, 0.28f * barkTone, 0.15f * barkTone)
            prevX = nx; prevY = ny; prevZ = nz
        }
        // 10 gracefully arched 2-segment date-palm fronds in vivid natural greens
        val fronds = 10
        for (f in 0 until fronds) {
            val ang = (f / fronds.toFloat()) * 2f * PI.toFloat() + rng.nextFloat() * 0.18f
            val len = 2.2f + rng.nextFloat() * 0.9f
            val droop = if (f % 2 == 0) -0.85f else -0.35f
            val sx = -sin(ang); val sz = cos(ang)
            val dx = cos(ang); val dz = sin(ang)
            val midX = prevX + dx * (len * 0.52f)
            val midY = prevY + 0.45f
            val midZ = prevZ + dz * (len * 0.52f)
            val tip = Vec3(prevX + dx * len, prevY + droop, prevZ + dz * len)

            val b0 = Vec3(prevX + sx * 0.16f, prevY, prevZ + sz * 0.16f)
            val b1 = Vec3(prevX - sx * 0.16f, prevY, prevZ - sz * 0.16f)
            val m0 = Vec3(midX + sx * 0.26f, midY, midZ + sz * 0.26f)
            val m1 = Vec3(midX - sx * 0.26f, midY, midZ - sz * 0.26f)

            val gr = 0.16f + rng.nextFloat() * 0.08f
            val gg = 0.44f + rng.nextFloat() * 0.14f
            val gb = 0.14f + rng.nextFloat() * 0.04f

            val n1 = b1.sub(b0).cross(m0.sub(b0)).normalized()
            out.addPosNormUvCol(b0.x, b0.y, b0.z, n1.x, n1.y, n1.z, 0f, 0f, gr * 0.85f, gg * 0.85f, gb * 0.85f, -1.0f)
            out.addPosNormUvCol(b1.x, b1.y, b1.z, n1.x, n1.y, n1.z, 0f, 0f, gr * 0.85f, gg * 0.85f, gb * 0.85f, -1.0f)
            out.addPosNormUvCol(m0.x, m0.y, m0.z, n1.x, n1.y, n1.z, 0f, 0f, gr, gg, gb, -1.0f)
            out.addPosNormUvCol(b1.x, b1.y, b1.z, n1.x, n1.y, n1.z, 0f, 0f, gr * 0.85f, gg * 0.85f, gb * 0.85f, -1.0f)
            out.addPosNormUvCol(m1.x, m1.y, m1.z, n1.x, n1.y, n1.z, 0f, 0f, gr, gg, gb, -1.0f)
            out.addPosNormUvCol(m0.x, m0.y, m0.z, n1.x, n1.y, n1.z, 0f, 0f, gr, gg, gb, -1.0f)

            val n2 = m1.sub(m0).cross(tip.sub(m0)).normalized()
            out.addPosNormUvCol(m0.x, m0.y, m0.z, n2.x, n2.y, n2.z, 0f, 0f, gr, gg, gb, -1.0f)
            out.addPosNormUvCol(m1.x, m1.y, m1.z, n2.x, n2.y, n2.z, 0f, 0f, gr, gg, gb, -1.0f)
            out.addPosNormUvCol(tip.x, tip.y, tip.z, n2.x, n2.y, n2.z, 0f, 0f, gr * 1.24f, gg * 1.18f, gb * 1.05f, -1.0f)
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
        val s = track.sampleAtIndex(0)
        val span = s.halfWidth + 0.8f
        val baseY = s.center.y
        val topY = baseY + 8.6f

        val lx = s.center.x - s.right.x * span
        val lz = s.center.z - s.right.z * span
        val rx = s.center.x + s.right.x * span
        val rz = s.center.z + s.right.z * span

        // Twin brushed-steel tower pillars
        addTerrainPropBox(out, lx, baseY + 4.4f, lz, 0.9f, 9.2f, 0.9f, 0.28f, 0.26f, 0.24f)
        addTerrainPropBox(out, rx, baseY + 4.4f, rz, 0.9f, 9.2f, 0.9f, 0.28f, 0.26f, 0.24f)

        // Overhead crossbar beam segmented along track right vector with crisp red/white rally banner
        val segs = 12
        for (i in 0 until segs) {
            val t = (i + 0.5f) / segs
            val cx = MathUtil.lerp(lx, rx, t)
            val cz = MathUtil.lerp(lz, rz, t)
            val isRed = (i % 2 == 0)
            addTerrainPropBox(
                out, cx, topY, cz,
                2.0f, 0.95f, 0.55f,
                if (isRed) 0.84f else 0.95f,
                if (isRed) 0.14f else 0.95f,
                if (isRed) 0.11f else 0.93f
            )
        }
    }

    private fun addScrubBush(out: FloatList, cx: Float, cy: Float, cz: Float, scale: Float, type: TrackType, rng: Random) {
        val (baseR, baseG, baseB) = when (type) {
            TrackType.FOREST, TrackType.OASIS_VALLEY -> Triple(0.14f, 0.44f, 0.14f)
            TrackType.OFFROAD, TrackType.MOUNTAINS -> Triple(0.20f, 0.42f, 0.16f)
            TrackType.SAVANNA -> Triple(0.38f, 0.46f, 0.16f)
            TrackType.DESERT, TrackType.OPEN_ERG -> Triple(0.46f, 0.42f, 0.20f)
            else -> Triple(0.28f, 0.38f, 0.18f) // Canyon / Coastal sage-green scrub
        }
        val branches = 5
        for (b in 0 until branches) {
            val ang = (b / branches.toFloat()) * 2f * PI.toFloat() + rng.nextFloat() * 0.5f
            val h = scale * (0.72f + rng.nextFloat() * 0.58f)
            val spread = scale * 0.48f
            val tip = Vec3(cx + cos(ang) * spread, cy + h, cz + sin(ang) * spread)
            val b0 = Vec3(cx - sin(ang) * 0.20f * scale, cy, cz + cos(ang) * 0.20f * scale)
            val b1 = Vec3(cx + sin(ang) * 0.20f * scale, cy, cz - cos(ang) * 0.20f * scale)
            val n = b1.sub(b0).cross(tip.sub(b0)).normalized()
            val gr = baseR + rng.nextFloat() * 0.08f
            val gg = baseG + rng.nextFloat() * 0.10f
            val gb = baseB + rng.nextFloat() * 0.05f
            out.addPosNormUvCol(b0.x, b0.y, b0.z, n.x, n.y, n.z, 0f, 0f, gr * 0.85f, gg * 0.85f, gb * 0.85f, -1.0f)
            out.addPosNormUvCol(b1.x, b1.y, b1.z, n.x, n.y, n.z, 0f, 0f, gr * 0.85f, gg * 0.85f, gb * 0.85f, -1.0f)
            out.addPosNormUvCol(tip.x, tip.y, tip.z, n.x, n.y, n.z, 0f, 0f, (gr * 1.22f).coerceAtMost(1f), (gg * 1.20f).coerceAtMost(1f), (gb * 1.05f).coerceAtMost(1f), -1.0f)
        }
    }

    private fun addMesa(out: FloatList, cx: Float, baseY: Float, cz: Float, rad: Float, height: Float, rng: Random) {
        val sides = 8
        val bot = Array(sides) { i ->
            val a = (i / sides.toFloat()) * 2f * PI.toFloat()
            val w = 0.78f + rng.nextFloat() * 0.44f
            Vec3(cx + cos(a) * rad * 1.45f * w, baseY, cz + sin(a) * rad * 1.45f * w)
        }
        val top = Array(sides) { i ->
            val a = (i / sides.toFloat()) * 2f * PI.toFloat()
            val w = 0.76f + rng.nextFloat() * 0.42f
            Vec3(cx + cos(a) * rad * 0.72f * w, baseY + height + (rng.nextFloat() - 0.5f) * 6f, cz + sin(a) * rad * 0.72f * w)
        }
        val topCenter = Vec3(cx, baseY + height + 1.5f, cz)
        for (i in 0 until sides) {
            val j = (i + 1) % sides
            val n = bot[j].sub(bot[i]).cross(top[i].sub(bot[i])).normalized()
            out.addPosNormUvCol(bot[i].x, bot[i].y, bot[i].z, n.x, n.y, n.z, 0f, 0f, 0.56f, 0.24f, 0.14f, 1.0f)
            out.addPosNormUvCol(bot[j].x, bot[j].y, bot[j].z, n.x, n.y, n.z, 1f, 0f, 0.56f, 0.24f, 0.14f, 1.0f)
            out.addPosNormUvCol(top[i].x, top[i].y, top[i].z, n.x, n.y, n.z, 0f, 1f, 0.64f, 0.29f, 0.17f, 1.0f)

            out.addPosNormUvCol(bot[j].x, bot[j].y, bot[j].z, n.x, n.y, n.z, 1f, 0f, 0.56f, 0.24f, 0.14f, 1.0f)
            out.addPosNormUvCol(top[j].x, top[j].y, top[j].z, n.x, n.y, n.z, 1f, 1f, 0.64f, 0.29f, 0.17f, 1.0f)
            out.addPosNormUvCol(top[i].x, top[i].y, top[i].z, n.x, n.y, n.z, 0f, 1f, 0.64f, 0.29f, 0.17f, 1.0f)

            out.addPosNormUvCol(top[i].x, top[i].y, top[i].z, 0f, 1f, 0f, 0f, 0f, 0.68f, 0.34f, 0.20f, 1.0f)
            out.addPosNormUvCol(top[j].x, top[j].y, top[j].z, 0f, 1f, 0f, 1f, 0f, 0.68f, 0.34f, 0.20f, 1.0f)
            out.addPosNormUvCol(topCenter.x, topCenter.y, topCenter.z, 0f, 1f, 0f, 0.5f, 0.5f, 0.68f, 0.34f, 0.20f, 1.0f)
        }
    }

    private fun addBoulder(out: FloatList, cx: Float, cy: Float, cz: Float, radius: Float, rng: Random) {
        val sx = radius * (0.85f + rng.nextFloat() * 0.65f)
        val sy = radius * (0.50f + rng.nextFloat() * 0.48f)
        val sz = radius * (0.85f + rng.nextFloat() * 0.65f)
        val top = Vec3(cx, cy + sy, cz)
        val bot = Vec3(cx, cy - sy * 0.75f, cz)
        val sides = 7
        val ring = Array(sides) { i ->
            val a = (i.toFloat() / sides) * 2f * PI.toFloat()
            val wobble = 0.72f + rng.nextFloat() * 0.56f
            Vec3(cx + cos(a) * sx * wobble, cy + (rng.nextFloat() - 0.5f) * sy * 0.42f, cz + sin(a) * sz * wobble)
        }
        for (i in 0 until sides) {
            val a = ring[i]
            val b = ring[(i + 1) % sides]
            val n1 = b.sub(a).cross(top.sub(a)).normalized()
            out.addPosNormUvCol(a.x, a.y, a.z, n1.x, n1.y, n1.z, 0f, 0f, 0.58f, 0.25f, 0.14f, 1.0f)
            out.addPosNormUvCol(b.x, b.y, b.z, n1.x, n1.y, n1.z, 1f, 0f, 0.58f, 0.25f, 0.14f, 1.0f)
            out.addPosNormUvCol(top.x, top.y, top.z, n1.x, n1.y, n1.z, 0.5f, 1f, 0.66f, 0.31f, 0.18f, 1.0f)

            val n2 = a.sub(b).cross(bot.sub(b)).normalized()
            out.addPosNormUvCol(b.x, b.y, b.z, n2.x, n2.y, n2.z, 0f, 0f, 0.42f, 0.18f, 0.10f, 1.0f)
            out.addPosNormUvCol(a.x, a.y, a.z, n2.x, n2.y, n2.z, 1f, 0f, 0.42f, 0.18f, 0.10f, 1.0f)
            out.addPosNormUvCol(bot.x, bot.y, bot.z, n2.x, n2.y, n2.z, 0.5f, 1f, 0.42f, 0.18f, 0.10f, 1.0f)
        }
    }

    /**
     * Oasis shallow water surface spanning the dipped canyon river crossing.
     */
    fun buildWaterSurface(track: DesertTrack): GpuMesh {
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
        return uploadInterleaved(out.toArray(), 5, listOf(3, 2))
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
    fun buildPlayerCarBody(): GpuMesh {
        val out = FloatList(42000)

        // Authentic classic Defender 110 palette
        val green = floatArrayOf(0.19f, 0.34f, 0.23f, 0.94f)       // Classic Keswick / Coniston Olive Green
        val greenDark = floatArrayOf(0.14f, 0.26f, 0.17f, 0.90f)
        val creamRoof = floatArrayOf(0.84f, 0.80f, 0.70f, 0.88f)   // Iconic Limestone Cream Safari Roof
        val blackTrim = floatArrayOf(0.11f, 0.12f, 0.12f, 0.48f)   // Matte flares, snorkel, rack, rubber
        val glass = floatArrayOf(0.06f, 0.08f, 0.09f, 0.70f)       // Dark reflective tinted glass
        val steel = floatArrayOf(0.62f, 0.64f, 0.63f, 0.72f)       // Galvanized crossmember / hinges / sand ladders
        val jerryRed = floatArrayOf(0.76f, 0.14f, 0.09f, 0.86f)
        val lampRed = floatArrayOf(1.0f, 0.07f, 0.02f, 0.0f)
        val lampAmber = floatArrayOf(1.0f, 0.56f, 0.04f, 0.0f)
        val lampWhite = floatArrayOf(0.95f, 0.95f, 0.92f, 0.0f)

        // --- 1. Lower boxy aluminum chassis & tub (extended 110 wheelbase) ---
        pushBox(out, 0f, 0.88f, -0.08f, 1.98f, 0.74f, 4.56f, green[0], green[1], green[2], green[3])
        // Iconic Defender horizontal waist beltline rib (runs down both flanks)
        pushBox(out, -1.00f, 1.24f, -0.22f, 0.05f, 0.06f, 4.28f, greenDark[0], greenDark[1], greenDark[2], greenDark[3])
        pushBox(out, 1.00f, 1.24f, -0.22f, 0.05f, 0.06f, 4.28f, greenDark[0], greenDark[1], greenDark[2], greenDark[3])

        // Underbody dark steel ladder chassis frame rails + sill rock sliders
        pushBox(out, -0.62f, 0.48f, -0.08f, 0.16f, 0.18f, 4.42f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, 0.62f, 0.48f, -0.08f, 0.16f, 0.18f, 4.42f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-1.05f, 0.50f, -1.05f), Vec3(-1.05f, 0.50f, 1.02f), 0.048f, 0.048f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(1.05f, 0.50f, -1.05f), Vec3(1.05f, 0.50f, 1.02f), 0.048f, 0.048f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // --- 2. Upright Station Wagon Greenhouse (110 cabin) ---
        // Lower rear cargo pillars + vertical rear frame
        pushBox(out, 0f, 1.60f, -0.62f, 1.90f, 0.72f, 3.42f, green[0], green[1], green[2], green[3])
        // Subtle inward upper side tumblehome walls & pillars
        pushBox(out, 0f, 1.96f, -0.62f, 1.84f, 0.08f, 3.40f, creamRoof[0], creamRoof[1], creamRoof[2], creamRoof[3])

        // Iconic Limestone Cream / Off-White Tropical Safari Roof (double-skin rounded cap)
        val roofSlices = listOf(
            HullSlice(-2.34f, 1.94f, 2.02f, 2.09f, 2.13f, 0.94f, 0.90f, 0.80f, 0.60f),
            HullSlice(-0.62f, 1.94f, 2.03f, 2.11f, 2.15f, 0.94f, 0.90f, 0.80f, 0.60f),
            HullSlice(1.02f,  1.94f, 2.02f, 2.09f, 2.13f, 0.94f, 0.90f, 0.80f, 0.60f)
        )
        pushLoftedCarHull(out, roofSlices, creamRoof[0], creamRoof[1], creamRoof[2], creamRoof[3])

        // Iconic rear Safari Door window + narrow rear side quarter windows + Alpine curved roof glass!
        // Rear cargo door window (slightly left-aligned with center door frame)
        pushBox(out, 0.0f, 1.64f, -2.34f, 1.18f, 0.50f, 0.05f, glass[0], glass[1], glass[2], glass[3])
        pushBox(out, -0.78f, 1.64f, -2.34f, 0.24f, 0.44f, 0.05f, glass[0], glass[1], glass[2], glass[3])
        pushBox(out, 0.78f, 1.64f, -2.34f, 0.24f, 0.44f, 0.05f, glass[0], glass[1], glass[2], glass[3])
        // Alpine curved roof corner skylights (iconic classic Defender 110 cue!)
        pushRotatedBox(out, -0.84f, 2.02f, -1.42f, 0.05f, 0.14f, 1.38f, 0f, glass[0], glass[1], glass[2], glass[3])
        pushRotatedBox(out, 0.84f, 2.02f, -1.42f, 0.05f, 0.14f, 1.38f, 0f, glass[0], glass[1], glass[2], glass[3])
        // Side station wagon windows
        for (side in floatArrayOf(-0.96f, 0.96f)) {
            pushBox(out, side, 1.64f, -1.46f, 0.04f, 0.48f, 1.36f, glass[0], glass[1], glass[2], glass[3])
            pushBox(out, side, 1.64f, -0.18f, 0.04f, 0.48f, 0.88f, glass[0], glass[1], glass[2], glass[3])
            pushBox(out, side, 1.64f, 0.66f, 0.04f, 0.48f, 0.58f, glass[0], glass[1], glass[2], glass[3])
        }
        // Almost-flat iconic front windshield
        pushRotatedBox(out, 0f, 1.63f, 1.12f, 1.72f, 0.52f, 0.05f, -0.22f, glass[0], glass[1], glass[2], glass[3])

        // --- 3. Rear Door Details (seen 100% of the time!) ---
        // Rear door panel seams & heavy exposed hinges (screen-left edge of rear door)
        pushBox(out, 0.0f, 1.24f, -2.365f, 1.10f, 0.03f, 0.02f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -0.58f, 1.44f, -2.38f, 0.14f, 0.06f, 0.05f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -0.58f, 0.86f, -2.38f, 0.14f, 0.06f, 0.05f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        // Rear door latch handle
        pushBox(out, 0.42f, 1.28f, -2.39f, 0.16f, 0.07f, 0.06f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        // Rear windshield wiper blade
        pushRotatedBox(out, 0.18f, 1.48f, -2.38f, 0.46f, 0.03f, 0.03f, 0f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // Screen-LEFT (+X) recessed black backing frame + overhead light bar for license plate 2234-A-9!
        // Plate sits cleanly at x=+0.48f, y=0.96f, z=-2.41f (size 0.74m x 0.22m), zero overlap with spare tire!
        pushBox(out, 0.48f, 0.96f, -2.38f, 0.78f, 0.26f, 0.04f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, 0.48f, 1.11f, -2.41f, 0.24f, 0.05f, 0.07f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // Screen-RIGHT (-X) Full-Size Off-Road Spare Tire mounted on heavy swing-away carrier!
        val spareX = -0.44f
        val spareY = 1.28f
        val spareZ = -2.52f
        pushBox(out, -0.68f, 1.10f, -2.40f, 0.52f, 0.08f, 0.10f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushCylinder(out, spareX, spareY, spareZ, 0.44f, 0.28f, 16, 'z', 0.12f, 0.11f, 0.10f, 0.20f)
        for (i in 0 until 12) {
            val a = (i / 12f) * 2f * PI.toFloat()
            val tx = spareX + cos(a) * 0.445f
            val ty = spareY + sin(a) * 0.445f
            pushBox(out, tx, ty, spareZ, 0.07f, 0.07f, 0.28f, 0.20f, 0.16f, 0.13f, 0.20f)
        }
        // Steel spare rim & hub
        pushCylinder(out, spareX, spareY, spareZ - 0.13f, 0.24f, 0.06f, 12, 'z', steel[0], steel[1], steel[2], steel[3])
        pushCylinder(out, spareX, spareY, spareZ - 0.16f, 0.09f, 0.06f, 10, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // Iconic Classic Defender 3-Piece Round Taillight Clusters (Left & Right corners!)
        for (sx in floatArrayOf(-0.88f, 0.88f)) {
            // Red brake/tail light (middle)
            pushCylinder(out, sx, 0.86f, -2.37f, 0.082f, 0.06f, 12, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, sx, 0.86f, -2.40f, 0.066f, 0.04f, 12, 'z', lampRed[0], lampRed[1], lampRed[2], lampRed[3])
            // Amber turn signal (top)
            pushCylinder(out, sx, 1.04f, -2.37f, 0.064f, 0.06f, 10, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, sx, 1.04f, -2.40f, 0.050f, 0.04f, 10, 'z', lampAmber[0], lampAmber[1], lampAmber[2], lampAmber[3])
            // Small white reverse/reflector lamp (bottom)
            pushCylinder(out, sx, 0.70f, -2.37f, 0.058f, 0.06f, 10, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, sx, 0.70f, -2.40f, 0.045f, 0.04f, 10, 'z', lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])
        }

        // Galvanized Heavy Steel Rear Crossmember Bumper + Twin Red Recovery D-Ring Shackles + Step
        pushBox(out, 0f, 0.56f, -2.41f, 2.04f, 0.20f, 0.18f, steel[0], steel[1], steel[2], steel[3])
        pushBox(out, 0f, 0.55f, -2.51f, 0.54f, 0.06f, 0.16f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3]) // rubber rear step
        pushBox(out, -0.62f, 0.51f, -2.52f, 0.11f, 0.14f, 0.09f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])
        pushBox(out, 0.62f, 0.51f, -2.52f, 0.11f, 0.14f, 0.09f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])

        // Heavy Rubber Mud Flaps behind the rear tires
        pushBox(out, -1.04f, 0.36f, -2.04f, 0.42f, 0.40f, 0.035f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, 1.04f, 0.36f, -2.04f, 0.42f, 0.40f, 0.035f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // --- 4. Heavy-Duty Expedition Roof Rack, Jerry Cans, Sand Ladders & Side Ladder ---
        // Perimeter steel rails around the Limestone roof
        val rY = 2.24f
        pushTube(out, Vec3(-0.88f, rY, -2.24f), Vec3(-0.88f, rY, 0.88f), 0.030f, 0.030f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(0.88f, rY, -2.24f), Vec3(0.88f, rY, 0.88f), 0.030f, 0.030f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-0.88f, rY, -2.24f), Vec3(0.88f, rY, -2.24f), 0.030f, 0.030f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-0.88f, rY, 0.88f), Vec3(0.88f, rY, 0.88f), 0.030f, 0.030f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        // Support legs & slats
        for (lz in floatArrayOf(-2.05f, -1.25f, -0.45f, 0.35f, 0.80f)) {
            pushBox(out, -0.90f, 2.13f, lz, 0.05f, 0.22f, 0.06f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, 0.90f, 2.13f, lz, 0.05f, 0.22f, 0.06f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushBox(out, 0f, 2.18f, lz, 1.76f, 0.03f, 0.05f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        }
        // Twin Red Expedition Jerry Cans on roof rack
        pushBox(out, 0.50f, 2.34f, -1.62f, 0.34f, 0.26f, 0.48f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])
        pushBox(out, 0.08f, 2.34f, -1.62f, 0.34f, 0.26f, 0.48f, jerryRed[0], jerryRed[1], jerryRed[2], jerryRed[3])
        // Aluminum desert recovery sand tracks (Maxtrax)
        pushBox(out, -0.48f, 2.26f, -1.05f, 0.40f, 0.07f, 1.55f, steel[0], steel[1], steel[2], steel[3])
        // Rugged expedition storage crate forward on rack
        pushBox(out, 0.25f, 2.36f, -0.25f, 0.82f, 0.30f, 0.95f, 0.28f, 0.27f, 0.24f, 0.86f)
        // Rear expedition work lights under rear rack bar
        pushBox(out, -0.62f, 2.18f, -2.26f, 0.14f, 0.09f, 0.08f, lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])
        pushBox(out, 0.62f, 2.18f, -2.26f, 0.14f, 0.09f, 0.08f, lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])

        // Side-mounted Expedition Access Ladder (right flank, -X)
        pushTube(out, Vec3(-1.05f, 0.72f, -1.88f), Vec3(-1.02f, 2.22f, -1.88f), 0.024f, 0.024f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-1.05f, 0.72f, -1.48f), Vec3(-1.02f, 2.22f, -1.48f), 0.024f, 0.024f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (ry in floatArrayOf(0.95f, 1.25f, 1.55f, 1.85f, 2.12f)) {
            pushTube(out, Vec3(-1.04f, ry, -1.88f), Vec3(-1.04f, ry, -1.48f), 0.018f, 0.018f, 6, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        }

        // --- 5. Iconic Classic Front End, Bull-Bar Winch Bumper & Raised Snorkel ---
        // Flat classic bonnet + subtle center raise
        pushBox(out, 0f, 1.26f, 1.66f, 1.18f, 0.07f, 1.08f, greenDark[0], greenDark[1], greenDark[2], greenDark[3])
        // Flat vertical heritage grille
        pushBox(out, 0f, 0.90f, 2.22f, 0.96f, 0.44f, 0.05f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        for (gy in floatArrayOf(0.76f, 0.86f, 0.96f, 1.06f)) {
            pushBox(out, 0f, gy, 2.24f, 0.90f, 0.03f, 0.04f, steel[0], steel[1], steel[2], steel[3])
        }
        // Classic round halogen headlamps + amber front indicators
        for (fx in floatArrayOf(-0.68f, 0.68f)) {
            pushCylinder(out, fx, 0.94f, 2.22f, 0.145f, 0.07f, 12, 'z', blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
            pushCylinder(out, fx, 0.94f, 2.25f, 0.115f, 0.05f, 12, 'z', lampWhite[0], lampWhite[1], lampWhite[2], lampWhite[3])
            pushCylinder(out, fx + (if (fx > 0) 0.18f else -0.18f), 0.78f, 2.23f, 0.052f, 0.04f, 8, 'z', lampAmber[0], lampAmber[1], lampAmber[2], lampAmber[3])
        }
        // Heavy Steel Front Winch Bumper + Bull-Bar A-frame
        pushBox(out, 0f, 0.56f, 2.34f, 2.08f, 0.22f, 0.24f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-0.56f, 0.66f, 2.40f), Vec3(-0.42f, 1.18f, 2.36f), 0.038f, 0.038f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(0.56f, 0.66f, 2.40f), Vec3(0.42f, 1.18f, 2.36f), 0.038f, 0.038f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-0.42f, 1.18f, 2.36f), Vec3(0.42f, 1.18f, 2.36f), 0.038f, 0.038f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // Raised Black Safari Air Snorkel running up right (-X) A-pillar!
        pushBox(out, -1.03f, 1.24f, 1.44f, 0.09f, 0.12f, 0.56f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushTube(out, Vec3(-1.02f, 1.26f, 1.16f), Vec3(-1.00f, 2.18f, 0.98f), 0.055f, 0.052f, 8, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, -1.00f, 2.24f, 1.02f, 0.14f, 0.16f, 0.16f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

        // Classic Side Mirrors on exposed arms
        pushBox(out, -1.10f, 1.48f, 0.88f, 0.14f, 0.24f, 0.08f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])
        pushBox(out, 1.10f, 1.48f, 0.88f, 0.14f, 0.24f, 0.08f, blackTrim[0], blackTrim[1], blackTrim[2], blackTrim[3])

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

        return uploadInterleaved(out.toArray(), 10, listOf(3, 3, 4))
    }

    /**
     * Builds UV-mapped rear and front license plate quads for the classic Defender 110 ("2234-A-9").
     * Rear plate sits screen-left (+X = +0.48) facing -Z, unobstructed by the spare wheel on screen-right (-X).
     * Winding & UVs are carefully verified so digits read left-to-right from the chase camera!
     */
    fun buildLicensePlatesMesh(): GpuMesh {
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

        return uploadInterleaved(out.toArray(), 8, listOf(3, 3, 2))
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
    fun buildRivalCarBody(archetype: Int): GpuMesh {
        val out = FloatList(18000)
        val chrome = floatArrayOf(0.68f, 0.68f, 0.66f, 0.72f)
        val dark = floatArrayOf(0.14f, 0.14f, 0.15f, 0.48f)
        val tail = floatArrayOf(1.0f, 0.09f, 0.03f, 0.0f)
        val amber = floatArrayOf(1.0f, 0.56f, 0.05f, 0.0f)
        val whiteLamp = floatArrayOf(0.95f, 0.94f, 0.90f, 0.0f)

        when (archetype) {
            0 -> {
                val body = floatArrayOf(0.58f, 0.56f, 0.52f, 0.88f)
                val slices = listOf(
                    HullSlice(-2.22f, 0.48f, 1.05f, 1.72f, 1.92f, 1.02f, 1.12f, 1.05f, 0.94f),
                    HullSlice(-0.55f, 0.46f, 1.05f, 1.74f, 1.94f, 1.04f, 1.14f, 1.06f, 0.95f),
                    HullSlice(0.65f,  0.46f, 1.04f, 1.70f, 1.88f, 1.02f, 1.12f, 1.04f, 0.92f),
                    HullSlice(1.08f,  0.46f, 1.00f, 1.24f, 1.28f, 1.02f, 1.10f, 1.02f, 0.94f),
                    HullSlice(2.20f,  0.50f, 0.94f, 1.16f, 1.18f, 0.96f, 1.04f, 0.95f, 0.85f)
                )
                pushLoftedCarHull(out, slices, body[0], body[1], body[2], body[3])
                // Roof cargo rack
                pushTube(out, Vec3(-0.88f, 2.04f, -1.95f), Vec3(-0.88f, 2.04f, 0.45f), 0.035f, 0.035f, 6, dark[0], dark[1], dark[2], dark[3])
                pushTube(out, Vec3(0.88f, 2.04f, -1.95f), Vec3(0.88f, 2.04f, 0.45f), 0.035f, 0.035f, 6, dark[0], dark[1], dark[2], dark[3])
                pushBox(out, 0f, 1.98f, -0.75f, 1.78f, 0.08f, 2.40f, dark[0], dark[1], dark[2], dark[3])
                // Red jerry can + heavy bumper + mounted spare tire
                pushBox(out, -0.78f, 1.18f, -2.25f, 0.34f, 0.48f, 0.14f, 0.72f, 0.16f, 0.10f, 0.86f)
                pushBox(out, 0f, 0.56f, -2.30f, 2.28f, 0.22f, 0.22f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushCylinder(out, 0.12f, 1.24f, -2.34f, 0.46f, 0.26f, 12, 'z', 0.13f, 0.12f, 0.11f, 0.20f)
                pushCylinder(out, 0.12f, 1.24f, -2.47f, 0.22f, 0.06f, 10, 'z', chrome[0], chrome[1], chrome[2], chrome[3])
                // Taillights
                pushCylinder(out, -0.84f, 0.86f, -2.24f, 0.13f, 0.07f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
                pushCylinder(out, 0.84f, 0.86f, -2.24f, 0.13f, 0.07f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
                // Tall flagpole
                pushTube(out, Vec3(-0.92f, 1.85f, -1.96f), Vec3(-0.96f, 3.45f, -2.06f), 0.036f, 0.025f, 6, 0.32f, 0.24f, 0.18f, 0.48f)
            }
            1 -> {
                val body = floatArrayOf(0.16f, 0.17f, 0.19f, 0.94f)
                val slices = listOf(
                    HullSlice(-2.18f, 0.40f, 0.72f, 0.94f, 0.95f, 0.94f, 1.04f, 0.94f, 0.78f),
                    HullSlice(-1.28f, 0.38f, 0.78f, 1.04f, 1.22f, 1.00f, 1.10f, 0.96f, 0.76f),
                    HullSlice(0.10f,  0.38f, 0.76f, 1.02f, 1.38f, 0.96f, 1.02f, 0.90f, 0.72f),
                    HullSlice(0.85f,  0.38f, 0.74f, 0.98f, 1.00f, 0.96f, 1.04f, 0.94f, 0.84f),
                    HullSlice(2.15f,  0.42f, 0.68f, 0.86f, 0.88f, 0.90f, 0.96f, 0.84f, 0.70f)
                )
                pushLoftedCarHull(out, slices, body[0], body[1], body[2], body[3])
                pushBox(out, 0f, 1.06f, -2.04f, 1.88f, 0.07f, 0.26f, dark[0], dark[1], dark[2], dark[3])
                pushBox(out, 0f, 0.50f, -2.22f, 2.08f, 0.16f, 0.16f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, -0.68f, 0.76f, -2.20f, 0.48f, 0.12f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, 0.68f, 0.76f, -2.20f, 0.48f, 0.12f, 0.06f, tail[0], tail[1], tail[2], tail[3])
            }
            2 -> {
                val body = floatArrayOf(0.58f, 0.22f, 0.12f, 0.92f)
                val slices = listOf(
                    HullSlice(-1.88f, 0.44f, 0.74f, 0.96f, 0.98f, 0.84f, 0.92f, 0.84f, 0.68f),
                    HullSlice(-0.45f, 0.42f, 0.76f, 1.00f, 1.44f, 0.82f, 0.90f, 0.80f, 0.62f),
                    HullSlice(0.65f,  0.42f, 0.72f, 0.92f, 0.96f, 0.72f, 0.78f, 0.68f, 0.56f),
                    HullSlice(1.92f,  0.48f, 0.68f, 0.84f, 0.86f, 0.54f, 0.58f, 0.50f, 0.42f)
                )
                pushLoftedCarHull(out, slices, body[0], body[1], body[2], body[3])
                pushBox(out, 0f, 0.96f, 1.25f, 0.68f, 0.34f, 0.72f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, 0f, 0.58f, -1.96f, 1.88f, 0.15f, 0.15f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushCylinder(out, -0.60f, 0.78f, -1.92f, 0.11f, 0.06f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
                pushCylinder(out, 0.60f, 0.78f, -1.92f, 0.11f, 0.06f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
            }
            3 -> {
                // Dakar Heavy Raid Truck (orange cab + tall desert-tan cargo box + vertical exhaust stacks)
                val cabOrange = floatArrayOf(0.84f, 0.38f, 0.10f, 0.92f)
                val boxTan = floatArrayOf(0.76f, 0.66f, 0.48f, 0.88f)
                // Heavy steel frame chassis
                pushBox(out, 0f, 0.78f, 0f, 2.26f, 0.32f, 4.92f, dark[0], dark[1], dark[2], dark[3])
                // Tall rear rally equipment cargo box
                pushBox(out, 0f, 1.98f, -0.78f, 2.38f, 2.12f, 3.24f, boxTan[0], boxTan[1], boxTan[2], boxTan[3])
                // Orange racing stripe along rear box sides
                pushBox(out, 0f, 1.48f, -0.78f, 2.41f, 0.34f, 3.22f, cabOrange[0], cabOrange[1], cabOrange[2], cabOrange[3])
                // Rear roll-up metal door detail & bumper underride bar
                pushBox(out, 0f, 1.92f, -2.42f, 1.92f, 1.56f, 0.05f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, 0f, 0.66f, -2.50f, 2.38f, 0.24f, 0.22f, chrome[0], chrome[1], chrome[2], chrome[3])
                // Twin upright chrome exhaust stacks behind cab
                pushTube(out, Vec3(-1.12f, 0.92f, 0.92f), Vec3(-1.12f, 3.20f, 0.92f), 0.075f, 0.075f, 8, chrome[0], chrome[1], chrome[2], chrome[3])
                pushTube(out, Vec3(1.12f, 0.92f, 0.92f), Vec3(1.12f, 3.20f, 0.92f), 0.075f, 0.075f, 8, chrome[0], chrome[1], chrome[2], chrome[3])
                // Cab-over front cabin
                pushBox(out, 0f, 1.76f, 1.70f, 2.28f, 1.64f, 1.48f, cabOrange[0], cabOrange[1], cabOrange[2], cabOrange[3])
                pushBox(out, 0f, 2.12f, 2.45f, 1.98f, 0.56f, 0.05f, 0.07f, 0.09f, 0.10f, 0.72f)
                // Rear taillights + amber markers on top corners
                pushBox(out, -0.84f, 0.96f, -2.48f, 0.38f, 0.16f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, 0.84f, 0.96f, -2.48f, 0.38f, 0.16f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, -1.04f, 2.94f, -2.42f, 0.18f, 0.12f, 0.06f, amber[0], amber[1], amber[2], amber[3])
                pushBox(out, 1.04f, 2.94f, -2.42f, 0.18f, 0.12f, 0.06f, amber[0], amber[1], amber[2], amber[3])
                // Tall flagpole mounted on rear-left corner
                pushTube(out, Vec3(1.06f, 2.86f, -2.36f), Vec3(1.08f, 4.10f, -2.44f), 0.036f, 0.025f, 6, 0.32f, 0.24f, 0.18f, 0.48f)
            }
            4 -> {
                // Baja Trophy Pickup Truck (crimson widebody + angled bed spares + lightbar)
                val bodyRed = floatArrayOf(0.72f, 0.14f, 0.12f, 0.92f)
                val sandBed = floatArrayOf(0.82f, 0.72f, 0.52f, 0.88f)
                // Lower widebody hull
                pushBox(out, 0f, 0.82f, 0f, 2.18f, 0.64f, 4.48f, bodyRed[0], bodyRed[1], bodyRed[2], bodyRed[3])
                // Sand-colored flared rear fenders & hood stripes
                pushBox(out, -1.12f, 0.88f, -1.36f, 0.16f, 0.42f, 1.24f, sandBed[0], sandBed[1], sandBed[2], sandBed[3])
                pushBox(out, 1.12f, 0.88f, -1.36f, 0.16f, 0.42f, 1.24f, sandBed[0], sandBed[1], sandBed[2], sandBed[3])
                // Pickup cab
                pushBox(out, 0f, 1.44f, 0.36f, 1.88f, 0.62f, 1.56f, bodyRed[0], bodyRed[1], bodyRed[2], bodyRed[3])
                pushBox(out, 0f, 1.46f, -0.43f, 1.56f, 0.42f, 0.05f, 0.07f, 0.09f, 0.10f, 0.70f)
                // Roof LED light bar
                pushBox(out, 0f, 1.80f, 0.92f, 1.38f, 0.12f, 0.14f, whiteLamp[0], whiteLamp[1], whiteLamp[2], whiteLamp[3])
                // Open bed floor + angled tubular roll cage + twin spare tires
                pushBox(out, 0f, 0.92f, -1.34f, 1.78f, 0.14f, 1.66f, dark[0], dark[1], dark[2], dark[3])
                pushTube(out, Vec3(-0.84f, 1.72f, -0.44f), Vec3(-0.84f, 1.06f, -2.14f), 0.040f, 0.040f, 6, dark[0], dark[1], dark[2], dark[3])
                pushTube(out, Vec3(0.84f, 1.72f, -0.44f), Vec3(0.84f, 1.06f, -2.14f), 0.040f, 0.040f, 6, dark[0], dark[1], dark[2], dark[3])
                pushCylinder(out, -0.42f, 1.26f, -1.48f, 0.42f, 0.28f, 12, 'x', 0.13f, 0.12f, 0.11f, 0.20f)
                pushCylinder(out, 0.42f, 1.26f, -1.48f, 0.42f, 0.28f, 12, 'x', 0.13f, 0.12f, 0.11f, 0.20f)
                // Heavy steel rear bumper & wide taillights
                pushBox(out, 0f, 0.56f, -2.28f, 2.22f, 0.20f, 0.18f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushBox(out, -0.92f, 0.88f, -2.25f, 0.22f, 0.30f, 0.06f, tail[0], tail[1], tail[2], tail[3])
                pushBox(out, 0.92f, 0.88f, -2.25f, 0.22f, 0.30f, 0.06f, tail[0], tail[1], tail[2], tail[3])
            }
            else -> {
                // Cobalt Blue Rally Dune Rail / Sand Buggy (exposed rear V8 + tall wing spoiler)
                val blue = floatArrayOf(0.14f, 0.36f, 0.74f, 0.94f)
                val yellow = floatArrayOf(0.95f, 0.74f, 0.14f, 0.90f)
                val slices = listOf(
                    HullSlice(-1.82f, 0.46f, 0.72f, 0.94f, 0.96f, 0.80f, 0.88f, 0.78f, 0.62f),
                    HullSlice(-0.35f, 0.44f, 0.74f, 0.98f, 1.04f, 0.84f, 0.92f, 0.80f, 0.64f),
                    HullSlice(0.88f,  0.46f, 0.70f, 0.90f, 0.94f, 0.68f, 0.74f, 0.62f, 0.50f),
                    HullSlice(1.94f,  0.52f, 0.66f, 0.80f, 0.82f, 0.46f, 0.50f, 0.42f, 0.34f)
                )
                pushLoftedCarHull(out, slices, blue[0], blue[1], blue[2], blue[3])
                // Yellow tubular safety cage roof
                pushTube(out, Vec3(-0.66f, 0.94f, -0.78f), Vec3(-0.56f, 1.56f, -0.32f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(0.66f, 0.94f, -0.78f), Vec3(0.56f, 1.56f, -0.32f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(-0.56f, 1.56f, -0.32f), Vec3(-0.56f, 1.56f, 0.48f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(0.56f, 1.56f, -0.32f), Vec3(0.56f, 1.56f, 0.48f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(-0.56f, 1.56f, 0.48f), Vec3(-0.64f, 0.90f, 1.04f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                pushTube(out, Vec3(0.56f, 1.56f, 0.48f), Vec3(0.64f, 0.90f, 1.04f), 0.036f, 0.036f, 6, yellow[0], yellow[1], yellow[2], yellow[3])
                // High desert wing spoiler
                pushBox(out, -0.58f, 1.38f, -1.68f, 0.06f, 0.48f, 0.24f, dark[0], dark[1], dark[2], dark[3])
                pushBox(out, 0.58f, 1.38f, -1.68f, 0.06f, 0.48f, 0.24f, dark[0], dark[1], dark[2], dark[3])
                pushRotatedBox(out, 0f, 1.62f, -1.72f, 1.68f, 0.06f, 0.36f, -0.22f, yellow[0], yellow[1], yellow[2], yellow[3])
                // Exposed rear chrome V8 + twin exhaust headers
                pushBox(out, 0f, 1.04f, -1.26f, 0.72f, 0.36f, 0.80f, chrome[0], chrome[1], chrome[2], chrome[3])
                pushTube(out, Vec3(-0.34f, 0.88f, -1.70f), Vec3(-0.34f, 0.82f, -2.06f), 0.07f, 0.07f, 8, chrome[0], chrome[1], chrome[2], chrome[3])
                pushTube(out, Vec3(0.34f, 0.88f, -1.70f), Vec3(0.34f, 0.82f, -2.06f), 0.07f, 0.07f, 8, chrome[0], chrome[1], chrome[2], chrome[3])
                pushCylinder(out, -0.60f, 0.80f, -1.86f, 0.11f, 0.06f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
                pushCylinder(out, 0.60f, 0.80f, -1.86f, 0.11f, 0.06f, 10, 'z', tail[0], tail[1], tail[2], tail[3])
            }
        }
        return uploadInterleaved(out.toArray(), 10, listOf(3, 3, 4))
    }

    /**
     * Detailed chunky off-road desert wheel: deep tread lugs, steel rim dish, 5 spokes & lug nuts!
     */
    fun buildWheel(): GpuMesh {
        val out = FloatList(8000)
        // Outer rugged rubber tire
        pushCylinder(out, 0f, 0f, 0f, 0.48f, 0.44f, 18, 'x', 0.12f, 0.11f, 0.10f, 0.20f)
        // Deep knobby off-road tread blocks
        for (i in 0 until 14) {
            val a = (i / 14f) * 2f * PI.toFloat()
            val cy = cos(a) * 0.49f
            val cz = sin(a) * 0.49f
            pushBox(out, -0.11f, cy, cz, 0.16f, 0.075f, 0.09f, 0.20f, 0.16f, 0.13f, 0.20f)
            pushBox(out, 0.11f, cy, cz, 0.16f, 0.075f, 0.09f, 0.20f, 0.16f, 0.13f, 0.20f)
        }
        // Steel rim dish & hub
        pushCylinder(out, 0f, 0f, 0f, 0.26f, 0.46f, 14, 'x', 0.60f, 0.58f, 0.54f, 0.72f)
        pushCylinder(out, 0f, 0f, 0f, 0.11f, 0.50f, 10, 'x', 0.26f, 0.24f, 0.22f, 0.68f)
        // 5 spokes radiating on both sides
        for (i in 0 until 5) {
            val a = (i / 5f) * 2f * PI.toFloat()
            val dy = cos(a) * 0.18f
            val dz = sin(a) * 0.18f
            pushTube(out, Vec3(0.24f, 0f, 0f), Vec3(0.24f, dy, dz), 0.032f, 0.042f, 6, 0.66f, 0.64f, 0.60f, 0.72f)
            pushTube(out, Vec3(-0.24f, 0f, 0f), Vec3(-0.24f, dy, dz), 0.032f, 0.042f, 6, 0.66f, 0.64f, 0.60f, 0.72f)
        }
        return uploadInterleaved(out.toArray(), 10, listOf(3, 3, 4))
    }

    /**
     * Subdivided flag cloth grid anchored at (0, 0, 0) trailing along -Z.
     */
    fun buildFlagCloth(cols: Int = 18, rows: Int = 10, width: Float = 1.72f, height: Float = 0.96f): GpuMesh {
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
        return uploadInterleaved(out.toArray(), 5, listOf(3, 2))
    }

    /**
     * Brilliant-cut 8-sided faceted 3D diamond gem (flat facet normals for crisp crystal glints!).
     * Layout: pos(3), normal(3).
     */
    fun buildDiamond(): GpuMesh {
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
            // Top octagonal table (CCW facing +Y)
            pushFacet(tableCenter, tbl[j], tbl[i])
            // Crown facets (table -> girdleTop)
            pushFacet(tbl[i], tbl[j], gTop[i])
            pushFacet(tbl[j], gTop[j], gTop[i])
            // Girdle side bevel
            pushFacet(gTop[i], gTop[j], gBot[i])
            pushFacet(gTop[j], gBot[j], gBot[i])
            // Deep pavilion tapering down to sharp culet
            pushFacet(gBot[i], gBot[j], culet)
        }
        return uploadInterleaved(out.toArray(), 6, listOf(3, 3))
    }

    /**
     * Flat thin glowing ring placed beneath collectible diamonds for instant readability at high speed.
     * Layout: pos(3), normal(3).
     */
    fun buildDiamondHalo(innerR: Float = 0.72f, outerR: Float = 0.96f, segs: Int = 20): GpuMesh {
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
        return uploadInterleaved(out.toArray(), 6, listOf(3, 3))
    }
}
