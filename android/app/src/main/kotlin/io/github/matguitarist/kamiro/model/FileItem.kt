package io.github.matguitarist.kamiro.model

/** A file or folder in a list, as read from the storage. [size] is 0 for a folder, [modified] is in milliseconds. */
data class FileItem(
    val path: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val modified: Long,
    /** When it arrived on the phone, as far as Android's index knows; 0 when it doesn't. */
    val added: Long = 0,
) {
    /** When it last arrived or changed: a copy from elsewhere can keep an old date. */
    val latest: Long get() = maxOf(modified, added)
    val isHidden: Boolean get() = name.startsWith(".")
    val extension: String = if (isFolder) "" else extensionOf(name)
    /** Kamiro opens it like a folder. */
    val isZip: Boolean get() = extension == "zip"
    val kind: Kind = if (isFolder) Kind.Folder else Kind.of(extension)

    /** The name as it's compared: worked out once, since sorting asks for it thousands of times, and only then. */
    val sortKey: String by lazy(LazyThreadSafetyMode.PUBLICATION) { NameOrder.key(name) }

    companion object {
        /** "pdf" for "Report.PDF"; nothing for ".hidden", "name" or "name.". */
        fun extensionOf(name: String): String {
            val dot = name.lastIndexOf('.')
            return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase()
        }
    }
}
