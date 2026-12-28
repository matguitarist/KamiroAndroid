package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.files.Drop
import io.github.matguitarist.kamiro.files.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DropTest {
    private val home = "/storage/emulated/0"
    private val card = "/storage/1A2B-3C4D"
    private val storages = listOf(home, card)

    private fun drop(folder: String?, vararg paths: String) = Drop.of(paths.toList(), folder, storages)

    @Test fun `the same storage moves`() =
        assertEquals(Drop("$home/Movies", Way.Move), drop("$home/Movies", "$home/Download/a.mp4", "$home/Download/b"))

    @Test fun `another storage copies`() {
        assertEquals(Drop(card, Way.Copy), drop(card, "$home/Download/a.mp4"))
        assertEquals(Drop("$home/Movies", Way.Copy), drop("$home/Movies", "$card/a.mp4"))
    }

    @Test fun `nothing to do where they already are`() {
        assertNull(drop("$home/Download", "$home/Download/a", "$home/Download/b"))
        assertNull(drop(null, "$home/Download/a"))
        assertNull(Drop.of(emptyList(), home, storages))
    }

    @Test fun `a folder can't go in itself`() {
        assertNull(drop("$home/A", "$home/A"))
        assertNull(drop("$home/A/B/C", "$home/x", "$home/A"))
        // Only the start of the name is the same.
        assertEquals(Way.Move, drop("$home/A2", "$home/A")?.way)
    }

    @Test fun `up to the folder above`() = assertEquals(Drop(home, Way.Move), drop(home, "$home/Download/a"))
}
