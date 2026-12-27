package io.github.matguitarist.kamiro.model

enum class SortBy { Name, Date, Size, Kind }

enum class ShownAs { List, Icons }

/** How big icons are: the least width of one, in dp. On a phone that's 5, 4, 3 or 2 in a row. */
enum class IconSize(val dp: Int) {
    Small(72), Medium(96), Large(128), Huge(190);

    val bigger: IconSize get() = entries.getOrElse(ordinal + 1) { this }
    val smaller: IconSize get() = entries.getOrElse(ordinal - 1) { this }
}

/** How a folder is shown. */
data class FolderView(
    val sortBy: SortBy = SortBy.Name,
    /** The other way than usual. Usual is A to Z, newest first, largest first. */
    val reversed: Boolean = false,
    val foldersOnTop: Boolean = true,
    /** The same for every folder: see [FolderViews]. */
    val showHidden: Boolean = false,
    val shownAs: ShownAs = ShownAs.List,
    val iconSize: IconSize = IconSize.Medium,
) {
    /** Choosing the order already in use turns it around. */
    fun choosing(sort: SortBy): FolderView =
        if (sort == sortBy) copy(reversed = !reversed) else copy(sortBy = sort, reversed = false)

    /** [items] without the hidden ones, in order. Equal items always read A to Z. */
    fun arrange(
        items: List<FileItem>, date: (FileItem) -> Long = { it.modified }, size: (FileItem) -> Long = { it.size },
    ): List<FileItem> {
        val byName = Comparator<FileItem> { a, b -> NameOrder.compare(a.sortKey, b.sortKey) }
        val usual: Comparator<FileItem> = when (sortBy) {
            SortBy.Name -> byName
            SortBy.Date -> compareByDescending(date).thenByDescending { it.modified }
            SortBy.Size -> compareByDescending(size)
            SortBy.Kind -> compareBy<FileItem> { it.kind }.thenBy { it.extension }
        }
        var order = if (reversed) usual.reversed() else usual
        if (foldersOnTop) order = compareByDescending<FileItem> { it.isFolder }.then(order)
        return items.filter { showHidden || !it.isHidden }
            .sortedWith(order.then(byName).thenBy { it.name })
    }

    /** As it's kept for a folder. */
    fun saved(): String = listOf(sortBy, reversed, foldersOnTop, shownAs, iconSize).joinToString(",")

    companion object {
        /** Null when it can't be read. */
        fun of(saved: String): FolderView? {
            val parts = saved.split(",")
            if (parts.size < 5) return null
            return FolderView(
                sortBy = SortBy.entries.firstOrNull { it.name == parts[0] } ?: return null,
                reversed = parts[1].toBoolean(),
                foldersOnTop = parts[2].toBoolean(),
                shownAs = ShownAs.entries.firstOrNull { it.name == parts[3] } ?: return null,
                iconSize = IconSize.entries.firstOrNull { it.name == parts[4] } ?: return null,
            )
        }
    }
}
