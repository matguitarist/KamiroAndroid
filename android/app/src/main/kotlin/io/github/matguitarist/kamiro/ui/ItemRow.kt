package io.github.matguitarist.kamiro.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind

/** "Notes.txt, TXT, 12 KB, yesterday": what TalkBack reads, whichever way the item is shown. */
@Composable
private fun spokenText(item: FileItem, state: ItemState, amounts: List<String>, date: String): String =
    (listOf(item.name, kindText(item)) + amounts + listOfNotNull(date.ifEmpty { null }, state.place)).joinToString()

/** How many items a folder holds and what they weigh, or a file's size. */
@Composable
private fun amounts(item: FileItem, state: ItemState): List<String> = listOfNotNull(
    if (item.isFolder) state.count?.let { pluralStringResource(R.plurals.items, it, it) } else null,
    // An empty folder has said so already.
    state.size?.takeIf { it > 0 || !item.isFolder }?.let { sizeText(it) },
)

@Composable
private fun backOf(state: ItemState) = animateColorAsState(
    if (state.marked || state.selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface, label = "back",
)

/** A tap, and what TalkBack says and does. The finger's own way to select is in ItemList. */
@Composable
private fun Modifier.asItem(spoken: String, state: ItemState, onClick: () -> Unit, onSelect: () -> Unit): Modifier {
    val select = stringResource(R.string.select)
    return onPreviewKeyEvent { key ->
        // Enter opens, as a tap does; Space selects.
        (key.key == Key.Spacebar).also { if (it && key.type == KeyEventType.KeyDown) onSelect() }
    }.clickable(onClick = onClick)
        .semantics(mergeDescendants = true) {
            contentDescription = spoken
            if (state.selecting) selected = state.selected
            onLongClick(select) { onSelect(); true }
        }
        .testTag("item")
}

@Composable
fun ItemRow(item: FileItem, state: ItemState, onClick: () -> Unit, onSelect: () -> Unit) {
    val back by backOf(state)
    val date = whenText(item.modified)
    val amounts = amounts(item, state)
    Row(
        Modifier
            .fillMaxWidth()
            .background(back)
            .asItem(spokenText(item, state, amounts, date), state, onClick, onSelect)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .alpha(if (state.cut) 0.45f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.selected) CheckMark(Modifier.size(40.dp)) else Thumbnail(item, Modifier.size(40.dp), iconPart = 0.6f)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).clearAndSetSemantics { }) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val about = (listOfNotNull(date.ifEmpty { null }) + amounts + listOfNotNull(state.place)).joinToString(" · ")
            if (about.isNotEmpty()) Text(
                about,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** An item as an icon: its picture and its name. */
@Composable
fun ItemCell(item: FileItem, state: ItemState, big: Boolean, onClick: () -> Unit, onSelect: () -> Unit) {
    val back by backOf(state)
    Column(
        Modifier
            .clip(MaterialTheme.shapes.large)
            .background(back)
            .asItem(spokenText(item, state, amounts(item, state), whenText(item.modified)), state, onClick, onSelect)
            .padding(4.dp)
            .alpha(if (state.cut) 0.45f else 1f),
    ) {
        Box {
            Thumbnail(item, Modifier.fillMaxWidth().aspectRatio(1f), big)
            if (item.kind == Kind.Video) PlayMark(Modifier.align(Alignment.BottomEnd))
            if (state.selected) CheckMark(Modifier.padding(6.dp).size(28.dp))
        }
        Text(
            item.name, Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp).clearAndSetSemantics { },
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun CheckMark(modifier: Modifier) {
    Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary), Alignment.Center) {
        Icon(Icons.Outlined.Check, null, Modifier.fillMaxSize(0.6f), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

/** What the item is, drawn: [part] of the tile. */
@Composable
fun ItemIcon(item: FileItem, modifier: Modifier = Modifier.size(40.dp), part: Float = 0.6f) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.clip(MaterialTheme.shapes.medium)
            .background(if (item.isFolder) colors.primaryContainer else colors.surfaceContainerHigh),
        Alignment.Center,
    ) {
        Icon(item.icon, null, Modifier.fillMaxSize(part), tint = if (item.isFolder) colors.onPrimaryContainer else colors.onSurfaceVariant)
    }
}
