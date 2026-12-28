package io.github.matguitarist.kamiro.ui

import androidx.compose.runtime.Stable

/** The pages the items of a list lead to. */
@Stable
class Pages(
    /** A folder, with an item to bring into view. */
    val folder: (path: String, show: String?) -> Unit,
    /** A PDF or a text. */
    val read: (path: String) -> Unit,
    /** A zip, or one of the folders in it. */
    val zip: (path: String, inside: String) -> Unit,
    /** What fills a folder. */
    val usage: (path: String) -> Unit,
    /** New names for several items: see FileWork.toRename. */
    val rename: () -> Unit,
    /** To add a server, or to change the one called [host]. */
    val server: (host: String?) -> Unit,
    val home: () -> Unit,
    val trash: () -> Unit,
) {
    /** The same, but folders open with [folder], and Home with [home]. */
    fun with(folder: (path: String, show: String?) -> Unit, home: () -> Unit) = Pages(folder, read, zip, usage, rename, server, home, trash)
}
