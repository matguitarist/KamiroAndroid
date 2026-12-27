package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.files.Change
import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.files.Journal
import io.github.matguitarist.kamiro.files.Pack
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.Unpack
import io.github.matguitarist.kamiro.files.ZipBook
import io.github.matguitarist.kamiro.files.ZipDamaged
import io.github.matguitarist.kamiro.files.ZipNames
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.nio.file.Path
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Zeros aren't written, only skipped: files of 4 GB that take no room and little time. */
private class HollowFile(file: File) : OutputStream() {
    private val raf = RandomAccessFile(file, "rw")
    override fun write(byte: Int) = raf.write(byte)
    override fun write(bytes: ByteArray, from: Int, count: Int) {
        if ((from until from + count).all { bytes[it] == 0.toByte() }) raf.seek(raf.filePointer + count) else raf.write(bytes, from, count)
    }
    override fun close() = raf.close()
}

class ZipTest {
    @get:Rule val temp = TemporaryFolder()
    private var room = Long.MAX_VALUE
    private val disk = object : Disk() {
        override fun free(folder: Path) = room
    }
    private lateinit var a: File
    private lateinit var out: File

    @Before fun folders() {
        a = temp.newFolder("a")
        out = temp.newFolder("out")
    }

    private fun File.make(path: String, text: String = path): File = File(this, path).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun File.names(): List<String> = walkTopDown().filter { it != this }.map { it.relativeTo(this).path }.sorted().toList()

    /** A zip as another app would make it. */
    private fun zip(vararg entries: Pair<String, String>, charset: Charset = Charsets.UTF_8, password: String? = null, change: ZipParameters.() -> Unit = {}): File {
        val file = File(a, "made.zip")
        ZipOutputStream(file.outputStream(), password?.toCharArray(), charset).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipParameters().apply { fileNameInZip = name; change() })
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    private fun pack(items: List<File>, name: String, password: String? = null) = Pack(disk).run(items.map { it.toPath() }, a.toPath(), name, password)

    private fun unpack(zip: File, only: List<String> = emptyList(), password: String? = null) =
        Unpack(disk).run(ZipBook(zip.toPath()), only, out.toPath(), password)

    // Names

    @Test fun namesReadRightWhateverWroteThem() {
        val upper = ByteArray(128) { (it + 128).toByte() }
        assertEquals("the letters of DOS", String(upper, Charset.forName("IBM850")), ZipNames.decode(upper, false))
        assertEquals("Été à Noël.txt", ZipNames.decode("Été à Noël.txt".toByteArray(Charset.forName("IBM850")), false))
        assertEquals("UTF-8 without saying so, as Macs do", "Été 東京.txt", ZipNames.decode("Été 東京.txt".toByteArray(), false))
        val old = zip("Été/Reçu.txt" to "x", charset = Charset.forName("IBM850"))
        assertEquals(listOf("Été/Reçu.txt", "Été"), ZipBook(old.toPath()).items.map { it.path })
        assertEquals(listOf("Été/Reçu.txt", "Été"), ZipBook(zip("Été/Reçu.txt" to "x").toPath()).items.map { it.path })
    }

    @Test fun pathsStayInTheFolder() {
        assertEquals("a/b.txt", ZipNames.path("a/./b.txt"))
        assertEquals("a/b.txt", ZipNames.path("/a//b.txt"))
        assertEquals("a/b.txt", ZipNames.path("a\\b.txt"))
        assertNull(ZipNames.path("a/../../b.txt"))
        assertNull(ZipNames.path("..\\b.txt"))
    }

    @Test fun archivesAreNamedLikeOnTheMac() {
        fun name(vararg items: Pair<String, Boolean>) = ZipNames.archive(items.toList(), "Archive")
        assertEquals("report.zip", name("report.pdf" to false))
        assertEquals("My.Project.zip", name("My.Project" to true))
        assertEquals("Archive.zip", name("a.txt" to false, "b" to true))
    }

    // Looking inside

    @Test fun aZipIsReadLikeAFolder() {
        val book = ZipBook(zip("Trip/Day 1/photo.jpg" to "123", "Trip/notes.txt" to "12345", "top.txt" to "1", "__MACOSX/._top.txt" to "x").toPath())
        assertEquals(setOf("Trip", "top.txt"), book.list("").map { it.name }.toSet())
        assertEquals(setOf("Day 1", "notes.txt"), book.list("Trip").map { it.name }.toSet())
        assertTrue(book.list("Trip").first { it.name == "Day 1" }.isFolder)
        assertEquals(8, book.weigh(book.under("Trip")))
    }

    @Test fun whatIsntAZipSaysSo() {
        assertThrows(ZipDamaged::class.java) { ZipBook(a.make("no.zip", "this is not a zip, only some text with its name").toPath()) }
        assertTrue(ZipBook(zip().toPath()).items.isEmpty())
    }

    @Test fun aZipOverFourGigabytesWorks() {
        val file = File(a, "big.zip")
        val size = 4_400_000_000L
        ZipOutputStream(HollowFile(file), Charsets.UTF_8).use { zip ->
            fun entry(name: String, size: Long) = ZipParameters().apply { fileNameInZip = name; entrySize = size; compressionMethod = CompressionMethod.STORE }
            zip.putNextEntry(entry("big.bin", size))
            val zeros = ByteArray(1 shl 20)
            var left = size
            while (left > 0) minOf(left, zeros.size.toLong()).toInt().let { zip.write(zeros, 0, it); left -= it }
            zip.closeEntry()
            zip.putNextEntry(entry("after.txt", 5))
            zip.write("after".toByteArray())
            zip.closeEntry()
        }
        assertTrue(file.length() > size)
        val book = ZipBook(file.toPath())
        assertEquals(size, book.list("").first { it.name == "big.bin" }.size)
        assertEquals(listOf(File(out, "after.txt").toPath()), unpack(file, listOf("after.txt")).placed)
        assertEquals("after", File(out, "after.txt").readText())
    }

    // Extracting

    @Test fun oneItemComesOutAsItself() {
        val outcome = unpack(zip("Trip/a.txt" to "a", "Trip/b/c.txt" to "c"))
        assertEquals(listOf("Trip", "Trip/a.txt", "Trip/b", "Trip/b/c.txt"), out.names())
        assertEquals(listOf(Change.Made(File(out, "Trip").toPath())), outcome.changes)
        // Taken: the next one is beside it.
        unpack(zip("Trip/a.txt" to "a"))
        assertTrue(File(out, "Trip 2/a.txt").exists())
    }

    @Test fun severalItemsGoInAFolderNamedAfterTheZip() {
        unpack(zip("a.txt" to "a", "b.txt" to "b", "__MACOSX/._a.txt" to "x"))
        assertEquals(listOf("made", "made/a.txt", "made/b.txt"), out.names())
    }

    @Test fun someItemsComeOutAlone() {
        val zip = zip("Trip/a.txt" to "a", "Trip/b/c.txt" to "c", "Trip/b/d.txt" to "d", "other.txt" to "o")
        unpack(zip, listOf("Trip/b"))
        assertEquals(listOf("b", "b/c.txt", "b/d.txt"), out.names())
        unpack(zip, listOf("Trip/b/c.txt", "Trip/b/d.txt"))
        assertEquals(listOf("b", "b/c.txt", "b/d.txt", "c.txt", "d.txt"), out.names())
    }

    @Test fun nothingGoesOutsideTheFolder() {
        val outcome = unpack(zip("fine.txt" to "a", "../escaped.txt" to "b"))
        assertEquals(listOf(Reason.Outside), outcome.failures.map { it.reason })
        assertEquals(emptyList<String>(), out.names())
        assertFalse(File(temp.root, "escaped.txt").exists())
    }

    @Test fun roomIsCheckedFirst() {
        room = 10
        val outcome = unpack(zip("a.txt" to "x".repeat(25)))
        assertEquals(15, outcome.missing)
        assertEquals(emptyList<String>(), out.names())
    }

    @Test fun namesThatOnlyDifferByCaseBothComeOut() {
        unpack(zip("t/a.txt" to "small", "t/A.txt" to "big"))
        assertEquals(setOf("small", "big"), File(out, "t").listFiles()!!.map { it.readText() }.toSet())
    }

    @Test fun aDamagedItemDoesntTakeTheOthersWithIt() {
        val zip = zip("good.txt" to "good", "bad.txt" to "B".repeat(20)) { compressionMethod = CompressionMethod.STORE; isWriteExtendedLocalFileHeader = false }
        val bytes = zip.readBytes()
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("BBBBBB")
        bytes[at] = 'x'.code.toByte()
        zip.writeBytes(bytes)
        val outcome = unpack(zip)
        assertEquals(listOf("bad.txt" to Reason.Damaged), outcome.failures.map { it.name to it.reason })
        assertEquals(listOf("made", "made/good.txt"), out.names())
    }

    @Test fun stoppingLeavesNothing() {
        val zip = zip("a.txt" to "a", "b.txt" to "b")
        var asked = 0
        val outcome = Unpack(disk, stopped = { ++asked > 2 }).run(ZipBook(zip.toPath()), emptyList(), out.toPath(), null)
        assertTrue(outcome.stopped)
        assertEquals(emptyList<String>(), out.names())
        val packed = Pack(disk, stopped = { true }).run(listOf(zip.toPath()), out.toPath(), "x.zip", null)
        assertTrue(packed.stopped)
        assertEquals(emptyList<String>(), out.names())
    }

    @Test fun aCutExtractionIsCleanedAtTheNextStart() {
        val journal = Journal(File(temp.root, "journal"))
        val zip = zip("a.txt" to "a")
        journal.start(listOf(io.github.matguitarist.kamiro.files.Load(zip.path, io.github.matguitarist.kamiro.files.Way.Copy)), out.toPath())
        val hidden = out.toPath().resolve(Disk.hiddenName())
        journal.part(hidden)
        hidden.toFile().make("half.txt")
        val next = Journal(File(temp.root, "journal"))
        val cut = next.read()!!
        next.clean(cut, disk)
        assertEquals(listOf(zip.path), cut.left.map { it.path })
        assertEquals(emptyList<String>(), out.names())
    }

    // Passwords

    @Test fun aLockedZipNeedsItsPassword() {
        for (method in listOf(EncryptionMethod.AES, EncryptionMethod.ZIP_STANDARD)) {
            val zip = zip("Secret/a.txt" to "a secret", "Secret/b.txt" to "another", password = "été 1") { isEncryptFiles = true; encryptionMethod = method }
            val book = ZipBook(zip.toPath())
            assertTrue(book.isLocked)
            assertEquals("names show without it", 2, book.list("Secret").size)
            assertTrue(book.opensWith("été 1"))
            for (wrong in listOf("", "été", "Été 1", "x")) assertFalse("$method $wrong", book.opensWith(wrong))
            assertEquals(listOf(Reason.Password, Reason.Password), unpack(zip, password = "no").failures.map { it.reason })
            assertEquals("no empty folders", emptyList<String>(), out.names())
            unpack(zip, password = "été 1")
            assertEquals("a secret", File(out, "Secret/a.txt").readText())
            out.deleteRecursively()
            out.mkdirs()
        }
    }

    // Compressing

    @Test fun whatGoesInComesOut() {
        a.make("Été/Reçu.txt", "reçu")
        a.make("Été/.hidden", "h")
        File(a, "Été/Empty").mkdirs()
        a.make("photo.jpg", "p".repeat(100_000)).setLastModified(1_600_000_000_000)
        for (password in listOf(null, "secret")) {
            val outcome = pack(listOf(File(a, "Été"), File(a, "photo.jpg")), "Archive.zip", password)
            val zip = outcome.placed.single().toFile()
            assertEquals(password != null, ZipBook(zip.toPath()).isLocked)
            unpack(zip, password = password)
            val made = File(out, zip.nameWithoutExtension)
            assertEquals(listOf("photo.jpg", "Été", "Été/.hidden", "Été/Empty", "Été/Reçu.txt"), made.names())
            assertEquals("reçu", File(made, "Été/Reçu.txt").readText())
            assertEquals(1_600_000_000_000, File(made, "photo.jpg").lastModified())
        }
        assertEquals("the second is beside the first", setOf("Archive.zip", "Archive 2.zip"), a.list()!!.filter { it.endsWith("zip") }.toSet())
    }

    @Test fun sameNamesFromSeveralFoldersBothGoIn() {
        pack(listOf(a.make("x/note.txt", "1"), a.make("y/Note.txt", "2")), "Archive.zip")
        assertEquals(setOf("note.txt", "Note 2.txt"), ZipBook(File(a, "Archive.zip").toPath()).items.map { it.path }.toSet())
    }

    @Test fun aZipIsWholeOrIsntMade() {
        val here = a.make("here.txt")
        val outcome = pack(listOf(here, File(a, "gone.txt")), "Archive.zip")
        assertEquals(listOf("gone.txt" to Reason.Gone), outcome.failures.map { it.name to it.reason })
        assertEquals(listOf("here.txt"), a.names())
    }

    @Test fun aZipMadeInAFolderItHoldsDoesntHoldItself() {
        a.make("in.txt")
        pack(listOf(a), "a.zip")
        assertEquals(setOf("a", "a/in.txt"), ZipBook(File(a, "a.zip").toPath()).items.map { it.path }.toSet())
    }
}
