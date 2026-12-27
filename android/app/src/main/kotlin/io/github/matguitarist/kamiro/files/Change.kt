package io.github.matguitarist.kamiro.files

import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path

/** One thing done on the storage, kept for Undo. */
sealed interface Change {
    data class Moved(val from: Path, val to: Path) : Change
    /** A copy or a new item. */
    data class Made(val path: Path) : Change
    data class ToTrash(val item: Trashed) : Change
    /** A folder that was left empty when what it held was moved into another. */
    data class FolderGone(val path: Path) : Change
}

/** Undoes changes, the last one first. Nothing is ever deleted: undoing a copy puts it in the trash. */
class Undo(private val disk: Disk, private val trash: Trash) {
    /** Goes on past an item that can't go back, which stays where it is. Returns those; [undone] hears of the others. */
    fun run(changes: List<Change>, undone: (Change) -> Unit = {}): List<Failure> {
        val failures = mutableListOf<Failure>()
        // Copies one after the other go to the trash together: it's much faster.
        val made = mutableListOf<Path>()
        fun trashMade() {
            trash.put(made.toList()) { path, result -> result.exceptionOrNull()?.let { failures += Failure(path.fileName.toString(), reasonOf(it)) } }
            made.clear()
        }
        for (change in changes.reversed()) {
            if (change is Change.Made) {
                // Already gone: nothing is left to undo.
                if (disk.exists(change.path)) made.add(change.path)
                continue
            }
            trashMade()
            try {
                undo(change)
                undone(change)
            } catch (error: IOException) {
                failures += Failure(nameOf(change), reasonOf(error))
            }
        }
        trashMade()
        runCatching { trash.tidy() }
        return failures
    }

    private fun undo(change: Change) {
        when (change) {
            is Change.Moved -> {
                Files.createDirectories(change.from.parent)
                if (disk.sameStorage(change.to, change.from.parent)) {
                    disk.rename(change.to, change.from)
                } else {
                    if (disk.exists(change.from)) throw FileAlreadyExistsException(change.from.toString())
                    disk.copyWhole(change.to, change.from, lasting = true)
                    disk.deleteTree(change.to)
                }
            }
            is Change.Made -> Unit
            is Change.ToTrash -> trash.putBack(change.item, tidy = false)
            is Change.FolderGone -> Files.createDirectories(change.path)
        }
    }

    private fun nameOf(change: Change): String = when (change) {
        is Change.Moved -> change.to
        is Change.Made -> change.path
        is Change.ToTrash -> change.item.path
        is Change.FolderGone -> change.path
    }.fileName.toString()
}
