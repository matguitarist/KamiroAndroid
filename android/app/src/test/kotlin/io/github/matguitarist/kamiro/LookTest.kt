package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.model.Accent
import io.github.matguitarist.kamiro.model.Hue
import io.github.matguitarist.kamiro.model.Tones
import io.github.matguitarist.kamiro.ui.theme.colorsOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookTest {
    private fun contrast(a: Color, b: Color): Double {
        val (dark, light) = listOf(a.luminance() + 0.05, b.luminance() + 0.05).sorted()
        return light / dark
    }

    @Test fun tonesRunFromBlackToWhite() {
        assertEquals(0xFF000000.toInt(), Tones(272.0, 0.16)[0])
        assertEquals(0xFFFFFFFF.toInt(), Tones(272.0, 0.16)[100])
    }

    @Test fun aHueComesBackFromItsColor() {
        for (degrees in listOf(20.0, 150.0, 272.0)) {
            val found = Hue.of(Tones(degrees, 0.1)[50])
            assertEquals(degrees, found.degrees, 1.5)
            assertEquals(0.1, found.chroma, 0.005)
        }
    }

    @Test fun textIsReadableInEveryColorLightAndDark() {
        for (accent in Accent.entries - Accent.Wallpaper) for (dark in listOf(false, true)) {
            val c = colorsOf(accent, dark)
            val pairs = mapOf(
                "text on a button" to (c.onPrimary to c.primary),
                "accent on the page" to (c.primary to c.surface),
                "folder icon" to (c.onPrimaryContainer to c.primaryContainer),
                "marked row" to (c.onSurface to c.secondaryContainer),
                "selected choice" to (c.onSecondaryContainer to c.secondaryContainer),
                "second line" to (c.onSurfaceVariant to c.surface),
                "second line on a card" to (c.onSurfaceVariant to c.surfaceContainerHighest),
                "snackbar" to (c.inverseOnSurface to c.inverseSurface),
                "snackbar button" to (c.inversePrimary to c.inverseSurface),
            )
            for ((what, pair) in pairs) {
                val found = contrast(pair.first, pair.second)
                assertTrue("$accent dark=$dark, $what: $found", found >= 4.5)
            }
        }
    }
}
