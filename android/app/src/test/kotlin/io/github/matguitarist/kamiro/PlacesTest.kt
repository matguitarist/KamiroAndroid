package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.model.Destinations
import io.github.matguitarist.kamiro.model.Pins
import io.github.matguitarist.kamiro.model.followed
import io.github.matguitarist.kamiro.model.placeHolding
import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesTest {
    @Test fun pinsKeepTheirOrder() {
        val pins = listOf("/a", "/b", "/c")
        assertEquals(listOf("/a", "/b", "/c", "/d"), Pins.toggling(pins, "/d"))
        assertEquals(listOf("/a", "/c"), Pins.toggling(pins, "/b"))
        assertEquals(listOf("/b", "/c", "/a"), Pins.moving(pins, 0, 2))
        assertEquals(listOf("/c", "/a", "/b"), Pins.moving(pins, 2, 0))
        assertEquals("past the end is the end", listOf("/b", "/c", "/a"), Pins.moving(pins, 0, 9))
    }

    @Test fun aFolderThatMovesKeepsItsPin() {
        assertEquals(listOf("/new", "/new/in", "/older"), followed(listOf("/old", "/old/in", "/older"), "/old", "/new"))
        assertEquals("never twice", listOf("/new"), followed(listOf("/old", "/new"), "/old", "/new"))
    }

    @Test fun aFolderIsInTheClosestPlace() {
        val places = listOf("/home/Pictures", "/home", "smb://tower")
        assertEquals("/home/Pictures", placeHolding("/home/Pictures/Trip", places))
        assertEquals("/home", placeHolding("/home/Pictures 2", places))
        assertEquals("smb://tower", placeHolding("smb://tower", places))
        assertEquals(null, placeHolding("smb://tower2/Media", places))
    }

    @Test fun theLastDestinationsComeAfterThePins() {
        var last = emptyList<String>()
        for (path in listOf("/1", "/2", "/3", "/4", "/5", "/6", "/7", "/3")) last = Destinations.adding(last, path)
        assertEquals(listOf("/3", "/7", "/6", "/5", "/4"), Destinations.shown(last, emptyList()) { true })
        assertEquals("neither pinned nor gone", listOf("/3", "/6", "/5", "/4", "/2"), Destinations.shown(last, listOf("/7")) { it != "/1" })
    }
}
