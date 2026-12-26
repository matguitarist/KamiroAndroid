package io.github.matguitarist.kamiro.model

/** Reads a path the way people type or paste one. */
object PathInput {
    /**
     * The full path meant by [text], or null when there's nothing in it. Takes quotes, a file:// address, "~" and
     * "/sdcard" for the phone's storage ([home]), and names inside [current].
     */
    fun resolve(text: String, current: String, home: String): String? {
        var path = text.trim()
        for (quote in listOf("\"", "'")) {
            if (path.length >= 2 && path.startsWith(quote) && path.endsWith(quote)) path = path.substring(1, path.length - 1)
        }
        if (path.startsWith("file://")) path = decode(path.removePrefix("file://").removePrefix("localhost"))
        if (path.isEmpty()) return null
        path = when {
            path == "~" || path.startsWith("~/") -> home + path.drop(1)
            path == "/sdcard" || path.startsWith("/sdcard/") -> home + path.removePrefix("/sdcard")
            path.startsWith("/") -> path
            else -> "$current/$path"
        }
        return tidy(path)
    }

    /** Without "." and "..", doubled slashes, or a slash at the end. */
    private fun tidy(path: String): String {
        val parts = ArrayDeque<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(part)
            }
        }
        return "/" + parts.joinToString("/")
    }

    // URLDecoder reads "+" as a space, which a file's address doesn't mean.
    private fun decode(address: String): String =
        runCatching { java.net.URLDecoder.decode(address.replace("+", "%2B"), "UTF-8") }.getOrDefault(address)
}
