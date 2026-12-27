package io.github.matguitarist.kamiro.ui

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.files.RenameBatch
import io.github.matguitarist.kamiro.files.RenameLine
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.RenameRules
import io.github.matguitarist.kamiro.model.RenameRules.Letters
import io.github.matguitarist.kamiro.model.RenameRules.Place
import io.github.matguitarist.kamiro.work.FileWork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The rules, and the names they make. The items are the ones FileWork was given: they don't outlive the app. */
class RenameViewModel(app: Application) : AndroidViewModel(app) {
    val work: FileWork = (app as KamiroApp).work
    val items: List<FileItem> = work.toRename
    var rules by mutableStateOf(RenameRules())
    private val batch = MutableStateFlow<RenameBatch?>(null)

    /** Null until the names already in the folders are read: before that, a taken name can't be seen. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val lines: StateFlow<List<RenameLine>?> = combine(batch, snapshotFlow { rules }, ::Pair)
        .mapLatest { (batch, rules) -> batch?.preview(rules) }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch(Dispatchers.IO) { batch.value = RenameBatch(items) }
    }
}

/** New names for several items: the rules on top, every name below, and nothing changes before Rename. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RenameScreen(onClose: () -> Unit, model: RenameViewModel = viewModel()) {
    val lines by model.lines.collectAsStateWithLifecycle()
    // Android closed Kamiro meanwhile: there's nothing left to rename.
    if (model.items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val changes = lines.orEmpty().count { it.isChanged }
    val problems = lines.orEmpty().count { it.problem != null }
    val bars = LocalBars.current
    bars.Take()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(pluralStringResource(R.plurals.rename_title, model.items.size, model.items.size), Modifier.semantics { heading() }) },
                navigationIcon = { IconButton(onClose) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) } },
                colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).testTag("rename-status")) {
                        val wrong = lines.orEmpty().firstOrNull { it.problem != null }
                        val example = wrong ?: lines.orEmpty().firstOrNull { it.isChanged }
                        Text(
                            when {
                                problems > 0 -> pluralStringResource(R.plurals.rename_problems, problems, problems)
                                changes > 0 -> pluralStringResource(R.plurals.rename_count, changes, changes)
                                else -> stringResource(R.string.rename_none)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (problems > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // The keyboard hides the list: one name shows what the rules do.
                        if (example != null) Text(
                            example.new.ifEmpty { example.item.name }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        { onClose(); model.work.onRenaming(); model.work.renameAll(lines.orEmpty()) }, Modifier.testTag("rename-all"), enabled = changes > 0 && problems == 0,
                    ) { Text(stringResource(R.string.rename)) }
                }
            }
        },
    ) { insets ->
        LazyColumn(Modifier.fillMaxSize().testTag("names"), contentPadding = insets) {
            item(key = "rules") { Rules(model.rules) { model.rules = it } }
            items(lines.orEmpty(), key = { it.item.path }) { NewName(it) }
        }
    }
}

@Composable
private fun Rules(rules: RenameRules, onChange: (RenameRules) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        Field(rules.name, R.string.rename_name, "rule-name", Modifier.fillMaxWidth(), hint = R.string.rename_keep) { onChange(rules.naming(it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // A new name leaves nothing to find.
            val can = rules.name.isEmpty()
            Field(rules.find, R.string.rename_find, "rule-find", Modifier.weight(1f), can) { onChange(rules.copy(find = it)) }
            Field(rules.replacement, R.string.rename_replace, "rule-replace", Modifier.weight(1f), can) { onChange(rules.copy(replacement = it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(rules.before, R.string.rename_before, "rule-before", Modifier.weight(1f)) { onChange(rules.copy(before = it)) }
            Field(rules.after, R.string.rename_after, "rule-after", Modifier.weight(1f)) { onChange(rules.copy(after = it)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val case = rules.letters.takeIf { it != Letters.Same }
            MenuChip(
                stringResource(case?.label ?: R.string.rename_case), "rule-case", case,
                listOf<Letters?>(null) + Letters.entries.drop(1), { stringResource(it?.label ?: R.string.case_same) },
            ) { onChange(rules.copy(letters = it ?: Letters.Same)) }
            MenuChip(
                stringResource(if (rules.dated) R.string.sort_date else R.string.filter_date), "rule-date", rules.dated.takeIf { it },
                listOf(null, true), { stringResource(if (it == null) R.string.date_none else R.string.sort_date) },
            ) { onChange(rules.copy(dated = it != null)) }
            val place = rules.number.takeIf { it != Place.None }
            MenuChip(
                stringResource(R.string.rename_number), "rule-number", place, listOf(null, Place.Before, Place.After),
                { stringResource(when (it) { Place.Before -> R.string.rename_before; Place.After -> R.string.rename_after; else -> R.string.number_none }) },
            ) { onChange(rules.copy(number = it ?: Place.None)) }
            if (place != null) MenuChip(
                sample(rules.digits), "rule-digits", rules.digits, listOf(1, 2, 3, 4), { sample(it ?: 1) },
            ) { onChange(rules.copy(digits = it ?: 1)) }
        }
        if (rules.number != Place.None) {
            var typed by rememberSaveable { mutableStateOf(rules.start.toString()) }
            Field(typed, R.string.number_start, "rule-start", Modifier.width(160.dp), digits = true) { text ->
                typed = text.filter(Char::isDigit).take(9)
                onChange(rules.copy(start = typed.toIntOrNull() ?: 0))
            }
        }
    }
}

/** "01, 02, 03" */
private fun sample(digits: Int) = (1..3).joinToString { it.toString().padStart(digits, '0') }

@get:StringRes
private val Letters.label: Int
    get() = when (this) {
        Letters.Same -> R.string.case_same
        Letters.Lower -> R.string.case_lower
        Letters.Upper -> R.string.case_upper
        Letters.Title -> R.string.case_title
        Letters.Kebab -> R.string.case_kebab
        Letters.Snake -> R.string.case_snake
    }

@Composable
private fun Field(
    text: String, @StringRes label: Int, tag: String, modifier: Modifier, enabled: Boolean = true, @StringRes hint: Int? = null, digits: Boolean = false, onText: (String) -> Unit,
) {
    OutlinedTextField(
        text, onText, modifier.testTag(tag), enabled = enabled,
        label = { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis) }, placeholder = hint?.let { { Text(stringResource(it)) } }, singleLine = true,
        keyboardOptions = KeyboardOptions(
            KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = if (digits) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Next,
        ),
    )
}

@Composable
private fun NewName(line: RenameLine) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp).testTag("new-name"), verticalAlignment = Alignment.CenterVertically) {
        Thumbnail(line.item, Modifier.size(40.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            val problem = line.problem
            Text(
                line.new.ifEmpty { line.item.name }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                color = if (problem != null) MaterialTheme.colorScheme.error else if (line.isChanged) MaterialTheme.colorScheme.onSurface else quiet,
            )
            Text(
                if (problem != null) stringResource(problem.label) else if (line.isChanged) line.item.name else stringResource(R.string.rename_stays),
                style = MaterialTheme.typography.bodyMedium, color = if (problem != null) MaterialTheme.colorScheme.error else quiet,
                maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
            )
        }
    }
}
