package com.elkaddiri.rgaith.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import com.elkaddiri.rgaith.math.MathUtil
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates high-resolution seamless procedural PBR textures (512x512) with zero external assets:
 *  - Voronoi desiccation-cracked desert playa road (albedo + normal + roughness)
 *  - Stratified sandstone canyon cliff rock (albedo + normal)
 *  - Weathered turquoise/teal rusted car metal (albedo + normal)
 */
object ProceduralTextures {

    private data class VoronoiSample(val f1: Float, val f2: Float, val cellId: Float)

    private fun tileableVoronoi(u: Float, v: Float, cells: Int): VoronoiSample {
        val px = u * cells
        val py = v * cells
        val ix = floor(px).toInt()
        val iy = floor(py).toInt()
        var f1 = 10f
        var f2 = 10f
        var id = 0f

        for (oy in -1..1) {
            for (ox in -1..1) {
                val cx = ((ix + ox) % cells + cells) % cells
                val cy = ((iy + oy) % cells + cells) % cells
                val rx = MathUtil.hash2D(cx * 17 + 3, cy * 31 + 7)
                val ry = MathUtil.hash2D(cx * 41 + 11, cy * 13 + 19)
                val dx = (ix + ox + rx) - px
                val dy = (iy + oy + ry) - py
                val d = sqrt(dx * dx + dy * dy)
                if (d < f1) {
                    f2 = f1
                    f1 = d
                    id = MathUtil.hash2D(cx + 97, cy + 53)
                } else if (d < f2) {
                    f2 = d
                }
            }
        }
        return VoronoiSample(f1, f2, id)
    }

    private fun tileableFbm(u: Float, v: Float, freq: Int, octaves: Int = 4): Float {
        var sum = 0f
        var amp = 0.5f
        var f = freq
        var norm = 0f
        for (i in 0 until octaves) {
            sum += tileableNoise(u, v, f) * amp
            norm += amp
            amp *= 0.5f
            f *= 2
        }
        return sum / max(norm, 1e-5f)
    }

    private fun tileableNoise(u: Float, v: Float, period: Int): Float {
        val px = u * period
        val py = v * period
        val ix = floor(px).toInt()
        val iy = floor(py).toInt()
        val fx = px - ix
        val fy = py - iy
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        val x0 = ((ix % period) + period) % period
        val y0 = ((iy % period) + period) % period
        val x1 = (x0 + 1) % period
        val y1 = (y0 + 1) % period
        val a = MathUtil.hash2D(x0 + period * 3, y0 + period * 7)
        val b = MathUtil.hash2D(x1 + period * 3, y0 + period * 7)
        val c = MathUtil.hash2D(x0 + period * 3, y1 + period * 7)
        val d = MathUtil.hash2D(x1 + period * 3, y1 + period * 7)
        return MathUtil.lerp(MathUtil.lerp(a, b, ux), MathUtil.lerp(c, d, ux), uy)
    }

    data class RoadTextures(val albedo: Int, val normal: Int, val roughness: Int)
    data class RockTextures(val albedo: Int, val normal: Int)

    /**
     * Generates matched cracked desert mud road PBR texture set (albedo + normal + roughness).
     */
    fun createRoadTextures(size: Int = 512): RoadTextures {
        val albedo = ByteArray(size * size * 4)
        val heights = FloatArray(size * size)
        val rough = ByteArray(size * size * 4)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size

                // Slight organic warp so Voronoi cracks look natural rather than geometric
                val wx = u + (tileableFbm(u, v, 4, 3) - 0.5f) * 0.045f
                val wy = v + (tileableFbm(u + 0.31f, v + 0.17f, 4, 3) - 0.5f) * 0.045f

                // Primary big mud plates + secondary fine cracks
                val v1 = tileableVoronoi(wx, wy, 7)
                val v2 = tileableVoronoi(wx + 0.13f, wy + 0.29f, 16)
                val edge1 = v1.f2 - v1.f1
                val edge2 = v2.f2 - v2.f1

                val crack1 = MathUtil.smoothstep(0.015f, 0.085f, edge1)
                val crack2 = MathUtil.smoothstep(0.010f, 0.060f, edge2)
                val plateBevel = MathUtil.lerp(0.62f, 1.0f, crack1) * MathUtil.lerp(0.84f, 1.0f, crack2)

                // Subtle tire ruts running longitudinally along the road
                val rutL = MathUtil.smoothstep(0.14f, 0.0f, abs(u - 0.30f))
                val rutR = MathUtil.smoothstep(0.14f, 0.0f, abs(u - 0.70f))
                val rutMask = max(rutL, rutR)
                val tread = sin(v * 2f * PI.toFloat() * 44f) * 0.5f + 0.5f

                val grit = tileableFbm(u, v, 16, 4)
                val fineSand = tileableNoise(u, v, 64)
                val plateTone = 0.90f + (v1.cellId - 0.5f) * 0.16f

                // Height map for sharp crack bevels and compacted tire tracks
                val h = plateBevel * 0.72f + grit * 0.16f + fineSand * 0.06f - rutMask * (0.14f - tread * 0.03f)
                heights[y * size + x] = h

                // Albedo color: warm golden terracotta clay + darker cracks + compacted dust ruts
                var r = (0.76f * plateTone + (grit - 0.5f) * 0.14f) * MathUtil.lerp(0.36f, 1.04f, crack1) * MathUtil.lerp(0.76f, 1.0f, crack2)
                var g = (0.49f * plateTone + (grit - 0.5f) * 0.11f) * MathUtil.lerp(0.30f, 1.02f, crack1) * MathUtil.lerp(0.74f, 1.0f, crack2)
                var b = (0.27f * plateTone + (grit - 0.5f) * 0.08f) * MathUtil.lerp(0.24f, 1.0f, crack1) * MathUtil.lerp(0.70f, 1.0f, crack2)

                // Darken tire ruts slightly and highlight fine dust ridges
                r = MathUtil.lerp(r, r * 0.80f, rutMask * 0.6f)
                g = MathUtil.lerp(g, g * 0.79f, rutMask * 0.6f)
                b = MathUtil.lerp(b, b * 0.78f, rutMask * 0.6f)

                // Micro pebbles
                if (fineSand > 0.88f && crack1 > 0.35f) {
                    val pebble = 0.72f + (fineSand - 0.88f) * 1.4f
                    r *= pebble; g *= pebble; b *= pebble
                }

                val idx = (y * size + x) * 4
                albedo[idx] = (MathUtil.clamp(r, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 1] = (MathUtil.clamp(g, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 2] = (MathUtil.clamp(b, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 3] = 255.toByte()

                // Roughness: hard baked clay plates slightly lower (~0.62), cracks very rough (0.95), ruts compacted (0.52)
                val rg = MathUtil.clamp(MathUtil.lerp(0.96f, 0.64f, crack1) - rutMask * 0.14f + (grit - 0.5f) * 0.16f, 0.35f, 0.98f)
                val rgB = (rg * 255).toInt().toByte()
                rough[idx] = rgB; rough[idx + 1] = rgB; rough[idx + 2] = rgB; rough[idx + 3] = 255.toByte()
            }
        }

        return RoadTextures(
            albedo = uploadRGBA(size, size, albedo, isSrgb = false),
            normal = uploadRGBA(size, size, heightsToNormals(size, heights, 7.2f), isSrgb = false),
            roughness = uploadRGBA(size, size, rough, isSrgb = false)
        )
    }

    /**
     * Generates matched stratified desert canyon sandstone textures (albedo + normal).
     */
    fun createRockTextures(size: Int = 512): RockTextures {
        val albedo = ByteArray(size * size * 4)
        val heights = FloatArray(size * size)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size

                val warp = (tileableFbm(u, v, 4, 3) - 0.5f) * 0.08f
                val bandCoord = v + warp * 0.65f
                val strata1 = 0.5f + 0.5f * sin(bandCoord * 2f * PI.toFloat() * 7f)
                val strata2 = 0.5f + 0.5f * sin(bandCoord * 2f * PI.toFloat() * 19f + 1.2f)
                val strataStep = MathUtil.smoothstep(0.2f, 0.8f, strata1) * 0.7f + strata2 * 0.3f

                val vor = tileableVoronoi(u + warp, v + warp * 0.5f, 10)
                val crackEdge = MathUtil.smoothstep(0.012f, 0.075f, vor.f2 - vor.f1)
                val vertErosion = tileableFbm(u * 2f - floor(u * 2f), v * 0.5f, 8, 3)
                val chip = tileableFbm(u, v, 16, 4)

                // Stepped sandstone rock height
                val h = strataStep * 0.48f + crackEdge * 0.32f + chip * 0.16f + vertErosion * 0.08f
                heights[y * size + x] = h

                // Natural red-ochre / sienna / burnt terracotta sandstone palette
                var r = MathUtil.lerp(0.42f, 0.80f, strataStep)
                var g = MathUtil.lerp(0.16f, 0.41f, strataStep)
                var b = MathUtil.lerp(0.09f, 0.23f, strataStep)

                // Subtle darker iron-oxide bands & pale wind-blown sand ledges
                val oxideBand = MathUtil.smoothstep(0.75f, 0.95f, abs(sin(bandCoord * 2f * PI.toFloat() * 11f)))
                r = MathUtil.lerp(r, 0.30f, oxideBand * 0.45f)
                g = MathUtil.lerp(g, 0.12f, oxideBand * 0.45f)
                b = MathUtil.lerp(b, 0.07f, oxideBand * 0.45f)

                val ao = MathUtil.lerp(0.32f, 1.0f, crackEdge) * (0.82f + 0.32f * chip)
                r *= ao; g *= ao; b *= ao

                val idx = (y * size + x) * 4
                albedo[idx] = (MathUtil.clamp(r, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 1] = (MathUtil.clamp(g, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 2] = (MathUtil.clamp(b, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 3] = 255.toByte()
            }
        }

        return RockTextures(
            albedo = uploadRGBA(size, size, albedo, isSrgb = false),
            normal = uploadRGBA(size, size, heightsToNormals(size, heights, 8.5f), isSrgb = false)
        )
    }

    /**
     * Generates a realistic weathered metal patina texture (scratches, rust patches, dust splatter)
     * multiplied/blended over vehicle vertex colors in the PBR car shader.
     */
    fun createWeatheringTexture(size: Int = 256): Int {
        val pixels = ByteArray(size * size * 4)
        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val rustNoise = tileableFbm(u, v, 6, 4)
                val streaks = tileableFbm(u * 2f - floor(u * 2f), v, 8, 3)
                val grit = tileableNoise(u, v, 32)
                // R = rust mask, G = surface scratch/bump, B = dust/dirt factor
                val rustMask = MathUtil.smoothstep(0.56f, 0.74f, rustNoise * 0.78f + streaks * 0.28f)
                val scratch = MathUtil.clamp(0.42f + grit * 0.35f + streaks * 0.23f, 0f, 1f)
                val dust = MathUtil.clamp(tileableFbm(u + 0.4f, v + 0.2f, 5, 3), 0f, 1f)

                val idx = (y * size + x) * 4
                pixels[idx] = (rustMask * 255).toInt().toByte()
                pixels[idx + 1] = (scratch * 255).toInt().toByte()
                pixels[idx + 2] = (dust * 255).toInt().toByte()
                pixels[idx + 3] = 255.toByte()
            }
        }
        return uploadRGBA(size, size, pixels, isSrgb = false)
    }

    /**
     * Generates a crisp, realistic weathered metallic license plate texture reading "2234-A-9".
     */
    fun createLicensePlateTexture(plateText: String = "2234-A-9"): Int {
        val w = 512
        val h = 152
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        // Aged warm off-white reflective aluminum base
        c.drawColor(Color.rgb(236, 232, 220))

        // Subtle desert dust gradient near bottom edge
        val dustPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (y in (h * 0.55f).toInt() until h) {
            val t = (y - h * 0.55f) / (h * 0.45f)
            dustPaint.color = Color.argb((t * 78f).toInt(), 162, 118, 76)
            c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), dustPaint)
        }

        // Embossed outer dark metallic border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9f
            color = Color.rgb(26, 26, 28)
        }
        c.drawRoundRect(RectF(8f, 8f, w - 8f, h - 8f), 14f, 14f, borderPaint)

        // Subtle inner highlight bevel
        val innerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(140, 255, 255, 255)
        }
        c.drawRoundRect(RectF(15f, 15f, w - 15f, h - 15f), 10f, 10f, innerBorder)

        // Subtle stamped divider bars matching Moroccan/classic plate styling
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(42, 40, 38, 34)
        }
        c.drawRect(312f, 22f, 315f, h - 22f, divPaint)
        c.drawRect(408f, 22f, 411f, h - 22f, divPaint)

        // Corner mounting bolts
        val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(88, 86, 82)
        }
        c.drawCircle(28f, 28f, 7f, boltPaint)
        c.drawCircle(w - 28f, 28f, 7f, boltPaint)
        c.drawCircle(28f, h - 28f, 7f, boltPaint)
        c.drawCircle(w - 28f, h - 28f, 7f, boltPaint)

        // Bold embossed stamped license text: 2234-A-9
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(18, 18, 20)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 86f
            letterSpacing = 0.04f
            setShadowLayer(2f, 2f, 2f, Color.argb(110, 255, 255, 255))
        }
        val textY = h * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f + 2f
        c.drawText(plateText, w * 0.5f, textY, textPaint)

        // Subtle red/green heritage accent strip along very top edge
        val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 172, 32, 28)
        }
        c.drawRect(22f, 16f, w - 22f, 20f, stripePaint)

        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        bmp.recycle()
        return tex[0]
    }

    private fun heightsToNormals(size: Int, heights: FloatArray, strength: Float): ByteArray {
        val pixels = ByteArray(size * size * 4)
        for (y in 0 until size) {
            val ym = (y - 1 + size) % size
            val yp = (y + 1) % size
            for (x in 0 until size) {
                val xm = (x - 1 + size) % size
                val xp = (x + 1) % size
                // Sobel operator for cleaner, sharper normal maps without stair-stepping
                val tl = heights[ym * size + xm]; val t = heights[ym * size + x]; val tr = heights[ym * size + xp]
                val l = heights[y * size + xm];                                  val r = heights[y * size + xp]
                val bl = heights[yp * size + xm]; val b = heights[yp * size + x]; val br = heights[yp * size + xp]

                val dx = ((tl + 2f * l + bl) - (tr + 2f * r + br)) * (strength * 0.25f)
                val dy = ((tl + 2f * t + tr) - (bl + 2f * b + br)) * (strength * 0.25f)
                val dz = 1f
                val len = sqrt(dx * dx + dy * dy + dz * dz)
                val idx = (y * size + x) * 4
                pixels[idx] = MathUtil.clamp(((dx / len) * 0.5f + 0.5f) * 255f, 0f, 255f).toInt().toByte()
                pixels[idx + 1] = MathUtil.clamp(((dy / len) * 0.5f + 0.5f) * 255f, 0f, 255f).toInt().toByte()
                pixels[idx + 2] = MathUtil.clamp(((dz / len) * 0.5f + 0.5f) * 255f, 0f, 255f).toInt().toByte()
                pixels[idx + 3] = 255.toByte()
            }
        }
        return pixels
    }

    private fun uploadRGBA(width: Int, height: Int, data: ByteArray, isSrgb: Boolean): Int {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        val buf = ByteBuffer.allocateDirect(data.size)
        buf.put(data).position(0)
        val internal = if (isSrgb) GLES30.GL_SRGB8_ALPHA8 else GLES30.GL_RGBA
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, internal, width, height, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
        )
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)

        // Enable anisotropic filtering if supported by the GPU (sharp road cracks far ahead!)
        val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        if (exts.contains("GL_EXT_texture_filter_anisotropic")) {
            val maxAniso = FloatArray(1)
            GLES30.glGetFloatv(0x84FF /* GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT */, maxAniso, 0)
            val aniso = min(8f, maxAniso[0].coerceAtLeast(1f))
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, 0x84FE /* GL_TEXTURE_MAX_ANISOTROPY_EXT */, aniso)
        }
        return tex[0]
    }
}
