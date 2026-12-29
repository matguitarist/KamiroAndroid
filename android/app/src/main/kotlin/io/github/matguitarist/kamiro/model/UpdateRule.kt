package io.github.matguitarist.kamiro.model

/** When Kamiro looks for a newer version by itself, and which part of its notes is for this person. */
object UpdateRule {
    const val HOUR = 60 * 60 * 1000L
    const val DAY = 24 * HOUR

    /** [next] is when to ask again. A clock that was set back doesn't make it wait for months. */
    fun isDue(next: Long, now: Long): Boolean = now >= next || next - now > DAY

    /** Release notes are in English, then in French under a "Français" title. The APK's SHA-256 is for the web page. */
    fun notes(markdown: String, french: Boolean): String {
        val lines = markdown.lines().filterNot { it.startsWith("SHA-256") }
        val title = lines.indexOfFirst { it.startsWith("#") && it.trim('#', ' ') == "Français" }
        return when {
            title < 0 -> lines
            french -> lines.drop(title + 1)
            else -> lines.take(title)
        }.joinToString("\n").trim()
    }
}
