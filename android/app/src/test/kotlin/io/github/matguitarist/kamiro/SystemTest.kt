package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.data.FolderSizes
import io.github.matguitarist.kamiro.files.Change
import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.files.Incoming
import io.github.matguitarist.kamiro.files.Load
import io.github.matguitarist.kamiro.files.Naming
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.Receive
import io.github.matguitarist.kamiro.files.Transfer
import io.github.matguitarist.kamiro.files.Trash
import io.github.matguitarist.kamiro.files.Trashes
import io.github.matguitarist.kamiro.files.Undo
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.files.reasonOf
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.LockRule
import io.github.matguitarist.kamiro.model.Usage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path

/** What takes room, drives, saving from other apps, the app lock. */
class SystemTest {
    @get:Rule val temp = TemporaryFolder()

    private fun folder(name: String, bytes: Long = 0) = FileItem("/s/$name", name, true, bytes, 0)
    private fun file(name: String, bytes: Long) = FileItem("/s/$name", name, false, bytes, 0)

    @Test fun thePartsAddUpToWhatsUsed() {
        val parts = Usage.parts(listOf(file("a", 100), folder("b"), file("empty", 0)), mapOf("/s/b" to 300L), used = 1000)
        assertEquals(listOf(null, "b", "a"), parts.map { it.item?.name })
        assertEquals(1000, parts.sumOf { it.bytes })
        assertEquals(1f, parts.map { it.share }.sum(), 0.001f)
        assertEquals("apps and Android", 600, parts.first().bytes)
    }

    @Test fun insideAFolderThereIsNoOtherPart() {
        val parts = Usage.parts(listOf(file("a", 100), folder("b")), mapOf("/s/b" to 300L))
        assertEquals(listOf("b" to 0.75f, "a" to 0.25f), parts.map { it.item?.name to it.share })
        // Files Android counts otherwise than their size: never a part below zero.
        assertEquals(2, Usage.parts(listOf(file("a", 100), file("c", 5)), emptyMap(), used = 50).size)
        assertTrue(Usage.parts(emptyList(), emptyMap()).isEmpty())
    }

    @Test fun oneMeasureKnowsEveryFolderInside() = runBlocking {
        val top = temp.newFolder("top")
        File(top, "a/deep").mkdirs()
        File(top, "a/deep/x").writeText("12345")
        File(top, "a/y").writeText("123")
        File(top, "z").writeText("1")
        var time = 0L
        val sizes = FolderSizes { time++ }
        val whole = checkNotNull(sizes.measure(top.path))
        assertEquals(Triple(9L, 3, 2), Triple(whole.bytes, whole.files, whole.folders))
        assertEquals(8L, sizes.of("$top/a")?.bytes)
        assertEquals(5L, sizes.of("$top/a/deep")?.bytes)

        // Told that something changed, it looks again, right away, all the way up.
        File(top, "a/deep/x").delete()
        assertEquals("at rest", 9L, sizes.measure(top.path)?.bytes)
        sizes.changed(listOf("$top/a/deep/x"))
        assertEquals(4L, sizes.measure(top.path)?.bytes)
        assertEquals(0L, sizes.of("$top/a/deep")?.bytes)
        assertNull(sizes.measure("$top/nothing"))
    }

    /** Two storages: nothing goes from one to the other by its name only. */
    private class TwoStorages(private val drive: Path) : Disk() {
        var pulled = false
        override fun sameStorage(item: Path, folder: Path) = item.startsWith(drive) == folder.startsWith(drive)
        override fun exists(path: Path) = !(pulled && path.startsWith(drive)) && super.exists(path)
        override fun move(from: Path, to: Path) {
            if (pulled) throw IOException("EIO")
            super.move(from, to)
        }
    }

    private val phone by lazy { temp.newFolder("phone").toPath() }
    private val drive by lazy { temp.newFolder("drive").toPath() }
    private var now = 1_000_000_000_000L

    private fun trashes(disk: Disk, vararg homes: Path) =
        homes.map { Trash(it.resolve(".trash"), it, disk) { now } }.let { all -> Trashes(all.first()) { all.drop(1) } }

    @Test fun eachStorageHasItsTrash() {
        val disk = TwoStorages(drive)
        val trash = trashes(disk, phone, drive)
        val here = phone.resolve("a.txt").toFile().apply { writeText("a") }
        val there = drive.resolve("b.txt").toFile().apply { writeText("b") }
        val gone = mutableListOf<String>()
        trash.put(listOf(here.toPath(), there.toPath())) { path, result -> gone += path.fileName.toString(); result.getOrThrow() }
        assertEquals(listOf("a.txt", "b.txt"), gone)
        assertFalse(here.exists() || there.exists())
        val rows = trash.list()
        assertTrue(rows.single { it.name == "b.txt" }.path.startsWith(drive.resolve(".trash")))
        assertTrue(rows.all { trash.holds(it.path) })
        rows.forEach { trash.putBack(it) }
        assertTrue(here.exists() && there.exists())

        trash.put(there.toPath())
        now += 8L * 24 * 60 * 60 * 1000
        assertEquals(22, trash.list().single().daysLeft(now))
        assertEquals(0, trash.list().single().daysLeft(now, 7))
        assertEquals(0, trash.purge(30))
        assertEquals(1, trash.purge(7))
        assertTrue(trash.list().isEmpty())
    }

    @Test fun aDrivePulledOutDuringAMoveLosesNothing() = runBlocking {
        val disk = TwoStorages(drive)
        val items = (1..3).map { phone.resolve("$it.txt").toFile().apply { writeText("text $it") } }
        val transfer = Transfer(disk, trashes(disk, phone, drive), progress = { if (it.bytesDone >= 12) disk.pulled = true })
        val outcome = transfer.run(items.map { Load(it.path, Way.Move) }, drive)
        assertEquals("each one is named", listOf("2.txt", "3.txt"), outcome.failures.map { it.name })
        assertEquals("the originals stay", listOf(false, true, true), items.map { it.exists() })
        assertTrue("to clean when it's back", outcome.leftovers.isNotEmpty() && outcome.leftovers.all(Disk::isHiddenCopy))
    }

    @Test fun whatDrivesRefuseIsNamed() {
        assertEquals(Reason.ReadOnly, reasonOf(IOException("/storage/A/x: Read-only file system")))
        assertEquals(Reason.TooBig, reasonOf(IOException("write failed: EFBIG (File too large)")))
    }

    private fun incoming(name: String, text: String = name, size: Long? = text.length.toLong()) = Incoming(name, size) { text.byteInputStream() }

    @Test fun whatIsSharedIsSavedUnderItsName() {
        val disk = Disk()
        File(phone.toFile(), "photo.jpg").writeText("old")
        val outcome = Receive(disk).run(listOf(incoming("photo.jpg", "new"), incoming("Été.txt", size = null)), phone)
        assertEquals(listOf("photo 2.jpg", "Été.txt"), outcome.placed.map { it.fileName.toString() })
        assertEquals("old", File(phone.toFile(), "photo.jpg").readText())
        assertEquals("new", File(phone.toFile(), "photo 2.jpg").readText())
        assertEquals(3, phone.toFile().list()!!.size)
        Undo(disk, trashes(disk, phone)).run(outcome.changes.filterIsInstance<Change.Made>())
        assertEquals(setOf("photo.jpg", ".trash"), phone.toFile().list()!!.toSet())
    }

    @Test fun aSharedNameStaysInTheFolder() {
        for ((name, safe) in listOf("../../evil.txt" to "evil.txt", "/etc/hosts" to "hosts", ".." to "file", "" to "file", ".nomedia" to "nomedia", "a\nb.txt" to "ab.txt")) {
            assertEquals(safe, Naming.safe(name))
        }
    }

    @Test fun aShareThatBreaksLeavesNothing() {
        val broken = Incoming("b.txt", null) {
            object : InputStream() {
                private var left = 10
                override fun read(): Int = if (left-- > 0) 1 else throw IOException("the other app went away")
            }
        }
        val outcome = Receive(Disk()).run(listOf(broken, incoming("c.txt")), phone)
        assertEquals(listOf("b.txt"), outcome.failures.map { it.name })
        assertEquals(listOf("c.txt"), phone.toFile().list()!!.toList())
        val stopped = Receive(Disk(), stopped = { true }).run(listOf(incoming("d.txt")), phone)
        assertTrue(stopped.stopped)
        assertEquals(listOf("c.txt"), phone.toFile().list()!!.toList())
    }

    @Test fun theLockAsksAfterAMinuteAway() {
        var time = 0L
        val rule = LockRule(true) { time }
        assertTrue("at the start", rule.isLocked)
        rule.unlock()
        rule.leave(); time += 59_000; rule.comeBack(true)
        assertFalse("back from another app", rule.isLocked)
        rule.leave(); time += 60_000; rule.comeBack(true)
        assertTrue(rule.isLocked)
        rule.comeBack(false)
        assertFalse("turned off", rule.isLocked)
        assertFalse(LockRule(false) { time }.isLocked)
    }
}
