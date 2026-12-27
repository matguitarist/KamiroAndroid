package io.github.matguitarist.kamiro.files

import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/** A file another app hands over. [size] is null when that app doesn't say. */
class Incoming(val name: String, val size: Long?, val open: () -> InputStream)

/** Saves what other apps share: under a hidden name first, then its own, or "name 2" when that's taken. */
class Receive(
    private val disk: Disk,
    private val journal: Journal? = null,
    private val stopped: () -> Boolean = { false },
    private val progress: (Progress) -> Unit = {},
) {
    fun run(items: List<Incoming>, into: Path): Outcome {
        if (!disk.isFolder(into)) return Outcome(failures = listOf(Failure(into.fileName?.toString() ?: "/", Reason.Gone)))
        val needed = items.sumOf { it.size ?: 0 }
        val free = disk.free(into)
        if (needed > free) return Outcome(missing = needed - free)
        val changes = mutableListOf<Change>()
        val placed = mutableListOf<Path>()
        val failures = mutableListOf<Failure>()
        val leftovers = mutableListOf<Path>()
        var state = Progress(items = items.size, bytes = needed)
        try {
            journal?.start(emptyList(), into)
            for ((at, item) in items.withIndex()) {
                val name = Naming.safe(item.name)
                val before = state.bytesDone
                state = state.copy(name = name)
                progress(state)
                val hidden = into.resolve(Disk.hiddenName())
                try {
                    journal?.part(hidden)
                    try {
                        item.open().use { input ->
                            disk.output(hidden).use { output ->
                                val piece = ByteArray(PIECE)
                                while (true) {
                                    if (stopped()) throw Stopped()
                                    val count = input.read(piece)
                                    if (count < 0) break
                                    output.write(piece, 0, count)
                                    state = state.copy(bytesDone = state.bytesDone + count)
                                    progress(state)
                                }
                            }
                        }
                        val to = into.resolve(Naming.free(name, false) { disk.exists(into.resolve(it)) })
                        disk.rename(hidden, to)
                        changes += Change.Made(to)
                        placed.add(to)
                    } finally {
                        runCatching { Files.deleteIfExists(hidden) }
                    }
                } catch (error: Stopped) {
                    throw error
                } catch (error: IOException) {
                    val reason = reasonOf(error)
                    failures += Failure(name, reason)
                    leftovers.add(hidden)
                    if (reason == Reason.Full) break
                }
                state = state.copy(itemsDone = at + 1, bytesDone = before + (item.size ?: 0))
                progress(state)
            }
        } catch (_: Stopped) {
            return Outcome(changes, placed, failures, stopped = true, leftovers = leftovers)
        } finally {
            journal?.end()
        }
        return Outcome(changes, placed, failures, leftovers = leftovers)
    }

    private companion object {
        const val PIECE = 256 * 1024
    }
}
