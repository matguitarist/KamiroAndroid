package io.github.matguitarist.kamiro.model

/**
 * How each folder is shown: the way someone chose for it, or else the way that suits it, or else [default]. Hidden files
 * show in every folder or in none.
 */
data class FolderViews(
    val home: String,
    val own: Map<String, FolderView> = emptyMap(),
    val default: FolderView = FolderView(),
    val showHidden: Boolean = false,
) {
    fun of(path: String): FolderView =
        (own[path] ?: if (isForPictures(path)) PICTURES else default).copy(showHidden = showHidden)

    fun with(path: String, view: FolderView): FolderViews = copy(own = own + (path to view), showHidden = view.showHidden)

    /** [path] is shown like the others again. */
    fun without(path: String): FolderViews = copy(own = own - path)

    /** Folders without a view of their own are shown like [path] is now. */
    fun withDefault(path: String): FolderViews = of(path).let { view ->
        copy(default = view, own = if (isForPictures(path)) own + (path to view) else own - path)
    }

    /** A folder went from one place to another: it and those inside keep their views. */
    fun moved(from: String, to: String): FolderViews {
        val going = own.filterKeys { it == from || it.startsWith("$from/") }
        if (going.isEmpty()) return this
        return copy(own = own - going.keys + going.mapKeys { (path, _) -> to + path.removePrefix(from) })
    }

    /** The camera's folders, the screenshots, the videos. */
    private fun isForPictures(path: String): Boolean =
        path.startsWith("$home/") && path.removePrefix("$home/").substringBefore('/') in PICTURE_FOLDERS

    companion object {
        private val PICTURE_FOLDERS = setOf("DCIM", "Pictures", "Movies")
        /** Big enough to recognize a picture, the latest first. */
        val PICTURES = FolderView(SortBy.Date, shownAs = ShownAs.Icons)
    }
}
