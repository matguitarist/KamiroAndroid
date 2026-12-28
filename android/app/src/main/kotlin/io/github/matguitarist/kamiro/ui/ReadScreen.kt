package io.github.matguitarist.kamiro.ui

import java.nio.file.Files
import io.github.matguitarist.kamiro.server.ServerPath
import io.github.matguitarist.kamiro.server.pathOf
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.matguitarist.androidlib.markdown.MarkdownBody
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.FolderReader
import io.github.matguitarist.kamiro.data.PdfBook
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Preview
import io.github.matguitarist.kamiro.model.TextFile
import io.github.matguitarist.kamiro.work.FileWork
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was read of a file: a book, or some text. */
private sealed interface Reading {
    data object Waiting : Reading
    class Book(val book: PdfBook) : Reading
    class Words(val item: FileItem, val text: String, val lines: List<String>, val isCut: Boolean) : Reading
    data class Failed(val message: Int) : Reading
}

/** A PDF or a text, on a page of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadScreen(work: FileWork, path: String, onBack: () -> Unit, pages: Pages) {
    val actions = rememberItemActions(work, null, pages)
    var menu by remember { mutableStateOf(false) }
    val item by produceState<FileItem?>(null, path) { value = withContext(Dispatchers.IO) { FolderReader.item(pathOf(path)) } }
    val reading by produceState<Reading>(Reading.Waiting, path) { value = read(path) }
    DisposableEffect(reading) {
        val open = reading
        onDispose { if (open is Reading.Book) open.book.close() }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(path.substringAfterLast('/'), Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    val file = item ?: return@TopAppBar
                    IconButton({ actions.open(file, choose = true) }, Modifier.testTag("read-open")) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.open_with))
                    }
                    IconButton({ actions.share(listOf(file)) }, Modifier.testTag("read-share")) { Icon(Icons.Outlined.Share, stringResource(R.string.share)) }
                    // Nothing to do with a copy of what's in a zip, but read it and send it on.
                    if (!work.isLook(path)) Box {
                        IconButton({ menu = true }, Modifier.testTag("read-more")) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more)) }
                        DropdownMenu(menu, { menu = false }, Modifier.tagged()) {
                            DropdownMenuItem(
                                { Text(stringResource(R.string.properties)) }, { menu = false; actions.properties = listOf(file) },
                                Modifier.testTag("read-properties"),
                            )
                            DropdownMenuItem(
                                { Text(stringResource(if (ServerPath.isOne(path)) R.string.delete_now else R.string.move_to_trash)) }, { menu = false; actions.trash(listOf(file), onBack) },
                                Modifier.testTag("read-trash"),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(top = insets.calculateTopPadding()).testTag("reading")) {
            when (val now = reading) {
                Reading.Waiting -> Waiting()
                is Reading.Book -> PdfPages(now.book)
                is Reading.Words -> Words(now)
                is Reading.Failed -> Message(
                    when (now.message) {
                        R.string.pdf_locked -> Icons.Outlined.Lock
                        R.string.pdf_failed -> Icons.Outlined.PictureAsPdf
                        else -> Icons.Outlined.FolderOff
                    },
                    stringResource(now.message),
                )
            }
        }
    }
    ItemDialogs(work, actions) { }
}

private suspend fun read(path: String): Reading = withContext(Dispatchers.IO) {
    val item = FolderReader.item(pathOf(path)) ?: return@withContext Reading.Failed(R.string.file_gone)
    if (Preview.of(item) == Preview.Pdf || Preview.of(item) == null && isPdf(path)) {
        return@withContext when (val opening = PdfBook.open(path)) {
            is PdfBook.Opening.Ready -> Reading.Book(opening.book)
            PdfBook.Opening.Locked -> Reading.Failed(R.string.pdf_locked)
            PdfBook.Opening.Broken -> Reading.Failed(R.string.pdf_failed)
        }
    }
    try {
        val bytes = Files.newInputStream(pathOf(path)).use { it.readNBytes(TextFile.LIMIT) }
        val isCut = item.size > bytes.size
        val text = TextFile.decode(bytes, isCut)
        Reading.Words(item, text, TextFile.lines(text), isCut)
    } catch (_: IOException) {
        Reading.Failed(R.string.file_unreadable)
    }
}

private fun isPdf(path: String): Boolean = try {
    Files.newInputStream(pathOf(path)).use { it.readNBytes(4) }.decodeToString() == "%PDF"
} catch (_: IOException) {
    false
}

@Composable
private fun Words(words: Reading.Words) {
    val bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val extension = words.item.extension
    // Laid out as a whole, so a very long one is shown as it's written.
    if ((extension == "md" || extension == "markdown") && words.text.length < LONG_MARKDOWN) {
        SelectionContainer {
            MarkdownBody(
                words.text,
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom).testTag("markdown"),
            )
        }
        return
    }
    val style = MaterialTheme.typography.bodyMedium.let { if (extension == "txt" || extension.isEmpty()) it else it.copy(fontFamily = FontFamily.Monospace) }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().testTag("text"), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, bottom)) {
            if (words.isCut) item { Only() }
            items(words.lines) { Text(it, Modifier.fillMaxWidth(), style = style) }
            if (words.isCut) item { Only() }
        }
    }
}

/** At both ends, so nobody takes the start of a file for all of it. */
@Composable
private fun Only() = Text(
    stringResource(R.string.text_cut), Modifier.padding(vertical = 12.dp),
    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
)

private const val LONG_MARKDOWN = 200_000
