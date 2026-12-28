package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.files.Drop
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.model.PathInput
import io.github.matguitarist.kamiro.model.ServerAddress
import io.github.matguitarist.kamiro.server.Account
import io.github.matguitarist.kamiro.server.NameRefused
import io.github.matguitarist.kamiro.server.ServerFiles
import io.github.matguitarist.kamiro.server.ServerLink
import io.github.matguitarist.kamiro.server.ServerPath
import io.github.matguitarist.kamiro.server.ServerTrouble
import io.github.matguitarist.kamiro.server.ShareList
import io.github.matguitarist.kamiro.server.Trouble
import io.github.matguitarist.kamiro.server.answers
import io.github.matguitarist.kamiro.server.pathOf
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What can be known about servers without one. */
class ServerTest {
    @Test fun readsAnAddressTheWayPeopleWriteIt() {
        fun of(text: String) = ServerAddress.of(text)?.let { it.host to it.port }
        val tower = "tower" to 445
        for (text in listOf("tower", " tower ", "smb://tower", "SMB://tower/Media", "\\\\tower\\Media\\Films", "//tower/Media", "smb://someone@tower/", "tower."))
            assertEquals(text, tower, of(text))
        assertEquals("192.168.1.10" to 4450, of("192.168.1.10:4450"))
        for (text in listOf("", "  ", "smb://", "tower:", "tower:abc", "tower:0", "tower:70000", "my tower", "to*wer")) assertNull(text, of(text))
        assertEquals("tower", ServerAddress("tower", 445).toString())
        assertEquals("tower:4450", ServerAddress("tower", 4450).toString())
        assertEquals("home-server", ServerAddress.hostFor(" Home Server "))
        assertEquals("server", ServerAddress.hostFor("!!"))
    }

    @Test fun aTypedPathCanBeOnAServer() {
        val home = "/storage/emulated/0"
        fun go(text: String, from: String = home) = PathInput.resolve(text, from, home)
        assertEquals("smb://tower/Media/Films", go("smb://Tower/Media//Films/"))
        assertEquals("smb://tower/Media", go("\\\\tower\\Media"))
        assertEquals("smb://tower", go("smb://tower/.."))
        assertEquals("smb://tower/Media/Films", go("Films", "smb://tower/Media"))
        assertEquals("smb://tower/Media", go("../..", "smb://tower/Media/a/b"))
        assertEquals("$home/Download", go("~/Download", "smb://tower/Media"))
        assertNull(go("smb://"))
    }

    @Test fun aServersPathWorksLikeAPhones() {
        val film = pathOf("smb://Tower/Media/Films/Été.mkv") as ServerPath
        assertEquals("smb://tower/Media/Films/Été.mkv", film.toString())
        assertEquals("Media", film.share)
        assertEquals("Été.mkv", film.fileName.toString())
        assertEquals("smb://tower/Media/Films", film.parent.toString())
        assertEquals("smb://tower", film.root.toString())
        assertNull(film.root!!.parent)
        assertTrue(film.startsWith(pathOf("smb://tower/Media")))
        assertFalse(film.startsWith(pathOf("smb://tower/Med")))
        assertEquals("smb://tower/Media/Sub/a.txt", pathOf("smb://tower/Media").resolve(java.nio.file.Path.of("Sub/a.txt")).toString())
        assertTrue(ServerPath.isShareList("smb://tower") && ServerPath.isShare("smb://tower/Media"))
        assertFalse(ServerPath.isShare("smb://tower/Media/a") || ServerPath.isShare("/storage/emulated/0"))
    }

    /** A ":" would write somewhere out of sight in the file, and a "\" in another folder. */
    @Test fun aNameTheServerCantHaveIsRefusedNotAltered() {
        for (name in listOf("a:b", "a\\b", "what?", "a|b", "a\tb"))
            assertThrows(name, NameRefused::class.java) { (pathOf("smb://tower/Media").resolve(name) as ServerPath).inShare }
    }

    @Test fun aWholeShareIsNeverDeletedOrMoved() {
        assertThrows(AccessDeniedException::class.java) { Disk().deleteTree(pathOf("smb://tower/Media")) }
        assertThrows(AccessDeniedException::class.java) { Disk().deleteTree(pathOf("smb://tower")) }
        val storages = listOf("/storage/emulated/0", "smb://tower")
        fun drop(folder: String, path: String) = Drop.of(listOf(path), folder, storages)
        assertEquals(Way.Copy, drop("/storage/emulated/0/Download", "smb://tower/Media")?.way)
        assertEquals(Way.Copy, drop("smb://tower/Backup", "smb://tower/Media/a")?.way)
        assertEquals(Way.Move, drop("smb://tower/Media/Films", "smb://tower/Media/a")?.way)
        assertNull(drop("smb://tower", "/storage/emulated/0/a"))
    }

    @Test fun thePasswordIsNeverPrinted() = assertFalse("hunter2" in Account("tower", "tower", 445, "me", "hunter2").toString())

    @Test fun neverOffersSmb1() = assertTrue(ServerLink.dialects.none { it.name.contains("2XX") || it.value < 0x0202 })

    /** The list as MS-SRVS lays it out: numbers first, then each name and its remark. */
    private fun shares(vararg shares: Pair<String, Int>): ByteArray {
        val out = ByteArrayOutputStream()
        fun int(vararg values: Int) = values.forEach { out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(it).array()) }
        fun text(text: String) {
            int(text.length + 1, 0, text.length + 1)
            out.write((text + 0.toChar()).toByteArray(Charsets.UTF_16LE))
            while (out.size() % 4 != 0) out.write(0)
        }
        int(1, 1, 0x20000, shares.size, 0x20004, shares.size)
        shares.forEach { (_, kind) -> int(0x20008, kind, 0x2000C) }
        shares.forEach { (name, _) -> text(name); text("") }
        int(shares.size, 0, 0)
        return out.toByteArray()
    }

    @Test fun readsTheListOfShares() {
        val body = shares("Média" to 0, "IPC$" to (3 or (1 shl 31)), "C$" to (1 shl 31), "Printer" to 1, "Backup" to 0, "hidden$" to 0)
        assertEquals(listOf("Média", "Backup"), ShareList.names(body))
        assertEquals(emptyList<String>(), ShareList.names(shares()))
        // Cut anywhere, it's refused, never a crash.
        for (length in 0 until body.size - 24) try {
            ShareList.names(body.copyOf(length))
        } catch (_: IOException) {
        }
        assertThrows(IOException::class.java) { ShareList.names(body.copyOf(40)) }
        assertThrows(IOException::class.java) { ShareList.checkBound(ByteArray(3)) }
        assertThrows(IOException::class.java) { ShareList.piece(ByteArray(24)) }
    }

    @Test fun aServerThatIsntOneSaysSo() {
        ServerSocket(0).use { door ->
            thread(isDaemon = true) { while (runCatching { door.accept().close() }.isSuccess) continue }
            assertTrue(answers("127.0.0.1", door.localPort))
            val error = assertThrows(ServerTrouble::class.java) { ServerLink(Account("x", "127.0.0.1", door.localPort, "me", "word")).connect() }
            assertTrue(error.why.toString(), error.why in listOf(Trouble.Away, Trouble.Other))
        }
        val free = ServerSocket(0).use { it.localPort }
        assertFalse(answers("127.0.0.1", free))
    }

    @Test(timeout = 5_000) fun nothingIsAskedOfAnUnknownServer() {
        ServerFiles.accounts = { null }
        val error = assertThrows(ServerTrouble::class.java) { Files.newDirectoryStream(pathOf("smb://nobody-here/Media")) }
        assertEquals(Trouble.Unknown, error.why)
    }
}
