package io.github.matguitarist.kamiro.ui

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.Android
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.data.FolderContents
import io.github.matguitarist.kamiro.data.FolderReader
import io.github.matguitarist.kamiro.data.FolderSizes
import io.github.matguitarist.kamiro.data.Reloader
import io.github.matguitarist.kamiro.data.Room
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.Usage
import io.github.matguitarist.kamiro.model.UsagePart
import io.github.matguitarist.kamiro.work.FileWork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UsageState {
    data object Measuring : UsageState
    /** [partial]: Android keeps some of the folder closed. [room] is the whole storage's, on its first page. */
    data class Shown(val parts: List<UsagePart>, val total: Long, val partial: Boolean, val room: Room?) : UsageState
    data object Gone : UsageState
}

/** What takes room in one folder. */
class UsageViewModel(app: Application, saved: SavedStateHandle) : AndroidViewModel(app) {
    val path: String = checkNotNull(saved["path"])
    val work: FileWork = (app as KamiroApp).work
    private val sizes: FolderSizes = (app as KamiroApp).sizes
    private val reloader = Reloader { read() }
    val state: StateFlow<UsageState> field = MutableStateFlow<UsageState>(UsageState.Measuring)
    var selection by mutableStateOf(Selection())

    suspend fun watch() = coroutineScope {
        launch { reloader.run() }
        launch { work.changed.collect { reloader.changed() } }
        reloader.changed()
    }

    private suspend fun read() = withContext(Dispatchers.IO) {
        val items = (FolderReader.read(path) as? FolderContents.Items)?.items
        if (items == null) {
            state.value = UsageState.Gone
            return@withContext
        }
        // Coming from the folder above, all is known: it shows at once, and is measured again behind.
        if (items.all { !it.isFolder || sizes.of(it.path) != null }) show(items)
        val start = System.nanoTime()
        sizes.measure(path)
        AppLog.d("Usage", "measured in ${(System.nanoTime() - start) / 1_000_000} ms")
        show(items)
    }

    private fun show(items: List<FileItem>) {
        val known = items.filter { it.isFolder }.mapNotNull { item -> sizes.of(item.path)?.let { item.path to it } }
        // Only the phone's own storage has the apps' share in it.
        val room = if (path == Storage.home) Storage.room(getApplication()) else null
        val parts = Usage.parts(items, known.associate { (path, size) -> path to size.bytes }, room?.let { it.total - it.free })
        state.value = UsageState.Shown(parts, parts.sumOf { it.bytes }, room == null && known.any { it.second.partial }, room)
    }
}
