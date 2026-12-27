package io.github.matguitarist.kamiro.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

enum class ThemeChoice { System, Light, Dark }

/** The app's color: the wallpaper's, or a [hue] in degrees with how vivid it is ([chroma]), both in OKLCH. */
enum class Accent(val hue: Double, val chroma: Double) {
    Wallpaper(0.0, 0.0),
    /** The Mac app's icon. */
    Kamiro(272.0, 0.16),
    Sky(238.0, 0.13),
    Teal(190.0, 0.10),
    Green(150.0, 0.13),
    Amber(75.0, 0.13),
    Red(25.0, 0.16),
    Pink(352.0, 0.16),
    Purple(305.0, 0.16),
    Graphite(270.0, 0.012),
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
