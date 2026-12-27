package io.github.matguitarist.kamiro.ui

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.ZipItem
import io.github.matguitarist.kamiro.files.reasonOf
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.ShownAs
import io.github.matguitarist.kamiro.work.FileWork
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ZipState {
    data object Loading : ZipState
    /** [goesOutside]: something in the zip would leave it, and isn't here. */
    data class Shown(val items: List<FileItem>, val counts: Map<String, Int>, val sizes: Map<String, Long>, val goesOutside: Boolean) : ZipState
    data object Damaged : ZipState
    data object Gone : ZipState
}

/** One folder of a zip, or its top. Items have the zip's path, then theirs, as if it were a folder. */
class ZipViewModel(app: Application, saved: SavedStateHandle) : AndroidViewModel(app) {
    val file: String = checkNotNull(saved["file"])
    val inside: String = saved["inside"] ?: ""
    val work: FileWork = (app as KamiroApp).work
    private val views = (app as KamiroApp).settings.folderViews

    var selection by mutableStateOf(Selection())
    /** Something is being taken out, to look at it. */
    var isOpening by mutableStateOf(false)
        private set
    /** What was opened last. */
    var looked by mutableStateOf(emptyList<FileItem>())
        private set
    private var opening: Job? = null
    val state: StateFlow<ZipState> field = MutableStateFlow<ZipState>(ZipState.Loading)

    init {
        viewModelScope.launch(Dispatchers.IO) { state.value = read() }
    }

    private fun read(): ZipState = try {
        val book = work.book(file)
        val here = book.list(inside)
        val sizes = here.filter { it.isFolder }.associate { pathOf(it) to book.weigh(book.under(it.path)) }
        // As a folder without a view of its own, but always a list: there are no pictures to show.
        val view = views.value.run { default.copy(showHidden = showHidden, shownAs = ShownAs.List) }
        val items = here.map { FileItem(pathOf(it), it.name, it.isFolder, it.size, it.modified) }
        ZipState.Shown(
            view.arrange(items, size = { sizes[it.path] ?: it.size }),
            here.filter { it.isFolder }.associate { pathOf(it) to book.list(it.path).size }, sizes, book.goesOutside,
        )
    } catch (error: IOException) {
        AppLog.w("Zip", "Can't read ${file.substringAfterLast('/')}", error)
        if (reasonOf(error) == Reason.Gone) ZipState.Gone else ZipState.Damaged
    }

    private fun pathOf(item: ZipItem) = "$file/${item.path}"

    fun insideOf(item: FileItem): String = item.path.removePrefix("$file/")

    /** Copies of the files, to look at or to share. A new call gives up on the one before. */
    fun lookAt(items: List<FileItem>, then: (List<FileItem>) -> Unit) {
        opening?.cancel()
        opening = viewModelScope.launch {
            isOpening = true
            try {
                val paths = items.mapTo(HashSet(), ::insideOf)
                val chosen = withContext(Dispatchers.IO) { work.book(file).list(inside).filter { it.path in paths } }
                work.lookAt(file, chosen)?.let {
                    looked = it
                    then(it)
                }
            } catch (error: IOException) {
                AppLog.w("Zip", "The zip went away", error)
                state.value = ZipState.Gone
            } finally {
                isOpening = false
            }
        }
    }
}
