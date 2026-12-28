package io.github.matguitarist.kamiro.model

/** The folders on Home, in the person's order. */
object Pins {
    fun toggling(pins: List<String>, path: String): List<String> = if (path in pins) pins - path else pins + path

    /** The one at [from] goes to [to], the others make room. */
    fun moving(pins: List<String>, from: Int, to: Int): List<String> =
        if (from !in pins.indices) pins else pins.toMutableList().apply { add(to.coerceIn(pins.indices), removeAt(from)) }
}

/** The folders things were last sent to, the latest first. */
object Destinations {
    const val SHOWN = 5
    /** A few more are kept: some are pinned, or gone. */
    private const val KEPT = 20

    fun adding(last: List<String>, path: String): List<String> = (listOf(path) + (last - path)).take(KEPT)

    /** Those that aren't pinned, which come first anyway, and are still there. */
    fun shown(last: List<String>, pins: List<String>, isThere: (String) -> Boolean): List<String> =
        last.asSequence().filter { it !in pins }.filter(isThere).take(SHOWN).toList()
}

/** [paths] once the item at [from] is at [to]: it and what's inside follow. */
fun followed(paths: List<String>, from: String, to: String): List<String> =
    paths.map { if (it == from || it.startsWith("$from/")) to + it.removePrefix(from) else it }.distinct()

/** Which of [places] the folder at [path] is in: the closest one. */
fun placeHolding(path: String, places: List<String>): String? =
    places.filter { path == it || path.startsWith("$it/") }.maxByOrNull(String::length)
