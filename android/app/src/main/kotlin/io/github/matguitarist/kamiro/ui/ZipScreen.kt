package io.github.matguitarist.kamiro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.Crumbs
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.StorageRoot

/** A zip, like a folder: what's in it opens, or comes out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZipScreen(pages: Pages, page: String?, onBack: () -> Unit, model: ZipViewModel = viewModel()) {
    val work = model.work
    val state by model.state.collectAsStateWithLifecycle()
    val shown = state as? ZipState.Shown
    val items = shown?.items.orEmpty()
    val selection = remember(model.selection, items) { model.selection.within(items) }
    val chosen = remember(selection, items) { selection.items(items) }
    val actions = rememberItemActions(work, null, pages)
    // A zip that was in a zip is a copy, in no folder of the phone.
    val isCopy = work.isLook(model.file)
    val name = model.file.substringAfterLast('/')
    val storage = stringResource(R.string.internal_storage)
    val crumbs = remember(storage) {
        val root = if (isCopy) StorageRoot(model.file, name) else StorageRoot(Storage.home, storage)
        Crumbs.of(if (model.inside.isEmpty()) model.file else "${model.file}/${model.inside}", listOf(root))
    }
    fun leave() { model.selection = Selection() }
    fun open(item: FileItem) {
        if (item.isFolder) pages.zip(model.file, model.insideOf(item)) else model.lookAt(listOf(item)) { actions.open(it.single()) }
    }
    BackHandler(!selection.isEmpty) { leave() }
    if (page == "zip-extract") LaunchedEffect(Unit) { actions.extractTo(listOf(model.file)) }

    WithPreview(work, actions, model.looked) { behind ->
        Scaffold(
            behind,
            topBar = {
                Column {
                    if (!selection.isEmpty) SelectionTopBar(chosen, shown?.sizes.orEmpty(), ::leave) { model.selection = selection.all(items) }
                    else TopAppBar(
                        title = { Text(crumbs.last().name, Modifier.testTag("zip-title").semantics { heading() }, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                        navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                        colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
                    )
                    CrumbRow(crumbs, onOpen = { path ->
                        when {
                            path == crumbs.last().path -> Unit
                            path == model.file -> pages.zip(path, "")
                            path.startsWith("${model.file}/") -> pages.zip(model.file, path.removePrefix("${model.file}/"))
                            else -> pages.folder(path, null)
                        }
                    })
                    Looking(model.isOpening)
                    if (shown?.goesOutside == true) Text(
                        stringResource(R.string.zip_outside), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("zip-outside"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(top = insets.calculateTopPadding())) {
                when (state) {
                    ZipState.Loading -> Waiting()
                    ZipState.Damaged -> Message(Icons.Outlined.FolderZip, stringResource(R.string.zip_damaged))
                    ZipState.Gone -> Message(Icons.Outlined.FolderOff, stringResource(R.string.file_gone))
                    is ZipState.Shown -> if (items.isEmpty()) Message(Icons.Outlined.FolderOpen, stringResource(if (model.inside.isEmpty()) R.string.zip_empty else R.string.folder_empty))
                    else CompositionLocalProvider(LocalIconsOnly provides true) {
                        ItemList(
                            items, LIST, shown?.counts.orEmpty(), shown?.sizes.orEmpty(), selection, emptySet(), LocalBars.current.room,
                            show = null, onShown = {}, onOpen = ::open, onSelect = { model.selection = it }, onCount = {}, onIconSize = {},
                        )
                    }
                }
                if (items.isNotEmpty()) {
                    val bars = LocalBars.current
                    bars.Take()
                    // What's chosen, or else all that's here.
                    val only = chosen.map(model::insideOf).ifEmpty { listOf(model.inside).filter { it.isNotEmpty() } }
                    val can = only.isNotEmpty() || shown?.goesOutside != true
                    FloatingBar(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
                        Row(Modifier.padding(4.dp)) {
                            if (!isCopy) BarButton(Icons.Outlined.Unarchive, stringResource(R.string.extract_here), "extract-here", Modifier.weight(1f), enabled = can) {
                                work.extract(listOf(model.file), null, only)
                                leave()
                            }
                            BarButton(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.extract_to), "extract-to", Modifier.weight(1f), enabled = can) {
                                actions.extractTo(listOf(model.file), only)
                            }
                            if (chosen.isNotEmpty()) BarButton(
                                Icons.Outlined.Share, stringResource(R.string.share_short), "share", Modifier.weight(1f),
                                spoken = stringResource(if (Selection.canShare(chosen)) R.string.share_short else R.string.share_folder), enabled = Selection.canShare(chosen),
                            ) { model.lookAt(chosen) { actions.share(it, ::leave) } }
                        }
                    }
                }
            }
        }
    }
    ItemDialogs(work, actions, ::leave)
}

private val LIST = FolderView()
