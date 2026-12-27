package io.github.matguitarist.kamiro.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.SortBy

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

/** How a list is shown. It changes behind the sheet, so that stays open. [folders] adds what only folders have. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewSheet(view: FolderView, onChange: (FolderView) -> Unit, folders: Boolean = true, onClose: () -> Unit) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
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
        }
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
