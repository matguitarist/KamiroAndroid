package io.github.matguitarist.kamiro.ui

import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import io.github.matguitarist.kamiro.server.ServerPath
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Smartphone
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.model.Crumbs
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.ShownAs
import io.github.matguitarist.kamiro.system.OpenFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One folder: its address, then what's in it. [show] is a file to bring into view; [page] a state for screenshots; [frame] what the page is in, short of its previews. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(
    show: String?,
    page: String?,
    pages: Pages,
    onSearch: (SearchQuery) -> Unit,
    frame: Modifier,
    model: FolderViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by model.state.collectAsStateWithLifecycle()
    val views by model.views.collectAsStateWithLifecycle()
    val chosenView by model.view.collectAsStateWithLifecycle()
    val view = if (page == "icons") chosenView.copy(shownAs = ShownAs.Icons) else chosenView
    var sorting by rememberSaveable { mutableStateOf(page == "browse-sort") }
    var typing by rememberSaveable { mutableStateOf(page == "address-edit") }
    var pathMenu by remember { mutableStateOf(false) }
    val places = rememberDrawerState(if (page == "places") DrawerValue.Open else DrawerValue.Closed)
    var refreshing by remember { mutableStateOf(false) }
    var making by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current

    val work = model.work
    val waiting by work.waiting.collectAsStateWithLifecycle()
    val undoable by work.undoable.collectAsStateWithLifecycle()
    val reveal by work.reveal.collectAsStateWithLifecycle()
    val items = (state as? FolderState.Shown)?.items.orEmpty()
    val selection = remember(model.selection, items) { model.selection.within(items) }
    val chosen = remember(selection, items) { selection.items(items) }
    val cut = remember(waiting) { waiting.filter { it.way == Way.Move }.mapTo(HashSet()) { it.path } }
    val bars = LocalBars.current
    val actions = rememberItemActions(work, model.path, pages)
    val settings = (context.applicationContext as KamiroApp).settings
    val pins by settings.pins.collectAsStateWithLifecycle()
    val picking = LocalPicking.current
    val filter = model.filter
    fun leave() { model.selection = Selection() }
    BackHandler(filter != null) { model.filter = null }
    BackHandler(!selection.isEmpty) { leave() }
    LaunchedEffect(Unit) {
        when (page) {
            "browse-filter" -> model.filter = "no"
            "preview-picture" -> actions.previewing = "${model.path}/Photo wide.jpg"
            "preview-video" -> actions.previewing = "${model.path}/Clip wide.mp4"
        }
    }
    LaunchedEffect(items.isEmpty()) {
        if (items.isNotEmpty()) when (page) {
            "properties" -> actions.properties = items.filter { it.name == "Photo wide.jpg" }
            "copy-to" -> actions.send(items.take(3), Way.Copy)
            "zip-compress" -> actions.compress(items.take(1))
            "rename-items" -> if (!renaming) {
                renaming = true
                actions.rename(items) { }
            }
        }
    }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }

    val isShareList = ServerPath.isShareList(model.path)
    val roots = rememberRoots()
    val crumbs = remember(model.path, roots) { Crumbs.of(model.path, roots) }
    if (picking == null) OnShortcut { shortcut ->
        when (shortcut) {
            Shortcut.Paste -> if (isShareList) return@OnShortcut false else work.paste(model.path)
            Shortcut.Undo -> work.undo()
            Shortcut.SelectAll -> model.selection = selection.all(items)
            Shortcut.Find -> model.filter = filter.orEmpty()
            else -> return@OnShortcut false
        }
        true
    }

    LocalHalf.current?.TellPreview(actions.previewing != null)
    WithPreview(work, actions, items) { behind ->
    WithPlaces(places, model.path, pages, behind.then(frame)) {
    Scaffold(
        topBar = {
            Column {
                if (!selection.isEmpty) SelectionTopBar(chosen, model.sizes, ::leave) { model.selection = selection.all(items) }
                else if (filter != null) TopAppBar(
                    title = { SearchField(filter, stringResource(R.string.filter_hint), focus = true) { model.filter = it } },
                    navigationIcon = {
                        IconButton({ model.filter = null }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.filter_close)) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
                )
                else TopAppBar(
                    title = {
                        Text(crumbs.last().name, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    },
                    navigationIcon = {
                        IconButton({ keyboard?.hide(); scope.launch { places.open() } }, Modifier.testTag("open-places")) { Icon(Icons.Outlined.Menu, stringResource(R.string.places)) }
                    },
                    actions = {
                        IconButton({ model.filter = "" }, Modifier.testTag("filter")) {
                            Icon(Icons.Outlined.Search, stringResource(R.string.filter_hint))
                        }
                        if (picking == null && !isShareList) Box {
                            IconButton({ making = true }, Modifier.testTag("new")) {
                                Icon(Icons.Outlined.Add, stringResource(R.string.new_item))
                            }
                            NewMenu(making, { making = false }, actions::make)
                        }
                        IconButton({ sorting = true }, Modifier.testTag("sort")) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, stringResource(R.string.view_options))
                        }
                        if (picking == null) Box {
                            IconButton({ pathMenu = true }, Modifier.testTag("more")) {
                                Icon(Icons.Outlined.MoreVert, stringResource(R.string.more))
                            }
                            PathMenu(
                                pathMenu, { pathMenu = false }, { OpenFile.copyText(context, model.path) }, { typing = true },
                                undoable?.let { done -> stringResource(done.deed.undoLabel) to { work.undo(done) } },
                                pin = (if (model.path in pins) R.string.unpin else R.string.pin_to_home) to { togglePin(settings, work, model.path) },
                                // Adding up a whole server would take minutes.
                                onUsage = if (model.host == null) ({ pages.usage(model.path) }) else null,
                                onProperties = { scope.launch { model.itself()?.let { actions.properties = listOf(it) } } },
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
                    onOpen = { if (it != model.path) pages.folder(it, null) },
                    onCopy = { OpenFile.copyText(context, model.path) },
                    onGo = { text ->
                        when (val target = model.follow(text)) {
                            is PathTarget.Folder -> {
                                typing = false
                                if (target.path != model.path || target.show != null) pages.folder(target.path, target.show)
                                true
                            }
                            PathTarget.Nowhere -> false
                        }
                    },
                )
                if (!filter.isNullOrBlank() && selection.isEmpty) {
                    TextButton({ onSearch(SearchQuery(filter)) }, Modifier.padding(horizontal = 4.dp).testTag("filter-everywhere")) {
                        Icon(Icons.Outlined.Smartphone, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.filter_everywhere))
                    }
                }
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().hidingKeyboard()) {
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
            val onDrive = model.path.startsWith("/storage/") && !model.path.startsWith(Storage.home)
            when (val now = state) {
                FolderState.Loading -> Waiting()
                is FolderState.Out -> OutOfServer(now.why, model.host.orEmpty(), pages) { scope.launch { model.servers.look() }; scope.launch { model.refresh() } }
                FolderState.Closed -> Message(Icons.Outlined.Lock, stringResource(if (model.host != null) R.string.server_closed else if (roots.any { it.path == model.path }) R.string.drive_closed else R.string.folder_closed))
                FolderState.Gone -> Message(Icons.Outlined.FolderOff, stringResource(if (onDrive && roots.none { model.path.startsWith(it.path) }) R.string.drive_gone else R.string.folder_gone))
                is FolderState.Shown ->
                    if (now.items.isEmpty()) {
                        if (now.isEmpty) Message(Icons.Outlined.FolderOpen, stringResource(R.string.folder_empty))
                        else Message(Icons.Outlined.SearchOff, stringResource(R.string.filter_none))
                    } else {
                        ItemList(
                            now.items, view, model.counts, model.sizes, selection, picking?.unfit(now.items) ?: cut, bars.room,
                            show = reveal?.takeIf { it.substringBeforeLast('/') == model.path } ?: show,
                            onShown = work::revealed,
                            onOpen = { actions.open(it) },
                            onSelect = { if (picking?.several != false) { keyboard?.hide(); model.selection = it } },
                            onCount = { model.count(it, view.showHidden) },
                            onIconSize = { model.show(view.copy(iconSize = it)) },
                            follow = actions.previewing,
                            question = now.filter,
                            onMoving = { model.isMoving = it },
                        )
                    }
            }
        }
        if (!selection.isEmpty) ChosenBar(work, actions, chosen, ::leave)
        }
    }
    }
    }

    if (sorting) {
        val alone = model.path in views.own
        ViewSheet(
            view, model::show,
            onDefault = model::showOthersLikeThis.takeIf { view.saved() != views.default.saved() },
            onForget = model::showLikeOthers.takeIf { alone && views.without(model.path).of(model.path) != view },
        ) { sorting = false }
    }
    ItemDialogs(work, actions, ::leave)
}

/** Nothing for half a second, then a spinner: most folders answer sooner. */
@Composable
fun Waiting() {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(500)
        late = true
    }
    Box(Modifier.fillMaxSize(), Alignment.Center) { if (late) CircularProgressIndicator() }
}

/** Why there's no list, and what to do about it. It can still be pulled to refresh. */
@Composable
fun Message(icon: ImageVector, text: String, action: @Composable () -> Unit = {}) {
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
                action()
                Spacer(Modifier.weight(2f))
            }
        }
    }
}
