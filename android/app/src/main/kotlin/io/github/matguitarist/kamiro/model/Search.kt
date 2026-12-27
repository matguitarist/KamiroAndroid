package io.github.matguitarist.kamiro.model

import io.github.matguitarist.androidlib.shell.TextSearch

/** The kinds a search offers, each with the file kinds it covers. */
enum class KindGroup(vararg val kinds: Kind) {
    Images(Kind.Image),
    Videos(Kind.Video),
    Audio(Kind.Audio),
    Documents(Kind.Document, Kind.Text),
    Archives(Kind.Archive),
    Apps(Kind.App),
    Folders(Kind.Folder),
}

/** How far back a search goes. */
enum class Since(val days: Int) { Week(7), Month(30), Year(365) }

/** The least a file weighs, in bytes. */
enum class Over(val bytes: Long) { OneMega(1_000_000), TenMega(10_000_000), HundredMega(100_000_000), OneGiga(1_000_000_000) }

/** Finds names that hold every word typed, in any order. Case and accents don't matter: "ete" finds "Été". */
class NameFilter(text: String) {
    private val words = TextSearch.normalize(text).split(Regex("\\s+")).filter { it.isNotEmpty() }
    val isEmpty: Boolean get() = words.isEmpty()

    fun matches(name: String): Boolean {
        if (words.isEmpty()) return true
        // Most names are plain letters, and taking accents off is the slow part.
        val plain = if (name.all { it.code < 128 }) name else TextSearch.normalize(name)
        return words.all { plain.contains(it, ignoreCase = true) }
    }
}

/** What's asked of the whole phone. The words and each filter all have to fit; of several kinds, one is enough. */
data class SearchQuery(
    val text: String = "",
    val groups: Set<KindGroup> = emptySet(),
    val since: Since? = null,
    val over: Over? = null,
) {
    val isNarrowed: Boolean get() = groups.isNotEmpty() || since != null || over != null
    val isEmpty: Boolean get() = text.isBlank() && !isNarrowed

    /** The view until another is chosen: the largest first when the size matters, or else the latest; pictures as icons. */
    val usualView: FolderView
        get() = FolderView(
            if (over != null) SortBy.Size else SortBy.Date, foldersOnTop = false, showHidden = true,
            shownAs = if (groups.isNotEmpty() && groups.all { it == KindGroup.Images || it == KindGroup.Videos }) ShownAs.Icons else ShownAs.List,
        )

    /**
     * Words find everything, hidden items too: someone who types a name wants that item. Without words, it's a look
     * around: what's hidden stays out unless [showHidden], and so do caches, and folders unless they're asked for.
     */
    fun test(home: String, now: Long, showHidden: Boolean): (FileItem) -> Boolean {
        val names = NameFilter(text)
        val kinds = groups.flatMapTo(HashSet()) { it.kinds.asList() }
        val from = since?.let { now - it.days * DAY }
        return { item ->
            (if (kinds.isEmpty()) !names.isEmpty || !item.isFolder else item.kind in kinds) &&
                (over == null || !item.isFolder && item.size >= over.bytes) &&
                (from == null || item.latest >= from) &&
                names.matches(item.name) &&
                (!names.isEmpty || !isClutter(item.path, home, showHidden))
        }
    }

    /** As the page's address and its saved state keep it. */
    fun saved(): Map<String, String> = mapOf(
        "q" to text, "kinds" to groups.joinToString(",") { it.name }, "since" to since?.name.orEmpty(), "over" to over?.name.orEmpty(),
    )

    companion object {
        const val DAY = 86_400_000L

        fun of(saved: (String) -> String?) = SearchQuery(
            saved("q").orEmpty(),
            saved("kinds").orEmpty().split(",").mapNotNullTo(LinkedHashSet()) { name -> KindGroup.entries.firstOrNull { it.name == name } },
            Since.entries.firstOrNull { it.name == saved("since") },
            Over.entries.firstOrNull { it.name == saved("over") },
        )

        /** Files nobody put there: in a hidden folder, or in an app's cache. */
        fun isClutter(path: String, home: String, showHidden: Boolean): Boolean {
            val inside = path.removePrefix(home)
            return !showHidden && "/." in inside || inside.contains("/cache/", ignoreCase = true) || inside.contains("/caches/", ignoreCase = true)
        }
    }
}
