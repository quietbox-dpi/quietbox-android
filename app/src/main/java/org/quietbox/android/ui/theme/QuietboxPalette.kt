package org.quietbox.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Generates Material 3 dark and light tonal color schemes from an accent seed color by shifting
 * hue and saturation in HSL while preserving WCAG relative luminance for readability.
 * Mirrors the desktop palette algorithm so desktop and Android share the exact same color tokens.
 */
object QuietboxPalette {
    const val DEFAULT_ACCENT_RGB: Int = 0x9BD48A
    private const val BASE_RGB: Int = 0x80D4C8

    val PresetAccents: List<Int> = listOf(
        DEFAULT_ACCENT_RGB,
        BASE_RGB,
        0x8AB4F8,
        0xB9A7F2,
        0xF2A7C3,
        0xF0A98A,
        0xE6C675,
    )

    val ErrorDark = Color(0xFFFFB4AB)
    val ErrorLight = Color(0xFFBA1A1A)
    val WarnDark = Color(0xFFF3C669)
    val WarnLight = Color(0xFF8C5A00)

    fun parseHex(input: String): Int? {
        val h = input.trim().removePrefix("#")
        if (h.length != 6 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            return null
        }
        return h.toIntOrNull(16)
    }

    fun parseOrDefault(hex: String): Int = parseHex(hex) ?: DEFAULT_ACCENT_RGB

    fun toHex(rgb: Int): String = String.format("#%06X", rgb and 0xFFFFFF)

    fun colorFromRgb(rgb: Int): Color = Color(0xFF000000L or (rgb.toLong() and 0xFFFFFFL))

    fun darkScheme(seedRgb: Int): ColorScheme {
        val baseHsl = rgbToHsl(BASE_RGB)
        val seedHsl = rgbToHsl(seedRgb)
        fun shift(refRgb: Int): Color = shiftColor(refRgb, baseHsl, seedHsl)

        return darkColorScheme(
            primary = shift(BASE_RGB),
            onPrimary = shift(0x0A3731),
            primaryContainer = shift(0x264C46),
            onPrimaryContainer = shift(0x9CF1E4),
            secondary = shift(0xB1CCC7),
            onSecondary = shift(0x1C3531),
            secondaryContainer = shift(0x334B47),
            onSecondaryContainer = shift(0xCCE8E3),
            tertiary = shift(0xADCAE6),
            onTertiary = shift(0x153349),
            tertiaryContainer = shift(0x2D4A61),
            onTertiaryContainer = shift(0xCCE5FF),
            background = shift(0x0E1513),
            onBackground = shift(0xDDE4E1),
            surface = shift(0x0E1513),
            onSurface = shift(0xDDE4E1),
            surfaceVariant = shift(0x3F4947),
            onSurfaceVariant = shift(0xBEC9C6),
            surfaceContainerLowest = shift(0x090F0E),
            surfaceContainerLow = shift(0x161D1C),
            surfaceContainer = shift(0x1A2120),
            surfaceContainerHigh = shift(0x252B2A),
            surfaceContainerHighest = shift(0x303635),
            outline = shift(0x899390),
            outlineVariant = shift(0x3F4947),
            error = ErrorDark,
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
        )
    }

    fun lightScheme(seedRgb: Int): ColorScheme {
        val baseHsl = rgbToHsl(BASE_RGB)
        val seedHsl = rgbToHsl(seedRgb)
        fun shift(refRgb: Int): Color = shiftColor(refRgb, baseHsl, seedHsl)

        return lightColorScheme(
            primary = shift(0x006B60),
            onPrimary = shift(0xFFFFFF),
            primaryContainer = shift(0x9CF1E4),
            onPrimaryContainer = shift(0x00201C),
            secondary = shift(0x4A635F),
            onSecondary = shift(0xFFFFFF),
            secondaryContainer = shift(0xCCE8E3),
            onSecondaryContainer = shift(0x05201C),
            tertiary = shift(0x456179),
            onTertiary = shift(0xFFFFFF),
            tertiaryContainer = shift(0xCCE5FF),
            onTertiaryContainer = shift(0x001E31),
            background = shift(0xF5FBF8),
            onBackground = shift(0x171D1C),
            surface = shift(0xF5FBF8),
            onSurface = shift(0x171D1C),
            surfaceVariant = shift(0xDAE5E2),
            onSurfaceVariant = shift(0x3F4947),
            surfaceContainerLowest = shift(0xFFFFFF),
            surfaceContainerLow = shift(0xEFF5F2),
            surfaceContainer = shift(0xE9EFED),
            surfaceContainerHigh = shift(0xE3EAE7),
            surfaceContainerHighest = shift(0xDDE4E1),
            outline = shift(0x6F7977),
            outlineVariant = shift(0xBEC9C6),
            error = ErrorLight,
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),
        )
    }

    private fun shiftColor(refRgb: Int, baseHsl: FloatArray, seedHsl: FloatArray): Color {
        val refHsl = rgbToHsl(refRgb)
        val h = (((refHsl[0] + seedHsl[0] - baseHsl[0]) % 360f) + 360f) % 360f
        val s = if (baseHsl[1] == 0f) 0f else (refHsl[1] * seedHsl[1] / baseHsl[1]).coerceIn(0f, 1f)
        val targetLum = relativeLuminance(channels(refRgb))

        var low = 0f
        var high = 1f
        repeat(20) {
            val mid = (low + high) / 2f
            if (relativeLuminance(hslToRgb(h, s, mid)) < targetLum) {
                low = mid
            } else {
                high = mid
            }
        }
        val rgb = hslToRgb(h, s, high)
        val r = (rgb[0] * 255f).roundToInt().coerceIn(0, 255)
        val g = (rgb[1] * 255f).roundToInt().coerceIn(0, 255)
        val b = (rgb[2] * 255f).roundToInt().coerceIn(0, 255)
        return Color(r, g, b)
    }

    internal fun channels(rgb: Int): FloatArray = floatArrayOf(
        ((rgb shr 16) and 0xFF) / 255f,
        ((rgb shr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f,
    )

    internal fun relativeLuminance(rgb: FloatArray): Float {
        fun lin(v: Float): Float = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        return 0.2126f * lin(rgb[0]) + 0.7152f * lin(rgb[1]) + 0.0722f * lin(rgb[2])
    }

    internal fun contrastRatio(a: Color, b: Color): Float {
        val la = relativeLuminance(floatArrayOf(a.red, a.green, a.blue))
        val lb = relativeLuminance(floatArrayOf(b.red, b.green, b.blue))
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    private fun rgbToHsl(rgb: Int): FloatArray {
        val c = channels(rgb)
        val r = c[0]
        val g = c[1]
        val b = c[2]
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d == 0f) return floatArrayOf(0f, 0f, l)
        val h = when (mx) {
            r -> (((g - b) / d) % 6f + 6f) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        val denom = 1f - abs(2f * l - 1f)
        val s = if (denom == 0f) 0f else (d / denom).coerceIn(0f, 1f)
        return floatArrayOf(h * 60f, s, l)
    }

    private fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
        val a = s * min(l, 1f - l)
        fun f(n: Float): Float {
            val k = (n + h / 30f) % 12f
            return l - a * min(k - 3f, 9f - k).coerceIn(-1f, 1f)
        }
        return floatArrayOf(f(0f), f(8f), f(4f))
    }
}
