package io.github.matguitarist.kamiro.server

import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.WatchEvent
import java.nio.file.WatchKey
import java.nio.file.WatchService

/** A name with letters a server doesn't take. */
class NameRefused(name: String) : IOException("A server doesn't take this name: $name")

/** The path [text] means: on the phone, or on a server when it starts with "smb://". */
fun pathOf(text: String): Path = if (ServerPath.isOne(text)) ServerPath.of(text) else Paths.get(text)

val Path.isOnServer: Boolean get() = this is ServerPath

/**
 * An item on a server: "smb://tower/Media/Films". Java's own kind of path, so whatever copies, moves or renames files on the
 * phone does it on a server too. [host] is null for a piece of a path, such as a name alone.
 */
class ServerPath private constructor(val host: String?, val names: List<String>) : Path {
    /** What the server said of it when its folder was listed: good for the first question asked right after. */
    @Volatile
    internal var listed: ServerFacts? = null

    val share: String? get() = if (host == null) null else names.firstOrNull()

    /** As the server writes it, from the top of the share. */
    internal val inShare: String
        get() {
            names.firstOrNull { name -> name.any { it in FORBIDDEN || it.code < 32 } }?.let { throw NameRefused(it) }
            return names.drop(1).joinToString("\\")
        }

    override fun getFileSystem() = ServerFileSystem
    override fun isAbsolute() = host != null
    override fun getRoot(): Path? = host?.let { ServerPath(it, emptyList()) }
    override fun getFileName(): Path? = names.lastOrNull()?.let { ServerPath(null, listOf(it)) }
    override fun getParent(): Path? = when {
        names.isEmpty() || (host == null && names.size == 1) -> null
        else -> ServerPath(host, names.dropLast(1))
    }
    override fun getNameCount() = names.size
    override fun getName(index: Int): Path = ServerPath(null, listOf(names[index]))
    override fun subpath(beginIndex: Int, endIndex: Int): Path = ServerPath(null, names.subList(beginIndex, endIndex).toList())

    override fun startsWith(other: Path): Boolean =
        other is ServerPath && other.host == host && names.size >= other.names.size && names.subList(0, other.names.size) == other.names
    override fun startsWith(other: String): Boolean = startsWith(piece(other))
    override fun endsWith(other: Path): Boolean = other is ServerPath && if (other.host != null) this == other
    else names.size >= other.names.size && names.subList(names.size - other.names.size, names.size) == other.names
    override fun endsWith(other: String): Boolean = endsWith(piece(other))

    override fun normalize(): Path {
        val plain = ArrayList<String>()
        for (name in names) if (name == "..") plain.removeLastOrNull() else if (name != ".") plain.add(name)
        return ServerPath(host, plain)
    }

    /** A piece of a phone's path is taken by its names. */
    override fun resolve(other: Path): Path = when {
        other.isAbsolute -> other
        other is ServerPath -> ServerPath(host, names + other.names)
        else -> ServerPath(host, names + other.map { it.toString() }.filter { it.isNotEmpty() })
    }
    override fun resolve(other: String): Path = if (isOne(other)) of(other) else ServerPath(host, names + split(other))
    override fun resolveSibling(other: Path): Path = parent?.resolve(other) ?: other
    override fun resolveSibling(other: String): Path = resolveSibling(piece(other))

    override fun relativize(other: Path): Path {
        require(other is ServerPath && other.host == host && other.startsWith(this)) { "$other isn't in $this" }
        return ServerPath(null, other.names.drop(names.size))
    }

    override fun toUri(): URI = URI("smb", host, "/" + names.joinToString("/"), null)
    override fun toAbsolutePath(): Path = this
    override fun toRealPath(vararg options: LinkOption): Path = this
    override fun toFile(): File = throw UnsupportedOperationException("It's on a server: $this")
    override fun register(watcher: WatchService, events: Array<out WatchEvent.Kind<*>>, vararg modifiers: WatchEvent.Modifier): WatchKey =
        throw UnsupportedOperationException()
    override fun register(watcher: WatchService, vararg events: WatchEvent.Kind<*>): WatchKey = throw UnsupportedOperationException()
    override fun iterator(): MutableIterator<Path> = names.mapTo(ArrayList<Path>()) { ServerPath(null, listOf(it)) }.iterator()

    override fun compareTo(other: Path): Int = toString().compareTo(other.toString())
    override fun equals(other: Any?): Boolean = other is ServerPath && other.host == host && other.names == names
    override fun hashCode(): Int = 31 * host.hashCode() + names.hashCode()
    override fun toString(): String = if (host == null) names.joinToString("/") else (listOf(SCHEME + host) + names).joinToString("/")

    companion object {
        const val SCHEME = "smb://"

        /** Letters a server's name can't have. A ":" would write somewhere out of sight in the file, and a "\" in another folder. */
        private const val FORBIDDEN = "\\/:*?\"<>|"

        fun isOne(text: String): Boolean = text.startsWith(SCHEME, ignoreCase = true)

        fun of(text: String): ServerPath {
            val rest = text.substring(SCHEME.length)
            val host = rest.substringBefore('/').lowercase()
            if (host.isEmpty()) throw InvalidPathException(text, "No server in it")
            return ServerPath(host, split(rest.substringAfter('/', "")))
        }

        /** The folder that holds every share. */
        fun top(host: String) = ServerPath(host.lowercase(), emptyList())

        /** Whether it's the list of a server's shares: nothing can be made or put there. */
        fun isShareList(path: String): Boolean = isOne(path) && of(path).names.isEmpty()

        /** Whether it's a whole share, which only the server's own settings can rename or take away. */
        fun isShare(path: String): Boolean = isOne(path) && of(path).names.size == 1

        private fun piece(text: String): ServerPath = if (isOne(text)) of(text) else ServerPath(null, split(text))

        private fun split(text: String): List<String> = text.split('/').filter { it.isNotEmpty() }
    }
}
