package io.github.matguitarist.kamiro.model

import io.github.matguitarist.kamiro.files.Naming
import java.time.Instant
import java.time.ZoneId

/**
 * How several items are renamed at once: the same rules as Kamiro for Mac. They add up, in this order: a new name or
 * find and replace, the case, the text before and after, the date, the number. Text typed in a field keeps its own case,
 * and extensions never change.
 */
data class RenameRules(
    /** Replaces the whole name; empty keeps the current ones. */
    val name: String = "",
    val find: String = "",
    val replacement: String = "",
    val before: String = "",
    val after: String = "",
    val letters: Letters = Letters.Same,
    /** "2026-12-24" of the last change, before the name so that names sort by date. */
    val dated: Boolean = false,
    val number: Place = Place.None,
    val start: Int = 1,
    /** 3 makes "001". */
    val digits: Int = 1,
) {
    enum class Letters { Same, Lower, Upper, Title, Kebab, Snake }
    enum class Place { None, Before, After }

    /** One new name for several items needs a number to tell them apart: it comes with the name, and leaves with it. */
    fun naming(new: String): RenameRules = when {
        name.isEmpty() && new.isNotEmpty() && number == Place.None -> copy(name = new, number = Place.After)
        name.isNotEmpty() && new.isEmpty() && number == Place.After -> copy(name = new, number = Place.None)
        else -> copy(name = new)
    }

    /** The new name of the item at [index] in the list, or its current one when nothing changes it. Empty when nothing is left of it. */
    fun nameOf(item: FileItem, index: Int, zone: ZoneId = ZoneId.systemDefault()): String {
        val (stem, ext) = split(item.name, item.isFolder)
        val base = when {
            name.isNotEmpty() -> name
            find.isNotEmpty() -> stem.replace(find, replacement, ignoreCase = true)
            else -> stem
        }
        val parts = mutableListOf(before + cased(base) + after)
        if (dated) parts.add(0, Instant.ofEpochMilli(item.modified).atZone(zone).toLocalDate().toString())
        if (number != Place.None) {
            val text = (start.coerceIn(0, 999_999_999).toLong() + index).toString().padStart(digits, '0')
            parts.add(if (number == Place.Before) 0 else parts.size, text)
        }
        val between = when (letters) { Letters.Kebab -> "-"; Letters.Snake -> "_"; else -> " " }
        val whole = parts.filter { it.isNotEmpty() }.joinToString(between)
        if (whole == stem) return item.name
        // "report copy" without "copy" leaves a space before the extension.
        val new = whole.trim()
        return if (new.isEmpty() || ext.isEmpty()) new else "$new.$ext"
    }

    private fun cased(text: String): String = when (letters) {
        Letters.Same -> text
        Letters.Lower -> text.lowercase()
        Letters.Upper -> text.uppercase()
        Letters.Title -> buildString {
            for (letter in text) append(if (isNotEmpty() && last().isInWord()) letter.lowercaseChar() else letter.titlecaseChar())
        }
        Letters.Kebab -> words(text, "-")
        Letters.Snake -> words(text, "_")
    }

    private fun Char.isInWord() = isLetterOrDigit() || isMark() || this == '\'' || this == RIGHT_QUOTE

    /** An accent written apart from its letter, as Macs do. */
    private fun Char.isMark() = category == CharCategory.NON_SPACING_MARK

    private fun words(text: String, between: String): String =
        text.map { if (it.isLetterOrDigit() || it.isMark()) it else ' ' }.joinToString("").split(' ')
            .filter { it.isNotEmpty() }.joinToString(between).lowercase()

    /** "site.tar.gz" keeps ".tar.gz". */
    private fun split(name: String, isFolder: Boolean): Pair<String, String> {
        val (stem, ext) = Naming.split(name, isFolder)
        return if (ext.isEmpty() || stem.length <= 4 || !stem.endsWith(".tar", ignoreCase = true)) stem to ext
        else stem.dropLast(4) to stem.takeLast(3) + "." + ext
    }

    private companion object {
        const val RIGHT_QUOTE = '’'
    }
}
