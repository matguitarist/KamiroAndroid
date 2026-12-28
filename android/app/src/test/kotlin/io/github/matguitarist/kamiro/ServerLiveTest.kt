package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.server.Account
import io.github.matguitarist.kamiro.server.ServerFiles
import io.github.matguitarist.kamiro.server.ServerLink
import io.github.matguitarist.kamiro.server.ServerPath
import io.github.matguitarist.kamiro.server.ServerTrouble
import io.github.matguitarist.kamiro.server.Trouble
import io.github.matguitarist.kamiro.server.pathOf
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** With a real Samba, which tools/test-server.sh starts on this Mac. Skipped when KAMIRO_SMB isn't set. */
class ServerLiveTest {
    private val port = System.getenv("KAMIRO_SMB")?.toInt() ?: 0
    private val good = Account("tower", "127.0.0.1", port, "tester", "secret-1")
    private lateinit var folder: Path

    @Before fun connect() {
        assumeTrue(port != 0)
        ServerFiles.accounts = { good.copy(host = it) }
        folder = pathOf("smb://tower/Media/test-${UUID.randomUUID()}")
        Files.createDirectory(folder)
    }

    private fun trouble(account: Account): Trouble = assertThrows(ServerTrouble::class.java) { ServerLink(account).connect() }.why

    @After fun clean() {
        if (port == 0) return
        ServerFiles.accounts = { good.copy(host = it) }
        // One of them deletes it itself.
        if (Files.exists(folder)) Disk().deleteTree(folder)
    }

    @Test fun listsShares() {
        assertEquals(listOf("Backup", "Closed", "Media", "Public"), Files.newDirectoryStream(pathOf("smb://tower")).use { all -> all.map { it.fileName.toString() } })
    }

    @Test fun saysWhyItCantConnect() {
        assertEquals(Trouble.Password, trouble(good.copy(password = "wrong")))
        assertEquals(Trouble.Password, trouble(good.copy(user = "nobody-known")))
        assertEquals(Trouble.Away, trouble(good.copy(port = 1)))
        assertEquals(Trouble.OldProtocol, trouble(good.copy(port = port + 1)))
    }

    @Test fun givesUpWithinThreeSeconds() {
        // An address nobody has: it's set aside for examples.
        val start = System.nanoTime()
        assertEquals(Trouble.Away, trouble(good.copy(address = "192.0.2.1")))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3_500)
    }

    @Test fun guestAndSealed() {
        assertTrue("Public" in ServerLink(good.copy(user = "", password = "")).shares())
        assertTrue("Media" in ServerLink(good.copy(port = port + 2)).shares())
    }

    @Test fun writesReadsAndKeepsDates() {
        val bytes = ByteArray(9_500_001) { (it * 31 / 7).toByte() }
        val file = folder.resolve("Été 100 %.bin")
        Files.newOutputStream(file, CREATE_NEW).use { it.write(bytes) }
        assertArrayEquals(bytes, Files.newInputStream(file).use { it.readBytes() })
        val date = FileTime.fromMillis(1_600_000_000_000)
        Files.setLastModifiedTime(file, date)
        val facts = Files.readAttributes(file, BasicFileAttributes::class.java)
        assertEquals(date, facts.lastModifiedTime())
        assertEquals(bytes.size.toLong(), facts.size())
        assertFalse(facts.isDirectory)
        val listed = Files.newDirectoryStream(folder).use { it.single() }
        assertEquals(file, listed)
        assertEquals(bytes.size.toLong(), Files.size(listed))
        Files.newByteChannel(file).use { channel ->
            channel.position(5_000_000)
            val part = java.nio.ByteBuffer.allocate(10)
            channel.read(part)
            assertArrayEquals(bytes.copyOfRange(5_000_000, 5_000_010), part.array())
        }
    }

    @Test fun refusesInJavasWords() {
        val a = folder.resolve("a")
        val b = folder.resolve("b")
        Files.createFile(a)
        assertThrows(FileAlreadyExistsException::class.java) { Files.createFile(a) }
        assertThrows(FileAlreadyExistsException::class.java) { Files.createDirectory(folder) }
        assertThrows(NoSuchFileException::class.java) { Files.newInputStream(b).read() }
        Files.createFile(b)
        assertThrows(FileAlreadyExistsException::class.java) { Files.move(a, b) }
        assertThrows(DirectoryNotEmptyException::class.java) { Files.delete(folder) }
        assertThrows(NoSuchFileException::class.java) { Files.newDirectoryStream(folder.resolve("none")) }
        assertThrows(AccessDeniedException::class.java) { Files.createFile(pathOf("smb://tower/Backup/new")) }
        assertThrows(AccessDeniedException::class.java) { Files.newDirectoryStream(pathOf("smb://tower/Closed")) }
        assertThrows(IOException::class.java) { Files.createFile(folder.resolve("a:hidden")) }
        Files.delete(a); Files.delete(b); Files.delete(folder)
        assertFalse(Files.exists(folder))
    }
}
