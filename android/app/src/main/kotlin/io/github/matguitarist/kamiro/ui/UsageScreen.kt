package io.github.matguitarist.kamiro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.Crumbs
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.UsagePart
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.flow.first

/** What fills a folder, the biggest first. A folder opens a page of its own; anything can go to the trash from here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageScreen(pages: Pages, onBack: () -> Unit, onOpenTrash: () -> Unit, model: UsageViewModel = viewModel()) {
    val work = model.work
    val state by model.state.collectAsStateWithLifecycle()
    val shown = state as? UsageState.Shown
    val parts = shown?.parts.orEmpty()
    val items = remember(parts) { parts.mapNotNull { it.item }.filterNot { work.isInTrash(it.path) } }
    val selection = remember(model.selection, items) { model.selection.within(items) }
    val chosen = remember(selection, items) { selection.items(items) }
    val actions = rememberItemActions(work, null, pages)
    val roots = rememberRoots()
    val crumbs = remember(model.path, roots) { Crumbs.of(model.path, roots) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }
    fun leave() { model.selection = Selection() }
    BackHandler(!selection.isEmpty) { leave() }

    WithPreview(work, actions, items) { behind ->
        Scaffold(
            behind,
            topBar = {
                Column {
                    if (!selection.isEmpty) SelectionTopBar(chosen, parts.mapNotNull { part -> part.item?.let { it.path to part.bytes } }.toMap(), ::leave) { model.selection = selection.all(items) }
                    else TopAppBar(
                        title = { Text(stringResource(R.string.disk_usage), Modifier.semantics { heading() }) },
                        navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                        colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
                    )
                    CrumbRow(crumbs, onOpen = { if (it != model.path) pages.usage(it) })
                }
            },
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(top = insets.calculateTopPadding())) {
                when (state) {
                    UsageState.Measuring -> Measuring()
                    UsageState.Gone -> Message(Icons.Outlined.FolderOff, stringResource(R.string.folder_gone))
                    is UsageState.Shown -> if (parts.isEmpty()) Message(Icons.Outlined.FolderOpen, stringResource(R.string.folder_empty)) else {
                        val bottom = 16.dp + LocalBars.current.room + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        LazyColumn(Modifier.fillMaxSize().testTag("usage"), contentPadding = PaddingValues(bottom = bottom)) {
                            item(key = "total") { Total(checkNotNull(shown)) }
                            items(parts, key = { it.item?.path ?: "apps" }) { part ->
                                val item = part.item
                                when {
                                    item == null -> PartRow(part, stringResource(R.string.usage_apps), stringResource(R.string.usage_apps_hint))
                                    work.isInTrash(item.path) -> PartRow(part, stringResource(R.string.trash), onClick = onOpenTrash)
                                    else -> PartRow(
                                        part, item.name, isSelected = item in selection, selecting = !selection.isEmpty,
                                        onHold = { model.selection = selection.toggling(item) },
                                        onClick = {
                                            if (!selection.isEmpty) model.selection = selection.toggling(item)
                                            else if (item.isFolder) pages.usage(item.path) else actions.open(item)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                if (!selection.isEmpty) ChosenBar(work, actions, chosen, ::leave, inSearch = true)
            }
        }
    }
    ItemDialogs(work, actions, ::leave)
}

@Composable
private fun Measuring() {
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        LinearProgressIndicator(Modifier.widthIn(max = 240.dp).clearAndSetSemantics { })
        Text(stringResource(R.string.usage_measuring), Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Total(shown: UsageState.Shown) {
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 12.dp)) {
        val room = shown.room
        Text(
            if (room == null) stringResource(R.string.usage_total, sizeText(shown.total)) else stringResource(R.string.usage_used, sizeText(shown.total), sizeText(room.total)),
            Modifier.testTag("usage-total"), style = MaterialTheme.typography.titleLarge,
        )
        if (shown.partial) Text(
            stringResource(R.string.usage_partial), Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One part: what it is, how big, and a bar for its share of the whole. */
@Composable
private fun PartRow(
    part: UsagePart, name: String, hint: String? = null, isSelected: Boolean = false, selecting: Boolean = false,
    onHold: (() -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val locale = LocalConfiguration.current.locales[0]
    val percent = remember(part.share, locale) { percentText(part.share, locale) }
    val size = stringResource(R.string.usage_share, sizeText(part.bytes), percent)
    val select = stringResource(R.string.select)
    val spoken = listOfNotNull(name, size, hint).joinToString()
    Row(
        Modifier.fillMaxWidth()
            .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .then(if (onClick == null) Modifier else Modifier.combinedClickable(onLongClick = onHold, onLongClickLabel = select, onClick = onClick))
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                if (selecting) selected = isSelected
            }
            .testTag("item").heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val item = part.item
        when {
            isSelected -> CheckMark(Modifier.size(40.dp))
            item != null -> Thumbnail(item, Modifier.size(40.dp), iconPart = 0.6f)
            else -> Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) {
                Icon(Icons.Outlined.Android, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).clearAndSetSemantics { }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Spacer(Modifier.width(12.dp))
                Text(size, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                Box(
                    Modifier.fillMaxWidth(part.share.coerceIn(0.01f, 1f)).fillMaxHeight().clip(CircleShape)
                        .background(if (item == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary),
                )
            }
            if (hint != null) Text(hint, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "34%", "4.2%", "<0.1%". Rounded down, so nothing says 100% beside something else. */
private fun percentText(share: Float, locale: Locale): String {
    val format = NumberFormat.getPercentInstance(locale).apply {
        maximumFractionDigits = if (share < 0.1f || share > 0.99f) 1 else 0
        roundingMode = RoundingMode.DOWN
    }
    return if (share < 0.001f) "<" + format.format(0.001) else format.format(share)
}
