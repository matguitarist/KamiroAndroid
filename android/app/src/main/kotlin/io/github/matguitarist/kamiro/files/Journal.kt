package io.github.matguitarist.kamiro.files

import io.github.matguitarist.kamiro.server.isOnServer
import io.github.matguitarist.kamiro.server.pathOf
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Path

/** A transfer Android cut short: what's left of it, and the unfinished copy to clean up. */
data class Interrupted(val left: List<Load>, val into: Path, val part: Path?)

/** The transfer at work, written down line by line, so the next start knows if it was cut short. */
class Journal(private val file: File) {
    private var output: FileOutputStream? = null

    fun start(loads: List<Load>, into: Path) {
        end()
        file.parentFile?.mkdirs()
        output = FileOutputStream(file)
        write(buildString {
            line("into", into.toString())
            loads.forEach { line(it.way.name, it.path) }
        })
    }

    /** The hidden name the next copy is written under. */
    fun part(path: Path) = write(buildString { line("part", path.toString()) })

    /** The item at this place in the list is where it goes. */
    fun done(at: Int) = write(buildString { line("done", at.toString()) })

    /** The transfer came to its end, good or bad: there's nothing to say about it later. */
    fun end() {
        output?.let { runCatching { it.close() } }
        output = null
        file.delete()
    }

    /** A transfer that never came to its end, or null. */
    fun read(): Interrupted? {
        if (output != null || !file.exists()) return null
        val loads = mutableListOf<Load>()
        val done = mutableSetOf<Int>()
        var into: Path? = null
        var part: Path? = null
        for (line in file.readLines()) {
            val word = line.substringBefore(' ')
            val rest = plain(line.substringAfter(' ', ""))
            when (word) {
                "into" -> into = pathOf(rest)
                "part" -> part = pathOf(rest)
                "done" -> rest.toIntOrNull()?.let(done::add)
                else -> Way.entries.firstOrNull { it.name == word }?.let { loads += Load(rest, it) }
            }
        }
        return Interrupted(loads.filterIndexed { at, _ -> at !in done }, into ?: return null, part)
    }

    /** Removes the unfinished copy, and the journal with it. Only ever deletes something under a hidden copy's name. */
    fun clean(interrupted: Interrupted, disk: Disk) {
        val part = interrupted.part
        if (part != null && !part.isOnServer && Disk.isHiddenCopy(part) && disk.exists(part)) disk.deleteTree(part)
        file.delete()
    }

    private fun StringBuilder.line(word: String, text: String) {
        append(word).append(' ').append(text.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")).append('\n')
    }

    private fun plain(text: String): String = buildString {
        var at = 0
        while (at < text.length) {
            val letter = text[at++]
            if (letter != '\\' || at == text.length) { append(letter); continue }
            append(when (val next = text[at++]) { 'n' -> '\n'; 'r' -> '\r'; else -> next })
        }
    }

    private fun write(text: String) {
        try {
            output?.write(text.toByteArray())
        } catch (_: IOException) {
            // Without room for a note, the transfer still goes on.
        }
    }
}
