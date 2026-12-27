package io.github.matguitarist.kamiro.model

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

enum class ThemeChoice { System, Light, Dark }

/**
 * The app's color: the wallpaper's, or one of the accents every Mac app of the house has, with the same values
 * (AppShellKit's `AccentOption.all`). As there, [deep] is for light mode and [light] for dark.
 */
enum class Accent(val light: Int, val deep: Int) {
    Wallpaper(0, 0),
    Blue(0x7CC0FF, 0x0064D2),
    Indigo(0xA5ADFF, 0x4650B8),
    Violet(0xB9A6FF, 0x6342E6),
    Pink(0xFF9CCB, 0xC0306F),
    Red(0xFF8A9A, 0xBE123C),
    Orange(0xFFB87A, 0xC2410C),
    Yellow(0xFFE17A, 0x946800),
    Mint(0x8EEBC4, 0x0F7A55),
    Teal(0x8BE9F5, 0x0E7490),
    Graphite(0xC7C7CC, 0x55555C),
}

/** A color as its hue, in degrees, and how vivid it is (OKLCH). */
data class Hue(val degrees: Double, val chroma: Double) {
    companion object {
        /** From 0xRRGGBB. */
        fun of(rgb: Int): Hue {
            val (r, g, b) = listOf(16, 8, 0).map { shift ->
                val part = ((rgb shr shift) and 0xFF) / 255.0
                if (part <= 0.04045) part / 12.92 else ((part + 0.055) / 1.055).pow(2.4)
            }
            val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            val x = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
            val y = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
            return Hue((atan2(y, x) * 180 / PI + 360) % 360, hypot(x, y))
        }
    }
}

data class Look(val theme: ThemeChoice = ThemeChoice.System, val accent: Accent = Accent.Wallpaper)

/**
 * One hue from black (tone 0) to white (tone 100). A tone is a lightness as people see it (CIE L*), so two tones 50
 * apart always have the 4.5:1 contrast text needs, whatever the hue. Material's color roles are picked by tone.
 */
class Tones(private val hue: Double, private val chroma: Double) {
    /** The color at [tone], as 0xAARRGGBB. As vivid as asked, or as a screen can show. */
    operator fun get(tone: Int): Int {
        // The two ends have no color: the margin in fits() would let a trace of blue into black.
        if (tone <= 0) return 0xFF000000.toInt()
        if (tone >= 100) return 0xFFFFFFFF.toInt()
        val light = if (tone > 8) ((tone + 16) / 116.0).pow(3) else tone / 903.3
        var low = 0.0
        var high = chroma
        var best = solve(0.0, light)
        solve(chroma, light).let { if (it.fits()) return it.packed() }
        repeat(12) {
            val middle = (low + high) / 2
            val color = solve(middle, light)
            if (color.fits()) { best = color; low = middle } else high = middle
        }
        return best.packed()
    }

    /** The color with this chroma whose light is [light], in linear red, green and blue. */
    private fun solve(chroma: Double, light: Double): DoubleArray {
        var low = 0.0
        var high = 1.0
        repeat(24) {
            val middle = (low + high) / 2
            if (luminance(linear(middle, chroma)) < light) low = middle else high = middle
        }
        return linear((low + high) / 2, chroma)
    }

    private fun linear(lightness: Double, chroma: Double): DoubleArray {
        val a = chroma * cos(hue * PI / 180)
        val b = chroma * sin(hue * PI / 180)
        val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s = (lightness - 0.0894841775 * a - 1.2914855480 * b).pow(3)
        return doubleArrayOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }

    private fun luminance(c: DoubleArray) = 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]
    private fun DoubleArray.fits() = all { it in -0.0005..1.0005 }
    private fun DoubleArray.packed(): Int = fold(0xFF) { packed, part ->
        val value = part.coerceIn(0.0, 1.0)
        val shown = if (value <= 0.0031308) 12.92 * value else 1.055 * value.pow(1 / 2.4) - 0.055
        (packed shl 8) or (shown * 255 + 0.5).toInt()
    }
}
