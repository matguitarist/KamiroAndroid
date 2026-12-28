package io.github.matguitarist.kamiro.server

import com.hierynomus.smbj.share.File
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.NonReadableChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Bytes asked for at once: what servers take at most without being told otherwise. */
private const val PIECE = 1 shl 20
/** Pieces on their way at the same time: waiting for each answer before the next question would halve the speed. */
private const val AHEAD = 6
private const val SECONDS = 30L

private val hands: ExecutorService = Executors.newCachedThreadPool { Thread(it, "server-read").apply { isDaemon = true } }

private fun <T> Future<T>.result(path: ServerPath?): T = try {
    get(SECONDS, TimeUnit.SECONDS)
} catch (error: ExecutionException) {
    val cause = error.cause as? Exception ?: error
    throw if (ServerLink.isCut(cause)) ServerLink.away(cause) else ServerLink.named(cause, path)
} catch (error: TimeoutException) {
    throw ServerLink.away(error)
}

/** An open file on a server, read from anywhere. When the line was cut, it's opened again once. */
class ServerFile internal constructor(internal val path: ServerPath, private val open: () -> File) : Closeable {
    private var file: File = open()
    private var isClosed = false
    val size: Long = attempt { it.length }

    /** Bytes read into [to], or -1 at the end. */
    fun read(to: ByteArray, at: Long, offset: Int, length: Int): Int {
        if (length == 0) return 0
        return attempt { it.read(to, at, offset, length) }
    }

    private fun <T> attempt(act: (File) -> T): T {
        val first = synchronized(this) { if (isClosed) throw IOException("Closed"); file }
        try {
            return act(first)
        } catch (error: Exception) {
            if (!ServerLink.isCut(error)) throw ServerLink.named(error, path)
        }
        val second = synchronized(this) {
            if (isClosed) throw IOException("Closed")
            if (file === first) file = open()
            file
        }
        try {
            return act(second)
        } catch (error: Exception) {
            throw if (ServerLink.isCut(error)) ServerLink.away(error) else ServerLink.named(error, path)
        }
    }

    override fun close() {
        synchronized(this) { if (isClosed) return; isClosed = true }
        // Nobody waits for a goodbye.
        runCatching { file.closeNoWait() }
    }
}

/** A file from start to end, with the next pieces already on their way. */
internal class ServerReader(private val file: ServerFile) : InputStream() {
    private class Piece(val bytes: ByteArray, val at: Long, val count: Future<Int>)

    private val coming = ArrayDeque<Piece>()
    private var asked = 0L
    private var now = ByteArray(0)
    private var position = 0
    private var end = 0

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(to: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position == end && !next()) return -1
        val count = minOf(length, end - position)
        now.copyInto(to, offset, position, position + count)
        position += count
        return count
    }

    private fun next(): Boolean {
        while (coming.size < AHEAD && asked < file.size) {
            val bytes = ByteArray(minOf(PIECE.toLong(), file.size - asked).toInt())
            val at = asked
            coming.addLast(Piece(bytes, at, hands.submit<Int> { whole(bytes, at) }))
            asked += bytes.size
        }
        val piece = coming.removeFirstOrNull() ?: return false
        now = piece.bytes
        position = 0
        end = piece.count.result(file.path)
        // The file got shorter meanwhile: what comes after isn't its end.
        if (end < now.size) { coming.clear(); asked = file.size }
        return end > 0
    }

    /** A server may give less than asked. */
    private fun whole(bytes: ByteArray, at: Long): Int {
        var have = 0
        while (have < bytes.size) {
            val count = file.read(bytes, at + have, have, bytes.size - have)
            if (count <= 0) break
            have += count
        }
        return have
    }

    override fun close() {
        coming.forEach { it.count.cancel(false) }
        coming.clear()
        file.close()
    }
}

/** A new file, written from start to end. [close] says whether all of it arrived. */
internal class ServerWriter(private val file: File) : OutputStream() {
    private val going = ArrayDeque<Future<Long>>()
    private var now = ByteArray(PIECE)
    private var filled = 0
    private var at = 0L
    private var failed = false
    private var isClosed = false

    override fun write(one: Int) = write(byteArrayOf(one.toByte()), 0, 1)

    override fun write(from: ByteArray, offset: Int, length: Int) {
        var done = 0
        while (done < length) {
            val count = minOf(length - done, now.size - filled)
            from.copyInto(now, filled, offset + done, offset + done + count)
            filled += count
            done += count
            if (filled == now.size) send()
        }
    }

    private fun send() = trying {
        if (filled == 0) return@trying
        while (going.size >= AHEAD) going.removeFirst().result(null)
        going.addLast(file.writeAsync(now, at, 0, filled))
        at += filled
        // The old one is still on its way.
        now = ByteArray(PIECE)
        filled = 0
    }

    private fun trying(act: () -> Unit) {
        try {
            act()
        } catch (error: Exception) {
            failed = true
            throw if (ServerLink.isCut(error)) ServerLink.away(error) else ServerLink.named(error, null)
        }
    }

    override fun flush() {
        send()
        trying { while (going.isNotEmpty()) going.removeFirst().result(null) }
    }

    /** Waits until the server has put it on its disk. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        if (failed) {
            runCatching { file.closeNoWait() }
            return
        }
        try {
            flush()
            trying { file.flush() }
        } finally {
            if (failed) runCatching { file.closeNoWait() } else trying { file.close() }
        }
    }
}

/** Reads anywhere in a file, for what needs more than a stream. */
internal class ServerChannel(private val file: ServerFile) : SeekableByteChannel {
    private var at = 0L
    private var open = true

    override fun read(to: ByteBuffer): Int {
        val bytes = ByteArray(minOf(to.remaining(), PIECE))
        val count = file.read(bytes, at, 0, bytes.size)
        if (count > 0) { to.put(bytes, 0, count); at += count }
        return count
    }
    override fun write(from: ByteBuffer): Int = throw NonWritableChannelException()
    override fun position() = at
    override fun position(newPosition: Long) = apply { at = newPosition }
    override fun size() = file.size
    override fun truncate(size: Long) = throw NonWritableChannelException()
    override fun isOpen() = open
    override fun close() { open = false; file.close() }
}

/** Writes a new file, from start to end only. */
internal class WritingChannel(private val writer: ServerWriter) : SeekableByteChannel {
    private var at = 0L
    private var open = true

    override fun read(to: ByteBuffer): Int = throw NonReadableChannelException()
    override fun write(from: ByteBuffer): Int {
        val bytes = ByteArray(from.remaining())
        from.get(bytes)
        writer.write(bytes)
        at += bytes.size
        return bytes.size
    }
    override fun position() = at
    override fun position(newPosition: Long) = throw UnsupportedOperationException()
    override fun size() = at
    override fun truncate(size: Long) = throw UnsupportedOperationException()
    override fun isOpen() = open
    override fun close() { open = false; writer.close() }
}
