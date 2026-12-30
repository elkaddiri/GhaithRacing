package com.elkaddiri.rgaith.game

import android.graphics.Color
import com.elkaddiri.rgaith.math.Vec3

/**
 * Collectible 3D diamond tiers placed along every track biome.
 * Ordered from common Copper to ultra-rare Royal Pure Diamond.
 */
enum class GemTier(
    val labelAr: String,
    val labelEn: String,
    val coinValue: Int,
    val nitroBonus: Float,
    val scale: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val glow: Float,
    val argb: Int
) {
    COPPER(
        "نحاسية", "Copper", 10, 0.03f, 0.86f,
        0.92f, 0.48f, 0.22f, 0.42f, Color.rgb(228, 126, 62)
    ),
    SILVER(
        "فضية", "Silver", 25, 0.06f, 0.97f,
        0.86f, 0.91f, 0.97f, 0.62f, Color.rgb(214, 228, 244)
    ),
    GOLD(
        "ذهبية", "Gold", 50, 0.12f, 1.09f,
        1.00f, 0.80f, 0.14f, 0.88f, Color.rgb(255, 206, 48)
    ),
    EMERALD(
        "زمردية", "Emerald", 80, 0.18f, 1.16f,
        0.10f, 0.92f, 0.48f, 1.02f, Color.rgb(46, 228, 128)
    ),
    SAPPHIRE(
        "ياقوت أزرق", "Sapphire", 120, 0.25f, 1.24f,
        0.16f, 0.62f, 1.00f, 1.16f, Color.rgb(58, 166, 255)
    ),
    RUBY(
        "ياقوت أحمر", "Ruby", 200, 0.40f, 1.34f,
        1.00f, 0.18f, 0.36f, 1.32f, Color.rgb(255, 64, 102)
    ),
    DIAMOND(
        "ألماسة ملكية", "Royal Diamond", 350, 0.60f, 1.46f,
        0.66f, 0.97f, 1.00f, 1.65f, Color.rgb(154, 246, 255)
    )
}

data class GemPickup(
    val id: Int,
    var s: Float,
    var lateral: Float,
    var tier: GemTier,
    val phase: Float,
    val pos: Vec3 = Vec3(),
    var collected: Boolean = false,
    var respawnTimer: Float = 0f
)
