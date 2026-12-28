package io.github.matguitarist.kamiro.data

import io.github.matguitarist.kamiro.server.pathOf
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** What's in a folder and in those inside it. [partial] when Android keeps some of it closed to apps. */
data class FolderSize(val bytes: Long, val files: Int, val folders: Int, val partial: Boolean)

/**
 * Measures folders, and remembers. A folder is measured again when someone comes back to it, but only after ten times
 * what the last measure took: one that never stops changing doesn't keep the phone busy.
 */
class FolderSizes(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private class Known(val size: FolderSize, val at: Long, val took: Long)
    private val known = ConcurrentHashMap<String, Known>()

    /** The last measure; null before the first. */
    fun of(path: String): FolderSize? = known[path]?.size

    /** Null when the folder can't be read. Links count for nothing, and aren't followed. Stops when it's cancelled. */
    suspend fun measure(path: String): FolderSize? = withContext(Dispatchers.IO) {
        val start = now()
        known[path]?.let { if (start - it.at < REST * it.took) return@withContext it.size }
        val size = walk(pathOf(path)) ?: return@withContext null
        known[path] = Known(size, now(), now() - start)
        size
    }

    /** Something changed at these paths: what holds them is measured again at the next ask. */
    fun changed(paths: List<String>) {
        for (path in paths) {
            // Servers aren't measured, and "smb:" has nothing above it.
            if (!path.startsWith("/")) continue
            var at = path
            while (at.length > 1) {
                known.computeIfPresent(at) { _, old -> Known(old.size, Long.MIN_VALUE / 2, 0) }
                at = at.substringBeforeLast('/')
            }
        }
    }

    /** Goes through the folder once, and remembers each folder inside: looking into one of them next costs nothing. */
    private suspend fun walk(top: Path): FolderSize? {
        val work = currentCoroutineContext()
        class Sum(val since: Long) {
            var bytes = 0L
            var files = 0
            var folders = 0
            var partial = false
            fun size() = FolderSize(bytes, files, folders, partial)
        }
        val open = ArrayDeque<Sum>()
        var whole: FolderSize? = null
        Files.walkFileTree(top, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                open.addLast(Sum(now()))
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                work.ensureActive()
                val sum = open.lastOrNull() ?: return FileVisitResult.CONTINUE
                sum.files++
                if (attrs.isRegularFile) sum.bytes += attrs.size()
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                open.lastOrNull()?.partial = true
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                val done = open.removeLast()
                val holder = open.lastOrNull()
                if (holder == null) {
                    whole = done.size()
                } else {
                    known[dir.toString()] = Known(done.size(), now(), now() - done.since)
                    holder.bytes += done.bytes
                    holder.files += done.files
                    holder.folders += done.folders + 1
                    holder.partial = holder.partial || done.partial
                }
                return FileVisitResult.CONTINUE
            }
        })
        return whole
    }

    private companion object {
        const val REST = 10
    }
}
