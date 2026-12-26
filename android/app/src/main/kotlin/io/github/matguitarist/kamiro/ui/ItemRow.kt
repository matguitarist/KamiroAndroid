package io.github.matguitarist.kamiro.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FileItem

/** What can be done with an item in a list. */
class ItemActions(
    val open: (FileItem) -> Unit,
    val openWith: (FileItem) -> Unit,
    val share: (FileItem) -> Unit,
    val copyPath: (FileItem) -> Unit,
)

/** [count] is how many items a folder holds, once known. [marked] draws the eye to an item someone asked to see. */
@Composable
fun ItemRow(item: FileItem, count: Int?, marked: Boolean, menuOpen: Boolean, actions: ItemActions) {
    var menu by remember { mutableStateOf(menuOpen) }
    val back by animateColorAsState(
        if (marked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface, label = "marked",
    )
    val date = whenText(item.modified)
    val amount = when {
        !item.isFolder -> sizeText(item.size)
        count != null -> pluralStringResource(R.plurals.items, count, count)
        else -> null
    }
    val spoken = listOfNotNull(item.name, kindText(item), amount, date).joinToString()
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .background(back)
                .combinedClickable(
                    onLongClickLabel = stringResource(R.string.more),
                    onLongClick = { menu = true },
                    onClick = { actions.open(item) },
                )
                .semantics(mergeDescendants = true) { contentDescription = spoken }
                .testTag("item")
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemIcon(item)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).clearAndSetSemantics { }) {
                Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(
                    listOfNotNull(date, amount).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        DropdownMenu(menu, { menu = false }, offset = DpOffset(72.dp, 0.dp)) {
            @Composable
            fun Choice(text: Int, tag: String, act: (FileItem) -> Unit) =
                DropdownMenuItem({ Text(stringResource(text)) }, { menu = false; act(item) }, Modifier.testTag(tag))
            if (!item.isFolder) {
                Choice(R.string.open_with, "open-with", actions.openWith)
                Choice(R.string.share, "share", actions.share)
            }
            Choice(R.string.copy_path, "copy-path", actions.copyPath)
        }
    }
}

@Composable
private fun ItemIcon(item: FileItem) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(MaterialTheme.shapes.medium)
            .background(if (item.isFolder) colors.primaryContainer else colors.surfaceContainerHigh),
        Alignment.Center,
    ) {
        Icon(item.icon, null, Modifier.size(24.dp), tint = if (item.isFolder) colors.onPrimaryContainer else colors.onSurfaceVariant)
    }
}
