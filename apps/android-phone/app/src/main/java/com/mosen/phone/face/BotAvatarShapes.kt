package com.mosen.phone.face

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Full-screen surface themes for Mosen Phone (all pure flat-matte, zero fake gradients or glints):
 * - COBALT: Flat brand Mosen blue (#0D6EFD) with crisp white eyes
 * - OBSIDIAN: Pure OLED black (#000000) with crisp white eyes
 * - CERAMIC: Warm matte ceramic off-white (#F4F3EE) with near-black (#08090B) eyes
 */
enum class FaceSurfaceTheme(
    val id: String,
    val label: String,
    val shortLabel: String,
) {
    COBALT("cobalt", "钴蓝", "钴蓝"),
    OBSIDIAN("obsidian", "极黑", "极黑"),
    CERAMIC("ceramic", "骨白", "骨白"),
    ;

    fun next(): FaceSurfaceTheme = when (this) {
        COBALT -> OBSIDIAN
        OBSIDIAN -> CERAMIC
        CERAMIC -> COBALT
    }

    companion object {
        fun fromId(raw: String?): FaceSurfaceTheme =
            entries.firstOrNull { it.id == raw } ?: OBSIDIAN
    }
}

/**
 * Multi-bot launcher layout modes customizable by the user.
 */
enum class LauncherGridMode(
    val id: String,
    val label: String,
) {
    AUTO("auto", "智能"),
    SINGLE("single", "单脸"),
    GRID_2X2("grid_2x2", "四宫格"),
    GRID_3X3("grid_3x3", "九宫格"),
    ;

    companion object {
        fun fromId(raw: String?): LauncherGridMode =
            entries.firstOrNull { it.id == raw } ?: AUTO
    }
}

/**
 * Canonical BoopFace & Mosen silhouette shapes mirrored 1:1 from `packages/core/src/boopface-art.ts`
 * and `packages/core/src/mosen-tuanzi.ts`.
 *
 * Current 12 mobile picker shapes (`MOSEN_LOOK_SHAPES`):
 * circle, squircle, mochi, stone, platform, cat, clover, star, bot, spark, sun, biscuit.
 * Legacy cloud/bean/blob are kept ONLY for decoding already-saved DB records.
 */
enum class BotBodyShape(val key: String) {
    CIRCLE("circle"),
    SQUIRCLE("squircle"),
    CLOUD("cloud"),
    BEAN("bean"),
    BLOB("blob"),
    MOCHI("mochi"),
    STONE("stone"),
    PLATFORM("platform"),
    CAT("cat"),
    CLOVER("clover"),
    STAR("star"),
    BOT("bot"),
    SPARK("spark"),
    SUN("sun"),
    BISCUIT("biscuit"),
    MOSEN_HERO("mosen_hero"),
}

data class ResolvedBotLook(
    val bodyColor: Color,
    val bodyHex: String,
    val eyeColor: Color,
    val shape: BotBodyShape,
    val isMosenMascot: Boolean = false,
)

data class ShapeEyeFit(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val scale: Float = 1f,
)

object BotAvatarShapes {
    const val MOSEN_BRAND_BLUE_HEX = "#0D6EFD"
    val MosenBrandBlue = Color(0xFF0D6EFD)
    val InkBlack = Color(0xFF08090B)
    private const val BLACK_HEX = "#1C1C1E"
    private const val BLACK_DARK_DISPLAY_HEX = "#E8E8ED"

    // Exact `MOSEN_BOOP_SHAPE_KEYS` order from packages/core/src/mosen-tuanzi.ts
    private val BOOP_SHAPE_ORDER = listOf(
        BotBodyShape.CIRCLE,     // 0
        BotBodyShape.SQUIRCLE,   // 1
        BotBodyShape.CLOUD,      // 2 (retired from picker; decoded only if already saved)
        BotBodyShape.BEAN,       // 3 (retired)
        BotBodyShape.BLOB,       // 4 (retired)
        BotBodyShape.MOCHI,      // 5
        BotBodyShape.STONE,      // 6
        BotBodyShape.PLATFORM,   // 7
        BotBodyShape.CIRCLE,     // 8 (withdrawn sharp-eyes maps to circle)
        BotBodyShape.CAT,        // 9
        BotBodyShape.CLOVER,     // 10
        BotBodyShape.STAR,       // 11
        BotBodyShape.BOT,        // 12
        BotBodyShape.SPARK,      // 13
        BotBodyShape.SUN,        // 14
        BotBodyShape.BISCUIT,    // 15
    )

    // Exact 3 default shapes used by `mosenPartnerLook()` for unshaped bots
    private val DEFAULT_PARTNER_SHAPES = listOf(
        BotBodyShape.CIRCLE,
        BotBodyShape.SQUIRCLE,
        BotBodyShape.MOCHI,
    )

    // Matches `TUANZI_SHAPE_TO_BOOP`
    private val TUANZI_TO_BOOP = intArrayOf(1, 2, 5, 4, 3, 5, 3, 1, 2, 0)

    // Exact 11 `MOSEN_LOOK_COLORS` from packages/core/src/mosen-tuanzi.ts
    val LOOK_PALETTE_HEX = listOf(
        "#1C1C1E", "#9A6B4A", "#E5483D", "#F28A2E", "#F2B634",
        "#3FAE5A", "#22A6A1", "#2F6BD8", "#8A5CD6", "#E5609B", "#8E8E93",
    )

    // Exact `LEGACY_NEON_DISPLAY_MAP` from packages/core/src/mosen-look-display.ts
    private val LEGACY_NEON_DISPLAY_MAP = mapOf(
        "#A97EFE" to "#8A5CD6",
        "#8B5CF6" to "#8A5CD6",
        "#00C972" to "#3FAE5A",
        "#10B981" to "#3FAE5A",
        "#FF781C" to "#F28A2E",
        "#F97316" to "#F28A2E",
        "#1CC3B0" to "#22A6A1",
        "#06B6D4" to "#22A6A1",
        "#2A92FE" to "#2F6BD8",
        "#3B82F6" to "#2F6BD8",
        "#FFAF38" to "#F2B634",
        "#EAB308" to "#F2B634",
        "#A27952" to "#9A6B4A",
        "#8D6E63" to "#9A6B4A",
        "#FF3E51" to "#E5483D",
        "#EF4444" to "#E5483D",
        "#FF5EB1" to "#E5609B",
        "#EC4899" to "#E5609B",
        "#94A3B8" to "#8E8E93",
        "#64748B" to "#8E8E93",
    )

    // Exact `BOOP_SHAPE_EYE_Y` & `BOOP_SHAPE_EYE_FIT` from packages/core/src/boopface-eyes.ts
    private val EYE_FIT: Map<BotBodyShape, ShapeEyeFit> = mapOf(
        BotBodyShape.CLOUD to ShapeEyeFit(dy = 8f),
        BotBodyShape.BEAN to ShapeEyeFit(dy = -2f),
        BotBodyShape.MOCHI to ShapeEyeFit(dy = -8f),
        BotBodyShape.STONE to ShapeEyeFit(dx = -8f, dy = 2f, scale = 0.94f),
        BotBodyShape.PLATFORM to ShapeEyeFit(dx = -8f, dy = 16f, scale = 0.94f),
        BotBodyShape.CAT to ShapeEyeFit(dx = -10f, dy = 20f, scale = 0.88f),
        BotBodyShape.CLOVER to ShapeEyeFit(dx = -8f, dy = 2f, scale = 0.90f),
        BotBodyShape.STAR to ShapeEyeFit(dx = -10f, dy = 8f, scale = 0.80f),
        BotBodyShape.BOT to ShapeEyeFit(dx = -10f, dy = 26f, scale = 0.86f),
        BotBodyShape.SPARK to ShapeEyeFit(dx = -10f, dy = 2f, scale = 0.80f),
        BotBodyShape.SUN to ShapeEyeFit(dx = -8f, dy = 2f, scale = 0.88f),
        BotBodyShape.BISCUIT to ShapeEyeFit(dx = -8f, dy = 2f, scale = 0.90f),
    )

    fun eyeFitFor(shape: BotBodyShape): ShapeEyeFit = EYE_FIT[shape] ?: ShapeEyeFit()

    /**
     * Exact Kotlin mirror of `resolveMosenLookDisplay()` + `mosenPartnerLook()` in `apps/mobile`.
     */
    fun resolveBotLook(
        rawColor: String?,
        botId: String = "",
        isMain: Boolean = false,
        darkSurface: Boolean = true,
    ): ResolvedBotLook {
        val raw = rawColor?.trim().orEmpty()
        // Exact mirror of `drawsBuiltInMascot()` in `apps/mobile/lib/mosen-identity.ts`:
        // The built-in Mosen main partner always wears the signature Mosen Blue face unless
        // the user explicitly uploaded a custom photo.
        val isCustomImage = raw.startsWith("data:image/", ignoreCase = true) ||
            raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true)
        if (isMain && !isCustomImage) {
            return ResolvedBotLook(
                bodyColor = MosenBrandBlue,
                bodyHex = MOSEN_BRAND_BLUE_HEX,
                eyeColor = Color.White,
                shape = BotBodyShape.MOSEN_HERO,
                isMosenMascot = true,
            )
        }

        val savedHex: String
        val shape: BotBodyShape
        if (raw.contains("::shape_")) {
            val parts = raw.split("::shape_", limit = 2)
            savedHex = normalizeHex(parts[0]) ?: fallbackHexFor(botId)
            val n = parts.getOrNull(1)?.toIntOrNull() ?: 0
            shape = when {
                n >= 2000 -> BOOP_SHAPE_ORDER[floorMod(n - 2000, BOOP_SHAPE_ORDER.size)]
                n >= 100 -> {
                    val tuanziIdx = floorMod(n % 100, TUANZI_TO_BOOP.size)
                    BOOP_SHAPE_ORDER[TUANZI_TO_BOOP[tuanziIdx]]
                }
                else -> {
                    val h = fnv1aHash(botId.ifBlank { raw })
                    DEFAULT_PARTNER_SHAPES[floorMod(h / LOOK_PALETTE_HEX.size, DEFAULT_PARTNER_SHAPES.size)]
                }
            }
        } else {
            val h = fnv1aHash(botId.ifBlank { raw.ifBlank { "mosen" } })
            savedHex = normalizeHex(raw) ?: LOOK_PALETTE_HEX[floorMod(h, LOOK_PALETTE_HEX.size)]
            shape = DEFAULT_PARTNER_SHAPES[floorMod(h / LOOK_PALETTE_HEX.size, DEFAULT_PARTNER_SHAPES.size)]
        }

        val displayHex = resolveDisplayColorHex(savedHex, darkSurface)
        val bodyColor = parseHexColor(displayHex)
        val eyeColor = contrastEyeColor(bodyColor)
        return ResolvedBotLook(
            bodyColor = bodyColor,
            bodyHex = displayHex,
            eyeColor = eyeColor,
            shape = shape,
            isMosenMascot = false,
        )
    }

    /** Matches `resolveMosenLookDisplayColor()` in packages/core/src/mosen-look-display.ts. */
    fun resolveDisplayColorHex(savedHex: String, darkSurface: Boolean): String {
        val norm = normalizeHex(savedHex) ?: return savedHex
        if (darkSurface && norm == BLACK_HEX) return BLACK_DARK_DISPLAY_HEX
        return LEGACY_NEON_DISPLAY_MAP[norm] ?: norm
    }

    /** Matches `eyeFillFor()` in packages/core/src/boopface-engine.ts (`luminance > 0.82 -> #08090B`). */
    fun contrastEyeColor(bodyColor: Color): Color {
        val lum = 0.2126f * bodyColor.red + 0.7152f * bodyColor.green + 0.0722f * bodyColor.blue
        return if (lum > 0.82f) InkBlack else Color.White
    }

    fun normalizeHex(raw: String?): String? {
        val cleaned = raw?.trim()?.removePrefix("#").orEmpty()
        return when {
            cleaned.length == 3 && cleaned.all { it.isHexChar() } -> {
                val r = cleaned[0]
                val g = cleaned[1]
                val b = cleaned[2]
                "#$r$r$g$g$b$b".uppercase()
            }
            cleaned.length == 6 && cleaned.all { it.isHexChar() } -> "#${cleaned.uppercase()}"
            else -> null
        }
    }

    fun parseHexColor(hex: String): Color {
        val clean = hex.removePrefix("#")
        val rgb = clean.toLongOrNull(16) ?: 0x0D6EFDL
        return Color((0xFF000000L or rgb))
    }

    private fun fallbackHexFor(seed: String): String {
        val idx = floorMod(fnv1aHash(seed.ifBlank { "mosen" }), LOOK_PALETTE_HEX.size)
        return LOOK_PALETTE_HEX[idx]
    }

    private fun fnv1aHash(value: String): Int {
        var hash = 0x811c9dc5.toInt()
        for (ch in value) {
            hash = hash xor ch.code
            hash *= 16777619
        }
        return hash and 0x7fffffff
    }

    private fun floorMod(value: Int, mod: Int): Int {
        val r = value % mod
        return if (r < 0) r + mod else r
    }

    private fun Char.isHexChar(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    private val cachedPaths: Map<BotBodyShape, Path> by lazy {
        val map = mutableMapOf<BotBodyShape, Path>()
        // Exact Mosen superellipse (n=2.76) from mosen-face-engine.ts
        map[BotBodyShape.MOSEN_HERO] = buildSuperellipsePath(
            cx = 119.53f,
            cy = 119.77f,
            rx = 105.0f,
            ry = 94.45f,
            n = 2.76f,
        )
        // Exact BoopFace squircle (`FLAT_HEAD_PATH` with scale 0.94, shift 7.2)
        map[BotBodyShape.SQUIRCLE] = buildSuperellipsePath(
            cx = 120f,
            cy = 120f,
            rx = 94f,
            ry = 84.6f,
            n = 4.6f,
        )
        // Exact BoopFace circle (`r = 94` centered at 120,120)
        map[BotBodyShape.CIRCLE] = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(26f, 26f, 214f, 214f))
        }
        RAW_SVG_PATHS.forEach { (shape, spec) ->
            val parsed = runCatching {
                val p = PathParser().parsePathString(spec.d).toPath()
                if (spec.scale != 1f || spec.shift != 0f) {
                    val m = Matrix()
                    m.translate(spec.shift, spec.shift)
                    m.scale(spec.scale, spec.scale)
                    p.transform(m)
                }
                p
            }.getOrNull()
            if (parsed != null) {
                map[shape] = parsed
            }
        }
        map
    }

    fun bodyPath240(shape: BotBodyShape): Path =
        cachedPaths[shape] ?: cachedPaths[BotBodyShape.SQUIRCLE]!!

    private fun buildSuperellipsePath(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        n: Float,
    ): Path {
        val path = Path()
        val exp = 2.0 / n
        val steps = 64
        for (i in 0 until steps) {
            val theta = (i.toDouble() / steps) * Math.PI * 2.0
            val c = cos(theta)
            val s = sin(theta)
            val x = cx + (sign(c) * abs(c).pow(exp) * rx).toFloat()
            val y = cy + (sign(s) * abs(s).pow(exp) * ry).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    private data class SvgSpec(val d: String, val scale: Float = 1f, val shift: Float = 0f)

    // Exact SVG silhouettes copied 1:1 from `packages/core/src/boopface-art.ts` (240x240 viewBox)
    private val RAW_SVG_PATHS: Map<BotBodyShape, SvgSpec> = mapOf(
        BotBodyShape.SQUIRCLE to SvgSpec(
            d = "M 120.00 30.00 L 132.80 30.05 L 139.87 30.20 L 145.68 30.44 L 150.79 30.78 L 155.43 31.22 L 159.71 31.76 L 163.69 32.40 L 167.44 33.14 L 170.99 33.97 L 174.34 34.90 L 177.53 35.93 L 180.57 37.07 L 183.46 38.30 L 186.22 39.63 L 188.85 41.06 L 191.36 42.59 L 193.75 44.22 L 196.03 45.96 L 198.19 47.80 L 200.25 49.75 L 202.20 51.81 L 204.04 53.97 L 205.78 56.25 L 207.41 58.64 L 208.94 61.15 L 210.37 63.78 L 211.70 66.54 L 212.93 69.43 L 214.07 72.47 L 215.10 75.66 L 216.03 79.01 L 216.86 82.56 L 217.60 86.31 L 218.24 90.29 L 218.78 94.57 L 219.22 99.21 L 219.56 104.32 L 219.80 110.13 L 219.95 114.25 L 220.00 120.00 L 219.95 125.75 L 219.80 129.87 L 219.56 135.68 L 219.22 140.79 L 218.78 145.43 L 218.24 149.71 L 217.60 153.69 L 216.86 157.44 L 216.03 160.99 L 215.10 164.34 L 214.07 167.53 L 212.93 170.57 L 211.70 173.46 L 210.37 176.22 L 208.94 178.85 L 207.41 181.36 L 205.78 183.75 L 204.04 186.03 L 202.20 188.19 L 200.25 190.25 L 198.19 192.20 L 196.03 194.04 L 193.75 195.78 L 191.36 197.41 L 188.85 198.94 L 186.22 200.37 L 183.46 201.70 L 180.57 202.93 L 177.53 204.07 L 174.34 205.10 L 170.99 206.03 L 167.44 206.86 L 163.69 207.60 L 159.71 208.24 L 155.43 208.78 L 150.79 209.22 L 145.68 209.56 L 139.87 209.80 L 132.80 209.95 L 120.00 210.00 L 107.20 209.95 L 100.13 209.80 L 94.32 209.56 L 89.21 209.22 L 84.57 208.78 L 80.29 208.24 L 76.31 207.60 L 72.56 206.86 L 69.01 206.03 L 65.66 205.10 L 62.47 204.07 L 59.43 202.93 L 56.54 201.70 L 53.78 200.37 L 51.15 198.94 L 48.64 197.41 L 46.25 195.78 L 43.97 194.04 L 41.81 192.20 L 39.75 190.25 L 37.80 188.19 L 35.96 186.03 L 34.22 183.75 L 32.59 181.36 L 31.06 178.85 L 29.63 176.22 L 28.30 173.46 L 27.07 170.57 L 25.93 167.53 L 24.90 164.34 L 23.97 160.99 L 23.14 157.44 L 22.40 153.69 L 21.76 149.71 L 21.22 145.43 L 20.78 140.79 L 20.44 135.68 L 20.20 129.87 L 20.05 125.75 L 20.00 120.00 L 20.05 114.25 L 20.20 110.13 L 20.44 104.32 L 20.78 99.21 L 21.22 94.57 L 21.76 90.29 L 22.40 86.31 L 23.14 82.56 L 23.97 79.01 L 24.90 75.66 L 25.93 72.47 L 27.07 69.43 L 28.30 66.54 L 29.63 63.78 L 31.06 61.15 L 32.59 58.64 L 34.22 56.25 L 35.96 53.97 L 37.80 51.81 L 39.75 49.75 L 41.81 47.80 L 43.97 45.96 L 46.25 44.22 L 48.64 42.59 L 51.15 41.06 L 53.78 39.63 L 56.54 38.30 L 59.43 37.07 L 62.47 35.93 L 65.66 34.90 L 69.01 33.97 L 72.56 33.14 L 76.31 32.40 L 80.29 31.76 L 84.57 31.22 L 89.21 30.78 L 94.32 30.44 L 100.13 30.20 L 107.20 30.05 Z",
            scale = 0.94f,
            shift = 7.2f,
        ),
        BotBodyShape.CLOUD to SvgSpec(
            "M50 152C32 150 30 118 52 110C50 80 80 62 108 78C118 48 162 48 178 76C198 68 210 96 202 122C214 134 210 168 188 176C180 200 142 208 116 202C86 208 50 196 44 174C30 166 32 152 50 152Z",
        ),
        BotBodyShape.BEAN to SvgSpec(
            "M32 126C34 80 76 48 126 50C172 52 210 84 208 124C206 168 166 196 118 194C70 192 30 166 32 126Z",
        ),
        BotBodyShape.BLOB to SvgSpec(
            "M116 32C148 26 188 52 200 88C214 124 204 164 180 188C154 210 112 212 84 196C52 178 32 144 36 110C40 74 70 40 102 34C107 32 112 32 116 32Z",
        ),
        BotBodyShape.MOCHI to SvgSpec(
            "M40 194C28 190 28 168 28 148C28 82 62 32 120 30C178 32 212 82 212 148C212 168 212 190 200 194C164 204 76 204 40 194Z",
        ),
        BotBodyShape.STONE to SvgSpec(
            d = "M50 9C22 10 13 15 8.5 28C4.5 42 4 54 4 68C4 84 17 96.5 50 96.5C83 96.5 96 84 96 68C96 54 95.5 42 91.5 28C87 15 78 10 50 9Z",
            scale = 1.92f,
            shift = 24f,
        ),
        BotBodyShape.PLATFORM to SvgSpec(
            "M87.728 53.047C105.068 31.853 135.895 31.853 153.236 53.047C185.99 72.314 211.037 106.995 212.963 149.382C214.89 187.916 174.429 211.037 120.482 212.963C66.534 211.037 26.073 187.916 28 149.382C29.927 106.995 54.974 72.314 87.728 53.047Z",
        ),
        BotBodyShape.CAT to SvgSpec(
            "M 59.5 37.0 C 55.7 37.9 50.9 44.4 48.8 48.6 C 46.7 52.8 47.6 57.6 47.0 62.3 C 46.4 67.1 45.8 72.0 45.1 76.9 C 44.3 81.8 43.6 86.8 42.5 91.6 C 41.3 96.4 39.3 101.0 38.2 105.9 C 37.1 110.7 36.6 115.7 35.9 120.7 C 35.2 125.6 34.1 130.5 34.0 135.5 C 34.0 140.4 34.4 145.5 35.6 150.4 C 36.7 155.2 38.6 159.9 40.8 164.3 C 43.1 168.7 46.0 172.9 49.2 176.7 C 52.4 180.5 56.1 184.0 59.9 187.1 C 63.8 190.2 68.0 192.9 72.4 195.3 C 76.8 197.7 81.4 199.7 86.1 201.3 C 90.8 203.0 95.6 204.3 100.5 205.2 C 105.4 206.1 110.4 206.7 115.4 206.9 C 120.3 207.1 125.4 207.0 130.3 206.5 C 135.3 206.0 140.2 205.2 145.1 204.0 C 149.9 202.8 154.7 201.2 159.2 199.3 C 163.8 197.4 168.3 195.1 172.5 192.4 C 176.7 189.8 180.8 186.7 184.4 183.4 C 188.0 180.0 191.5 176.2 194.3 172.2 C 197.2 168.2 199.7 163.7 201.6 159.2 C 203.4 154.6 204.8 149.6 205.5 144.7 C 206.1 139.8 205.9 134.7 205.5 129.8 C 205.2 124.8 204.4 119.9 203.5 115.0 C 202.6 110.2 201.3 105.3 200.1 100.5 C 198.9 95.6 197.3 90.9 196.3 86.0 C 195.3 81.1 194.9 76.1 194.2 71.2 C 193.5 66.4 193.0 61.4 192.3 56.8 C 191.6 52.2 193.2 46.7 190.1 43.7 C 187.0 40.7 178.3 38.3 173.8 38.9 C 169.4 39.4 167.1 44.1 163.5 46.9 C 159.9 49.8 156.2 53.1 152.1 55.9 C 148.1 58.6 143.8 61.6 139.2 63.4 C 134.6 65.1 129.6 66.1 124.7 66.4 C 119.8 66.8 114.6 66.6 109.7 65.7 C 104.9 64.8 99.9 63.2 95.5 61.0 C 91.2 58.8 87.4 55.3 83.5 52.4 C 79.5 49.5 76.0 46.0 72.0 43.4 C 68.0 40.9 63.4 36.1 59.5 37.0 Z",
        ),
        BotBodyShape.CLOVER to SvgSpec(
            "M 198.0 120.0 C 198.0 127.2 200.0 133.7 200.7 141.6 C 201.3 149.5 203.5 159.1 201.8 167.3 C 200.2 175.4 196.5 184.9 190.7 190.7 C 184.9 196.5 175.4 200.2 167.3 201.8 C 159.1 203.5 149.5 201.3 141.6 200.7 C 133.7 200.0 127.2 198.0 120.0 198.0 C 112.8 198.0 106.3 200.0 98.4 200.7 C 90.5 201.3 80.9 203.5 72.8 201.8 C 64.6 200.2 55.1 196.5 49.3 190.7 C 43.5 184.9 39.8 175.4 38.2 167.3 C 36.5 159.1 38.7 149.5 39.3 141.6 C 40.0 133.7 42.0 127.2 42.0 120.0 C 42.0 112.8 40.0 106.3 39.3 98.4 C 38.7 90.5 36.5 80.9 38.2 72.8 C 39.8 64.6 43.5 55.1 49.3 49.3 C 55.1 43.5 64.6 39.8 72.7 38.2 C 80.9 36.5 90.5 38.7 98.4 39.3 C 106.3 40.0 112.8 42.0 120.0 42.0 C 127.2 42.0 133.7 40.0 141.6 39.3 C 149.5 38.7 159.1 36.5 167.3 38.2 C 175.4 39.8 184.9 43.5 190.7 49.3 C 196.5 55.1 200.2 64.6 201.8 72.7 C 203.5 80.9 201.3 90.5 200.7 98.4 C 200.0 106.3 198.0 112.8 198.0 120.0 Z",
        ),
        BotBodyShape.STAR to SvgSpec(
            "M 114.7 34.5 C 110.3 35.4 105.8 37.8 102.1 40.5 C 98.5 43.2 95.7 47.2 92.9 50.9 C 90.1 54.5 88.4 58.9 85.3 62.3 C 82.2 65.7 78.3 68.9 74.3 71.1 C 70.3 73.3 65.5 73.9 61.1 75.4 C 56.8 76.9 52.1 77.9 48.1 80.2 C 44.2 82.5 40.1 85.5 37.5 89.1 C 34.8 92.8 32.9 97.6 32.3 102.1 C 31.8 106.5 32.7 111.6 34.1 115.9 C 35.6 120.2 38.6 124.0 41.1 127.9 C 43.7 131.7 47.3 134.8 49.6 138.8 C 51.9 142.8 53.9 147.3 54.8 151.8 C 55.6 156.3 54.6 161.1 54.6 165.7 C 54.7 170.3 54.2 175.1 55.2 179.5 C 56.1 184.0 57.7 188.8 60.4 192.4 C 63.0 196.0 67.0 199.4 71.1 201.3 C 75.2 203.2 80.3 203.9 84.8 203.8 C 89.3 203.8 93.9 202.2 98.3 200.9 C 102.8 199.6 106.8 197.1 111.3 196.2 C 115.8 195.3 120.8 194.7 125.3 195.3 C 129.9 195.9 134.1 198.4 138.5 199.7 C 142.9 201.1 147.3 203.0 151.8 203.5 C 156.3 204.0 161.4 203.9 165.7 202.5 C 170.0 201.1 174.4 198.4 177.5 195.1 C 180.5 191.8 182.8 187.2 184.1 182.8 C 185.4 178.5 185.3 173.6 185.5 169.0 C 185.6 164.4 184.5 159.8 185.0 155.2 C 185.6 150.7 186.6 145.8 188.5 141.7 C 190.5 137.5 194.1 134.3 196.8 130.5 C 199.4 126.7 202.7 123.2 204.5 119.0 C 206.4 114.8 207.9 110.0 207.9 105.5 C 207.9 101.0 206.6 95.9 204.4 92.0 C 202.2 88.1 198.5 84.5 194.8 81.9 C 191.1 79.3 186.5 77.9 182.1 76.3 C 177.8 74.8 173.1 74.4 168.9 72.5 C 164.7 70.6 160.3 68.1 157.0 65.0 C 153.7 61.8 151.7 57.4 149.0 53.7 C 146.2 50.0 143.8 45.8 140.4 42.8 C 137.0 39.7 132.9 36.8 128.6 35.4 C 124.3 34.0 119.1 33.7 114.7 34.5 Z",
        ),
        BotBodyShape.BOT to SvgSpec(
            "M 119.7 31.0 C 115.3 31.0 109.5 34.0 106.6 37.3 C 103.6 40.6 102.1 46.5 101.9 50.9 C 101.8 55.4 105.6 59.3 105.5 64.0 C 105.4 68.7 104.4 76.2 101.4 79.0 C 98.5 81.9 92.3 80.5 87.6 81.0 C 82.9 81.5 77.9 80.9 73.2 81.9 C 68.4 82.9 63.5 84.6 59.3 87.0 C 55.1 89.4 51.0 92.6 47.8 96.2 C 44.5 99.9 41.7 104.2 39.8 108.7 C 37.9 113.2 36.8 118.2 36.2 123.1 C 35.5 128.0 36.0 133.0 36.0 137.9 C 36.0 142.8 35.9 147.8 36.0 152.7 C 36.1 157.6 35.6 162.7 36.5 167.5 C 37.3 172.3 38.7 177.3 40.9 181.6 C 43.1 186.0 46.1 190.2 49.6 193.6 C 53.0 197.1 57.2 200.1 61.6 202.2 C 66.0 204.4 71.0 205.8 75.8 206.6 C 80.6 207.4 85.6 206.9 90.6 207.0 C 95.5 207.1 100.5 207.0 105.4 207.0 C 110.4 207.0 115.3 207.0 120.3 207.0 C 125.2 207.0 130.2 207.0 135.1 207.0 C 140.0 207.0 145.0 207.1 149.9 207.0 C 154.9 206.9 159.9 207.3 164.7 206.5 C 169.5 205.7 174.5 204.2 178.8 202.0 C 183.2 199.8 187.4 196.7 190.8 193.3 C 194.2 189.8 197.2 185.6 199.3 181.2 C 201.5 176.8 202.8 171.8 203.6 167.0 C 204.4 162.1 203.9 157.1 204.0 152.2 C 204.1 147.3 204.0 142.3 204.0 137.4 C 204.0 132.5 204.5 127.5 203.8 122.6 C 203.1 117.8 202.0 112.7 200.0 108.2 C 198.0 103.8 195.2 99.5 191.9 95.9 C 188.6 92.3 184.5 89.1 180.2 86.7 C 176.0 84.4 171.1 82.7 166.3 81.8 C 161.6 80.8 156.6 81.5 151.9 81.0 C 147.2 80.5 140.9 81.6 138.1 78.7 C 135.2 75.9 134.7 68.4 134.7 63.6 C 134.7 58.9 138.3 54.9 138.1 50.4 C 137.8 46.0 136.1 40.1 133.1 36.9 C 130.0 33.7 124.2 30.9 119.7 31.0 Z",
        ),
        BotBodyShape.SPARK to SvgSpec(
            "M 209.0 120.0 C 209.0 127.1 204.2 135.6 199.2 141.2 C 194.2 146.9 184.9 150.3 178.9 154.0 C 172.9 157.7 167.3 159.0 163.1 163.1 C 159.0 167.3 157.7 172.9 154.0 178.9 C 150.3 184.9 146.9 194.2 141.2 199.2 C 135.6 204.2 127.1 209.0 120.0 209.0 C 112.9 209.0 104.4 204.2 98.8 199.2 C 93.1 194.2 89.7 184.9 86.0 178.9 C 82.3 172.9 81.0 167.3 76.9 163.1 C 72.7 159.0 67.1 157.7 61.1 154.0 C 55.1 150.3 45.8 146.9 40.8 141.2 C 35.8 135.6 31.0 127.1 31.0 120.0 C 31.0 112.9 35.8 104.4 40.8 98.8 C 45.8 93.1 55.1 89.7 61.1 86.0 C 67.1 82.3 72.7 81.0 76.9 76.9 C 81.0 72.7 82.3 67.1 86.0 61.1 C 89.7 55.1 93.1 45.8 98.8 40.8 C 104.4 35.8 112.9 31.0 120.0 31.0 C 127.1 31.0 135.6 35.8 141.2 40.8 C 146.9 45.8 150.3 55.1 154.0 61.1 C 157.7 67.1 159.0 72.7 163.1 76.9 C 167.3 81.0 172.9 82.3 178.9 86.0 C 184.9 89.7 194.2 93.1 199.2 98.8 C 204.2 104.4 209.0 112.9 209.0 120.0 Z",
        ),
        BotBodyShape.SUN to SvgSpec(
            "M 209.0 120.0 C 209.0 125.3 203.7 131.2 200.4 136.0 C 197.1 140.8 191.3 143.8 189.3 148.7 C 187.3 153.6 189.2 159.9 188.2 165.6 C 187.1 171.3 186.7 179.2 182.9 182.9 C 179.2 186.7 171.3 187.1 165.6 188.2 C 159.9 189.2 153.6 187.3 148.7 189.3 C 143.8 191.3 140.8 197.1 136.0 200.4 C 131.2 203.7 125.3 209.0 120.0 209.0 C 114.7 209.0 108.8 203.7 104.0 200.4 C 99.2 197.1 96.2 191.3 91.3 189.3 C 86.4 187.3 80.1 189.2 74.4 188.2 C 68.7 187.1 60.8 186.7 57.1 182.9 C 53.3 179.2 52.9 171.3 51.8 165.6 C 50.8 159.9 52.7 153.6 50.7 148.7 C 48.7 143.8 42.9 140.8 39.6 136.0 C 36.3 131.2 31.0 125.3 31.0 120.0 C 31.0 114.7 36.3 108.8 39.6 104.0 C 42.9 99.2 48.7 96.2 50.7 91.3 C 52.7 86.4 50.8 80.1 51.8 74.4 C 52.9 68.7 53.3 60.8 57.1 57.1 C 60.8 53.3 68.7 52.9 74.4 51.8 C 80.1 50.8 86.4 52.7 91.3 50.7 C 96.2 48.7 99.2 42.9 104.0 39.6 C 108.8 36.3 114.7 31.0 120.0 31.0 C 125.3 31.0 131.2 36.3 136.0 39.6 C 140.8 42.9 143.8 48.7 148.7 50.7 C 153.6 52.7 159.9 50.8 165.6 51.8 C 171.3 52.9 179.2 53.3 182.9 57.1 C 186.7 60.8 187.1 68.7 188.2 74.4 C 189.2 80.1 187.3 86.4 189.3 91.3 C 191.3 96.2 197.1 99.2 200.4 104.0 C 203.7 108.8 209.0 114.7 209.0 120.0 Z",
        ),
        BotBodyShape.BISCUIT to SvgSpec(
            "M 208.9 120.0 C 208.9 123.7 206.0 127.6 204.5 131.1 C 203.0 134.7 200.1 137.5 199.9 141.4 C 199.6 145.3 202.3 149.8 203.0 154.4 C 203.7 158.9 205.4 164.7 204.2 168.6 C 203.0 172.6 198.8 175.3 195.6 178.0 C 192.4 180.7 187.9 182.0 184.9 184.9 C 182.0 187.9 180.7 192.4 178.0 195.6 C 175.3 198.8 172.6 203.0 168.6 204.2 C 164.7 205.4 158.9 203.7 154.4 203.0 C 149.8 202.3 145.3 199.6 141.4 199.9 C 137.5 200.1 134.7 203.0 131.1 204.5 C 127.6 206.0 123.7 208.9 120.0 208.9 C 116.3 208.9 112.4 206.0 108.9 204.5 C 105.3 203.0 102.5 200.1 98.6 199.9 C 94.7 199.6 90.2 202.3 85.6 203.0 C 81.1 203.7 75.3 205.4 71.4 204.2 C 67.4 203.0 64.7 198.8 62.0 195.6 C 59.3 192.4 58.0 187.9 55.1 184.9 C 52.1 182.0 47.6 180.7 44.4 178.0 C 41.2 175.3 37.0 172.6 35.8 168.6 C 34.6 164.7 36.3 158.9 37.0 154.4 C 37.7 149.8 40.4 145.3 40.1 141.4 C 39.9 137.5 37.0 134.7 35.5 131.1 C 34.0 127.6 31.1 123.7 31.1 120.0 C 31.1 116.3 34.0 112.4 35.5 108.9 C 37.0 105.3 39.9 102.5 40.1 98.6 C 40.4 94.7 37.7 90.2 37.0 85.6 C 36.3 81.1 34.6 75.3 35.8 71.4 C 37.0 67.4 41.2 64.7 44.4 62.0 C 47.6 59.3 52.1 58.0 55.1 55.1 C 58.0 52.1 59.3 47.6 62.0 44.4 C 64.7 41.2 67.4 37.0 71.4 35.8 C 75.3 34.6 81.1 36.3 85.6 37.0 C 90.2 37.7 94.7 40.4 98.6 40.1 C 102.5 39.9 105.3 37.0 108.9 35.5 C 112.4 34.0 116.3 31.1 120.0 31.1 C 123.7 31.1 127.6 34.0 131.1 35.5 C 134.7 37.0 137.5 39.9 141.4 40.1 C 145.3 40.4 149.8 37.7 154.4 37.0 C 158.9 36.3 164.7 34.6 168.6 35.8 C 172.6 37.0 175.3 41.2 178.0 44.4 C 180.7 47.6 182.0 52.1 184.9 55.1 C 187.9 58.0 192.4 59.3 195.6 62.0 C 198.8 64.7 203.0 67.4 204.2 71.4 C 205.4 75.3 203.7 81.1 203.0 85.6 C 202.3 90.2 199.6 94.7 199.9 98.6 C 200.1 102.5 203.0 105.3 204.5 108.9 C 206.0 112.4 208.9 116.3 208.9 120.0 Z",
        ),
    )
}
