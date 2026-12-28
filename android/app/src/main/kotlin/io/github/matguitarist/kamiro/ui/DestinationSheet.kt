package io.github.matguitarist.kamiro.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.outlined.Dns
import io.github.matguitarist.kamiro.server.ServerPath
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.FolderContents
import io.github.matguitarist.kamiro.data.FolderReader
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.Destinations
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.work.FileWork
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something on its way to a folder. [from] is the folder it's in, where a move would do nothing; [canStay] when it wouldn't. */
class Sending(val title: String, val verb: String, val from: String?, val canStay: Boolean, val onSend: (folder: String) -> Unit)

/** Where to: the pinned folders, the last ones used, or any other. A tap sends; the arrow looks inside first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DestinationSheet(sending: Sending, work: FileWork, onSent: () -> Unit, onClose: () -> Unit) {
    val settings = (LocalContext.current.applicationContext as KamiroApp).settings
    val pins by settings.pins.collectAsStateWithLifecycle()
    val last by settings.destinations.collectAsStateWithLifecycle()
    val drives by (LocalContext.current.applicationContext as KamiroApp).drives.all.collectAsStateWithLifecycle()
    val servers = (LocalContext.current.applicationContext as KamiroApp).servers
    val known by servers.all.collectAsStateWithLifecycle()
    val answering by servers.answering.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { servers.look() }
    val places by produceState<Pair<List<String>, List<String>>?>(null, pins, last, answering) {
        value = withContext(Dispatchers.IO) {
            fun fits(path: String) = path != sending.from && if (ServerPath.isOne(path)) answering[ServerPath.of(path).host] == true else File(path).isDirectory
            pins.filter(::fits) to Destinations.shown(last, pins, ::fits)
        }
    }
    /** The folders gone through, down to the one that's shown. */
    var trail by rememberSaveable { mutableStateOf(emptyList<String>()) }
    fun send(folder: String) {
        onClose()
        onSent()
        sending.onSend(folder)
    }

    ModalBottomSheet(onClose, Modifier.tagged(), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetBackHandler(trail.isNotEmpty()) { trail = trail.dropLast(1) }
        val here = trail.lastOrNull()
        if (here != null) {
            Browse(here, sending, work, onBack = { trail = trail.dropLast(1) }, onOpen = { trail = trail + it }, onSend = { send(here) })
            return@ModalBottomSheet
        }
        SheetTitle(sending.title)
        val (pinned, used) = places ?: return@ModalBottomSheet
        LazyColumn(Modifier.testTag("destinations"), contentPadding = PaddingValues(bottom = 16.dp)) {
            fun group(title: Int, paths: List<String>) {
                if (paths.isEmpty()) return
                item(key = title) { Box(Modifier.padding(horizontal = 24.dp)) { SectionTitle(stringResource(title)) } }
                items(paths, key = { it }) { path -> Destination(path, onSend = { send(path) }, onLook = { trail = listOf(path) }) }
            }
            group(R.string.pinned, pinned)
            group(R.string.last_destinations, used)
            item(key = "other") {
                Spacer(Modifier.size(8.dp))
                drives.filter { it.isOpen && !it.isReadOnly }.forEach { drive ->
                    Line(if (drive.isCard) Icons.Outlined.SdCard else Icons.Outlined.Usb, drive.name, Modifier.testTag("other-drive")) { trail = listOf(drive.path) }
                }
                known.filter { answering[it.host] == true }.forEach { server ->
                    Line(Icons.Outlined.Dns, server.name, Modifier.testTag("other-server")) { trail = listOf(server.path) }
                }
                Line(Icons.Outlined.FolderOpen, stringResource(R.string.other_folder), Modifier.testTag("other-folder")) { trail = listOf(Storage.home) }
            }
        }
    }
}

@Composable
private fun Destination(path: String, onSend: () -> Unit, onLook: () -> Unit) {
    val name = folderLabel(path)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Line(folderIcon(path), name, Modifier.weight(1f).testTag("destination"), placeText(path).takeIf { path != Storage.home }, onSend)
        IconButton(onLook, Modifier.padding(end = 12.dp).testTag("look-in")) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.open_named, name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Line(icon: ImageVector, text: String, modifier: Modifier, detail: String? = null, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (detail != null) Text(
                detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.StartEllipsis,
            )
        }
    }
}

/** The folders in [here], and the button that sends to it. */
@Composable
private fun Browse(here: String, sending: Sending, work: FileWork, onBack: () -> Unit, onOpen: (String) -> Unit, onSend: () -> Unit) {
    val settings = (LocalContext.current.applicationContext as KamiroApp).settings
    var made by remember { mutableStateOf(0) }
    var naming by remember { mutableStateOf<NameRequest?>(null) }
    val folders by produceState<List<FileItem>?>(null, here, made) {
        value = withContext(Dispatchers.IO) {
            val all = (FolderReader.read(here) as? FolderContents.Items)?.items.orEmpty().filter { it.isFolder }
            FolderView(showHidden = settings.folderViews.value.showHidden).arrange(all)
        }
    }
    val title = stringResource(R.string.new_folder)
    val create = stringResource(R.string.create)
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxHeight(0.8f)) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.testTag("sheet-back")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
            Text(
                folderLabel(here), Modifier.weight(1f).padding(start = 4.dp).testTag("sheet-folder").semantics { heading() },
                style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
            )
            IconButton({ scope.launch { naming = NameRequest(title, create, work.freeName(title, here, isFolder = true), isFolder = true) } }, Modifier.testTag("sheet-new-folder")) {
                Icon(Icons.Outlined.CreateNewFolder, title)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val shown = folders
            if (shown?.isEmpty() == true) Text(
                stringResource(R.string.no_folders), Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
            )
            LazyColumn(Modifier.fillMaxSize().testTag("sheet-folders")) {
                items(shown.orEmpty(), key = { it.path }) { Line(Icons.Filled.Folder, it.name, Modifier.testTag("sheet-item")) { onOpen(it.path) } }
            }
        }
        Button(onSend, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).testTag("send-here"), enabled = (sending.canStay || here != sending.from) && !(ServerPath.isOne(here) && ServerPath.of(here).share == null)) {
            Text(sending.verb)
        }
    }
    naming?.let { asked ->
        NameDialog(
            asked, check = { work.checkName(it, here, null) },
            onName = { name ->
                work.make(here, name, isFolder = true).also {
                    made++
                    if (it == null) onOpen("$here/${name.trim()}")
                }
            },
            onClose = { naming = null },
        )
    }
}
