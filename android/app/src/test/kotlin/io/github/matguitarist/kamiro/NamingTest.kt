package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.files.NameCheck
import io.github.matguitarist.kamiro.files.NameProblem
import io.github.matguitarist.kamiro.files.Naming
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.Selection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NamingTest {
    @get:Rule val temp = TemporaryFolder()

    private fun among(vararg names: String): (String) -> Boolean = { it in names }

    @Test fun namesForCopiesAndNeighbors() {
        assertEquals("report copy.pdf", Naming.copy("report.pdf", false, "copy", among()))
        assertEquals("report copie 2.pdf", Naming.copy("report.pdf", false, "copie", among("report copie.pdf")))
        assertEquals("v1.2 copy", Naming.copy("v1.2", true, "copy", among()))
        assertEquals(".nomedia copy", Naming.copy(".nomedia", false, "copy", among()))
        assertEquals("report 3.pdf", Naming.numbered("report.pdf", false, among("report 2.pdf")))
        assertEquals("New folder 2", Naming.free("New folder", true, among("New folder")))
        assertEquals("New folder", Naming.free("New folder", true, among()))
    }

    @Test fun aNameStaysShortEnough() {
        val long = "é".repeat(125) + ".txt"
        val name = Naming.copy(long, false, "copy", among())
        assertEquals(true, name.toByteArray().size <= 255 && name.endsWith(" copy.txt"))
    }

    @Test fun refusesNamesThatCannotWork() {
        val folder = temp.root.toPath()
        val file = temp.newFile("photo.jpg").toPath()
        temp.newFile("other.jpg")
        fun check(name: String) = NameCheck.problem(name, folder, file)
        assertEquals(NameProblem.Empty, check("  "))
        assertEquals(NameProblem.Slash, check("a/b"))
        assertEquals(NameProblem.Dots, check(".."))
        assertEquals(NameProblem.TooLong, check("é".repeat(128)))
        assertNull(check("é".repeat(127)))
        assertEquals(NameProblem.Taken, check("other.jpg"))
        assertNull(check("photo.jpg"))
        assertNull("case alone", check("Photo.jpg"))
        assertEquals("a new item has no name of its own", NameProblem.Taken, NameCheck.problem("photo.jpg", folder))
    }

    @Test fun seesAnExtensionChange() {
        assertEquals("jpg" to "png", NameCheck.extensionChange("a.jpg", "a.png", false))
        assertEquals("jpg" to "", NameCheck.extensionChange("a.jpg", "a", false))
        assertNull(NameCheck.extensionChange("a.jpg", "b.JPG", false))
        assertNull(NameCheck.extensionChange("v1.2", "v1.3", true))
    }
}

class SelectionTest {
    private fun file(name: String, folder: Boolean = false) = FileItem("/s/$name", name, folder, 1, 0)
    private val items = listOf(file("a"), file(".b"), file("c"), file("d"))

    @Test fun selectAllTakesOnlyWhatShows() {
        val shown = FolderView(showHidden = false).arrange(items)
        assertEquals(setOf("/s/a", "/s/c", "/s/d"), Selection().all(shown).paths)
    }

    @Test fun rangesGoBothWaysAndKeepWhatWasChosen() {
        val start = Selection(setOf("/s/a"))
        assertEquals(setOf("/s/a", "/s/c", "/s/d"), start.withRange(items, 3, 2).paths)
        assertEquals("dragging back lets go", setOf("/s/a", "/s/d"), start.withRange(items, 3, 3).paths)
        assertEquals(4, start.withRange(items, 0, 99).size)
    }

    @Test fun forgetsWhatLeftTheFolder() {
        assertEquals(setOf("/s/c"), Selection(setOf("/s/c", "/s/z")).within(items).paths)
    }

    @Test fun sharing() {
        assertEquals(true, Selection.canShare(items))
        assertEquals(false, Selection.canShare(items + file("f", folder = true)))
        assertEquals("image/png", Selection.commonType(listOf("image/png", "image/png")))
        assertEquals("image/*", Selection.commonType(listOf("image/png", "image/jpeg")))
        assertEquals("*/*", Selection.commonType(listOf("image/png", "text/plain")))
    }
}
