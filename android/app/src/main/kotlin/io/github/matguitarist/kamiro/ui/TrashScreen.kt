package io.github.matguitarist.kamiro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.work.FileWork
import io.github.matguitarist.kamiro.work.TrashRow

/** What was moved to the trash, the latest first. A tap chooses; deleting asks first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(work: FileWork, onBack: () -> Unit) {
    val rows by work.trashed.collectAsStateWithLifecycle()
    var ids by remember { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf<List<TrashRow>?>(null) }
    val days by (LocalContext.current.applicationContext as KamiroApp).settings.trashDays.collectAsStateWithLifecycle()
    val chosen = rows.filter { it.id in ids }
    val bars = LocalBars.current
    LaunchedEffect(Unit) { work.refreshTrash() }
    BackHandler(chosen.isNotEmpty()) { ids = emptySet() }
    if (chosen.isNotEmpty()) {
        bars.Take()
    }

    Scaffold(
        topBar = {
            if (chosen.isEmpty()) TopAppBar(
                title = { Text(stringResource(R.string.trash), Modifier.semantics { heading() }) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    if (rows.isNotEmpty()) {
                        TextButton({ deleting = rows }, Modifier.testTag("empty-trash")) { Text(stringResource(R.string.empty_trash)) }
                    }
                },
            )
            else TopAppBar(
                title = { Text(pluralStringResource(R.plurals.selected, chosen.size, chosen.size), Modifier.testTag("selected")) },
                navigationIcon = { IconButton({ ids = emptySet() }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear_selection)) } },
                actions = {
                    IconButton({ ids = rows.mapTo(HashSet()) { it.id } }, Modifier.testTag("select-all")) {
                        Icon(Icons.Outlined.SelectAll, stringResource(R.string.select_all))
                    }
                },
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize()) {
            if (rows.isEmpty()) {
                Box(Modifier.padding(insets)) { Message(Icons.Outlined.DeleteOutline, stringResource(R.string.trash_empty)) }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().testTag("trashed"),
                    contentPadding = PaddingValues(top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding() + 16.dp + bars.room),
                ) {
                    item {
                        Text(
                            pluralStringResource(R.plurals.trash_days, days, days), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(rows, key = { it.id }) { row ->
                        val id = row.id
                        TrashItemRow(row, days, id in ids) { ids = if (id in ids) ids - id else ids + id }
                    }
                }
            }
            if (chosen.isNotEmpty()) {
                FloatingBar(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
                    Row(Modifier.padding(4.dp)) {
                        BarButton(Icons.Outlined.RestoreFromTrash, stringResource(R.string.put_back), "put-back", Modifier.weight(1f)) {
                            work.putBack(chosen)
                            ids = emptySet()
                        }
                        BarButton(
                            Icons.Outlined.DeleteForever, stringResource(R.string.delete_short), "delete-now", Modifier.weight(1f),
                            spoken = stringResource(R.string.delete_now),
                        ) {
                            deleting = chosen
                        }
                    }
                }
            }
        }
    }

    deleting?.let { going ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            modifier = Modifier.tagged(),
            title = { Text(pluralStringResource(R.plurals.delete_title, going.size, going.size)) },
            text = { Text(stringResource(R.string.delete_hint)) },
            confirmButton = {
                TextButton({ work.delete(going); deleting = null; ids = emptySet() }, Modifier.testTag("delete")) { Text(stringResource(R.string.delete_short)) }
            },
            dismissButton = { TextButton({ deleting = null }, Modifier.testTag("cancel")) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun TrashItemRow(row: TrashRow, kept: Int, selected: Boolean, onToggle: () -> Unit) {
    val back by animateColorAsState(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface, label = "back")
    val days = row.trashed.daysLeft(System.currentTimeMillis(), kept)
    val left = if (days == 0) stringResource(R.string.last_day) else pluralStringResource(R.plurals.days_left, days, days)
    val from = stringResource(R.string.trash_from, left, row.trashed.origin.parent?.fileName?.toString() ?: "/")
    val spoken = "${row.item.name}, $from"
    Row(
        Modifier.fillMaxWidth().background(back)
            .toggleable(selected) { onToggle() }
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .testTag("item")
            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) CheckMark(Modifier.size(40.dp)) else ItemIcon(row.item)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).clearAndSetSemantics { }) {
            Text(row.item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(
                from, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
