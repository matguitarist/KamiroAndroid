package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.files.Answer
import io.github.matguitarist.kamiro.files.Change
import io.github.matguitarist.kamiro.files.Choice
import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.files.Load
import io.github.matguitarist.kamiro.files.Outcome
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.Transfer
import io.github.matguitarist.kamiro.files.Trash
import io.github.matguitarist.kamiro.files.Trashes
import io.github.matguitarist.kamiro.files.Undo
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.server.Account
import io.github.matguitarist.kamiro.server.ServerFiles
import io.github.matguitarist.kamiro.server.pathOf
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Between here and the server, a line that can be cut. */
private class Relay(private val to: Int) {
    private val door = ServerSocket(0)
    private val open = Collections.synchronizedList(ArrayList<Socket>())
    private val isDown = AtomicBoolean()
    val port get() = door.localPort

    init {
        thread(isDaemon = true) {
            while (true) {
                val near = runCatching { door.accept() }.getOrNull() ?: break
                if (isDown.get()) { near.close(); continue }
                val far = Socket("127.0.0.1", to)
                open += listOf(near, far)
                pass(near, far)
                pass(far, near)
            }
        }
    }

    private fun pass(from: Socket, to: Socket) = thread(isDaemon = true) {
        runCatching { from.getInputStream().copyTo(to.getOutputStream()) }
        runCatching { from.close() }
        runCatching { to.close() }
    }

    /** Cuts what's going on; with [stay], nobody gets through anymore. */
    fun cut(stay: Boolean) {
        isDown.set(stay)
        synchronized(open) { open.forEach { runCatching { it.close() } }; open.clear() }
    }

    fun mend() = isDown.set(false)
}

/** Copying and moving with a real Samba: see ServerLiveTest. */
class ServerWorkTest {
    @get:Rule val temporary = TemporaryFolder()
    private val port = System.getenv("KAMIRO_SMB")?.toInt() ?: 0
    private lateinit var relay: Relay
    private lateinit var here: Path
    private lateinit var there: Path
    private val disk = Disk()
    private val trash by lazy { Trashes(Trash(here.resolve(".trash"), here, disk)) }

    @Before fun connect() {
        assumeTrue(port != 0)
        relay = Relay(port)
        val account = Account("tower", "127.0.0.1", relay.port, "tester", "secret-1")
        ServerFiles.accounts = { account }
        here = temporary.root.toPath().toRealPath()
        there = pathOf("smb://tower/Media/work-${UUID.randomUUID()}")
        Files.createDirectory(there)
    }

    @After fun clean() {
        if (port == 0) return
        relay.mend()
        disk.deleteTree(there)
    }

    private fun run(way: Way, into: Path, vararg items: Path, choice: Choice = Choice.KeepBoth, stopped: () -> Boolean = { false }, during: (Long) -> Unit = {}): Outcome = runBlocking {
        Transfer(disk, trash, stopped = stopped, ask = { Answer(choice) }, progress = { during(it.bytesDone) }).run(items.map { Load(it.toString(), way) }, into)
    }

    private fun file(name: String, size: Int = 3_000_000, seed: Int = 1): Path = here.resolve(name).also { path ->
        Files.createDirectories(path.parent)
        Files.write(path, ByteArray(size) { (it * seed / 3).toByte() })
        Files.setLastModifiedTime(path, FileTime.fromMillis(1_500_000_000_000))
    }

    private fun names(folder: Path) = disk.list(folder).map { it.fileName.toString() }

    @Test fun copiesATreeBothWays() {
        val bytes = Files.readAllBytes(file("Trip/a.bin"))
        file("Trip/Deep/Été.txt", 10)
        file("Trip/empty", 0)
        val up = run(Way.Copy, there, here.resolve("Trip"))
        assertEquals(emptyList<Any>(), up.failures)
        assertEquals(listOf(there.resolve("Trip")), up.placed)
        assertArrayEquals(bytes, Files.newInputStream(there.resolve("Trip/a.bin")).use { it.readBytes() })
        assertEquals(1_500_000_000_000, Files.getLastModifiedTime(there.resolve("Trip/a.bin")).toMillis())
        assertEquals(listOf("Deep", "a.bin", "empty"), names(there.resolve("Trip")))
        val back = here.resolve("Back").also { Files.createDirectory(it) }
        assertEquals(emptyList<Any>(), run(Way.Copy, back, there.resolve("Trip")).failures)
        assertArrayEquals(bytes, Files.readAllBytes(back.resolve("Trip/a.bin")))
        assertEquals(1_500_000_000_000, Files.getLastModifiedTime(back.resolve("Trip/a.bin")).toMillis())
        assertEquals(10, Files.size(back.resolve("Trip/Deep/Été.txt")))
    }

    @Test fun movesAndUndoes() {
        val item = file("Album/one.bin")
        val done = run(Way.Move, there, item.parent)
        assertFalse(Files.exists(item.parent))
        assertEquals(listOf("Album"), names(there))
        // On the server itself, it's a change of name.
        Files.createDirectory(there.resolve("Other"))
        val within = run(Way.Move, there.resolve("Other"), there.resolve("Album"))
        assertEquals(listOf("Other"), names(there))
        assertEquals(emptyList<Any>(), Undo(disk, trash).run(within.changes))
        assertEquals(emptyList<Any>(), Undo(disk, trash).run(done.changes))
        assertEquals(3_000_000, Files.size(item))
        assertEquals(listOf("Other"), names(there))
    }

    @Test fun replacesWithoutATrash() {
        val item = file("report.txt", 100)
        run(Way.Copy, there, item)
        Files.write(item, ByteArray(50))
        val outcome = run(Way.Copy, there, item, choice = Choice.Replace)
        assertEquals(emptyList<Any>(), outcome.failures)
        assertTrue(outcome.changes.none { it is Change.ToTrash })
        assertEquals(listOf("report.txt"), names(there))
        assertEquals(50, Files.size(there.resolve("report.txt")))
        run(Way.Copy, there, item)
        assertEquals(listOf("report 2.txt", "report.txt"), names(there))
    }

    @Test fun replacingOnThePhoneStillUsesItsTrash() {
        val item = file("report.txt", 100)
        run(Way.Copy, there, item)
        val outcome = run(Way.Copy, here, there.resolve("report.txt"), choice = Choice.Replace)
        assertEquals(1, outcome.changes.count { it is Change.ToTrash })
        assertEquals(1, trash.list().size)
    }

    @Test fun stoppingLeavesNothing() {
        val item = file("big.bin", 60_000_000)
        var seen = 0L
        assertTrue(run(Way.Copy, there, item, stopped = { seen > 10_000_000 }, during = { seen = it }).stopped)
        assertEquals(emptyList<String>(), names(there))
    }

    @Test fun aLineCutWhileReadingComesBackByItself() {
        val item = file("big.bin", 60_000_000)
        run(Way.Copy, there, item)
        val back = here.resolve("Back").also { Files.createDirectory(it) }
        var cut = false
        val outcome = run(Way.Copy, back, there.resolve("big.bin"), during = { if (it > 20_000_000 && !cut) { cut = true; relay.cut(stay = false) } })
        assertTrue(cut)
        assertEquals(emptyList<Any>(), outcome.failures)
        assertArrayEquals(Files.readAllBytes(item), Files.readAllBytes(back.resolve("big.bin")))
    }

    @Test fun losingTheServerLeavesNoHalfFile() {
        val item = file("big.bin", 60_000_000)
        val start = System.nanoTime()
        val up = run(Way.Move, there, item, during = { if (it in 20_000_000..59_000_000) relay.cut(stay = true) })
        assertEquals(listOf(Reason.Away), up.failures.map { it.reason })
        assertTrue((System.nanoTime() - start) / 1_000_000_000 < 10)
        assertEquals(60_000_000, Files.size(item))
        assertEquals(1, up.leftovers.size)
        relay.mend()
        Thread.sleep(1_100)
        // At most the hidden, unfinished copy: it's cleaned once the server is back.
        assertTrue(disk.list(there).all(Disk::isHiddenCopy))
        disk.list(there).forEach(disk::deleteTree)

        run(Way.Copy, there, item)
        val back = here.resolve("Back").also { Files.createDirectory(it) }
        val down = run(Way.Move, back, there.resolve("big.bin"), during = { if (it in 20_000_000..59_000_000) relay.cut(stay = true) })
        assertEquals(listOf(Reason.Away), down.failures.map { it.reason })
        assertEquals(emptyList<String>(), names(back))
        relay.mend()
        Thread.sleep(1_100)
        assertEquals(listOf("big.bin"), names(there))
    }
}
