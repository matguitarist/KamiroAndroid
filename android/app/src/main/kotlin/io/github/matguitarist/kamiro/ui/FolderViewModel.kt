package io.github.matguitarist.kamiro.ui

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Android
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
import io.github.matguitarist.kamiro.data.Reloader
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.NameFilter
import io.github.matguitarist.kamiro.model.PathInput
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.work.FileWork
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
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
    val view: StateFlow<FolderView> = settings.folderView

    private val contents = MutableStateFlow<FolderContents?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<FolderState> = combine(contents, view, ::Pair).mapLatest { (contents, view) ->
        when (contents) {
            null -> FolderState.Loading
            is FolderContents.Items -> FolderState.Shown(view.arrange(contents.items))
            FolderContents.Closed -> FolderState.Closed
            FolderContents.Gone -> FolderState.Gone
        }
    }.combine(snapshotFlow { typed.orEmpty() }, ::Pair).mapLatest { (state, filter) ->
        val names = NameFilter(filter)
        if (state !is FolderState.Shown || names.isEmpty) state
        else FolderState.Shown(state.items.filter { names.matches(it.name) }, filter, state.isEmpty)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FolderState.Loading)

    /** How many items each folder on screen holds. */
    val counts = mutableStateMapOf<String, Int>()

    private val reloader = Reloader { read() }

    /** Keeps the list true to the folder, for as long as it's on screen. */
    suspend fun watch() = coroutineScope {
        launch { reloader.run() }
        launch { Storage.changes(path).collect { reloader.changed() } }
        reloader.changed()
    }

    /** Reads the folder now, for a pull on the list. */
    suspend fun refresh() = read()

    private suspend fun read() = coroutineScope {
        val start = System.nanoTime()
        val reading = async(Dispatchers.IO) { FolderReader.read(path) }
        if (contents.value == null && withTimeoutOrNull(QUICK) { reading.join() } == null) {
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

    fun show(view: FolderView) = settings.setFolderView(view)

    suspend fun follow(text: String): PathTarget = withContext(Dispatchers.IO) {
        val target = PathInput.resolve(text, path, Storage.home)?.let(::File)
        when {
            target == null || !target.exists() -> PathTarget.Nowhere
            target.isDirectory -> PathTarget.Folder(target.path, null)
            else -> PathTarget.Folder(target.parent ?: "/", target.path)
        }
    }

    private companion object {
        /** Milliseconds a folder has to answer before the index steps in. */
        const val QUICK = 80L
    }
}
