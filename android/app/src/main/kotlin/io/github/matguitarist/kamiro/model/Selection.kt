package io.github.matguitarist.kamiro.model

/** The chosen items of a folder, by path. */
data class Selection(val paths: Set<String> = emptySet()) {
    val isEmpty: Boolean get() = paths.isEmpty()
    val size: Int get() = paths.size

    operator fun contains(item: FileItem) = item.path in paths

    fun toggling(item: FileItem) = Selection(if (item in this) paths - item.path else paths + item.path)

    /** What's on screen, hidden items left out when they aren't shown. */
    fun all(shown: List<FileItem>) = Selection(shown.mapTo(LinkedHashSet()) { it.path })

    /** This selection and every item between two places of the list, whichever comes first. */
    fun withRange(shown: List<FileItem>, from: Int, to: Int): Selection {
        if (shown.isEmpty()) return this
        val ends = listOf(from, to).map { it.coerceIn(shown.indices) }
        return Selection(paths + shown.subList(ends.min(), ends.max() + 1).map { it.path })
    }

    /** Without the items that left the folder. */
    fun within(shown: List<FileItem>): Selection {
        if (isEmpty) return this
        val kept = shown.mapNotNullTo(LinkedHashSet()) { item -> item.path.takeIf { it in paths } }
        return if (kept.size == paths.size) this else Selection(kept)
    }

    fun items(shown: List<FileItem>): List<FileItem> = shown.filter { it in this }

    companion object {
        /** Files can be shared as they are; a folder can't. */
        fun canShare(items: List<FileItem>) = items.isNotEmpty() && items.none { it.isFolder }

        /** The MIME type that covers them all: "image/png", "image" with a star, or anything. */
        fun commonType(types: List<String>): String {
            val kinds = types.mapTo(HashSet()) { it.substringBefore('/') }
            return if (types.toSet().size == 1) types.first() else if (kinds.size == 1) kinds.first() + "/*" else "*/*"
        }
    }
}
