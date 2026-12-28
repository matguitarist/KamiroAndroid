package io.github.matguitarist.kamiro.data

import io.github.matguitarist.kamiro.server.ServerPath
import io.github.matguitarist.kamiro.server.pathOf
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.model.FileItem
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Every item found so far. [complete] once the storage itself has been gone through. */
data class Found(val items: List<FileItem> = emptyList(), val complete: Boolean = false)

/**
 * Every file and folder of the phone. [known] (Android's index) gives most of them at once; then every folder is listed,
 * which adds what the index leaves out (hidden and .nomedia folders) and drops what's gone. Only the items the index
 * didn't know are read one by one: that's the slow part. [skip] says which folders stay out, the trash first.
 */
class PhoneFiles(
    private val home: String,
    private val known: suspend (each: suspend (List<FileItem>) -> Unit) -> Unit,
    private val skip: (String) -> Boolean,
) {
    val found: StateFlow<Found> field = MutableStateFlow(Found())
    private val changes = LinkedHashSet<String>()

    suspend fun read() = withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        fun since() = (System.nanoTime() - start) / 1_000_000
        synchronized(changes) { changes.clear() }
        // Coming back to the page: what's shown stays until all is read again.
        val first = found.value.items.isEmpty()
        val listed = ArrayList<FileItem>()
        known { page ->
            coroutineContext.ensureActive()
            page.filterNotTo(listed) { isLeftOut(it.path) }
            if (first) publish(ArrayList(listed), false)
        }
        AppLog.d("Search", "the index gave ${listed.size} items in ${since()} ms")
        val byFolder = HashMap<String, HashMap<String, FileItem>>()
        for (item in listed) byFolder.getOrPut(item.path.substringBeforeLast('/')) { HashMap() }[item.name] = item
        val more = ArrayList<FileItem>()
        var told = 0
        var next = since() + PAUSE
        val all = walk(home, byFolder, coroutineContext) { new ->
            more += new
            if (first && more.size > told && since() > next) {
                publish(listed + more, false)
                told = more.size
                next = since() + PAUSE
            }
        }
        publish(all, true)
        AppLog.d("Search", "found ${all.size} items in ${since()} ms, ${more.size} the index didn't know")
    }

    /** Kamiro moved, renamed or deleted these: true at once, without reading the phone again. */
    suspend fun changed(paths: List<String>) = withContext(Dispatchers.IO) {
        synchronized(changes) {
            changes += paths
            if (found.value.items.isNotEmpty()) found.value = found.value.copy(items = corrected(found.value.items, paths.toSet()))
        }
    }

    private fun publish(items: List<FileItem>, complete: Boolean) = synchronized(changes) {
        found.value = Found(corrected(items, changes), complete)
    }

    /** [items] with what's really at [paths] now, and under them. */
    private fun corrected(items: List<FileItem>, paths: Set<String>): List<FileItem> {
        if (paths.isEmpty()) return items
        val kept = items.filterNot { isAtOrUnder(it.path, paths) }
        val now = System.currentTimeMillis()
        val fresh = paths.filterNot(::isLeftOut).flatMap { path ->
            val item = FolderReader.item(pathOf(path)) ?: return@flatMap emptyList()
            listOf(item) + if (item.isFolder) walk(path) else emptyList()
        }
        return kept + fresh.distinctBy { it.path }.map { it.copy(added = now) }
    }

    private fun isAtOrUnder(path: String, paths: Set<String>): Boolean {
        var at = path
        while (at.length > home.length) {
            if (at in paths) return true
            at = at.substringBeforeLast('/')
        }
        return false
    }

    private fun walk(
        top: String, byFolder: Map<String, Map<String, FileItem>> = emptyMap(), work: CoroutineContext? = null, onNew: (FileItem) -> Unit = {},
    ): List<FileItem> {
        val all = ArrayList<FileItem>()
        val left = ArrayDeque(listOf(top))
        while (left.isNotEmpty()) {
            work?.ensureActive()
            val folder = left.removeLast()
            // Null for the folders Android keeps to each app.
            val names = File(folder).list() ?: continue
            val here = byFolder[folder]
            for (name in names) {
                val path = "$folder/$name"
                if (isLeftOut(path)) continue
                val old = here?.get(name)
                val item = old ?: FolderReader.item(pathOf(path))?.also(onNew) ?: continue
                all += item
                // A link could lead back up.
                if (item.isFolder && (old != null || !Files.isSymbolicLink(pathOf(path)))) left += path
            }
        }
        return all
    }

    /** The trash, copies that aren't whole yet, and what's on a server. */
    private fun isLeftOut(path: String) = skip(path) || ServerPath.isOne(path) || "/.Kamiro-copy-" in path || path.startsWith("$home/.Kamiro-trash")

    private companion object {
        /** Milliseconds between two looks at what's found so far. */
        const val PAUSE = 300L
    }
}
