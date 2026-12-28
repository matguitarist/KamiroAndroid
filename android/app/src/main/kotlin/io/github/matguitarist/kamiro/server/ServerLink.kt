package io.github.matguitarist.kamiro.server

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.PipeShare
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.util.EnumSet
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.SocketFactory

/** The line to one server. It opens at the first question, and once more by itself when it was cut. Blocks: never on the main thread. */
class ServerLink(val account: Account) : Closeable {
    private class Live(val client: SMBClient, val connection: Connection, val session: Session)

    private var live: Live? = null
    /** The last refusal, and when: ten questions asked together don't wait three seconds each. */
    private var refused: Pair<Long, ServerTrouble>? = null

    /** The server refused a line that anyone on the network could read. */
    private var isSealed = false

    /** Lets go of the server, for now. */
    override fun close() {
        val old = synchronized(this) { live.also { live = null; refused = null } } ?: return
        hangUp(old)
    }

    /** Knocks, and gives the name and the password. Throws [ServerTrouble]. */
    fun connect() { line() }

    /** Runs [act] with the server. A cut line is opened again once, unless [again] is false: for what can't be done twice. */
    internal fun <T> ask(path: ServerPath?, again: Boolean = true, act: (Session) -> T): T {
        val first = line()
        try {
            return act(first.session)
        } catch (error: Exception) {
            if (!isCut(error)) throw named(error, path)
            drop(first)
            if (!again) throw away(error)
        }
        val second = line()
        try {
            return act(second.session)
        } catch (error: Exception) {
            if (!isCut(error)) throw named(error, path)
            drop(second)
            throw away(error)
        }
    }

    internal fun <T> inShare(path: ServerPath, again: Boolean = true, act: (DiskShare) -> T): T = ask(path, again) { session ->
        act(session.connectShare(checkNotNull(path.share)) as? DiskShare ?: throw NoSuchFileException(path.toString()))
    }

    /** The shares that hold files. */
    fun shares(): List<String> = ask(null) { session ->
        val pipes = session.connectShare("IPC$") as PipeShare
        pipes.open(
            "srvsvc", SMB2ImpersonationLevel.Impersonation, EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null,
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null,
        ).use { pipe ->
            ShareList.checkBound(pipe.transact(ShareList.bind()))
            var (body, more) = ShareList.piece(pipe.transact(ShareList.request(account.address)))
            val room = ByteArray(1 shl 16)
            while (more) {
                val next = ShareList.piece(room.copyOf(pipe.read(room).coerceAtLeast(0)))
                body += next.first
                more = next.second
            }
            ShareList.names(body).sortedBy { it.lowercase() }
        }
    }

    @Synchronized
    private fun line(): Live {
        live?.let { if (it.connection.isConnected) return it else { live = null; hangUp(it) } }
        refused?.let { (at, why) -> if (System.nanoTime() - at < SAME_ANSWER) throw ServerTrouble(why.why, why.message.orEmpty(), why) }
        try {
            return open().also { live = it; refused = null }
        } catch (error: SealWanted) {
            isSealed = true
            return line()
        } catch (error: ServerTrouble) {
            refused = System.nanoTime() to error
            throw error
        }
    }

    private fun open(): Live {
        val client = SMBClient(if (isSealed) sealed else config)
        val connection = try {
            client.connect(account.address, account.port)
        } catch (error: Exception) {
            client.close()
            if (error is NoAnswer) throw away(error)
            throw if (speaksOnlyOld()) ServerTrouble(Trouble.OldProtocol, "It only speaks SMB 1", error) else away(error)
        }
        try {
            val who = if (account.user.isEmpty()) AuthenticationContext.guest()
            else AuthenticationContext(account.userName, account.password.toCharArray(), account.domain)
            val session = connection.authenticate(who)
            // Samba lets a name it doesn't know in as a guest: the person would wonder where their folders are.
            if (session.isGuest && account.user.isNotEmpty()) throw ServerTrouble(Trouble.Password, "It took the name for a guest's")
            return Live(client, connection, session)
        } catch (error: Exception) {
            runCatching { connection.close(true) }
            client.close()
            if (error is ServerTrouble) throw error
            val status = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<SMBApiException>().firstOrNull()
            // Samba's way of asking for encryption. Not offered at first: it's slower, and few servers want it.
            if (status?.status == NtStatus.STATUS_ACCESS_DENIED && !isSealed) throw SealWanted()
            throw when {
                status != null && status.status in WRONG_WORD -> ServerTrouble(Trouble.Password, "The name or the password was refused", error)
                status != null -> ServerTrouble(Trouble.Refused, "It refused: ${status.status}", error)
                isCut(error) -> away(error)
                else -> ServerTrouble(Trouble.Refused, "It refused", error)
            }
        }
    }

    private fun drop(old: Live) {
        synchronized(this) { if (live === old) live = null }
        hangUp(old)
    }

    private fun hangUp(old: Live) {
        // Without a goodbye: it could wait a long time for the answer.
        runCatching { old.connection.close(true) }
        runCatching { old.client.close() }
    }

    /** Asks in SMB 1 whether it speaks that: only to say why it can't be used. */
    private fun speaksOnlyOld(): Boolean = try {
        Knocking.createSocket(account.address, account.port).use { socket ->
            socket.soTimeout = PATIENCE
            val word = byteArrayOf(2) + "NT LM 0.12".toByteArray() + 0
            val head = byteArrayOf(0xFF.toByte()) + "SMB".toByteArray() + byteArrayOf(0x72, 0, 0, 0, 0, 0x18, 0x01, 0x28) + ByteArray(20)
            val message = head + byteArrayOf(0, word.size.toByte(), 0) + word
            socket.getOutputStream().write(byteArrayOf(0, 0, 0, message.size.toByte()) + message)
            val answer = ByteArray(4 + 35)
            DataInputStream(socket.getInputStream()).readFully(answer)
            // The number of the language it picked: FFFF is none of them.
            answer[4] == 0xFF.toByte() && answer[5] == 'S'.code.toByte() && !(answer[37] == 0xFF.toByte() && answer[38] == 0xFF.toByte())
        }
    } catch (_: IOException) {
        false
    }

    internal companion object {
        /** Milliseconds a server has to answer the door. */
        const val PATIENCE = 3_000
        /** Seconds it has to answer a question once it's open. */
        private const val ANSWER = 12L
        private val SAME_ANSWER = TimeUnit.SECONDS.toNanos(1)
        private val WRONG_WORD = setOf(
            NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_PASSWORD_EXPIRED, NtStatus.STATUS_ACCOUNT_DISABLED,
            NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED,
        )
        private val CUT = setOf(
            NtStatus.STATUS_USER_SESSION_DELETED, NtStatus.STATUS_NETWORK_NAME_DELETED, NtStatus.STATUS_NETWORK_SESSION_EXPIRED,
            NtStatus.STATUS_CONNECTION_DISCONNECTED, NtStatus.STATUS_CONNECTION_RESET,
        )
        private const val WRITE_PROTECTED = 0xC00000A2L
        private const val OVER_QUOTA = 0xC0000044L
        private const val TOO_LARGE = 0xC0000904L

        /** SMB 2 and 3 only. */
        val dialects = setOf(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0, SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2)

        val config: SmbConfig by lazy {
            SmbConfig.builder().withDialects(dialects).withSocketFactory(Knocking)
                .withTimeout(ANSWER, TimeUnit.SECONDS)
                // Remembered folders would hide what another computer does there.
                .withDirectoryLeasingEnabled(false)
                .build()
        }

        private val sealed: SmbConfig by lazy { SmbConfig.builder(config).withEncryptData(true).build() }

        fun away(cause: Throwable) = ServerTrouble(Trouble.Away, "It doesn't answer", cause)

        /** Whether the line is gone, rather than the question refused. */
        fun isCut(error: Throwable): Boolean {
            val causes = generateSequence(error) { it.cause }.take(8).toList()
            causes.firstNotNullOfOrNull { it as? SMBApiException }?.let { return it.status in CUT }
            return causes.any { it is TransportException || it is SocketException || it is TimeoutException }
        }

        /** What happened, in the words Java uses for the phone's own files. */
        fun named(error: Exception, path: ServerPath?): Exception {
            if (error is IOException) return error
            val said = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<SMBApiException>().firstOrNull() ?: return IOException(error)
            val name = path?.toString()
            return when (said.status) {
                NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_BAD_NETWORK_NAME,
                NtStatus.STATUS_BAD_NETWORK_PATH, NtStatus.STATUS_NOT_FOUND, NtStatus.STATUS_DELETE_PENDING, NtStatus.STATUS_FILE_DELETED,
                -> NoSuchFileException(name)
                NtStatus.STATUS_NOT_A_DIRECTORY -> NotDirectoryException(name)
                NtStatus.STATUS_OBJECT_NAME_COLLISION -> FileAlreadyExistsException(name)
                NtStatus.STATUS_DIRECTORY_NOT_EMPTY -> DirectoryNotEmptyException(name)
                NtStatus.STATUS_ACCESS_DENIED, NtStatus.STATUS_CANNOT_DELETE -> AccessDeniedException(name)
                NtStatus.STATUS_OBJECT_NAME_INVALID -> NameRefused(name.orEmpty())
                NtStatus.STATUS_DISK_FULL -> IOException("No space left on the server", error)
                else -> when (said.statusCode) {
                    WRITE_PROTECTED -> IOException("Read-only file system: $name", error)
                    OVER_QUOTA -> IOException("No space left on the server", error)
                    TOO_LARGE -> IOException("File too large: $name", error)
                    else -> IOException(said.message, error)
                }
            }
        }
    }
}

private class SealWanted : IOException("Encryption wanted")

/** Nobody came to the door. */
private class NoAnswer(cause: Throwable) : IOException("No answer", cause)

/** Sockets that don't wait more than three seconds, finding the address included. */
private object Knocking : SocketFactory() {
    override fun createSocket(host: String, port: Int): Socket {
        val start = System.nanoTime()
        val address = try {
            // Android looks a name up for as long as it likes.
            CompletableFuture.supplyAsync({ InetAddress.getByName(host) }) { Thread(it, "server-name").apply { isDaemon = true }.start() }
                .get(ServerLink.PATIENCE.toLong(), TimeUnit.MILLISECONDS)
        } catch (error: ExecutionException) {
            throw NoAnswer(error.cause ?: error)
        } catch (error: TimeoutException) {
            throw NoAnswer(error)
        }
        val left = ServerLink.PATIENCE - ((System.nanoTime() - start) / 1_000_000).toInt()
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.connect(InetSocketAddress(address, port), left.coerceAtLeast(1))
        } catch (error: IOException) {
            runCatching { socket.close() }
            throw NoAnswer(error)
        }
        return socket
    }

    override fun createSocket(host: String, port: Int, from: InetAddress?, fromPort: Int) = createSocket(host, port)
    override fun createSocket(host: InetAddress, port: Int) = createSocket(checkNotNull(host.hostAddress), port)
    override fun createSocket(host: InetAddress, port: Int, from: InetAddress?, fromPort: Int) = createSocket(host, port)
}

/** Whether anything answers there, within three seconds. Nothing is said to it. */
fun answers(address: String, port: Int): Boolean = try {
    Knocking.createSocket(address, port).close()
    true
} catch (_: IOException) {
    false
}
