package io.github.matguitarist.kamiro.ui

import android.app.Application
import androidx.compose.material.icons.outlined.Android
import androidx.lifecycle.AndroidViewModel
import io.github.matguitarist.kamiro.data.FileIndex
import io.github.matguitarist.kamiro.data.Reloader
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Since
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The files that arrived or changed lately, from Android's index: it's told of every new screenshot and download. */
class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val index = FileIndex(app.contentResolver, Storage.home)
    val recent: StateFlow<List<FileItem>> field = MutableStateFlow(emptyList<FileItem>())
    private val reloader = Reloader { read() }

    suspend fun watch() = coroutineScope {
        launch { reloader.run() }
        launch { index.changes().collect { reloader.changed() } }
        reloader.changed()
    }

    private suspend fun read() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val fits = SearchQuery(since = Since.Month).test(Storage.home, now, showHidden = false)
        recent.value = index.since(now - Since.Month.days * SearchQuery.DAY).filter(fits).sortedByDescending { it.latest }.asSequence()
            // The index can lag behind.
            .filter { File(it.path).exists() }.take(SHOWN).toList()
    }

    private companion object {
        const val SHOWN = 12
    }
}
