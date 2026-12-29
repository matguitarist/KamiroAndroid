package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.model.UpdateRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {
    private val now = 1_800_000_000_000

    @Test
    fun asksWhenItsTime() {
        assertTrue("never asked", UpdateRule.isDue(0, now))
        assertTrue(UpdateRule.isDue(now, now))
        assertFalse(UpdateRule.isDue(now + 1, now))
        assertFalse("just asked", UpdateRule.isDue(now + UpdateRule.DAY, now))
    }

    @Test
    fun aClockSetBackDoesntStopIt() = assertTrue(UpdateRule.isDue(now + 90 * UpdateRule.DAY, now))

    private val both = "- Tabs.\n\n## Français\n\n- Des onglets.\n\nSHA-256 of `Kamiro.apk`: `abc`\n"

    @Test
    fun notesAreInThePersonsLanguage() {
        assertEquals("- Tabs.", UpdateRule.notes(both, french = false))
        assertEquals("- Des onglets.", UpdateRule.notes(both, french = true))
    }

    @Test
    fun notesInOneLanguageAreForEveryone() {
        val one = "- Tabs.\r\n- Le mot Français dans une ligne.\r\n"
        assertEquals("- Tabs.\n- Le mot Français dans une ligne.", UpdateRule.notes(one, french = true))
    }
}
