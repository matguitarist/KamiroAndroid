package io.github.matguitarist.kamiro.model

/**
 * A server the person added. [host] is its name in paths ("smb://tower/Media"), [name] the one on Home, [address] where it
 * is. [announced] is the name it goes by on the network, to find it again if its address changes.
 */
data class Server(
    val host: String, val name: String, val address: String, val port: Int = PORT, val user: String = "", val announced: String? = null,
) {
    val path: String get() = "smb://$host"

    companion object {
        const val PORT = 445
    }
}

/** An address the way people type or paste one. */
data class ServerAddress(val host: String, val port: Int) {
    override fun toString() = if (port == Server.PORT) host else "$host:$port"

    companion object {
        /** Takes "tower", "192.168.1.10", "tower:4450", "smb://tower/Media" and "\\\\tower\\Media". Null when there's no server in it. */
        fun of(text: String): ServerAddress? {
            val plain = text.trim().replace('\\', '/')
            val rest = (if (plain.startsWith("smb://", ignoreCase = true)) plain.substring(6) else plain).trimStart('/').substringBefore('/')
            // Someone's name, before the server's.
            val whole = rest.substringAfterLast('@')
            val host = whole.substringBefore(':').trim().trimEnd('.')
            val port = if (':' in whole) whole.substringAfter(':').trim().toIntOrNull() ?: return null else Server.PORT
            if (host.isEmpty() || host.any { it.isWhitespace() || it in "*?\"<>|" } || port !in 1..65535) return null
            return ServerAddress(host, port)
        }

        /** What a server announced as "Tower - SMB" is called in paths. */
        fun hostFor(name: String): String = name.trim().lowercase().map { if (it.isLetterOrDigit() || it in ".-_") it else '-' }.joinToString("").trim('-').ifEmpty { "server" }
    }
}
