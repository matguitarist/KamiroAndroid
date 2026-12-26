package io.github.matguitarist.kamiro.model

/** A file or folder in a list, as read from the storage. [size] is 0 for a folder, [modified] is in milliseconds. */
data class FileItem(
    val path: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val modified: Long,
) {
    val isHidden: Boolean get() = name.startsWith(".")
    val extension: String = if (isFolder) "" else extensionOf(name)
    val kind: Kind = if (isFolder) Kind.Folder else Kind.of(extension)

    /** The name as it's compared: worked out once, since sorting asks for it thousands of times. */
    val sortKey: String = NameOrder.key(name)

    companion object {
        /** "pdf" for "Report.PDF"; nothing for ".hidden", "name" or "name.". */
        fun extensionOf(name: String): String {
            val dot = name.lastIndexOf('.')
            return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase()
        }
    }
}
