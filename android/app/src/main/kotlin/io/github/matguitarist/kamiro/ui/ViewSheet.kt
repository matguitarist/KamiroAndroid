package io.github.matguitarist.kamiro.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.IconSize
import io.github.matguitarist.kamiro.model.ShownAs
import io.github.matguitarist.kamiro.model.SortBy
import kotlin.math.roundToInt

@get:StringRes
private val SortBy.label: Int
    get() = when (this) {
        SortBy.Name -> R.string.sort_name
        SortBy.Date -> R.string.sort_date
        SortBy.Size -> R.string.sort_size
        SortBy.Kind -> R.string.sort_kind
    }

/** The way it goes: "A to Z", "Newest first"… */
@StringRes
private fun way(sort: SortBy, reversed: Boolean): Int = when (sort) {
    SortBy.Name, SortBy.Kind -> if (reversed) R.string.z_to_a else R.string.a_to_z
    SortBy.Date -> if (reversed) R.string.oldest_first else R.string.newest_first
    SortBy.Size -> if (reversed) R.string.smallest_first else R.string.largest_first
}

/**
 * How a list is shown. It changes behind the sheet, so that stays open. [folders] adds what only folders have;
 * [onDefault] shows the others this way, and [onForget] shows this one like the others again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewSheet(
    view: FolderView, onChange: (FolderView) -> Unit, folders: Boolean = true, onDefault: (() -> Unit)? = null, onForget: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.tagged().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            ShownAsChoice(view, onChange)
            Text(
                stringResource(R.string.sort_by),
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Column(Modifier.selectableGroup()) {
                SortBy.entries.forEach { sort ->
                    val chosen = sort == view.sortBy
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(chosen, role = Role.RadioButton) { onChange(view.choosing(sort)) }
                            .testTag("sort-${sort.name}")
                            .heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(chosen, null)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(stringResource(sort.label), style = MaterialTheme.typography.bodyLarge)
                            if (chosen) {
                                Text(
                                    stringResource(way(sort, view.reversed)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (folders) {
                HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                SwitchRow(R.string.folders_on_top, view.foldersOnTop) { onChange(view.copy(foldersOnTop = it)) }
                SwitchRow(R.string.show_hidden, view.showHidden) { onChange(view.copy(showHidden = it)) }
            }
            if (onDefault != null) TextButton(onDefault, Modifier.padding(horizontal = 12.dp).testTag("view-default")) { Text(stringResource(R.string.view_default)) }
            if (onForget != null) TextButton(onForget, Modifier.padding(horizontal = 12.dp).testTag("view-forget")) { Text(stringResource(R.string.view_forget)) }
        }
    }
}

/** List or icons, and how big those are. */
@Composable
private fun ShownAsChoice(view: FolderView, onChange: (FolderView) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        ShownAs.entries.forEachIndexed { at, way ->
            SegmentedButton(
                way == view.shownAs, { onChange(view.copy(shownAs = way)) }, SegmentedButtonDefaults.itemShape(at, ShownAs.entries.size),
                Modifier.testTag("shown-${way.name}"),
                icon = { Icon(if (way == ShownAs.List) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView, null, Modifier.size(18.dp)) },
            ) { Text(stringResource(if (way == ShownAs.List) R.string.shown_list else R.string.shown_icons)) }
        }
    }
    if (view.shownAs != ShownAs.Icons) return
    val label = stringResource(R.string.icon_size)
    Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.padding(end = 16.dp).clearAndSetSemantics { }, style = MaterialTheme.typography.bodyLarge)
        Slider(
            view.iconSize.ordinal.toFloat(), { onChange(view.copy(iconSize = IconSize.entries[it.roundToInt()])) },
            Modifier.weight(1f).semantics { contentDescription = label }.testTag("icon-size"),
            valueRange = 0f..IconSize.entries.lastIndex.toFloat(), steps = IconSize.entries.size - 2,
        )
    }
}

@Composable
private fun SwitchRow(@StringRes text: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(text), Modifier.weight(1f).padding(end = 16.dp), style = MaterialTheme.typography.bodyLarge)
        Switch(on, null)
    }
}
