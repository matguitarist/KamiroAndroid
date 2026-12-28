package io.github.matguitarist.kamiro.files

import io.github.matguitarist.kamiro.server.NameRefused
import io.github.matguitarist.kamiro.server.ServerTrouble
import io.github.matguitarist.kamiro.server.isOnServer
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryIteratorException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.text.Normalizer
import java.util.UUID

/** The person stopped the transfer. */
class Stopped : IOException("Stopped")

/** The file changed while it was copied, so the copy can't be trusted. */
class ChangedMeanwhile(path: Path) : IOException("Changed while it was copied: $path")

/** Why something couldn't be done with an item, for a message in the person's words. */
enum class Reason { Gone, Taken, Inside, Refused, Full, Changed, Damaged, Password, Outside, Link, ReadOnly, TooBig, Unplugged, Away, Letters, Other }

data class Failure(val name: String, val reason: Reason)

fun reasonOf(error: Throwable): Reason = when (error) {
    is NoSuchFileException -> Reason.Gone
    is FileAlreadyExistsException -> Reason.Taken
    is AccessDeniedException -> Reason.Refused
    is ChangedMeanwhile -> Reason.Changed
    is ZipDamaged -> Reason.Damaged
    is ZipPassword -> Reason.Password
    is ZipOutside -> Reason.Outside
    is LinkInZip -> Reason.Link
    is NameRefused -> Reason.Letters
    // Whatever keeps Kamiro out, its folder says which.
    is ServerTrouble -> Reason.Away
    is DirectoryIteratorException -> reasonOf(error.cause ?: IOException())
    else -> {
        val text = error.message.orEmpty()
        when {
            "ENOSPC" in text || "No space left" in text -> Reason.Full
            "EROFS" in text || "Read-only file system" in text -> Reason.ReadOnly
            // FAT32, as many USB drives are, stops at 4 GB.
            "EFBIG" in text || "File too large" in text -> Reason.TooBig
            "EACCES" in text || "EPERM" in text || "not permitted" in text || "ermission denied" in text -> Reason.Refused
            error is FileNotFoundException -> Reason.Gone
            else -> Reason.Other
        }
    }
}

/** The few things Kamiro does to files. Nothing here ever writes over an item. Open, so tests can make it fail. */
open class Disk {
    open fun exists(path: Path): Boolean {
        if (!path.isOnServer) return Files.exists(path, NOFOLLOW_LINKS)
        // Java would say no for a server that doesn't answer, and an original would count as moved.
        return try {
            Files.readAttributes(path, BasicFileAttributes::class.java)
            true
        } catch (_: NoSuchFileException) {
            false
        }
    }

    fun isFolder(path: Path): Boolean = Files.isDirectory(path, NOFOLLOW_LINKS)

    /** The same item on disk, whatever way its path is written: the phone's storage ignores case. */
    fun isSame(a: Path, b: Path): Boolean = a == b || a.isOnServer == b.isOnServer && try {
        Files.isSameFile(a, b)
    } catch (_: IOException) {
        false
    }

    /** Whether [item] is [folder] or is somewhere in it. */
    fun holds(folder: Path, item: Path): Boolean {
        var at: Path? = item
        while (at != null) {
            if (isSame(at, folder)) return true
            at = at.parent
        }
        return false
    }

    /** Whether an item can go from one to the other by changing its name only. */
    open fun sameStorage(item: Path, folder: Path): Boolean = try {
        if (item.isOnServer || folder.isOnServer) item.isOnServer && folder.isOnServer && Files.getFileStore(item) == Files.getFileStore(folder)
        else Files.getAttribute(item, "unix:dev", NOFOLLOW_LINKS) == Files.getAttribute(folder, "unix:dev")
    } catch (_: IOException) {
        false
    }

    /** A new file to write in. Refuses when something is already there. */
    open fun output(path: Path): OutputStream = Files.newOutputStream(path, CREATE_NEW, WRITE)

    open fun free(folder: Path): Long = if (folder.isOnServer) Files.getFileStore(folder).usableSpace else folder.toFile().usableSpace

    fun list(folder: Path): List<Path> =
        Files.newDirectoryStream(folder).use { it.toList() }.sortedBy { it.fileName.toString() }

    /** Gives [from] the path [to], on the same storage. Refuses when something is already there. */
    fun rename(from: Path, to: Path) {
        if (from == to) return
        if (!onlySpelling(from, to)) {
            if (exists(to)) throw FileAlreadyExistsException(to.toString())
            return move(from, to)
        }
        // "photo" to "Photo": for the storage it's the same name, and it would do nothing. So it goes through another one.
        val between = from.resolveSibling(hiddenName())
        move(from, between)
        try {
            // Still there: it was another item after all. Android may go on saying the old name exists for a second,
            // so the folder's own list answers.
            if (list(to.parent).any { it.fileName == to.fileName }) throw FileAlreadyExistsException(to.toString())
            move(between, to)
        } catch (error: IOException) {
            move(between, from)
            throw error
        }
    }

    private fun onlySpelling(a: Path, b: Path): Boolean {
        fun plain(path: Path) = Normalizer.normalize(path.fileName.toString(), Normalizer.Form.NFC)
        return a.parent == b.parent && plain(a).equals(plain(b), ignoreCase = true)
    }

    protected open fun move(from: Path, to: Path) {
        Files.move(from, to, ATOMIC_MOVE)
    }

    /** Bytes in the files of [item]. */
    fun measure(item: Path, stopped: () -> Boolean): Long {
        var bytes = 0L
        Files.walkFileTree(item, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, facts: BasicFileAttributes): FileVisitResult {
                if (stopped()) throw Stopped()
                if (facts.isRegularFile) bytes += facts.size()
                return FileVisitResult.CONTINUE
            }

            // What can't be read is said when it's copied.
            override fun visitFileFailed(file: Path, error: IOException) = FileVisitResult.CONTINUE
        })
        return bytes
    }

    /**
     * Copies [item] and all it holds to [to], which must be a new path. [lasting] waits until each file is really on
     * the disk: for when the original goes away next.
     */
    fun copyTree(item: Path, to: Path, lasting: Boolean, stopped: () -> Boolean, copied: (Long) -> Unit) {
        if (stopped()) throw Stopped()
        val facts = Files.readAttributes(item, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        when {
            facts.isDirectory -> {
                Files.createDirectory(to)
                for (child in list(item)) copyTree(child, to.resolve(child.fileName.toString()), lasting, stopped, copied)
                keepDate(to, facts)
            }
            facts.isRegularFile -> copyFile(item, to, facts, lasting, stopped, copied)
            else -> Files.copy(item, to, NOFOLLOW_LINKS)
        }
    }

    protected open fun copyFile(
        item: Path, to: Path, before: BasicFileAttributes, lasting: Boolean, stopped: () -> Boolean, copied: (Long) -> Unit,
    ) {
        if (item.isOnServer || to.isOnServer) copyFar(item, to, lasting, stopped, copied)
        else FileChannel.open(item, READ).use { input ->
            FileChannel.open(to, CREATE_NEW, WRITE).use { output ->
                var at = 0L
                while (true) {
                    if (stopped()) throw Stopped()
                    val moved = input.transferTo(at, PIECE, output)
                    if (moved <= 0) break
                    at += moved
                    copied(moved)
                }
                if (lasting) output.force(true)
            }
        }
        val after = Files.readAttributes(item, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (after.size() != before.size() || after.lastModifiedTime() != before.lastModifiedTime() || Files.size(to) != after.size()) {
            throw ChangedMeanwhile(item)
        }
        keepDate(to, before)
    }

    /** From or to a server: Android can't pass the bytes along by itself. Once closed, a server has written them down. */
    private fun copyFar(item: Path, to: Path, lasting: Boolean, stopped: () -> Boolean, copied: (Long) -> Unit) {
        val bytes = ByteArray(FAR)
        Files.newInputStream(item).use { input ->
            output(to).use { output ->
                while (true) {
                    if (stopped()) throw Stopped()
                    val count = input.read(bytes)
                    if (count < 0) break
                    output.write(bytes, 0, count)
                    copied(count.toLong())
                }
            }
        }
        if (lasting && !to.isOnServer) FileChannel.open(to, WRITE).use { it.force(true) }
    }

    private fun keepDate(path: Path, facts: BasicFileAttributes) {
        try {
            Files.setLastModifiedTime(path, facts.lastModifiedTime())
        } catch (_: IOException) {
            // Some storages don't keep dates: the copy is good without it.
        }
    }

    /** Deletes [item] and all it holds, for good. Never follows a link out of it. */
    open fun deleteTree(item: Path) {
        // The server keeps the share, but would let everything in it go.
        if (item.isOnServer && item.nameCount < 2) throw AccessDeniedException(item.toString())
        Files.walkFileTree(item, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, facts: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(folder: Path, error: IOException?): FileVisitResult {
                if (error != null) throw error
                Files.delete(folder)
                return FileVisitResult.CONTINUE
            }
        })
    }

    /** Deletes the folder only if nothing is left in it. */
    fun deleteIfEmpty(folder: Path): Boolean = try {
        Files.delete(folder)
        true
    } catch (_: DirectoryNotEmptyException) {
        false
    }

    /**
     * Brings a whole copy of [item] to [to]: under a hidden name first, given its real one once it's all there. With
     * [thenDelete], the original goes last. [part] hears about the hidden name before anything is written, and
     * [beforeNaming] runs when the copy is whole. Whatever goes wrong before that, nothing half-made stays.
     */
    fun copyWhole(
        item: Path, to: Path, lasting: Boolean, stopped: () -> Boolean = { false }, part: (Path) -> Unit = {},
        copied: (Long) -> Unit = {}, beforeNaming: () -> Unit = {},
    ) {
        val hidden = to.resolveSibling(hiddenName())
        part(hidden)
        try {
            copyTree(item, hidden, lasting, stopped, copied)
            beforeNaming()
            rename(hidden, to)
        } catch (error: Exception) {
            runCatching { if (exists(hidden)) deleteTree(hidden) }
            throw error
        }
    }

    companion object {
        private const val PIECE = 4L shl 20
        private const val FAR = 1 shl 20
        private const val HIDDEN = ".Kamiro-copy-"

        fun hiddenName(): String = HIDDEN + UUID.randomUUID()

        /** Whether it's the hidden name of a copy that isn't finished. */
        fun isHiddenCopy(path: Path): Boolean = path.fileName?.toString()?.startsWith(HIDDEN) == true
    }
}
