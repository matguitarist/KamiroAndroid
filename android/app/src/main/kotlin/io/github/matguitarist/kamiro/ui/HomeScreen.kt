package io.github.matguitarist.kamiro.ui

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Add
import io.github.matguitarist.kamiro.model.ServerAddress
import io.github.matguitarist.kamiro.model.Server
import io.github.matguitarist.kamiro.server.ServerPath
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Eject
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Room
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import io.github.matguitarist.kamiro.model.KindGroup
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Since
import io.github.matguitarist.kamiro.system.OpenFile
import io.github.matguitarist.kamiro.work.FileWork
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    work: FileWork,
    pages: Pages,
    page: String?,
    onSearch: (SearchQuery) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
    frame: Modifier = Modifier,
    model: HomeViewModel = viewModel(),
) {
    val context = LocalContext.current
    val app = context.applicationContext as KamiroApp
    val settings = app.settings
    val picking = LocalPicking.current
    val drives by app.drives.all.collectAsStateWithLifecycle()
    val servers by app.servers.all.collectAsStateWithLifecycle()
    val answering by app.servers.answering.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<Server?>(null) }
    val updates by app.updates.now.collectAsStateWithLifecycle()
    val later by settings.laterUpdate.collectAsStateWithLifecycle()
    var updating by rememberSaveable { mutableStateOf(false) }
    val pins by settings.pins.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(page == "home-edit") }
    var gone by remember { mutableStateOf(emptySet<String>()) }
    var room by remember { mutableStateOf(Storage.room(context)) }
    val trashed by work.trashed.collectAsStateWithLifecycle()
    val recent by model.recent.collectAsStateWithLifecycle()
    val actions = rememberItemActions(work, null, pages)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }
    LifecycleResumeEffect(Unit) {
        room = Storage.room(context)
        app.drives.refresh()
        work.refreshTrash()
        onPauseOrDispose { }
    }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { app.servers.look() } }
    LaunchedEffect(owner) { if (picking == null) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { app.updates.look() } }
    LaunchedEffect(pins, owner) {
        // Again each time Home comes back: a folder can go, and come back.
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { gone = withContext(Dispatchers.IO) { pins.filterNotTo(HashSet()) { ServerPath.isOne(it) || File(it).isDirectory } } }
    }
    BackHandler(editing) { editing = false }
    LocalHalf.current?.TellPreview(actions.previewing != null)
    WithPreview(work, actions, recent) { behind ->
    Scaffold(
        behind.then(frame),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (picking == null) "Kamiro" else stringResource(if (picking.several) R.string.choose_files else R.string.choose_file),
                        Modifier.semantics { heading() },
                    )
                },
                navigationIcon = { if (picking != null) IconButton(onClose) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) } },
                actions = {
                    if (picking == null) IconButton(onOpenSettings, Modifier.testTag("settings")) {
                        Icon(Icons.Outlined.Settings, stringResource(R.string.settings))
                    }
                },
            )
        },
    ) { insets ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(insets).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        ) {
            SearchPill { onSearch(SearchQuery()) }
            updates.found?.takeIf { picking == null && it.version != later }?.let {
                UpdateCard(it.version, onOpen = { updating = true }, onLater = { settings.setLaterUpdate(it.version) })
            }
            if (recent.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.recent)) }
                    TextButton({ onSearch(SearchQuery(since = Since.Month)) }, Modifier.padding(top = 12.dp).offset(x = 12.dp).testTag("see-all")) {
                        Text(stringResource(R.string.see_all))
                    }
                }
                RecentRow(recent) { actions.open(it) }
            }
            SectionTitle(stringResource(R.string.kinds))
            KindGroup.entries.filter { it != KindGroup.Folders }.chunked(3).forEach { three ->
                Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                    three.forEach { KindTile(it, Modifier.weight(1f)) { onSearch(SearchQuery(groups = setOf(it))) } }
                }
            }
            PinnedSection(pins, gone, editing, if (picking == null) ({ on -> editing = on }) else null, settings::changePins) { pages.folder(it, null) }
            SectionTitle(stringResource(R.string.locations))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val name = stringResource(R.string.internal_storage)
                StorageTile(name, Icons.Outlined.Smartphone, room, "storage", onClick = { pages.folder(Storage.home, null) }) {
                    if (picking == null) IconButton({ pages.usage(Storage.home) }, Modifier.testTag("open-usage")) {
                        Icon(Icons.Outlined.DataUsage, stringResource(R.string.disk_usage), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                drives.forEach { drive ->
                    val icon = if (drive.isCard) Icons.Outlined.SdCard else Icons.Outlined.Usb
                    StorageTile(drive.name, icon, drive.room, "drive", drive.isReadOnly, { pages.folder(drive.path, null) }) {
                        if (picking == null) IconButton({ OpenFile.eject(context) }, Modifier.testTag("eject")) {
                            Icon(Icons.Outlined.Eject, stringResource(R.string.eject_named, drive.name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                servers.forEach { server ->
                    ServerTile(
                        server, answering[server.host], canChange = picking == null, onClick = { pages.folder(server.path, null) },
                        onEdit = { pages.server(server.host) }, onRemove = { removing = server },
                    )
                }
                if (picking == null) TrashTile(trashed.size, onOpenTrash)
            }
            if (picking == null) TextButton({ pages.server(null) }, Modifier.padding(top = 4.dp).offset(x = (-12).dp).testTag("add-server")) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.server_add))
            }
            Spacer(Modifier.size(LocalBars.current.room))
        }
    }
    }
    ItemDialogs(work, actions) { }
    if (updating) UpdateSheet(app.updates) { updating = false }
    removing?.let { server ->
        AlertDialog(
            onDismissRequest = { removing = null },
            modifier = Modifier.tagged(),
            title = { Text(stringResource(R.string.server_remove_title, server.name)) },
            text = { Text(stringResource(R.string.server_remove_hint)) },
            confirmButton = { TextButton({ app.servers.forget(server); removing = null }, Modifier.testTag("remove")) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton({ removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** A server, and whether it can be reached: null while it's asked. */
@Composable
private fun ServerTile(server: Server, isThere: Boolean?, canChange: Boolean, onClick: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Surface(onClick, Modifier.fillMaxWidth().testTag("server"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Dns, null, Modifier.size(28.dp), tint = if (isThere == false) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(server.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(
                    if (isThere == false) stringResource(R.string.server_unreachable) else ServerAddress(server.address, server.port).toString(),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (canChange) Box {
                IconButton({ menu = true }, Modifier.testTag("server-more")) {
                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_named, server.name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(menu, { menu = false }, Modifier.tagged()) {
                    DropdownMenuItem({ Text(stringResource(R.string.edit)) }, { menu = false; onEdit() }, Modifier.testTag("edit-server"))
                    DropdownMenuItem({ Text(stringResource(R.string.remove)) }, { menu = false; onRemove() }, Modifier.testTag("remove-server"))
                }
            }
        }
    }
}

/** Looks like the field it opens. */
@Composable
private fun SearchPill(onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth().testTag("search"), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val RECENT = 92.dp

@Composable
private fun RecentRow(items: List<FileItem>, onOpen: (FileItem) -> Unit) {
    val margin = 16.dp
    LazyRow(
        // Past the page's margins, to the edges of the screen.
        Modifier.layout { measurable, constraints ->
            val wide = constraints.maxWidth + (margin * 2).roundToPx()
            val row = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
            layout(constraints.maxWidth, row.height) { row.place(-margin.roundToPx(), 0) }
        }.testTag("recent"),
        contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items, key = { it.path }) { item ->
            val spoken = listOf(item.name, kindText(item), whenText(item.latest)).joinToString()
            Column(
                Modifier.width(RECENT).clip(MaterialTheme.shapes.medium).clickable { onOpen(item) }
                    .semantics(mergeDescendants = true) { contentDescription = spoken }.testTag("recent-item"),
            ) {
                Box {
                    Thumbnail(item, Modifier.size(RECENT))
                    if (item.kind == Kind.Video) PlayMark(Modifier.align(Alignment.BottomEnd))
                }
                Text(
                    item.name, Modifier.padding(vertical = 4.dp).clearAndSetSemantics { },
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                )
            }
        }
    }
}

private val KindGroup.icon: ImageVector
    get() = when (this) {
        KindGroup.Images -> Icons.Outlined.Image
        KindGroup.Videos -> Icons.Outlined.Movie
        KindGroup.Audio -> Icons.Outlined.AudioFile
        KindGroup.Documents -> Icons.Outlined.Description
        KindGroup.Archives -> Icons.Outlined.FolderZip
        KindGroup.Apps -> Icons.Outlined.Android
        KindGroup.Folders -> Icons.Outlined.Folder
    }

@Composable
private fun KindTile(group: KindGroup, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.testTag("open-${group.name}"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.heightIn(min = 64.dp).padding(8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(group.icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(4.dp))
            FittingText(stringResource(group.label), MaterialTheme.typography.labelLarge)
        }
    }
}

/** One line that gets a little smaller rather than cut in two: "Téléchargements" in large type. */
@Composable
fun FittingText(text: String, style: TextStyle) = Text(
    text, style = style, maxLines = 1,
    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
)

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun TrashTile(count: Int, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth().testTag("open-trash"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Delete, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.trash), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (count > 0) {
                Text(
                    pluralStringResource(R.plurals.items, count, count),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A storage and its room, with [button] at the end. */
@Composable
private fun StorageTile(name: String, icon: ImageVector, room: Room?, tag: String, isReadOnly: Boolean = false, onClick: () -> Unit, button: @Composable () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth().testTag(tag), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if (room != null && room.total > 0) {
                    Spacer(Modifier.size(8.dp))
                    LinearProgressIndicator(
                        progress = { 1f - room.free.toFloat() / room.total },
                        // The line below says it in numbers.
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        listOfNotNull(
                            stringResource(R.string.room, sizeText(room.free), sizeText(room.total)),
                            if (isReadOnly) stringResource(R.string.read_only) else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            button()
        }
    }
}
