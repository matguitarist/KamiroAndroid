package io.github.matguitarist.kamiro.data

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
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
        val size = walk(Paths.get(path)) ?: return@withContext null
        known[path] = Known(size, now(), now() - start)
        size
    }

    private suspend fun walk(top: Path): FolderSize? {
        val work = currentCoroutineContext()
        var bytes = 0L
        var files = 0
        var folders = 0
        var partial = false
        var closed = false
        Files.walkFileTree(top, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir != top) folders++
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                work.ensureActive()
                files++
                if (attrs.isRegularFile) bytes += attrs.size()
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                if (file == top) closed = true
                partial = true
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
        })
        return if (closed) null else FolderSize(bytes, files, folders, partial)
    }

    private companion object {
        const val REST = 10
    }
}
