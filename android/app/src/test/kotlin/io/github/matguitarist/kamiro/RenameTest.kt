package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.files.Change
import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.files.NameProblem
import io.github.matguitarist.kamiro.files.RenameBatch
import io.github.matguitarist.kamiro.files.RenameLine
import io.github.matguitarist.kamiro.files.Trash
import io.github.matguitarist.kamiro.files.Undo
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.RenameRules
import io.github.matguitarist.kamiro.model.RenameRules.Letters
import io.github.matguitarist.kamiro.model.RenameRules.Place
import java.io.File
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The cases of Kamiro for Mac's BatchRenameTests, then the phone's own. */
class RenameTest {
    @get:Rule val temp = TemporaryFolder()
    private val disk = Disk()

    private fun item(path: String, isFolder: Boolean = false, modified: Long = 0) =
        FileItem(path, path.substringAfterLast('/'), isFolder, 0, modified)

    private fun names(vararg names: String, rules: RenameRules) = RenameBatch(names.map { item("/nowhere/x/$it") }).preview(rules).map { it.new }

    private fun folder(vararg names: String): File = temp.newFolder().apply { names.forEach { File(this, it).writeText(it) } }

    private fun File.contents() = listFiles()!!.associate { it.name to it.readText() }

    private fun File.line(old: String, new: String) = RenameLine(item(File(this, old).path), new, null)

    private fun undo(changes: List<Change>, undone: (Change) -> Unit = {}) =
        Undo(disk, Trash(temp.root.toPath().resolve(".trash"), temp.root.toPath(), disk)).run(changes, undone)

    @Test fun rulesAddUpAndKeepExtensions() {
        assertEquals(listOf("a.jpg", "b.jpg"), names("a.jpg", "b.jpg", rules = RenameRules()))
        assertEquals(
            listOf("Holiday 009.JPG", "Holiday 010.png"),
            names("IMG_1.JPG", "x.png", rules = RenameRules(name = "Holiday", number = Place.After, digits = 3, start = 9)),
        )
        assertEquals(listOf("Report.pdf", "", "notes.md"), names("Report copy.pdf", "copy.pdf", "notes.md", rules = RenameRules(find = "COPY")))
        assertEquals(
            listOf("A final one (OK).txt"),
            names("draft one.txt", rules = RenameRules(find = "draft", replacement = "final", before = "A ", after = " (OK)")),
        )
        assertEquals(listOf("1-my-photo-1.JPG"), names("My Photo (1).JPG", rules = RenameRules(letters = Letters.Kebab, number = Place.Before)))
        assertEquals(listOf("été_à_paris.txt"), names("Été à Paris.txt", rules = RenameRules(letters = Letters.Snake)))
        assertEquals("typed text keeps its case", listOf("Hello World v2.txt"), names("HELLO world.txt", rules = RenameRules(letters = Letters.Title, after = " v2")))
        assertEquals(listOf("site-old.tar.gz", ".env-old"), names("site.tar.gz", ".env", rules = RenameRules(after = "-old")))
    }

    @Test fun foldersHaveNoExtensionAndDatesComeFirst() {
        val rules = RenameRules(after = "!")
        assertEquals("v1.2!", rules.nameOf(item("/tmp/v1.2", isFolder = true), 0))
        assertEquals("1970-01-01 a!.txt", rules.copy(dated = true).nameOf(item("/tmp/a.txt"), 0, ZoneOffset.UTC))
    }

    @Test fun aNewNameBringsItsNumber() {
        val named = RenameRules().naming("Trip")
        assertEquals(Place.After, named.number)
        assertEquals(Place.None, named.naming("").number)
        assertEquals("a chosen place stays", Place.Before, RenameRules(number = Place.Before).naming("Trip").naming("").number)
    }

    @Test fun previewFindsNamesThatCantBeUsed() {
        val dir = folder("a.txt", "b.txt", "Taken.txt")
        val batch = RenameBatch(listOf(item("$dir/a.txt"), item("$dir/b.txt")))
        fun problems(rules: RenameRules) = batch.preview(rules).map { it.problem }
        assertEquals(listOf(NameProblem.Taken, NameProblem.Taken), problems(RenameRules(name = "same")))
        assertEquals("someone else's name, whatever its case", listOf(NameProblem.Taken, null), problems(RenameRules(find = "a", replacement = "taken")))
        assertEquals("b.txt keeps its name", listOf(NameProblem.Taken, null), problems(RenameRules(find = "a", replacement = "b")))
        assertEquals(listOf(NameProblem.Slash, NameProblem.Slash), problems(RenameRules(before = "x/")))
        assertEquals(listOf(NameProblem.TooLong, NameProblem.TooLong), problems(RenameRules(after = "é".repeat(130))))
        assertEquals("a change of case only", listOf(null, null), problems(RenameRules(letters = Letters.Upper)))
        assertEquals(listOf(NameProblem.Empty, null), problems(RenameRules(find = "a")))
    }

    @Test fun renamingShiftsAndSwapsNamesAndUndoes() {
        val dir = folder("1.txt", "2.txt", "3.txt", "a.txt", "b.txt", "c.txt", "Case.txt")
        val before = dir.contents()
        val pairs = listOf("1" to "2", "2" to "3", "3" to "4", "a" to "b", "b" to "c", "c" to "a", "Case" to "case")
        val (changes, failures) = RenameBatch.rename(pairs.map { (old, new) -> dir.line("$old.txt", "$new.txt") }, disk)
        assertTrue(failures.isEmpty())
        assertEquals(pairs.associate { (old, new) -> "$new.txt" to "$old.txt" }, dir.contents())
        assertTrue(undo(changes).isEmpty())
        assertEquals(before, dir.contents())
    }

    @Test fun undoSaysWhereEachItemWent() {
        val dir = folder("a", "b")
        val changes = RenameBatch.rename(listOf(dir.line("a", "b"), dir.line("b", "a")), disk).first
        // Followed step by step, as a pinned folder is.
        fun follow(path: String, steps: List<Pair<String, String>>) = steps.fold(path) { at, (from, to) -> if (at == from) to else at }
        val there = follow("$dir/a", changes.map { it.from.toString() to it.to.toString() })
        assertEquals("$dir/b", there)
        val back = mutableListOf<Pair<String, String>>()
        undo(changes) { back += (it as Change.Moved).to.toString() to it.from.toString() }
        assertEquals("$dir/a", follow(there, back))
    }

    @Test fun renamingNeverReplacesAnItem() {
        val dir = folder("a.txt", "b.txt", "late.txt")
        // "late.txt" appeared after the preview.
        val (_, failures) = RenameBatch.rename(listOf(dir.line("a.txt", "late.txt"), dir.line("b.txt", "c.txt")), disk)
        assertEquals(listOf("a.txt"), failures.map { it.name })
        assertEquals(mapOf("a.txt" to "a.txt", "c.txt" to "b.txt", "late.txt" to "late.txt"), dir.contents())
    }

    @Test fun aFolderAndWhatsInsideAreBothRenamed() {
        val dir = folder()
        File(dir, "old/old").mkdirs()
        val (changes, failures) = RenameBatch.rename(listOf(dir.line("old", "new"), dir.line("old/old", "new")), disk)
        assertTrue(failures.isEmpty() && File(dir, "new/new").exists())
        undo(changes)
        assertTrue(File(dir, "old/old").exists())
    }
}
