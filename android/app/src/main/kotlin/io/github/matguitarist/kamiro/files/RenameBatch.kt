package io.github.matguitarist.kamiro.files

import io.github.matguitarist.kamiro.server.pathOf
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.RenameRules
import java.io.IOException
import java.nio.file.Path
import java.text.Normalizer

/** An item and the name the rules give it, with why it can't have it. */
data class RenameLine(val item: FileItem, val new: String, val problem: NameProblem?) {
    val isChanged: Boolean get() = new != item.name
}

/**
 * The items of one batch rename, in the order they're numbered, and the names already in their folders, read once: a
 * preview for each letter typed never touches the storage.
 */
class RenameBatch(val items: List<FileItem>, disk: Disk = Disk()) {
    private val folders = items.map { it.path.substringBeforeLast('/') }

    /** The names in each folder that aren't in the batch. A folder that can't be read is checked when renaming. */
    private val others: Map<String, Set<String>> = items.groupBy { it.path.substringBeforeLast('/') }.mapValues { (folder, own) ->
        val all = runCatching { disk.list(pathOf(folder)) }.getOrDefault(emptyList())
        all.mapTo(HashSet()) { key(it.fileName.toString()) }.apply { own.forEach { remove(key(it.name)) } }
    }

    fun preview(rules: RenameRules): List<RenameLine> {
        val names = items.mapIndexed { at, item -> rules.nameOf(item, at) }
        val uses = names.indices.groupingBy { folders[it] to key(names[it]) }.eachCount()
        return items.mapIndexed { at, item ->
            val name = names[at]
            val problem = if (name == item.name) null else NameCheck.wrong(name) ?: NameProblem.Taken.takeIf {
                uses.getValue(folders[at] to key(name)) > 1 || key(name) in others[folders[at]].orEmpty()
            }
            RenameLine(item, name, problem)
        }
    }

    companion object {
        /** The phone's storage takes "A" and "a" as the same name. */
        private fun key(name: String) = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase()

        private class Job(val from: Path, val to: Path)

        /**
         * Renames on the storage. The changes hold every step in order, so undoing them backwards gives the old names
         * back. Nothing is ever replaced: an item whose new name is taken after all keeps its own.
         */
        fun rename(lines: List<RenameLine>, disk: Disk, each: (Int) -> Unit = {}): Pair<List<Change.Moved>, List<Failure>> {
            val changes = mutableListOf<Change.Moved>()
            val failures = mutableListOf<Failure>()
            var done = 0
            fun move(from: Path, to: Path, name: String): Boolean = try {
                disk.rename(from, to)
                changes += Change.Moved(from, to)
                true
            } catch (error: IOException) {
                failures += Failure(name, reasonOf(error))
                false
            }
            fun move(job: Job) {
                move(job.from, job.to, job.from.fileName.toString())
                each(++done)
            }
            fun key(path: Path) = key(path.toString())

            // What's inside a folder first: its path changes when the folder is renamed.
            val jobs = lines.filter { it.isChanged && it.problem == null }
                .map { line -> pathOf(line.item.path).let { Job(it, it.resolveSibling(line.new)) } }.sortedByDescending { it.from.nameCount }
            val waiting = jobs.associateByTo(HashMap()) { key(it.from) }
            for (job in jobs) {
                if (key(job.from) !in waiting) continue
                // "1" to "2" waits for "2" to "3": follow who holds each new name, then start from the end.
                val chain = mutableListOf<Job>()
                var next: Job? = job
                while (next != null) {
                    chain += next
                    waiting.remove(key(next.from))
                    next = waiting[key(next.to)]
                }
                if (chain.size == 1 || key(chain.last().to) != key(job.from)) {
                    chain.asReversed().forEach(::move)
                    continue
                }
                // The last one wants the first one's name, as when two swap: the first steps aside meanwhile.
                val name = job.from.fileName.toString()
                val aside = job.from.resolveSibling(Disk.hiddenName())
                val stepped = move(job.from, aside, name)
                chain.drop(1).asReversed().forEach(::move)
                if (stepped && !move(aside, job.to, name)) {
                    move(aside, job.from.resolveSibling(Naming.free(name, disk.isFolder(aside)) { disk.exists(job.from.resolveSibling(it)) }), name)
                }
                each(++done)
            }
            return changes to failures
        }
    }
}
