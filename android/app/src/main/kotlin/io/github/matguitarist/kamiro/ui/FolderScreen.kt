package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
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
import io.github.matguitarist.kamiro.model.Crumbs
import io.github.matguitarist.kamiro.model.FileItem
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

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }

    val storageName = stringResource(R.string.internal_storage)
    val crumbs = remember(model.path, storageName) { Crumbs.of(model.path, listOf(StorageRoot(Storage.home, storageName))) }

    fun open(item: FileItem, choose: Boolean = false) {
        if (item.isFolder) return onOpenFolder(item.path, null)
        scope.launch { if (!OpenFile.open(context, item, model.typeOf(item), choose)) noApp = item }
    }
    val actions = ItemActions(
        open = { open(it) },
        openWith = { open(it, choose = true) },
        share = { scope.launch { OpenFile.share(context, it, model.typeOf(it)) } },
        copyPath = { OpenFile.copyText(context, it.path) },
    )

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(crumbs.last().name, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    },
                    navigationIcon = {
                        IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
                    },
                    actions = {
                        IconButton({ sorting = true }, Modifier.testTag("sort")) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, stringResource(R.string.view_options))
                        }
                        Box {
                            IconButton({ pathMenu = true }, Modifier.testTag("more")) {
                                Icon(Icons.Outlined.MoreVert, stringResource(R.string.more))
                            }
                            PathMenu(pathMenu, { pathMenu = false }, { OpenFile.copyText(context, model.path) }, { typing = true })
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
                        ItemList(now.items, view.showHidden, show, page == "item-menu", model, actions)
                    }
            }
        }
    }

    if (sorting) ViewSheet(view, model::show) { sorting = false }
    noApp?.let { item ->
        NoAppDialog(
            onDismiss = { noApp = null },
            onText = { noApp = null; OpenFile.open(context, item, OpenFile.TEXT) },
            onShare = { noApp = null; actions.share(item) },
        )
    }
}

@Composable
private fun ItemList(
    items: List<FileItem>,
    hidden: Boolean,
    show: String?,
    menuOpen: Boolean,
    model: FolderViewModel,
    actions: ItemActions,
) {
    val list = rememberLazyListState()
    var shown by rememberSaveable { mutableStateOf(show == null) }
    var marked by remember { mutableStateOf<String?>(null) }

    // At the top, what arrives above the first row shows; anywhere else, the rows stay under the finger.
    val first = items.first().path
    var top by remember { mutableStateOf(first) }
    if (first != top) {
        if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
        top = first
    }

    LaunchedEffect(items) {
        if (shown) return@LaunchedEffect
        val at = items.indexOfFirst { it.path == show }
        if (at < 0) return@LaunchedEffect
        shown = true
        list.scrollToItem((at - 2).coerceAtLeast(0))
        marked = show
    }
    LaunchedEffect(marked) {
        if (marked != null) {
            delay(2_500)
            marked = null
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().testTag("items"),
        state = list,
        contentPadding = PaddingValues(bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        items(items, key = { it.path }, contentType = { it.isFolder }) { item ->
            if (item.isFolder) {
                LaunchedEffect(item.path, item.modified, hidden) { model.count(item, hidden) }
            }
            ItemRow(item, model.counts[item.path], marked == item.path, menuOpen && item.name == "Backup.zip", actions)
        }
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
private fun Message(icon: ImageVector, text: String) {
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
