package io.github.matguitarist.kamiro.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.matguitarist.kamiro.model.Accent
import io.github.matguitarist.kamiro.model.Hue
import io.github.matguitarist.kamiro.model.Tones

/** The wallpaper's colors, as Kamiro for Mac takes the system's accent, or a color the person chose. */
@Composable
fun KamiroTheme(accent: Accent, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        accent != Accent.Wallpaper -> remember(accent, dark) { colorsOf(accent, dark) }
        dark -> dynamicDarkColorScheme(context)
        else -> dynamicLightColorScheme(context)
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/**
 * Material's roles for a color: the accent itself as the Mac apps show it, and the rest from its hue, by the tones
 * Material gives them. Every role is set: none falls back to lavender.
 */
fun colorsOf(accent: Accent, dark: Boolean): ColorScheme {
    val (hue, chroma) = Hue.of(accent.deep)
    val main = Tones(hue, chroma)
    val second = Tones(hue, (chroma / 4).coerceAtMost(0.035))
    val third = Tones(hue + 60, chroma / 2)
    val neutral = Tones(hue, 0.006)
    val soft = Tones(hue, 0.012)
    val shown = Color(0xFF000000.toInt() or if (dark) accent.light else accent.deep)
    fun Tones.at(light: Int, night: Int) = Color(this[if (dark) night else light])
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = shown, onPrimary = main.at(100, 20),
        primaryContainer = main.at(90, 30), onPrimaryContainer = main.at(30, 90), inversePrimary = main.at(80, 40),
        secondary = second.at(40, 80), onSecondary = second.at(100, 20),
        secondaryContainer = second.at(90, 30), onSecondaryContainer = second.at(30, 90),
        tertiary = third.at(40, 80), onTertiary = third.at(100, 20),
        tertiaryContainer = third.at(90, 30), onTertiaryContainer = third.at(30, 90),
        background = neutral.at(98, 6), onBackground = neutral.at(10, 90),
        surface = neutral.at(98, 6), onSurface = neutral.at(10, 90), surfaceTint = shown,
        surfaceVariant = soft.at(90, 30), onSurfaceVariant = soft.at(30, 80),
        surfaceDim = neutral.at(87, 6), surfaceBright = neutral.at(98, 24),
        surfaceContainerLowest = neutral.at(100, 4), surfaceContainerLow = neutral.at(96, 10),
        surfaceContainer = neutral.at(94, 12), surfaceContainerHigh = neutral.at(92, 17),
        surfaceContainerHighest = neutral.at(90, 22),
        inverseSurface = neutral.at(20, 90), inverseOnSurface = neutral.at(95, 20),
        outline = soft.at(50, 60), outlineVariant = soft.at(80, 30),
    )
}
