package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Selection

/** "3 selected · 12 MB", once the size of each folder among them is known. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionTopBar(chosen: List<FileItem>, sizes: Map<String, Long>, onClear: () -> Unit, onAll: () -> Unit) {
    val count = pluralStringResource(R.plurals.selected, chosen.size, chosen.size)
    val known = chosen.all { !it.isFolder || it.path in sizes }
    val title = if (!known) count
    else stringResource(R.string.selected_size, count, sizeText(chosen.sumOf { if (it.isFolder) sizes.getValue(it.path) else it.size }))
    TopAppBar(
        title = {
            Text(title, Modifier.testTag("selected").semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = { IconButton(onClear, Modifier.testTag("clear")) { Icon(Icons.Outlined.Close, stringResource(R.string.clear_selection)) } },
        actions = { IconButton(onAll, Modifier.testTag("select-all")) { Icon(Icons.Outlined.SelectAll, stringResource(R.string.select_all)) } },
    )
}

/** What can be done with the chosen items. */
@Composable
fun SelectionBar(
    chosen: List<FileItem>,
    modifier: Modifier,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onTrash: () -> Unit,
    onOpenWith: () -> Unit,
    onRename: () -> Unit,
    onCopyPath: () -> Unit,
    onProperties: () -> Unit,
    onShowInFolder: (() -> Unit)? = null,
) {
    var more by remember { mutableStateOf(false) }
    val one = chosen.singleOrNull()
    val shareable = Selection.canShare(chosen)
    FloatingBar(modifier) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
            BarButton(Icons.Outlined.ContentCut, stringResource(R.string.cut), "cut", Modifier.weight(1f), onClick = onCut)
            BarButton(Icons.Outlined.ContentCopy, stringResource(R.string.copy), "copy", Modifier.weight(1f), onClick = onCopy)
            BarButton(
                Icons.Outlined.Share, stringResource(R.string.share_short), "share", Modifier.weight(1f),
                spoken = if (shareable) stringResource(R.string.share_short) else stringResource(R.string.share_folder),
                enabled = shareable, onClick = onShare,
            )
            BarButton(
                Icons.Outlined.Delete, stringResource(R.string.trash_short), "trash", Modifier.weight(1f),
                spoken = stringResource(R.string.move_to_trash), onClick = onTrash,
            )
            Box(Modifier.weight(1f)) {
                BarButton(Icons.Outlined.MoreVert, stringResource(R.string.more), "selection-more", Modifier.fillMaxWidth()) { more = true }
                DropdownMenu(more, { more = false }, Modifier.tagged()) {
                    @Composable
                    fun Choice(text: Int, tag: String, act: () -> Unit) =
                        DropdownMenuItem({ Text(stringResource(text)) }, { more = false; act() }, Modifier.testTag(tag))
                    if (one != null && onShowInFolder != null) Choice(R.string.show_in_folder, "show-in-folder", onShowInFolder)
                    if (one != null) Choice(R.string.rename, "rename", onRename)
                    if (one != null && !one.isFolder) Choice(R.string.open_with, "open-with", onOpenWith)
                    Choice(R.string.copy_path, "copy-path", onCopyPath)
                    Choice(R.string.properties, "properties-of", onProperties)
                }
            }
        }
    }
}

/** What can be made here. */
@Composable
fun NewMenu(open: Boolean, onClose: () -> Unit, onChoose: (NameRequest) -> Unit) {
    val create = stringResource(R.string.create)
    val untitled = stringResource(R.string.untitled)
    DropdownMenu(open, onClose, Modifier.tagged()) {
        @Composable
        fun Choice(text: Int, tag: String, name: String?, isFolder: Boolean) {
            val title = stringResource(text)
            DropdownMenuItem(
                { Text(title) }, { onClose(); onChoose(NameRequest(title, create, name ?: title, isFolder)) }, Modifier.testTag(tag),
            )
        }
        Choice(R.string.new_folder, "new-folder", null, true)
        Choice(R.string.new_text, "new-text", "$untitled.txt", false)
        Choice(R.string.new_markdown, "new-markdown", "$untitled.md", false)
    }
}

fun renaming(item: FileItem, word: String) = NameRequest(word, word, item.name, item.isFolder, item.path)
