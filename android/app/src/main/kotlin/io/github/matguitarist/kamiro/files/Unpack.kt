package io.github.matguitarist.kamiro.files

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime

/**
 * Takes items out of a zip. Everything is written in a hidden folder first, and gets its name once it's whole: a stopped
 * or failed one leaves nothing. Nothing is replaced either: a taken name gives "name 2".
 */
class Unpack(
    private val disk: Disk,
    private val journal: Journal? = null,
    private val stopped: () -> Boolean = { false },
    private val progress: (Progress) -> Unit = {},
) {
    private val failures = mutableListOf<Failure>()
    private var state = Progress()
    private var written = 0

    /** [only] some of its items, by their paths and all from one of its folders, or the whole zip when it's empty. */
    fun run(book: ZipBook, only: List<String>, into: Path, password: String?): Outcome {
        val name = book.file.fileName.toString()
        fun failed(error: IOException) = Outcome(failures = listOf(Failure(name, reasonOf(error))))
        if (!disk.isFolder(into)) return Outcome(failures = listOf(Failure(into.fileName?.toString() ?: "/", Reason.Gone)))
        if (only.isEmpty() && book.goesOutside) return failed(ZipOutside())
        val items = if (only.isEmpty()) book.items else only.flatMap(book::under)
        val needed = book.weigh(items)
        val free = disk.free(into)
        if (needed > free) return Outcome(missing = needed - free)

        val tops = if (only.isEmpty()) book.list("").map { it.path } else only
        // Several items at the top of a zip go in a folder named after it.
        val together = only.isEmpty() && tops.size != 1
        val base = only.firstOrNull()?.substringBeforeLast('/', "").orEmpty()
        val hidden = into.resolve(Disk.hiddenName())
        val changes = mutableListOf<Change>()
        val placed = mutableListOf<Path>()
        fun name(from: Path, wanted: String, isFolder: Boolean) {
            val to = into.resolve(Naming.free(wanted, isFolder) { disk.exists(into.resolve(it)) })
            disk.rename(from, to)
            changes += Change.Made(to)
            placed.add(to)
        }
        state = Progress(items = 1, bytes = needed)
        progress(state)
        try {
            journal?.start(listOf(Load(book.file.toString(), Way.Copy)), into)
            journal?.part(hidden)
            Files.createDirectory(hidden)
            val dates = mutableListOf<Pair<Path, Long>>()
            // Folders before what's in them.
            for (item in items.sortedBy { if (it.isFolder) it.path.count { letter -> letter == '/' } else Int.MAX_VALUE }) {
                if (stopped()) throw Stopped()
                write(book, item, hidden, item.path.removePrefix(base).trimStart('/'), password)?.let { if (item.isFolder) dates += it to item.modified }
            }
            // A folder's date changes as it fills: the deepest get theirs back first.
            dates.asReversed().forEach { (path, time) -> date(path, time) }
            // When no file could be read, empty folders aren't worth having.
            if (failures.isNotEmpty() && written == 0) Unit
            else if (together) name(hidden, Naming.split(name, false).first, true)
            else for (top in tops) hidden.resolve(top.substringAfterLast('/')).let { if (disk.exists(it)) name(it, it.fileName.toString(), disk.isFolder(it)) }
        } catch (_: Stopped) {
            return Outcome(changes, placed, failures, stopped = true)
        } catch (error: IOException) {
            failures += Failure(name, reasonOf(error))
        } finally {
            if (disk.exists(hidden)) runCatching { disk.deleteTree(hidden) }
            journal?.end()
        }
        return Outcome(changes, placed, failures)
    }

    /** Returns where it is now, or null when it couldn't be written. Only Stop and a full storage go past it. */
    private fun write(book: ZipBook, item: ZipItem, folder: Path, path: String, password: String?): Path? {
        val before = state.bytesDone
        state = state.copy(name = item.name)
        progress(state)
        var to = folder.resolve(path)
        try {
            if (item.isLink) throw LinkInZip()
            if (item.isFolder) {
                Files.createDirectories(to)
                return to
            }
            Files.createDirectories(to.parent)
            // "a" and "A" are the same name for the phone's storage.
            if (disk.exists(to)) to = to.resolveSibling(Naming.free(item.name, false) { disk.exists(to.resolveSibling(it)) })
            extract(book, item, to, password)
            state = state.copy(bytesDone = before + item.size)
            written++
            return to
        } catch (error: Stopped) {
            throw error
        } catch (error: IOException) {
            state = state.copy(bytesDone = before)
            if (reasonOf(error) == Reason.Full) throw error
            failures += Failure(item.name, reasonOf(error))
            return null
        }
    }

    private fun extract(book: ZipBook, item: ZipItem, to: Path, password: String?) {
        try {
            disk.output(to).use { output ->
                book.read(item, password) { bytes, count ->
                    if (stopped()) throw Stopped()
                    output.write(bytes, 0, count)
                    state = state.copy(bytesDone = state.bytesDone + count)
                    progress(state)
                }
            }
        } catch (error: IOException) {
            runCatching { Files.deleteIfExists(to) }
            throw error
        }
        date(to, item.modified)
    }

    private fun date(path: Path, time: Long) {
        // Some storages don't keep dates.
        if (time > 0) runCatching { Files.setLastModifiedTime(path, FileTime.fromMillis(time)) }
    }
}

/** The phone's shared storage has no links. */
class LinkInZip : IOException("A link")
