package io.github.matguitarist.kamiro.files

import io.github.matguitarist.kamiro.server.ServerPath

/** What letting go of dragged items does: they go to [folder]. */
data class Drop(val folder: String, val way: Way) {
    companion object {
        /**
         * Moves on the same storage, copies to another. Null when there's nothing to do: they're in [folder] already, or
         * it's one of them, or in one of them. [storages] are the paths of the phone's storage and of the drives.
         */
        fun of(paths: List<String>, folder: String?, storages: List<String>): Drop? {
            if (folder == null || paths.isEmpty() || ServerPath.isShareList(folder)) return null
            if (paths.any { isIn(folder, it) } || paths.all { it.substringBeforeLast('/') == folder }) return null
            // Each share of a server may be a disk of its own.
            fun storage(path: String) = if (ServerPath.isOne(path)) ServerPath.of(path).let { "${it.host}/${it.share}" } else storages.filter { isIn(path, it) }.maxByOrNull(String::length)
            val there = storage(folder)
            return Drop(folder, if (paths.all { storage(it) == there }) Way.Move else Way.Copy)
        }

        private fun isIn(path: String, folder: String) = path == folder || path.startsWith("$folder/")
    }
}
