package io.github.matguitarist.kamiro.server

import java.io.IOException

/** Where a server is, and who asks. [host] is its name in Kamiro's paths; [address] is where to knock. No [user] is a guest. */
data class Account(val host: String, val address: String, val port: Int = PORT, val user: String = "", val password: String = "") {
    /** "WORKGROUP\ana" says which domain the person is from. */
    val domain: String? get() = user.substringBefore('\\', "").ifEmpty { null }
    val userName: String get() = user.substringAfter('\\')

    // Never the password, wherever it's printed.
    override fun toString() = "Account($host)"

    companion object {
        const val PORT = 445
    }
}

/** What keeps Kamiro out of a server. */
enum class Trouble {
    /** Nothing answers. */
    Away,
    /** The name or the password isn't the right one. */
    Password,
    /** It only speaks SMB 1, which anyone on the network can read and change. */
    OldProtocol,
    /** It knows who asks, and says no. */
    Refused,
    /** Kamiro doesn't know this server. */
    Unknown,
    Other,
}

class ServerTrouble(val why: Trouble, message: String, cause: Throwable? = null) : IOException(message, cause)
