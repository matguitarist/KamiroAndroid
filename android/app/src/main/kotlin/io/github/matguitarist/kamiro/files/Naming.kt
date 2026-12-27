package io.github.matguitarist.kamiro.files

import java.nio.file.Path

/** New names for copies, items kept beside another, and new items: the same rules as Kamiro for Mac. */
object Naming {
    const val LONGEST = 255

    /** "report.pdf" gives "report copy.pdf", then "report copy 2.pdf". [word] is "copy" in the person's language. */
    fun copy(name: String, isFolder: Boolean, word: String, taken: (String) -> Boolean): String =
        split(name, isFolder).let { (stem, ext) -> first(stem, " $word", ext, 1, taken) }

    /** "report.pdf" gives "report 2.pdf", then "report 3.pdf". */
    fun numbered(name: String, isFolder: Boolean, taken: (String) -> Boolean): String =
        split(name, isFolder).let { (stem, ext) -> first(stem, "", ext, 2, taken) }

    /** The name itself when it's free, else "name 2", "name 3"… */
    fun free(name: String, isFolder: Boolean, taken: (String) -> Boolean): String =
        split(name, isFolder).let { (stem, ext) -> first(stem, "", ext, 1, taken) }

    /** A name another app gives, made harmless: no folder in it, nothing invisible, and not hidden. */
    fun safe(name: String): String =
        name.substringAfterLast('/').filterNot(Char::isISOControl).trim().trimStart('.').trim().ifEmpty { "file" }

    /** The name and its extension, without the dot. Folders and ".hidden" have none. */
    fun split(name: String, isFolder: Boolean): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (isFolder || dot <= 0 || dot == name.lastIndex) name to "" else name.substring(0, dot) to name.substring(dot + 1)
    }

    private fun first(stem: String, suffix: String, ext: String, from: Int, taken: (String) -> Boolean): String {
        var number = from
        while (true) {
            val end = (if (number == 1) suffix else "$suffix $number") + if (ext.isEmpty()) "" else ".$ext"
            val name = shorten(stem, LONGEST - end.toByteArray().size) + end
            if (!taken(name)) return name
            number++
        }
    }

    /** At most [bytes] long, without cutting a character in two. */
    private fun shorten(stem: String, bytes: Int): String {
        var text = stem
        while (text.toByteArray().size > bytes) text = text.dropLast(if (text.length > 1 && text.last().isLowSurrogate()) 2 else 1)
        return text
    }
}

enum class NameProblem { Empty, Slash, Dots, TooLong, Taken }

object NameCheck {
    /** What's wrong with [typed] as a name in [folder], or null. [current] is the item being renamed. */
    fun problem(typed: String, folder: Path, current: Path? = null, disk: Disk = Disk()): NameProblem? {
        val name = typed.trim()
        val wrong = wrong(name)
        return when {
            wrong != null -> wrong
            name == current?.fileName?.toString() -> null
            else -> {
                val target = folder.resolve(name)
                // The same item under another spelling ("photo", "Photo") isn't a name that's taken.
                val itself = current != null && name.equals(current.fileName.toString(), ignoreCase = true)
                if (disk.exists(target) && !itself) NameProblem.Taken else null
            }
        }
    }

    /** What's wrong with [name] wherever it goes, or null. */
    fun wrong(name: String): NameProblem? = when {
        name.isEmpty() -> NameProblem.Empty
        '/' in name || name.any { it.code == 0 } -> NameProblem.Slash
        name == "." || name == ".." -> NameProblem.Dots
        name.toByteArray().size > Naming.LONGEST -> NameProblem.TooLong
        else -> null
    }

    /** The old and new extensions when a new name changes a file's kind, which asks first. */
    fun extensionChange(old: String, new: String, isFolder: Boolean): Pair<String, String>? {
        val before = Naming.split(old, isFolder).second
        val after = Naming.split(new.trim(), isFolder).second
        return if (before.equals(after, ignoreCase = true)) null else before to after
    }
}
