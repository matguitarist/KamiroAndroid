package io.github.matguitarist.kamiro.model

/** One folder of the address bar. */
data class Crumb(val name: String, val path: String)

/** A storage as people know it: "Internal storage" for /storage/emulated/0. */
data class StorageRoot(val path: String, val name: String)

object Crumbs {
    /** From the storage down to [path]. Outside every storage, from "/". */
    fun of(path: String, roots: List<StorageRoot>): List<Crumb> {
        val root = roots.filter { path == it.path || path.startsWith(it.path + "/") }.maxByOrNull { it.path.length }
            ?: StorageRoot("", "/")
        val crumbs = mutableListOf(Crumb(root.name, root.path.ifEmpty { "/" }))
        var at = root.path
        for (name in path.removePrefix(root.path).split('/').filter { it.isNotEmpty() }) {
            at = "$at/$name"
            crumbs += Crumb(name, at)
        }
        return crumbs
    }
}
