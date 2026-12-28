package io.github.matguitarist.kamiro.ui

import androidx.compose.ui.platform.LocalResources
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.Android
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.files.Incoming
import io.github.matguitarist.kamiro.model.Crumbs
import io.github.matguitarist.kamiro.model.StorageRoot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where to save what another app shares. It stays until all is saved: the files are lent only for as long as that. */
@Composable
fun SaveScreen(items: List<Incoming>, onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val work = (context.applicationContext as KamiroApp).work
    val scope = rememberCoroutineScope()
    var saving by rememberSaveable { mutableStateOf(false) }
    if (!saving) {
        val title = items.singleOrNull()?.let { stringResource(R.string.save_one, it.name) } ?: pluralStringResource(R.plurals.save_title, items.size, items.size)
        DestinationSheet(
            Sending(title, stringResource(R.string.save_here), null, true) { folder ->
                saving = true
                scope.launch {
                    if (work.save(items, folder)) {
                        // The page goes away with its message: Android says it instead.
                        work.news.value?.let(work::said)
                        val name = Crumbs.of(folder, listOf(StorageRoot(Storage.home, resources.getString(R.string.internal_storage)))).last().name
                        Toast.makeText(context, resources.getString(R.string.saved_in, name), Toast.LENGTH_LONG).show()
                    } else {
                        work.problem.first { it == null }
                    }
                    onClose()
                }
            },
            work, onSent = {},
        ) { if (!saving) onClose() }
    }
    CompositionLocalProvider(LocalBars provides remember { BottomBars() }) { WorkOverlay(work, folder = null, pasteBar = false) }
}
