package io.github.matguitarist.kamiro.ui

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.model.KindGroup
import io.github.matguitarist.kamiro.model.Over
import io.github.matguitarist.kamiro.model.Period
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.Since
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@get:StringRes
val KindGroup.label: Int
    get() = when (this) {
        KindGroup.Images -> R.string.group_images
        KindGroup.Videos -> R.string.group_videos
        KindGroup.Audio -> R.string.group_audio
        KindGroup.Documents -> R.string.group_documents
        KindGroup.Archives -> R.string.group_archives
        KindGroup.Apps -> R.string.group_apps
        KindGroup.Folders -> R.string.group_folders
    }

@get:StringRes
private val Since.label: Int
    get() = when (this) {
        Since.Week -> R.string.since_week
        Since.Month -> R.string.since_month
        Since.Year -> R.string.since_year
    }

@get:StringRes
private val Over.label: Int
    get() = when (this) {
        Over.OneMega -> R.string.over_1mb
        Over.TenMega -> R.string.over_10mb
        Over.HundredMega -> R.string.over_100mb
        Over.OneGiga -> R.string.over_1gb
    }

/** The whole phone: by name, kind, date and size. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit, onOpenFolder: (path: String, show: String?) -> Unit, onRead: (path: String) -> Unit, model: SearchViewModel = viewModel(),
) {
    val work = model.work
    val results by model.results.collectAsStateWithLifecycle()
    val waiting by work.waiting.collectAsStateWithLifecycle()
    var sorting by rememberSaveable { mutableStateOf(false) }
    val items = results.items
    val selection = remember(model.selection, items) { model.selection.within(items) }
    val chosen = remember(selection, items) { selection.items(items) }
    val cut = remember(waiting) { waiting.filter { it.way == Way.Move }.mapTo(HashSet()) { it.path } }
    val actions = rememberItemActions(work, null, onOpenFolder, onRead)
    val keyboard = LocalSoftwareKeyboardController.current
    val storage = stringResource(R.string.internal_storage)
    fun leave() { model.selection = Selection() }
    BackHandler(!selection.isEmpty) { leave() }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }

    val locale = LocalConfiguration.current.locales[0]
    val today = LocalDate.now()
    val named = stringResource(R.string.today) to stringResource(R.string.yesterday)
    val titles = remember(results.periods, locale, today) { results.periods.mapValues { (_, period) -> periodText(period, today, named, locale) } }

    WithPreview(work, actions, items) { behind ->
    Scaffold(
        behind,
        topBar = {
            Column {
                if (!selection.isEmpty) SelectionTopBar(chosen, emptyMap(), ::leave) { model.selection = selection.all(items) }
                else TopAppBar(
                    title = {
                        SearchField(model.query.text, stringResource(R.string.search), focus = model.query.isEmpty) {
                            model.ask(model.query.copy(text = it))
                        }
                    },
                    navigationIcon = {
                        IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
                    },
                    actions = {
                        IconButton({ keyboard?.hide(); sorting = true }, Modifier.testTag("sort")) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, stringResource(R.string.sort_by))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
                )
                Filters(model.query, model::ask)
                Looking(!results.complete)
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().hidingKeyboard()) {
            Box(Modifier.fillMaxSize().padding(top = insets.calculateTopPadding())) {
                when {
                    results.query.isEmpty -> Message(Icons.Outlined.Search, stringResource(R.string.search_start))
                    items.isNotEmpty() -> ItemList(
                        items, model.view, emptyMap(), emptyMap(), selection, cut, LocalBars.current.room,
                        show = null, onShown = {},
                        onOpen = { actions.open(it) },
                        onSelect = { keyboard?.hide(); model.selection = it },
                        onCount = {},
                        onIconSize = { model.show(model.view.copy(iconSize = it)) },
                        follow = actions.previewing,
                        question = "${results.query} ${model.view.sortBy} ${model.view.reversed}",
                        place = { item -> placeOf(item.path, storage) },
                        titles = titles,
                    )
                    results.complete -> Message(Icons.Outlined.SearchOff, stringResource(R.string.search_none)) {
                        if (model.query.isNarrowed && model.query.text.isNotBlank()) {
                            TextButton({ model.ask(SearchQuery(model.query.text)) }, Modifier.testTag("clear-filters")) {
                                Text(stringResource(R.string.clear_filters))
                            }
                        }
                    }
                }
            }
            if (!selection.isEmpty) ChosenBar(work, actions, chosen, ::leave, inSearch = true)
        }
    }
    }

    if (sorting) ViewSheet(model.view, model::show, folders = false) { sorting = false }
    ItemDialogs(actions, ::leave)
}

/** "Documents/Taxes", or the storage's name for what isn't in a folder. */
private fun placeOf(path: String, storage: String): String =
    path.substringBeforeLast('/').removePrefix(Storage.home).trim('/').ifEmpty { storage }

/** A thin line while the phone is still being read, past half a second. It always has its room, so nothing jumps. */
@Composable
private fun Looking(busy: Boolean) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        late = false
        if (busy) {
            delay(500)
            late = true
        }
    }
    Box(Modifier.fillMaxWidth().height(4.dp)) { if (late) LinearProgressIndicator(Modifier.fillMaxWidth()) }
}

/** "Today", "Friday, December 25", "November", "March 2025". */
private fun periodText(period: Period, today: LocalDate, named: Pair<String, String>, locale: Locale): String = when (period) {
    is Period.Day -> when (period.date) {
        today -> named.first
        today.minusDays(1) -> named.second
        else -> dateText(period.date, "EEEEMMMMd", locale)
    }
    is Period.Month -> dateText(period.month.atDay(1), if (period.month.year == today.year) "LLLL" else "LLLLyyyy", locale)
}

private fun dateText(date: LocalDate, parts: String, locale: Locale): String =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts), locale).format(date).replaceFirstChar { it.titlecase(locale) }

/** Date and size are menus; the kinds add up. */
@Composable
private fun Filters(query: SearchQuery, onChange: (SearchQuery) -> Unit) {
    val list = rememberLazyListState()
    // A kind chosen on Home is in view.
    LaunchedEffect(Unit) { query.groups.firstOrNull()?.let { if (it.ordinal > 1) list.scrollToItem(it.ordinal + 1) } }
    LazyRow(
        Modifier.fillMaxWidth().testTag("filters"), list,
        contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            MenuChip(
                stringResource(query.since?.label ?: R.string.filter_date), "filter-date", query.since,
                listOf<Since?>(null) + Since.entries, { stringResource(it?.label ?: R.string.since_any) },
            ) { onChange(query.copy(since = it)) }
        }
        item {
            MenuChip(
                stringResource(query.over?.label ?: R.string.filter_size), "filter-size", query.over,
                listOf<Over?>(null) + Over.entries, { stringResource(it?.label ?: R.string.any_size) },
            ) { onChange(query.copy(over = it)) }
        }
        items(KindGroup.entries, key = { it.name }) { group ->
            val on = group in query.groups
            FilterChip(
                on, { onChange(query.copy(groups = if (on) query.groups - group else query.groups + group)) },
                { Text(stringResource(group.label)) }, Modifier.testTag("kind-${group.name}"),
                leadingIcon = if (on) ({ Icon(Icons.Outlined.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
            )
        }
    }
}

@Composable
private fun <T> MenuChip(label: String, tag: String, value: T?, choices: List<T?>, text: @Composable (T?) -> String, onChoose: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            value != null, { open = true }, { Text(label) }, Modifier.testTag(tag),
            trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
        )
        DropdownMenu(open, { open = false }, Modifier.tagged()) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    { Text(text(choice)) }, { open = false; onChoose(choice) }, Modifier.testTag("$tag-${choice ?: "any"}"),
                    trailingIcon = if (choice == value) ({ Icon(Icons.Outlined.Check, null) }) else null,
                )
            }
        }
    }
}
