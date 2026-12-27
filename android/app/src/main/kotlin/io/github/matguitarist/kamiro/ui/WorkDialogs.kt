package io.github.matguitarist.kamiro.ui

import android.media.ThumbnailUtils
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.files.Choice
import io.github.matguitarist.kamiro.files.Interrupted
import io.github.matguitarist.kamiro.files.Load
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import io.github.matguitarist.kamiro.work.Problem
import io.github.matguitarist.kamiro.work.Question
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Sheets, menus and dialogs have a window of their own: this lets tools/test-android.py find their tags too. */
fun Modifier.tagged(): Modifier = semantics { testTagsAsResourceId = true }

/** What waits in the paste bar, to look at or take out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaitingSheet(waiting: List<Load>, onRemove: (Load) -> Unit, onClose: () -> Unit) {
    LaunchedEffect(waiting.isEmpty()) { if (waiting.isEmpty()) onClose() }
    ModalBottomSheet(onClose, Modifier.tagged()) {
        SheetTitle(stringResource(R.string.paste_bar))
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            items(waiting, key = { it.path }) { load ->
                Row(Modifier.padding(start = 24.dp, end = 12.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    val cut = load.way == Way.Move
                    Icon(
                        if (cut) Icons.Outlined.ContentCut else Icons.Outlined.ContentCopy, stringResource(if (cut) R.string.cut else R.string.copy),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(16.dp))
                    val file = File(load.path)
                    Column(Modifier.weight(1f)) {
                        Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Text(
                            file.parentFile?.name.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton({ onRemove(load) }) { Icon(Icons.Outlined.Close, stringResource(R.string.remove_waiting, file.name)) }
                }
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(text, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

/** Replace, keep both or skip. Swiping it away stops the transfer: nothing is decided by accident. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictSheet(question: Question) {
    var forAll by remember(question) { mutableStateOf(false) }
    ModalBottomSheet(
        { question.answer(Choice.Stop) }, Modifier.tagged(), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            SheetTitle(stringResource(R.string.conflict_title, question.existing.name))
            Side(stringResource(R.string.conflict_arriving), question.arriving)
            Side(stringResource(R.string.conflict_existing), question.existing)
            if (question.more) {
                Row(
                    Modifier.fillMaxWidth().toggleable(forAll, role = Role.Checkbox) { forAll = it }.testTag("for-all")
                        .heightIn(min = 48.dp).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(forAll, null)
                    Text(stringResource(R.string.for_all), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Text(
                stringResource(if (question.bothFolders) R.string.merge_hint else R.string.replace_hint),
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(4.dp)) {
                Button({ question.answer(Choice.KeepBoth, forAll) }, Modifier.fillMaxWidth().testTag("keep-both")) { Text(stringResource(R.string.keep_both)) }
                OutlinedButton({ question.answer(Choice.Replace, forAll) }, Modifier.fillMaxWidth().testTag("replace")) {
                    Text(stringResource(if (question.bothFolders) R.string.merge else R.string.replace))
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    TextButton({ question.answer(Choice.Stop) }, Modifier.testTag("conflict-stop")) { Text(stringResource(R.string.stop)) }
                    TextButton({ question.answer(Choice.Skip, forAll) }, Modifier.testTag("skip")) { Text(stringResource(R.string.skip)) }
                }
            }
        }
    }
}

@Composable
private fun Side(title: String, item: FileItem) {
    Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val picture by thumbnail(item)
        val shown = picture
        if (shown == null) ItemIcon(item, Modifier.size(56.dp))
        else Image(shown, null, Modifier.size(56.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                listOfNotNull(whenText(item.modified), if (item.isFolder) null else sizeText(item.size)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A small picture of an image or a video, once it's read; null for anything else. */
@Composable
private fun thumbnail(item: FileItem) = produceState<ImageBitmap?>(null, item.path, item.modified) {
    val size = Size(256, 256)
    value = withContext(Dispatchers.IO) {
        runCatching {
            when (item.kind) {
                Kind.Image -> ThumbnailUtils.createImageThumbnail(File(item.path), size, null)
                Kind.Video -> ThumbnailUtils.createVideoThumbnail(File(item.path), size, null)
                else -> null
            }
        }.getOrNull()?.asImageBitmap()
    }
}

@Composable
fun ProblemDialog(problem: Problem, onClose: () -> Unit) {
    val room = problem.missing > 0
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.tagged(),
        title = { Text(stringResource(if (room) R.string.problem_room_title else R.string.problem_title)) },
        text = {
            if (room) Text(stringResource(R.string.problem_room, sizeText(problem.missing)))
            else Lines(problem.failures.map { failure ->
                val why = stringResource(failure.reason.label)
                if (failure.name.isEmpty()) why else stringResource(R.string.problem_line, failure.name, why)
            })
        },
        confirmButton = { TextButton(onClose, Modifier.testTag("ok")) { Text(stringResource(R.string.ok)) } },
    )
}

/** Said at the start after Android closed Kamiro in the middle of a transfer. */
@Composable
fun InterruptedDialog(cut: Interrupted, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.tagged(),
        title = { Text(stringResource(R.string.interrupted_title)) },
        text = {
            Column {
                Text(stringResource(R.string.interrupted_hint))
                Spacer(Modifier.size(8.dp))
                Lines(cut.left.map { File(it.path).name })
            }
        },
        confirmButton = { TextButton(onClose, Modifier.testTag("ok")) { Text(stringResource(R.string.ok)) } },
    )
}

/** The first few, then how many more. */
@Composable
private fun Lines(lines: List<String>) {
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
        lines.take(LINES).forEach { Text(it) }
        val more = lines.size - LINES
        if (more > 0) Text(pluralStringResource(R.plurals.and_more, more, more))
    }
}

private const val LINES = 5
