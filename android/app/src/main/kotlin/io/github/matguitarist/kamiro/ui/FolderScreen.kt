package io.github.matguitarist.kamiro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.model.Crumbs
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.StorageRoot
import io.github.matguitarist.kamiro.system.OpenFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One folder: its address, then what's in it. [show] is a file to bring into view; [page] a state for screenshots. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(
    show: String?,
    page: String?,
    onBack: () -> Unit,
    onOpenFolder: (path: String, show: String?) -> Unit,
    model: FolderViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by model.state.collectAsStateWithLifecycle()
    val view by model.view.collectAsStateWithLifecycle()
    var sorting by rememberSaveable { mutableStateOf(page == "browse-sort") }
    var typing by rememberSaveable { mutableStateOf(page == "address-edit") }
    var pathMenu by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var noApp by remember { mutableStateOf<FileItem?>(null) }
    var naming by remember { mutableStateOf<NameRequest?>(null) }
    var making by remember { mutableStateOf(false) }
    var unshared by remember { mutableStateOf(false) }

    val work = model.work
    val waiting by work.waiting.collectAsStateWithLifecycle()
    val undoable by work.undoable.collectAsStateWithLifecycle()
    val reveal by work.reveal.collectAsStateWithLifecycle()
    val items = (state as? FolderState.Shown)?.items.orEmpty()
    val selection = remember(model.selection, items) { model.selection.within(items) }
    val chosen = remember(selection, items) { selection.items(items) }
    val cut = remember(waiting) { waiting.filter { it.way == Way.Move }.mapTo(HashSet()) { it.path } }
    val bars = LocalBars.current
    fun leave() { model.selection = Selection() }
    BackHandler(!selection.isEmpty) { leave() }
    if (!selection.isEmpty) {
        DisposableEffect(bars) {
            bars.taken = true
            onDispose { bars.taken = false }
        }
    }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }

    val storageName = stringResource(R.string.internal_storage)
    val crumbs = remember(model.path, storageName) { Crumbs.of(model.path, listOf(StorageRoot(Storage.home, storageName))) }

    fun open(item: FileItem, choose: Boolean = false) {
        if (item.isFolder) return onOpenFolder(item.path, null)
        scope.launch { if (!OpenFile.open(context, item, model.typeOf(item), choose)) noApp = item }
    }
    fun share(items: List<FileItem>) {
        scope.launch { if (OpenFile.share(context, items, model.typeOf(items))) leave() else unshared = true }
    }

    Scaffold(
        topBar = {
            Column {
                if (!selection.isEmpty) SelectionTopBar(chosen, ::leave) { model.selection = selection.all(items) }
                else TopAppBar(
                    title = {
                        Text(crumbs.last().name, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    },
                    navigationIcon = {
                        IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
                    },
                    actions = {
                        Box {
                            IconButton({ making = true }, Modifier.testTag("new")) {
                                Icon(Icons.Outlined.Add, stringResource(R.string.new_item))
                            }
                            NewMenu(making, { making = false }) { new ->
                                scope.launch { naming = new.copy(name = work.freeName(new.name, model.path, new.isFolder)) }
                            }
                        }
                        IconButton({ sorting = true }, Modifier.testTag("sort")) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, stringResource(R.string.view_options))
                        }
                        Box {
                            IconButton({ pathMenu = true }, Modifier.testTag("more")) {
                                Icon(Icons.Outlined.MoreVert, stringResource(R.string.more))
                            }
                            PathMenu(
                                pathMenu, { pathMenu = false }, { OpenFile.copyText(context, model.path) }, { typing = true },
                                undoable?.let { done -> stringResource(done.deed.undoLabel) to { work.undo(done) } },
                            )
                        }
                    },
                    // The address and the list belong with the title: no line or tint between them.
                    colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
                )
                AddressBar(
                    crumbs = crumbs,
                    path = model.path,
                    typing = typing,
                    onTyping = { typing = it },
                    onOpen = { if (it != model.path) onOpenFolder(it, null) },
                    onCopy = { OpenFile.copyText(context, model.path) },
                    onGo = { text ->
                        when (val target = model.follow(text)) {
                            is PathTarget.Folder -> {
                                typing = false
                                if (target.path != model.path || target.show != null) onOpenFolder(target.path, target.show)
                                true
                            }
                            PathTarget.Nowhere -> false
                        }
                    },
                )
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    model.refresh()
                    refreshing = false
                }
            },
            modifier = Modifier.fillMaxSize().padding(top = insets.calculateTopPadding()),
        ) {
            when (val now = state) {
                FolderState.Loading -> Waiting()
                FolderState.Closed -> Message(Icons.Outlined.Lock, stringResource(R.string.folder_closed))
                FolderState.Gone -> Message(Icons.Outlined.FolderOff, stringResource(R.string.folder_gone))
                is FolderState.Shown ->
                    if (now.items.isEmpty()) {
                        Message(Icons.Outlined.FolderOpen, stringResource(R.string.folder_empty))
                    } else {
                        ItemList(
                            now.items, model.counts, view.showHidden, selection, cut, bars.room,
                            show = reveal?.takeIf { it.substringBeforeLast('/') == model.path } ?: show,
                            onShown = work::revealed,
                            onOpen = { open(it) },
                            onSelect = { model.selection = it },
                            onCount = { model.count(it, view.showHidden) },
                        )
                    }
            }
        }
        if (!selection.isEmpty) {
            SelectionBar(
                chosen, Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                onCut = { work.cut(chosen); leave() },
                onCopy = { work.copy(chosen); leave() },
                onShare = { share(chosen) },
                onTrash = { work.toTrash(chosen); leave() },
                onOpenWith = { open(chosen.first(), choose = true); leave() },
                onRename = { naming = renaming(chosen.first(), context.getString(R.string.rename)) },
                onCopyPath = { OpenFile.copyText(context, chosen.joinToString("\n") { it.path }); leave() },
            )
        }
        }
    }

    if (sorting) ViewSheet(view, model::show) { sorting = false }
    noApp?.let { item ->
        NoAppDialog(
            onDismiss = { noApp = null },
            onText = { noApp = null; OpenFile.open(context, item, OpenFile.TEXT) },
            onShare = { noApp = null; share(listOf(item)) },
        )
    }
    naming?.let { asked ->
        NameDialog(
            asked,
            check = { work.checkName(it, model.path, asked.current) },
            onName = { name ->
                val renamed = asked.current?.let { path -> items.firstOrNull { it.path == path } }
                if (asked.current == null) work.make(model.path, name, asked.isFolder)
                else if (renamed == null) Reason.Gone
                else work.rename(renamed, name).also { if (it == null) leave() }
            },
            onClose = { naming = null },
        )
    }
    if (unshared) {
        AlertDialog(
            onDismissRequest = { unshared = false },
            text = { Text(stringResource(R.string.share_failed)) },
            confirmButton = { TextButton({ unshared = false }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

/** Nothing for half a second, then a spinner: most folders answer sooner. */
@Composable
private fun Waiting() {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(500)
        late = true
    }
    Box(Modifier.fillMaxSize(), Alignment.Center) { if (late) CircularProgressIndicator() }
}

/** Why there's no list. It can still be pulled to refresh. */
@Composable
fun Message(icon: ImageVector, text: String) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillParentMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(1f))
                Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(16.dp))
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.weight(2f))
            }
        }
    }
}

@Composable
private fun NoAppDialog(onDismiss: () -> Unit, onText: () -> Unit, onShare: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.no_app)) },
        text = { Text(stringResource(R.string.no_app_hint)) },
        confirmButton = { TextButton(onText, Modifier.testTag("as-text")) { Text(stringResource(R.string.open_as_text)) } },
        dismissButton = { TextButton(onShare) { Text(stringResource(R.string.share)) } },
    )
}
