package io.github.matguitarist.kamiro.model

enum class SortBy { Name, Date, Size, Kind }

/** How folders are shown. One for all of them for now; each folder keeps its own from S-026. */
data class FolderView(
    val sortBy: SortBy = SortBy.Name,
    /** The other way than usual. Usual is A to Z, newest first, largest first. */
    val reversed: Boolean = false,
    val foldersOnTop: Boolean = true,
    val showHidden: Boolean = false,
) {
    /** Choosing the order already in use turns it around. */
    fun choosing(sort: SortBy): FolderView =
        if (sort == sortBy) copy(reversed = !reversed) else copy(sortBy = sort, reversed = false)

    /** [items] without the hidden ones, in order. Equal items always read A to Z. */
    fun arrange(items: List<FileItem>, date: (FileItem) -> Long = { it.modified }): List<FileItem> {
        val byName = Comparator<FileItem> { a, b -> NameOrder.compare(a.sortKey, b.sortKey) }
        val usual: Comparator<FileItem> = when (sortBy) {
            SortBy.Name -> byName
            SortBy.Date -> compareByDescending(date).thenByDescending { it.modified }
            SortBy.Size -> compareByDescending { it.size }
            SortBy.Kind -> compareBy<FileItem> { it.kind }.thenBy { it.extension }
        }
        var order = if (reversed) usual.reversed() else usual
        if (foldersOnTop) order = compareByDescending<FileItem> { it.isFolder }.then(order)
        return items.filter { showHidden || !it.isHidden }
            .sortedWith(order.then(byName).thenBy { it.name })
    }
}
