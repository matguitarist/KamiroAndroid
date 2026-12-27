package io.github.matguitarist.kamiro.ui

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
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Smartphone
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
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.DefaultPin
import io.github.matguitarist.kamiro.data.Room
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import io.github.matguitarist.kamiro.model.KindGroup
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Since
import io.github.matguitarist.kamiro.work.FileWork

private val DefaultPin.icon: ImageVector
    get() = when (this) {
        DefaultPin.Downloads -> Icons.Outlined.Download
        DefaultPin.Pictures -> Icons.Outlined.Image
        DefaultPin.Documents -> Icons.Outlined.Description
        DefaultPin.Music -> Icons.Outlined.MusicNote
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    work: FileWork,
    onOpenFolder: (path: String, show: String?) -> Unit,
    onRead: (path: String) -> Unit,
    onSearch: (SearchQuery) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    model: HomeViewModel = viewModel(),
) {
    val context = LocalContext.current
    var pins by remember { mutableStateOf(Storage.pins()) }
    var room by remember { mutableStateOf(Storage.room(context)) }
    val trashed by work.trashed.collectAsStateWithLifecycle()
    val recent by model.recent.collectAsStateWithLifecycle()
    val actions = rememberItemActions(work, null, onOpenFolder, onRead)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }
    LifecycleResumeEffect(Unit) {
        pins = Storage.pins()
        room = Storage.room(context)
        work.refreshTrash()
        onPauseOrDispose { }
    }
    WithPreview(work, actions, recent) { behind ->
    Scaffold(
        behind,
        topBar = {
            TopAppBar(
                title = { Text("Kamiro", Modifier.semantics { heading() }) },
                actions = {
                    IconButton(onOpenSettings, Modifier.testTag("settings")) {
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
            if (pins.isNotEmpty()) {
                SectionTitle(stringResource(R.string.pinned))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pins.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { PinTile(it, Modifier.weight(1f)) { onOpenFolder(it.path, null) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            SectionTitle(stringResource(R.string.locations))
            StorageTile(room) { onOpenFolder(Storage.home, null) }
            Spacer(Modifier.size(8.dp))
            TrashTile(trashed.size, onOpenTrash)
            Spacer(Modifier.size(LocalBars.current.room))
        }
    }
    }
    ItemDialogs(actions) { }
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
private fun FittingText(text: String, style: TextStyle) = Text(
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
private fun PinTile(pin: DefaultPin, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.testTag("pin-${pin.name}"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(pin.icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            FittingText(stringResource(pin.label), MaterialTheme.typography.titleSmall)
        }
    }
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

@Composable
private fun StorageTile(room: Room?, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth().testTag("storage"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Smartphone, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.internal_storage), style = MaterialTheme.typography.titleMedium)
                if (room != null && room.total > 0) {
                    Spacer(Modifier.size(8.dp))
                    LinearProgressIndicator(
                        progress = { 1f - room.free.toFloat() / room.total },
                        // The line below says it in numbers.
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.room, sizeText(room.free), sizeText(room.total)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
