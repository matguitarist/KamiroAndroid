package io.github.matguitarist.kamiro.model

/** One folder of the address bar. */
data class Crumb(val name: String, val path: String)

/** A storage as people know it: "Internal storage" for /storage/emulated/0. */
data class StorageRoot(val path: String, val name: String)

object Crumbs {
    private val SERVER = Regex("^smb://([^/]+)")

    /** From the storage down to [path]. Outside every storage, from "/", or from a server that isn't Kamiro's anymore. */
    fun of(path: String, roots: List<StorageRoot>): List<Crumb> {
        val root = roots.filter { path == it.path || path.startsWith(it.path + "/") }.maxByOrNull { it.path.length }
            ?: SERVER.find(path)?.let { StorageRoot(it.value, it.groupValues[1]) } ?: StorageRoot("", "/")
        val crumbs = mutableListOf(Crumb(root.name, root.path.ifEmpty { "/" }))
        var at = root.path
        for (name in path.removePrefix(root.path).split('/').filter { it.isNotEmpty() }) {
            at = "$at/$name"
            crumbs += Crumb(name, at)
        }
        return crumbs
    }
}
