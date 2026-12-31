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
    data class DetailTextures(val albedo: Int, val normal: Int)

    /**
     * Generates photorealistic compacted rally dirt & gravel track PBR textures (albedo + normal + roughness):
     * fine multi-octave aggregate, worn dual-tire chevron ruts, loose pebbles & dry earth fractures.
     */
    fun createRoadTextures(size: Int = 512): RoadTextures {
        val albedo = ByteArray(size * size * 4)
        val heights = FloatArray(size * size)
        val rough = ByteArray(size * size * 4)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size

                val macro = tileableFbm(u, v, 6, 4)
                val med = tileableFbm(u + 0.19f, v + 0.37f, 16, 4)
                val grit = tileableNoise(u, v, 64)
                val microGrit = tileableNoise(u + 0.11f, v + 0.23f, 128)

                // Fine loose stones/pebbles instead of oversized geometric tiles
                val stones = tileableVoronoi(u + (macro - 0.5f) * 0.03f, v + (macro - 0.5f) * 0.03f, 24)
                val stoneCrevice = MathUtil.smoothstep(0.015f, 0.095f, stones.f2 - stones.f1)
                val pebbleBump = if (stones.f1 < 0.22f && stones.cellId > 0.62f) {
                    (1f - stones.f1 / 0.22f) * 0.22f
                } else 0f

                // Compacted twin off-road tire ruts with knobby chevron tread pattern
                val rutL = MathUtil.smoothstep(0.115f, 0.0f, abs(u - 0.34f))
                val rutR = MathUtil.smoothstep(0.115f, 0.0f, abs(u - 0.66f))
                val rutMask = max(rutL, rutR)
                val chevron = sin((v * 38f + abs(u - 0.5f) * 18f) * 2f * PI.toFloat()) * 0.5f + 0.5f
                val trackShoulder = MathUtil.smoothstep(0.16f, 0.10f, abs(u - 0.34f)) * (1f - rutL) +
                    MathUtil.smoothstep(0.16f, 0.10f, abs(u - 0.66f)) * (1f - rutR)

                val h = macro * 0.28f + med * 0.30f + grit * 0.16f + microGrit * 0.08f +
                    stoneCrevice * 0.10f + pebbleBump - rutMask * (0.16f - chevron * 0.045f) + trackShoulder * 0.06f
                heights[y * size + x] = h

                // Neutral mineral luminance so every biome displays authentic gravel/sand/earth tones
                var tone = 0.72f + (macro - 0.5f) * 0.20f + (med - 0.5f) * 0.18f + (grit - 0.5f) * 0.14f + (microGrit - 0.5f) * 0.08f
                tone *= MathUtil.lerp(0.76f, 1.03f, stoneCrevice)
                tone = MathUtil.lerp(tone, tone * 0.79f + chevron * 0.04f, rutMask * 0.68f)
                tone = MathUtil.lerp(tone, tone * 1.09f, (trackShoulder * 0.35f).coerceAtMost(0.4f))
                if (pebbleBump > 0.08f) {
                    val pTone = 0.82f + (stones.cellId - 0.6f) * 0.55f
                    tone *= pTone
                }

                val r = MathUtil.clamp(tone * 1.01f, 0f, 1f)
                val g = MathUtil.clamp(tone * 1.00f, 0f, 1f)
                val b = MathUtil.clamp(tone * 0.98f, 0f, 1f)

                val idx = (y * size + x) * 4
                albedo[idx] = (r * 255).toInt().toByte()
                albedo[idx + 1] = (g * 255).toInt().toByte()
                albedo[idx + 2] = (b * 255).toInt().toByte()
                albedo[idx + 3] = 255.toByte()

                val rg = MathUtil.clamp(0.86f - rutMask * 0.24f + (med - 0.5f) * 0.18f - pebbleBump * 0.3f, 0.38f, 0.96f)
                val rgB = (rg * 255).toInt().toByte()
                rough[idx] = rgB; rough[idx + 1] = rgB; rough[idx + 2] = rgB; rough[idx + 3] = 255.toByte()
            }
        }

        return RoadTextures(
            albedo = uploadRGBA(size, size, albedo, isSrgb = false),
            normal = uploadRGBA(size, size, heightsToNormals(size, heights, 11.5f), isSrgb = false),
            roughness = uploadRGBA(size, size, rough, isSrgb = false)
        )
    }

    /**
     * Generates neutral stratified geological rock textures (albedo + crisp fracture normal map)
     * so every biome (sandstone, Atlas granite, mossy stone, dark volcanic basalt) shades naturally.
     */
    fun createRockTextures(size: Int = 512): RockTextures {
        val albedo = ByteArray(size * size * 4)
        val heights = FloatArray(size * size)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size

                val warp = (tileableFbm(u, v, 4, 4) - 0.5f) * 0.10f
                val bandCoord = v + warp * 0.72f
                val strata1 = 0.5f + 0.5f * sin(bandCoord * 2f * PI.toFloat() * 8f)
                val strata2 = 0.5f + 0.5f * sin(bandCoord * 2f * PI.toFloat() * 23f + 1.2f)
                val strataStep = MathUtil.smoothstep(0.18f, 0.82f, strata1) * 0.68f + strata2 * 0.32f

                val vor = tileableVoronoi(u + warp, v + warp * 0.45f, 12)
                val crackEdge = MathUtil.smoothstep(0.010f, 0.070f, vor.f2 - vor.f1)
                val vertErosion = tileableFbm(u * 2f - floor(u * 2f), v * 0.5f, 8, 4)
                val chip = tileableFbm(u, v, 24, 4)
                val microGrain = tileableNoise(u, v, 96)

                val h = strataStep * 0.44f + crackEdge * 0.32f + chip * 0.15f + vertErosion * 0.08f + microGrain * 0.05f
                heights[y * size + x] = h

                // Neutral geological rock luminance with strata seams & dark fracture cavity AO
                var lum = MathUtil.lerp(0.46f, 0.90f, strataStep)
                val seamBand = MathUtil.smoothstep(0.76f, 0.96f, abs(sin(bandCoord * 2f * PI.toFloat() * 13f)))
                lum = MathUtil.lerp(lum, 0.32f, seamBand * 0.42f)
                val ao = MathUtil.lerp(0.30f, 1.0f, crackEdge) * (0.80f + 0.30f * chip + 0.10f * microGrain)
                lum = MathUtil.clamp(lum * ao, 0f, 1f)

                val idx = (y * size + x) * 4
                albedo[idx] = (lum * 255).toInt().toByte()
                albedo[idx + 1] = (MathUtil.clamp(lum * 0.99f, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 2] = (MathUtil.clamp(lum * 0.97f, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 3] = 255.toByte()
            }
        }

        return RockTextures(
            albedo = uploadRGBA(size, size, albedo, isSrgb = false),
            normal = uploadRGBA(size, size, heightsToNormals(size, heights, 12.5f), isSrgb = false)
        )
    }

    /**
     * Generates organic open-world ground detail textures:
     *  - RGB = Natural multi-species botanical grass/turf & dry earth mosaic
     *  - Alpha = Wind-swept crisp desert sand ripple relief
     *  - Normal = Crisp grass/sand-ripple surface normal map
     */
    fun createDetailTextures(size: Int = 512): DetailTextures {
        val albedo = ByteArray(size * size * 4)
        val heights = FloatArray(size * size)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size

                // Crisp wind-swept Sahara sand ripples (stored in Alpha for desert/erg/coastal blending)
                val windWarp = (tileableFbm(u, v, 6, 3) - 0.5f) * 0.12f
                val ripple = 0.5f + 0.5f * sin((u * 14f + v * 5f + windWarp) * 2f * PI.toFloat())
                val sharpRipple = MathUtil.smoothstep(0.15f, 0.85f, ripple) * 0.72f + tileableNoise(u, v, 96) * 0.28f

                // Rich organic turf / grass / clover / soil texture for savanna, forest, oasis, mountains
                val patch = tileableFbm(u, v, 6, 4)
                val blades1 = tileableFbm(u, v, 24, 3)
                val blades2 = tileableNoise(u + 0.17f, v + 0.41f, 96)
                val tuft = MathUtil.clamp(blades1 * 0.65f + blades2 * 0.35f, 0f, 1f)

                // Soil crevices vs sunlit leaf tips
                val soilMix = MathUtil.smoothstep(0.28f, 0.68f, patch * 0.6f + tuft * 0.4f)
                val r = MathUtil.lerp(0.28f, 0.26f, soilMix) + tuft * 0.16f
                val g = MathUtil.lerp(0.22f, 0.48f, soilMix) + tuft * 0.20f
                val b = MathUtil.lerp(0.12f, 0.14f, soilMix) + tuft * 0.06f

                heights[y * size + x] = sharpRipple * 0.48f + tuft * 0.42f + patch * 0.10f

                val idx = (y * size + x) * 4
                albedo[idx] = (MathUtil.clamp(r, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 1] = (MathUtil.clamp(g, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 2] = (MathUtil.clamp(b, 0f, 1f) * 255).toInt().toByte()
                albedo[idx + 3] = (MathUtil.clamp(sharpRipple, 0f, 1f) * 255).toInt().toByte()
            }
        }

        return DetailTextures(
            albedo = uploadRGBA(size, size, albedo, isSrgb = false),
            normal = uploadRGBA(size, size, heightsToNormals(size, heights, 9.5f), isSrgb = false)
        )
    }

    /**
     * Generates clean automotive metallic micro-grain + subtle lower-body trail dust splatter
     * without heavy blotchy rust, keeping clearcoat vehicle paint sharp and showroom-grade.
     */
    fun createWeatheringTexture(size: Int = 256): Int {
        val pixels = ByteArray(size * size * 4)
        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val wearNoise = tileableFbm(u, v, 8, 4)
                val streaks = tileableFbm(u * 2f - floor(u * 2f), v, 10, 3)
                val grit = tileableNoise(u, v, 48)
                // R = subtle edge wear, G = metallic micro-flake / scratch, B = fine lower trail dust
                val edgeWear = MathUtil.smoothstep(0.68f, 0.90f, wearNoise * 0.72f + streaks * 0.28f)
                val microFlake = MathUtil.clamp(0.46f + grit * 0.24f + streaks * 0.14f, 0f, 1f)
                val dust = MathUtil.clamp(tileableFbm(u + 0.4f, v + 0.2f, 8, 3) * 0.85f + grit * 0.15f, 0f, 1f)

                val idx = (y * size + x) * 4
                pixels[idx] = (edgeWear * 255).toInt().toByte()
                pixels[idx + 1] = (microFlake * 255).toInt().toByte()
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
            val aniso = min(16f, maxAniso[0].coerceAtLeast(1f))
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, 0x84FE /* GL_TEXTURE_MAX_ANISOTROPY_EXT */, aniso)
        }
        return tex[0]
    }
}
