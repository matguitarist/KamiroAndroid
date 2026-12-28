package io.github.matguitarist.kamiro.files

import io.github.matguitarist.kamiro.server.pathOf
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.nio.file.Path

enum class Way { Copy, Move }

/** An item to copy or move. */
data class Load(val path: String, val way: Way)

/** An item whose name is taken where it goes. [bothFolders]: replacing means bringing them together. */
data class Conflict(val source: Path, val existing: Path, val bothFolders: Boolean, val more: Boolean)

enum class Choice { Replace, KeepBoth, Skip, Stop }

data class Answer(val choice: Choice, val forAll: Boolean = false)

data class Progress(
    val items: Int = 0, val itemsDone: Int = 0, val bytes: Long = 0, val bytesDone: Long = 0, val name: String = "",
) {
    /** From 0 to 1: by bytes, or by items when only names change. Null for a single item that's only renamed. */
    val part: Float?
        get() = when {
            bytes > 0 -> (bytesDone.toFloat() / bytes).coerceIn(0f, 1f)
            items > 1 -> itemsDone.toFloat() / items
            else -> null
        }

    /** Seconds left at the pace so far, or null while it's too early to say. */
    fun secondsLeft(elapsedMillis: Long): Long? =
        if (elapsedMillis < 2_000 || bytesDone <= 0 || bytes <= 0) null else (bytes - bytesDone).coerceAtLeast(0) * elapsedMillis / bytesDone / 1_000
}

data class Outcome(
    val changes: List<Change> = emptyList(),
    /** Where the items are now. */
    val placed: List<Path> = emptyList(),
    val failures: List<Failure> = emptyList(),
    val stopped: Boolean = false,
    /** Bytes missing, when there wasn't enough room to start: nothing was touched. */
    val missing: Long = 0,
    /** Unfinished copies that may still be on a drive that was pulled out: to remove when it's back. */
    val leftovers: List<Path> = emptyList(),
)

/**
 * Copies and moves items into a folder. A move on the same storage is a change of name; anything else is copied under a
 * hidden name and named once whole, and the original of a move goes last. Nothing is ever written over: Replace sends
 * the old item to the trash first. [journal] remembers what's left, in case Android stops Kamiro midway.
 */
class Transfer(
    private val disk: Disk,
    private val trash: Bin,
    private val copyWord: String = "copy",
    private val journal: Journal? = null,
    private val stopped: () -> Boolean = { false },
    private val ask: suspend (Conflict) -> Answer = { Answer(Choice.KeepBoth) },
    private val progress: (Progress) -> Unit = {},
) {
    private val changes = mutableListOf<Change>()
    private val failures = mutableListOf<Failure>()
    private val leftovers = mutableListOf<Path>()
    private var state = Progress()
    private var standing: Choice? = null

    suspend fun run(loads: List<Load>, into: Path): Outcome {
        val name = into.fileName?.toString() ?: "/"
        try {
            if (!disk.exists(into) || !disk.isFolder(into)) return Outcome(failures = listOf(Failure(name, Reason.Gone)))
        } catch (error: IOException) {
            return Outcome(failures = listOf(Failure(name, reasonOf(error))))
        }
        val placed = mutableListOf<Path>()
        var halted = false
        try {
            state = state.copy(items = loads.size)
            progress(state)
            val sizes = loads.map { load ->
                val path = pathOf(load.path)
                if (disk.exists(path) && isCopied(path, load.way, into)) disk.measure(path, stopped) else 0L
            }
            val needed = sizes.sum()
            val free = disk.free(into)
            if (needed > free) return Outcome(missing = needed - free)
            state = state.copy(bytes = needed)
            journal?.start(loads, into)
            for ((at, load) in loads.withIndex()) {
                if (stopped()) throw Stopped()
                val before = state.bytesDone
                place(pathOf(load.path), load.way, into, more = at < loads.lastIndex)?.let { placed.add(it) }
                journal?.done(at)
                state = state.copy(itemsDone = at + 1, bytesDone = before + sizes[at])
                progress(state)
            }
        } catch (_: Stopped) {
            halted = true
        } catch (error: IOException) {
            // Before the first item: a server that doesn't answer.
            failures += Failure(loads.first().path.substringAfterLast('/'), reasonOf(error))
        } finally {
            journal?.end()
        }
        return Outcome(changes, placed, failures, halted, leftovers = leftovers)
    }

    private fun isCopied(item: Path, way: Way, into: Path) = way == Way.Copy || !disk.sameStorage(item, into)

    /** Puts one item in [folder] and says where it is now, or null when it stays out. Only Stop goes past it. */
    private suspend fun place(source: Path, way: Way, folder: Path, more: Boolean): Path? {
        val name = source.fileName.toString()
        state = state.copy(name = name)
        progress(state)
        val before = state.bytesDone
        return try {
            put(source, name, way, folder, more)
        } catch (error: Stopped) {
            throw error
        } catch (error: Exception) {
            if (error !is IOException && error !is java.nio.file.DirectoryIteratorException) throw error
            state = state.copy(bytesDone = before)
            val reason = reasonOf(error)
            failures += Failure(name, reason)
            // No item after this one would fit either.
            if (reason == Reason.Full) throw Stopped()
            null
        }
    }

    private suspend fun put(source: Path, name: String, way: Way, folder: Path, more: Boolean): Path? {
        if (!disk.exists(source)) throw NoSuchFileException(name)
        val isFolder = disk.isFolder(source)
        if (isFolder && disk.holds(source, folder)) return refuse(name)
        fun taken(name: String) = disk.exists(folder.resolve(name))

        var target = folder.resolve(name)
        var replacing = false
        if (disk.isSame(source.parent, folder)) {
            // Where it already is: a move has nothing to do, a copy gets its own name.
            if (way == Way.Move) return source
            target = folder.resolve(Naming.copy(name, isFolder, copyWord, ::taken))
        } else if (disk.exists(target)) {
            val both = isFolder && disk.isFolder(target)
            when (choose(Conflict(source, target, both, more))) {
                Choice.Skip -> return null
                Choice.Stop -> throw Stopped()
                Choice.KeepBoth -> target = folder.resolve(Naming.numbered(name, isFolder, ::taken))
                Choice.Replace -> {
                    // Replacing itself, or a folder it's in, would take the item away too.
                    if (disk.holds(target, source)) return refuse(name)
                    if (both) return merge(source, target, way, more)
                    replacing = true
                }
            }
        }

        // Made only once the new item is ready to take the name.
        var aside: Trashed? = null
        var hidden: Path? = null
        fun makeWay() {
            if (replacing) aside = trash.put(target)
        }
        try {
            if (way == Way.Move && disk.sameStorage(source, folder)) {
                makeWay()
                disk.rename(source, target)
            } else {
                disk.copyWhole(
                    source, target, lasting = way == Way.Move, stopped,
                    part = { hidden = it; journal?.part(it) },
                    copied = { bytes ->
                        state = state.copy(bytesDone = state.bytesDone + bytes)
                        progress(state)
                    },
                    beforeNaming = ::makeWay,
                )
            }
        } catch (error: Exception) {
            // A drive that's leaving may still answer for a moment: only its return tells whether the copy is gone.
            if (error !is Stopped) hidden?.let { leftovers.add(it) }
            // Nothing took its name: the item that was there goes back.
            aside?.let { old ->
                try {
                    trash.putBack(old)
                } catch (_: IOException) {
                    changes += Change.ToTrash(old)
                }
            }
            throw error
        }
        aside?.let { old ->
            try {
                if (trash.settle(old)) changes += Change.ToTrash(old)
            } catch (error: IOException) {
                failures += Failure(name, reasonOf(error))
            }
        }
        if (way == Way.Copy) {
            changes += Change.Made(target)
        } else if (isGone(source)) {
            changes += Change.Moved(source, target)
        } else {
            // The copy is whole and on the disk: now the original can go.
            try {
                disk.deleteTree(source)
                changes += Change.Moved(source, target)
            } catch (error: IOException) {
                // Some of it may be gone, so the copy stays, and undoing puts neither in danger.
                failures += Failure(name, reasonOf(error))
            }
        }
        return target
    }

    /** A server that stopped answering hasn't let go of the original. */
    private fun isGone(source: Path): Boolean = try {
        !disk.exists(source)
    } catch (_: IOException) {
        false
    }

    /** Brings what's in [source] into [target], one item at a time: a name taken inside asks again. */
    private suspend fun merge(source: Path, target: Path, way: Way, more: Boolean): Path {
        val children = disk.list(source)
        for ((at, child) in children.withIndex()) {
            if (stopped()) throw Stopped()
            place(child, way, target, more || at < children.lastIndex)
        }
        // What was skipped keeps its folder.
        if (way == Way.Move && disk.deleteIfEmpty(source)) changes += Change.FolderGone(source)
        return target
    }

    private suspend fun choose(conflict: Conflict): Choice {
        standing?.let { return it }
        val answer = ask(conflict)
        if (answer.forAll) standing = answer.choice
        return answer.choice
    }

    private fun refuse(name: String): Path? {
        failures += Failure(name, Reason.Inside)
        return null
    }
}
