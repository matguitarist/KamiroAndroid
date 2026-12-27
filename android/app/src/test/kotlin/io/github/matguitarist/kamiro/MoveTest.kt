package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.files.Answer
import io.github.matguitarist.kamiro.files.Change
import io.github.matguitarist.kamiro.files.Choice
import io.github.matguitarist.kamiro.files.Conflict
import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.files.Failure
import io.github.matguitarist.kamiro.files.Journal
import io.github.matguitarist.kamiro.files.Load
import io.github.matguitarist.kamiro.files.Progress
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.Transfer
import io.github.matguitarist.kamiro.files.Trash
import io.github.matguitarist.kamiro.files.Undo
import io.github.matguitarist.kamiro.files.Way
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit

/** A disk that can play another storage, or run into trouble. */
private class TestDisk(var other: Boolean = false, var room: Long = Long.MAX_VALUE) : Disk() {
    var failCopy: ((Path) -> IOException?)? = null
    var failMove: ((Path, Path) -> IOException?)? = null
    var failDelete: ((Path) -> IOException?)? = null
    var copies = 0

    override fun sameStorage(item: Path, folder: Path) = !other
    override fun free(folder: Path) = room
    override fun move(from: Path, to: Path) {
        failMove?.invoke(from, to)?.let { throw it }
        super.move(from, to)
    }
    override fun deleteTree(item: Path) {
        failDelete?.invoke(item)?.let { throw it }
        super.deleteTree(item)
    }
    override fun copyFile(
        item: Path, to: Path, before: BasicFileAttributes, lasting: Boolean, stopped: () -> Boolean, copied: (Long) -> Unit,
    ) {
        copies++
        super.copyFile(item, to, before, lasting, stopped, copied)
        // After the bytes: the half-made file is there when it fails.
        failCopy?.invoke(item)?.let { throw it }
    }
}

class MoveTest {
    @get:Rule val temp = TemporaryFolder()
    private val disk = TestDisk()
    private lateinit var a: File
    private lateinit var b: File
    private lateinit var trash: Trash
    private var time = 1_000_000_000_000L

    @Before fun folders() {
        a = temp.newFolder("a")
        b = temp.newFolder("b")
        trash = Trash(temp.root.toPath().resolve(".trash"), temp.root.toPath(), disk) { time }
    }

    private fun File.make(path: String, text: String = path): File =
        File(this, path).apply { parentFile!!.mkdirs(); writeText(text) }

    /** Every file and folder under it, with what's in the files. */
    private fun File.tree(): Map<String, String> = walkTopDown().filter { it != this }
        .associate { it.relativeTo(this).path to if (it.isDirectory) "/" else it.readText() }

    private fun transfer(
        way: Way, vararg items: File, into: File = b, journal: Journal? = null, stopped: () -> Boolean = { false },
        ask: suspend (Conflict) -> Answer = { throw AssertionError("asked about ${it.source}") },
        progress: (Progress) -> Unit = {},
    ) = runBlocking {
        Transfer(disk, trash, "copy", journal, stopped, ask, progress).run(items.map { Load(it.path, way) }, into.toPath())
    }

    private fun undo(changes: List<Change>) = Undo(disk, trash).run(changes)

    @Test fun moveOnTheSameStorageIsARename() {
        a.make("folder/one.txt"); a.make("two.txt")
        val outcome = transfer(Way.Move, File(a, "folder"), File(a, "two.txt"))
        assertEquals(mapOf("folder" to "/", "folder/one.txt" to "folder/one.txt", "two.txt" to "two.txt"), b.tree())
        assertEquals(emptyMap<String, String>(), a.tree())
        assertEquals("nothing was copied", 0, disk.copies)
        assertEquals(2, outcome.placed.size)
        assertEquals(emptyList<Failure>(), undo(outcome.changes))
        assertEquals(setOf("folder", "folder/one.txt", "two.txt"), a.tree().keys)
        assertEquals(emptyMap<String, String>(), b.tree())
    }

    @Test fun moveToAnotherStorageCopiesThenRemoves() {
        disk.other = true
        val file = a.make("folder/one.txt")
        file.setLastModified(1_600_000_000_000)
        val outcome = transfer(Way.Move, File(a, "folder"))
        assertEquals(mapOf("folder" to "/", "folder/one.txt" to "folder/one.txt"), b.tree())
        assertEquals("the date is kept", 1_600_000_000_000, File(b, "folder/one.txt").lastModified())
        assertEquals(emptyMap<String, String>(), a.tree())
        assertEquals(emptyList<Failure>(), undo(outcome.changes))
        assertEquals(setOf("folder", "folder/one.txt"), a.tree().keys)
        assertEquals(emptyMap<String, String>(), b.tree())
    }

    @Test fun copyLeavesTheOriginalAndUndoTrashesTheCopy() {
        val file = a.make("one.txt")
        val outcome = transfer(Way.Copy, file)
        assertEquals("one.txt", File(b, "one.txt").readText())
        assertTrue(file.exists())
        undo(outcome.changes)
        assertEquals(emptyMap<String, String>(), b.tree())
        assertEquals("a copy is never deleted, it's in the trash", listOf("one.txt"), trash.list().map { it.name })
    }

    @Test fun pastingWhereItAlreadyIs() {
        val file = a.make("one.txt")
        transfer(Way.Copy, file, into = a)
        transfer(Way.Copy, file, into = a)
        assertEquals(setOf("one.txt", "one copy.txt", "one copy 2.txt"), a.tree().keys)
        val outcome = transfer(Way.Move, file, into = a)
        assertEquals(emptyList<Change>(), outcome.changes)
        assertEquals(3, a.tree().size)
    }

    @Test fun aFolderCannotGoInsideItself() {
        a.make("folder/sub/one.txt")
        for (way in Way.entries) {
            val outcome = transfer(way, File(a, "folder"), into = File(a, "folder/sub"))
            assertEquals(listOf(Failure("folder", Reason.Inside)), outcome.failures)
        }
        // The storage ignores case, so another spelling is the same folder.
        if (File(a, "FOLDER").exists()) {
            assertEquals(Reason.Inside, transfer(Way.Move, File(a, "folder"), into = File(a, "FOLDER/sub")).failures.single().reason)
        }
        assertEquals(setOf("folder", "folder/sub", "folder/sub/one.txt"), a.tree().keys)
    }

    @Test fun replaceSendsTheOldOneToTheTrashAndUndoBringsItBack() {
        for (way in Way.entries) for (other in listOf(false, true)) {
            disk.other = false
            time++
            val new = a.make("one.txt", "new"); b.make("one.txt", "old")
            disk.other = other && way == Way.Copy
            val outcome = transfer(way, new, ask = { Answer(Choice.Replace) })
            assertEquals("new", File(b, "one.txt").readText())
            assertEquals("old", Files.readString(trash.list().first().path))
            assertEquals(emptyList<Failure>(), undo(outcome.changes))
            assertEquals("old", File(b, "one.txt").readText())
            assertEquals("new", File(a, "one.txt").readText())
        }
    }

    @Test fun replacePutsTheOldOneBackWhenTheNewOneDoesNotArrive() {
        val new = a.make("one.txt", "new"); b.make("one.txt", "old")
        // The rename itself fails, after the old one went to the trash.
        disk.failMove = { from, to -> if (from == new.toPath() && to.parent == b.toPath()) IOException("no") else null }
        var outcome = transfer(Way.Move, new, ask = { Answer(Choice.Replace) })
        assertEquals(1, outcome.failures.size)
        disk.failMove = { from, to -> if (Disk.isHiddenCopy(from) && to.parent == b.toPath()) IOException("no") else null }
        outcome = transfer(Way.Copy, new, ask = { Answer(Choice.Replace) })
        assertEquals(1, outcome.failures.size)
        disk.failMove = null
        disk.failCopy = { IOException("broken") }
        outcome = transfer(Way.Copy, new, ask = { Answer(Choice.Replace) })
        assertEquals(1, outcome.failures.size)
        assertEquals(mapOf("one.txt" to "old"), b.tree())
        assertEquals(mapOf("one.txt" to "new"), a.tree())
        assertEquals(emptyList<Any>(), trash.list())
    }

    @Test fun anItemCannotReplaceAFolderItIsIn() {
        // b/x/x going up into b, where "x" is the folder it's in.
        val inner = b.make("x/x")
        val outcome = transfer(Way.Move, inner, into = b, ask = { Answer(Choice.Replace) })
        assertEquals(listOf(Failure("x", Reason.Inside)), outcome.failures)
        assertEquals(mapOf("x" to "/", "x/x" to "x/x"), b.tree())
    }

    @Test fun foldersMergeAndUndoPartsThem() {
        a.make("p/same.txt", "new"); a.make("p/only-a.txt"); a.make("p/deep/a.txt")
        b.make("p/same.txt", "old"); b.make("p/only-b.txt"); b.make("p/deep/b.txt")
        val before = a.tree() to b.tree()
        val asked = mutableListOf<Conflict>()
        val outcome = transfer(Way.Move, File(a, "p"), ask = { asked += it; Answer(Choice.Replace) })
        assertEquals(listOf(true, true, false), asked.map { it.bothFolders })
        assertEquals("new", File(b, "p/same.txt").readText())
        assertEquals(setOf("p", "p/same.txt", "p/only-a.txt", "p/only-b.txt", "p/deep", "p/deep/a.txt", "p/deep/b.txt"), b.tree().keys)
        assertEquals(emptyMap<String, String>(), a.tree())
        assertEquals(emptyList<Failure>(), undo(outcome.changes))
        assertEquals(before, a.tree() to b.tree())
    }

    @Test fun keepBothSkipAndForAll() {
        for (n in 1..4) { a.make("$n.txt", "new"); b.make("$n.txt", "old") }
        var asked = 0
        transfer(Way.Move, *Array(2) { File(a, "${it + 1}.txt") }, ask = { asked++; Answer(Choice.KeepBoth, forAll = true) })
        assertEquals("one answer for all", 1, asked)
        assertEquals("new", File(b, "1 2.txt").readText())
        assertEquals("old", File(b, "1.txt").readText())
        transfer(Way.Move, File(a, "3.txt"), File(a, "4.txt"), ask = { Answer(if (it.more) Choice.Skip else Choice.Stop) })
        assertEquals("what's skipped stays", setOf("3.txt", "4.txt"), a.tree().keys)
    }

    @Test fun aSkippedItemKeepsItsFolderInAMerge() {
        a.make("p/same.txt", "new"); a.make("p/free.txt"); b.make("p/same.txt", "old")
        transfer(Way.Move, File(a, "p"), ask = { Answer(if (it.bothFolders) Choice.Replace else Choice.Skip) })
        assertEquals(mapOf("p" to "/", "p/same.txt" to "new"), a.tree())
        assertEquals("old", File(b, "p/same.txt").readText())
    }

    @Test fun stoppingLeavesTheOriginalsAndNoHalfFile() {
        disk.other = true
        a.make("one.txt"); a.make("big/1"); a.make("big/2"); a.make("big/3")
        var stop = false
        disk.failCopy = { if (it.fileName.toString() == "2") stop = true; null }
        val outcome = transfer(Way.Move, File(a, "one.txt"), File(a, "big"), stopped = { stop })
        assertTrue(outcome.stopped)
        assertEquals("what was done stays done, and nothing else", mapOf("one.txt" to "one.txt"), b.tree())
        assertEquals(setOf("big", "big/1", "big/2", "big/3"), a.tree().keys)
    }

    @Test fun aFullDiskStopsWithoutAHalfFile() {
        a.make("one.txt"); a.make("two.txt")
        disk.failCopy = { IOException("write failed: ENOSPC (No space left on device)") }
        val outcome = transfer(Way.Copy, File(a, "one.txt"), File(a, "two.txt"))
        assertEquals("the next ones aren't tried", listOf(Failure("one.txt", Reason.Full)), outcome.failures)
        assertEquals(emptyMap<String, String>(), b.tree())
    }

    @Test fun notEnoughRoomIsSaidBeforeTheFirstByte() {
        a.make("one.txt", "12345")
        disk.room = 3
        val outcome = transfer(Way.Copy, File(a, "one.txt"))
        assertEquals(2L, outcome.missing)
        assertEquals(0, disk.copies)
        // A move on the same storage needs no room.
        assertEquals(0L, transfer(Way.Move, File(a, "one.txt")).missing)
        assertEquals(setOf("one.txt"), b.tree().keys)
    }

    @Test fun aFileThatChangesMeanwhileIsNotMoved() {
        disk.other = true
        val file = a.make("one.txt", "first")
        val changing = object : Disk() {
            override fun sameStorage(item: Path, folder: Path) = false
            override fun copyFile(
                item: Path, to: Path, before: BasicFileAttributes, lasting: Boolean, stopped: () -> Boolean, copied: (Long) -> Unit,
            ) = super.copyFile(item, to, before, lasting, stopped) { bytes -> copied(bytes); file.appendText("more") }
        }
        var room = 0
        val outcome = runBlocking {
            Transfer(changing, trash, stopped = { room++ > 5 }).run(listOf(Load(file.path, Way.Move)), b.toPath())
        }
        assertTrue(file.exists())
        assertEquals(emptyMap<String, String>(), b.tree())
        assertTrue(outcome.changes.isEmpty())
    }

    @Test fun anOriginalThatCannotBeRemovedKeepsItsCopy() {
        disk.other = true
        val file = a.make("one.txt")
        disk.failDelete = { if (it == file.toPath()) IOException("EPERM") else null }
        val outcome = transfer(Way.Move, file)
        assertEquals(listOf(Failure("one.txt", Reason.Refused)), outcome.failures)
        assertTrue(file.exists() && File(b, "one.txt").exists())
        assertEquals("nothing to undo, so undoing can't lose either", emptyList<Change>(), outcome.changes)
    }

    @Test fun oneItemThatFailsDoesNotStopTheOthers() {
        a.make("two.txt")
        val outcome = transfer(Way.Move, File(a, "gone.txt"), File(a, "two.txt"))
        assertEquals(listOf(Failure("gone.txt", Reason.Gone)), outcome.failures)
        assertEquals(setOf("two.txt"), b.tree().keys)
    }

    @Test fun progressEndsFull() {
        a.make("one.txt", "12345"); a.make("two.txt", "123")
        val seen = mutableListOf<Progress>()
        transfer(Way.Copy, File(a, "one.txt"), File(a, "two.txt"), progress = { seen += it })
        assertEquals(Progress(2, 2, 8, 8, "two.txt"), seen.last())
        assertEquals(seen.map { it.bytesDone }.sorted(), seen.map { it.bytesDone })
        assertEquals(30L, Progress(bytes = 400, bytesDone = 100).secondsLeft(10_000))
        assertNull(Progress(bytes = 400, bytesDone = 100).secondsLeft(500))
    }

    @Test fun aTransferCutShortIsKnownAtTheNextStart() {
        val file = File(temp.root, "state/journal")
        val odd = a.make("odd\nname\\n.txt")
        val hidden = File(b, Disk.hiddenName())
        Journal(file).apply {
            start(listOf(Load(a.path + "/one", Way.Move), Load(odd.path, Way.Copy)), b.toPath())
            done(0)
            part(hidden.toPath())
        }
        hidden.mkdirs(); File(hidden, "half").writeText("ha")
        val journal = Journal(file)
        val left = journal.read()!!
        assertEquals(listOf(Load(odd.path, Way.Copy)), left.left)
        assertEquals(b.toPath(), left.into)
        journal.clean(left, disk)
        assertEquals(emptyMap<String, String>(), b.tree())
        assertNull(journal.read())
        // A path that isn't a hidden copy is never deleted, whatever the journal says.
        journal.clean(left.copy(part = odd.toPath()), disk)
        assertTrue(odd.exists())
        transfer(Way.Copy, odd, journal = journal)
        assertNull("a transfer that ended leaves nothing", Journal(file).read())
    }

    @Test fun trashAndPutBack() {
        val file = a.make("sub/one.txt", "first")
        val trashed = trash.put(file.toPath())
        assertTrue(!file.exists() && File(temp.root, ".trash/.nomedia").exists())
        file.parentFile!!.delete()
        assertEquals(file.toPath(), trash.putBack(trash.list().single()))
        assertEquals("the missing folder is made again", "first", file.readText())
        assertEquals(emptyList<Any>(), trash.list())
        assertTrue("nothing is left behind", File(temp.root, ".trash/info").list()!!.isEmpty())

        trash.put(file.toPath())
        file.writeText("second")
        assertEquals("one 2.txt", trash.putBack(trash.list().single()).fileName.toString())
        assertEquals("second", file.readText())
        assertEquals("sub/one.txt keeps where it came from", trashed.origin, file.toPath())
    }

    @Test fun theTrashCannotHoldItself() {
        val inside = trash.put(a.make("one.txt").toPath())
        for (item in listOf(trash.folder, temp.root.toPath(), inside.path)) {
            assertTrue(runCatching { trash.put(item) }.exceptionOrNull() is IOException)
        }
        assertEquals(1, trash.list().size)
    }

    @Test fun aTrashingThatFailsLeavesTheItemAndNoNote() {
        val file = a.make("one.txt")
        disk.failMove = { _, _ -> IOException("no") }
        assertTrue(runCatching { trash.put(file.toPath()) }.isFailure)
        disk.failMove = null
        assertTrue(file.exists())
        assertTrue(File(temp.root, ".trash/info").list()!!.isEmpty() && File(temp.root, ".trash/files").list()!!.isEmpty())
    }

    @Test fun manyGoAndComeBackTogether() {
        val items = (1..5).map { a.make("$it.txt") } + b.make("1.txt", "from b")
        File(a, "3.txt").delete()
        val gone = mutableListOf<Change>()
        val failed = mutableListOf<String>()
        trash.put(items.map { it.toPath() }) { path, result ->
            result.onSuccess { gone += Change.ToTrash(it) }.onFailure { failed += path.fileName.toString() }
        }
        assertEquals(listOf("3.txt"), failed)
        assertEquals("one place per folder", 2, File(temp.root, ".trash/files").list()!!.size)
        assertEquals(5, trash.list().size)
        assertEquals(emptyList<Failure>(), undo(gone))
        assertEquals("from b", File(b, "1.txt").readText())
        assertEquals(setOf("1.txt", "2.txt", "4.txt", "5.txt"), a.tree().keys)
        assertTrue(File(temp.root, ".trash/info").list()!!.isEmpty() && File(temp.root, ".trash/files").list()!!.isEmpty())
    }

    @Test fun puttingOneBackLeavesTheOthersAndTheirNote() {
        val items = listOf(a.make("1.txt"), a.make("2.txt"))
        trash.put(items.map { it.toPath() }) { _, result -> result.getOrThrow() }
        trash.putBack(trash.list().first { it.name == "1.txt" })
        val left = trash.list().single()
        assertEquals(items[1].toPath(), left.origin)
    }

    @Test fun afterThirtyDaysItIsDeleted() {
        trash.put(a.make("old.txt").toPath())
        time += TimeUnit.DAYS.toMillis(12)
        trash.put(a.make("new.txt").toPath())
        assertEquals(listOf(30, 18), trash.list().map { it.daysLeft(time) })
        time += TimeUnit.DAYS.toMillis(18)
        assertEquals("30 days, not one more second", 0, trash.purge())
        time += 1
        assertEquals(1, trash.purge())
        assertEquals(listOf("new.txt"), trash.list().map { it.name })
    }

    @Test fun undoGoesOnPastWhatCannotGoBack() {
        a.make("one.txt"); a.make("two.txt")
        val outcome = transfer(Way.Move, File(a, "one.txt"), File(a, "two.txt"))
        a.make("one.txt", "another")
        assertEquals(listOf(Failure("one.txt", Reason.Taken)), undo(outcome.changes))
        assertEquals("another", File(a, "one.txt").readText())
        assertTrue(File(a, "two.txt").exists())
        assertEquals("the one that couldn't is safe where it was", setOf("one.txt"), b.tree().keys)
    }

    @Test fun aStaleAnswerDoesNotStopAChangeOfCase() {
        // Android's cache says the new spelling still exists, just after the old one went away.
        val stale = object : Disk() {
            override fun exists(path: Path) = path.fileName.toString() == "Photo.jpg" || super.exists(path)
        }
        val file = a.make("photo.jpg")
        stale.rename(file.toPath(), a.toPath().resolve("Photo.jpg"))
        assertEquals(listOf("Photo.jpg"), a.list()!!.toList())
    }

    @Test fun renamingChangesTheCaseAlone() {
        val file = a.make("photo.jpg")
        disk.rename(file.toPath(), a.toPath().resolve("Photo.jpg"))
        assertEquals(listOf("Photo.jpg"), a.list()!!.toList())
        a.make("other.jpg")
        assertTrue(runCatching { disk.rename(a.toPath().resolve("Photo.jpg"), a.toPath().resolve("other.jpg")) }.isFailure)
        assertEquals("other.jpg", File(a, "other.jpg").readText())
    }
}
