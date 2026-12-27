package io.github.matguitarist.kamiro.ui

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.data.FileIndex
import io.github.matguitarist.kamiro.data.Found
import io.github.matguitarist.kamiro.data.PhoneFiles
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.Period
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.SortBy
import io.github.matguitarist.kamiro.work.FileWork
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What was found for [query]. [periods] says where each day or month starts, when the list is by date. */
data class Results(
    val query: SearchQuery, val items: List<FileItem> = emptyList(), val periods: Map<Int, Period> = emptyMap(), val complete: Boolean = false,
)

class SearchViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    val work: FileWork = (app as KamiroApp).work
    private val settings = (app as KamiroApp).settings
    private val files = PhoneFiles(Storage.home, FileIndex(app.contentResolver, Storage.home)::all, work::isInTrash)

    var query by mutableStateOf(SearchQuery.of(saved::get))
        private set
    /** The order someone chose; null for the usual one. */
    private var chosen by mutableStateOf<FolderView?>(null)
    val view: FolderView get() = chosen ?: query.usualView

    var selection by mutableStateOf(Selection())

    fun ask(new: SearchQuery) {
        query = new
        new.saved().forEach { (key, value) -> saved[key] = value }
    }

    fun show(view: FolderView) {
        chosen = view
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val results: StateFlow<Results> = combine(
        files.found, snapshotFlow { query to view }, settings.folderViews.map { it.showHidden }.distinctUntilChanged(), ::Triple,
    ).mapLatest { (found, asked, hidden) -> find(found, asked.first, asked.second, hidden) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Results(query))

    private suspend fun find(found: Found, query: SearchQuery, view: FolderView, hidden: Boolean): Results {
        if (query.isEmpty) return Results(query, complete = true)
        val start = System.nanoTime()
        val test = query.test(Storage.home, System.currentTimeMillis(), hidden)
        val fitting = ArrayList<FileItem>()
        found.items.forEachIndexed { at, item ->
            if (at % 2_000 == 0) currentCoroutineContext().ensureActive()
            if (test(item)) fitting += item
        }
        val items = view.arrange(fitting) { it.latest }
        // With words, a few results each under its own day would be mostly days.
        val periods = if (view.sortBy == SortBy.Date && query.text.isBlank()) Period.starts(items, LocalDate.now(), ZoneId.systemDefault()) else emptyMap()
        AppLog.d("Search", "${items.size} of ${found.items.size} items fit, in ${(System.nanoTime() - start) / 1_000_000} ms")
        return Results(query, items, periods, found.complete)
    }

    /** Reads the phone, and keeps the list true to what Kamiro does meanwhile. */
    suspend fun watch() = coroutineScope {
        launch { work.changed.collect { files.changed(it) } }
        files.read()
    }
}
