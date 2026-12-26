package io.github.matguitarist.kamiro.model

import io.github.matguitarist.androidlib.shell.TextSearch

/** Names the way people order them: "2" before "10", and neither case nor accents count. */
object NameOrder {
    fun key(name: String): String =
        if (name.all { it.code < 128 }) name.lowercase() else TextSearch.normalize(name)

    /** Compares two [key]s. */
    fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i] in '0'..'9' && b[j] in '0'..'9') {
                val endA = numberEnd(a, i)
                val endB = numberEnd(b, j)
                val startA = skipZeros(a, i, endA)
                val startB = skipZeros(b, j, endB)
                val byLength = (endA - startA).compareTo(endB - startB)
                if (byLength != 0) return byLength
                for (k in 0 until endA - startA) {
                    val byDigit = a[startA + k].compareTo(b[startB + k])
                    if (byDigit != 0) return byDigit
                }
                i = endA
                j = endB
            } else {
                val byLetter = a[i].compareTo(b[j])
                if (byLetter != 0) return byLetter
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private fun numberEnd(text: String, from: Int): Int {
        var end = from
        while (end < text.length && text[end] in '0'..'9') end++
        return end
    }

    private fun skipZeros(text: String, from: Int, end: Int): Int {
        var start = from
        while (start < end - 1 && text[start] == '0') start++
        return start
    }
}
