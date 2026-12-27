package io.github.matguitarist.kamiro.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FileItem

/**
 * [count] is how many items a folder holds, once known. [marked] draws the eye to an item someone asked to see, [cut]
 * dims one that waits to be moved. [place] is the folder it's in, where that isn't plain.
 */
@Composable
fun ItemRow(
    item: FileItem, count: Int?, marked: Boolean, selected: Boolean, cut: Boolean, selecting: Boolean, onClick: () -> Unit, onSelect: () -> Unit,
    place: String? = null,
) {
    val back by animateColorAsState(
        if (marked || selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface, label = "back",
    )
    val date = whenText(item.modified)
    val amount = when {
        !item.isFolder -> sizeText(item.size)
        count != null -> pluralStringResource(R.plurals.items, count, count)
        else -> null
    }
    val spoken = listOfNotNull(item.name, kindText(item), amount, date, place).joinToString()
    val select = stringResource(R.string.select)
    Row(
        Modifier
            .fillMaxWidth()
            .background(back)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                if (selecting) this.selected = selected
                // The finger's own way is in ItemList: this one is for TalkBack.
                onLongClick(select) { onSelect(); true }
            }
            .testTag("item")
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .alpha(if (cut) 0.45f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) CheckMark() else ItemIcon(item)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).clearAndSetSemantics { }) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(
                listOfNotNull(date, amount, place).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun CheckMark() {
    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), Alignment.Center) {
        Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
fun ItemIcon(item: FileItem, modifier: Modifier = Modifier.size(40.dp)) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.clip(MaterialTheme.shapes.medium)
            .background(if (item.isFolder) colors.primaryContainer else colors.surfaceContainerHigh),
        Alignment.Center,
    ) {
        Icon(item.icon, null, Modifier.size(24.dp), tint = if (item.isFolder) colors.onPrimaryContainer else colors.onSurfaceVariant)
    }
}
