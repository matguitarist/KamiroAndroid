package io.github.matguitarist.kamiro.ui

import io.github.matguitarist.kamiro.server.pathOf
import io.github.matguitarist.kamiro.server.Trouble
import io.github.matguitarist.kamiro.server.ServerPath
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.data.FileIndex
import io.github.matguitarist.kamiro.data.FolderContents
import io.github.matguitarist.kamiro.data.FolderReader
import io.github.matguitarist.kamiro.data.FolderSize
import io.github.matguitarist.kamiro.data.Reloader
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.FolderViews
import io.github.matguitarist.kamiro.model.NameFilter
import io.github.matguitarist.kamiro.model.PathInput
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.work.FileWork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface FolderState {
    data object Loading : FolderState
    /** [items] are those [filter] leaves; [isEmpty] when the folder has none to begin with. */
    data class Shown(val items: List<FileItem>, val filter: String = "", val isEmpty: Boolean = items.isEmpty()) : FolderState
    data object Closed : FolderState
    data object Gone : FolderState
    data class Out(val why: Trouble) : FolderState
}

/** Where a typed path leads. */
sealed interface PathTarget {
    data class Folder(val path: String, val show: String?) : PathTarget
    data object Nowhere : PathTarget
}

class FolderViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    val path: String = checkNotNull(saved["path"])
    private val settings = (app as KamiroApp).settings
    val work: FileWork = (app as KamiroApp).work

    /** What's chosen, as last touched: the screen leaves out what isn't in the folder anymore. */
    var selection by mutableStateOf(Selection())
    /** What the list is narrowed to; null when the filter is closed. */
    var filter: String?
        get() = typed
        set(value) {
            typed = value
            saved["filter"] = value
        }
    private var typed by mutableStateOf<String?>(saved["filter"])
    private val index = FileIndex(app.contentResolver, Storage.home)
    val view: StateFlow<FolderView> = settings.folderViews.map { it.of(path) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settings.folderViews.value.of(path))
    val views: StateFlow<FolderViews> = settings.folderViews

    private val contents = MutableStateFlow<FolderContents?>(null)
    /** What the folders weigh, as the order takes it: all at once, and never while the list moves under a finger. */
    private val weights = MutableStateFlow(emptyMap<String, Long>())
    var isMoving by mutableStateOf(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<FolderState> = combine(contents, view, weights, ::Triple).mapLatest { (contents, view, weights) ->
        when (contents) {
            null -> FolderState.Loading
            is FolderContents.Items -> FolderState.Shown(view.arrange(contents.items, size = { if (it.isFolder) weights[it.path] ?: 0 else it.size }))
            FolderContents.Closed -> FolderState.Closed
            FolderContents.Gone -> FolderState.Gone
            is FolderContents.Out -> FolderState.Out(contents.why)
        }
    }.combine(snapshotFlow { typed.orEmpty() }, ::Pair).mapLatest { (state, filter) ->
        val names = NameFilter(filter)
        if (state !is FolderState.Shown || names.isEmpty) state
        else FolderState.Shown(state.items.filter { names.matches(it.name) }, filter, state.isEmpty)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FolderState.Loading)

    /** How many items each folder on screen holds. */
    val counts = mutableStateMapOf<String, Int>()

    /** What each folder here weighs, as it's measured. */
    val sizes = mutableStateMapOf<String, Long>()
    private val measures = (app as KamiroApp).sizes
    private val drives = (app as KamiroApp).drives

    private val reloader = Reloader { read() }

    /** The server this folder is on, or null when it's on the phone. */
    val host: String? = if (ServerPath.isOne(path)) ServerPath.of(path).host else null
    val servers = (app as KamiroApp).servers

    /** Keeps the list true to the folder, for as long as it's on screen. */
    suspend fun watch() = coroutineScope {
        launch { reloader.run() }
        if (host != null) {
            // Nothing tells of what another computer does there: a pull on the list asks again.
            launch { work.changed.collect { paths -> if (paths.any { it.substringBeforeLast('/') == path }) reloader.changed() } }
            launch { servers.answering.collect { if (it[host] == true && contents.value is FolderContents.Out) reloader.changed() } }
            return@coroutineScope reloader.changed()
        }
        launch { Storage.changes(path).collect { reloader.changed() } }
        // A drive that's pulled out takes its folders with it.
        launch { drives.all.collect { reloader.changed() } }
        launch { contents.collectLatest { measure((it as? FolderContents.Items)?.items.orEmpty().filter(FileItem::isFolder)) } }
        reloader.changed()
    }

    /** For as long as the folder is on screen: leaving it stops the work. */
    private suspend fun measure(folders: List<FileItem>) {
        for (folder in folders) measures.of(folder.path)?.let { tell(folder.path, it) }
        for (folder in folders) measures.measure(folder.path)?.let { tell(folder.path, it) }
        snapshotFlow { isMoving }.first { !it }
        weights.value = sizes.toMap()
    }

    /** What Android keeps closed isn't in the size: rather none than a wrong one. */
    private fun tell(path: String, size: FolderSize) {
        if (!size.partial && sizes[path] != size.bytes) sizes[path] = size.bytes
    }

    /** Reads the folder now, for a pull on the list. */
    suspend fun refresh() = read()

    private suspend fun read() = coroutineScope {
        val start = System.nanoTime()
        val reading = async(Dispatchers.IO) { FolderReader.read(path) }
        if (host == null && contents.value == null && withTimeoutOrNull(QUICK) { reading.join() } == null) {
            // A big folder: Android's index fills the wait, unless the storage answers first.
            val known = withContext(Dispatchers.IO) { index.list(path) }
            if (known.isNotEmpty() && reading.isActive) {
                contents.value = FolderContents.Items(known)
                AppLog.d("Folder", "the index gave ${known.size} items in ${sinceMillis(start)} ms")
            }
        }
        val read = reading.await()
        contents.value = read
        if (read is FolderContents.Items) AppLog.d("Folder", "read ${read.items.size} items in ${sinceMillis(start)} ms")
    }

    private fun sinceMillis(start: Long) = (System.nanoTime() - start) / 1_000_000

    suspend fun count(folder: FileItem, hidden: Boolean) {
        withContext(Dispatchers.IO) { FolderReader.count(folder.path, hidden) }?.let { counts[folder.path] = it }
    }

    fun show(view: FolderView) = settings.changeViews { it.with(path, view) }

    fun showOthersLikeThis() = settings.changeViews { it.withDefault(path) }

    fun showLikeOthers() = settings.changeViews { it.without(path) }

    /** The folder, as an item of the one it's in. */
    suspend fun itself(): FileItem? = withContext(Dispatchers.IO) { FolderReader.item(pathOf(path)) }

    suspend fun follow(text: String): PathTarget = withContext(Dispatchers.IO) {
        val target = PathInput.resolve(text, path, Storage.home)
        // A server that doesn't answer says so on its own page.
        if (target != null && ServerPath.isOne(target) && ServerPath.of(target).share == null) return@withContext PathTarget.Folder(target, null)
        val item = target?.let { FolderReader.item(pathOf(it)) }
        when {
            item == null -> PathTarget.Nowhere
            item.isFolder -> PathTarget.Folder(target, null)
            else -> PathTarget.Folder(target.substringBeforeLast('/').ifEmpty { "/" }, target)
        }
    }

    private companion object {
        /** Milliseconds a folder has to answer before the index steps in. */
        const val QUICK = 80L
    }
}
