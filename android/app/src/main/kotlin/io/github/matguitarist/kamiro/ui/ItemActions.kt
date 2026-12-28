package io.github.matguitarist.kamiro.ui

import androidx.compose.ui.res.pluralStringResource
import io.github.matguitarist.kamiro.server.ServerPath
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Settings
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.files.ZipNames
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Pins
import io.github.matguitarist.kamiro.model.Preview
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.system.OpenFile
import io.github.matguitarist.kamiro.work.Deed
import io.github.matguitarist.kamiro.work.FileWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Deleting(val items: List<FileItem>, val onYes: () -> Unit)

/** What can be done with the items of a list, and what it asks on the way. New items go in [folder], when there's one. */
@Stable
class ItemActions(
    private val context: Context,
    private val scope: CoroutineScope,
    private val work: FileWork,
    private val folder: String?,
    private val pages: Pages,
    private val shown: MutableState<String?>,
    private val picking: Picking?,
) {
    /** The picture or video that's open, full screen, over the list. */
    var previewing by shown
    /** The one that was tapped, rather than swiped to. */
    var tapped: String? = null
        private set
    val spots = Spots()
    /** What the Properties sheet is about; empty when it's closed. */
    var properties by mutableStateOf<List<FileItem>>(emptyList())
    var noApp by mutableStateOf<FileItem?>(null)
    var naming by mutableStateOf<NameRequest?>(null)
    var unshared by mutableStateOf(false)
    /** Items of a server, while the dialog asks whether they go for good. */
    var deleting by mutableStateOf<Deleting?>(null)
    /** What's being sent somewhere, while the sheet asks where. */
    var sending by mutableStateOf<Sending?>(null)
    /** What goes in a zip, while the sheet asks for its name. */
    var compressing by mutableStateOf<Compressing?>(null)
    private var renamed: FileItem? = null

    fun open(item: FileItem, choose: Boolean = false) {
        if (item.isFolder) return pages.folder(item.path, null)
        if (picking != null) {
            if (picking.fits(item)) picking.onPick(listOf(item)) else Toast.makeText(context, R.string.not_the_kind, Toast.LENGTH_SHORT).show()
            return
        }
        if (item.isZip && !choose) return pages.zip(item.path, "")
        val preview = if (choose) null else Preview.of(item)
        if (preview?.isMedia == true) {
            tapped = item.path
            previewing = item.path
            return
        }
        if (preview != null) return pages.read(item.path)
        scope.launch {
            val type = withContext(Dispatchers.IO) { OpenFile.typeOf(item) }
            // A file with no extension is known by its first bytes.
            if (!choose && item.extension.isEmpty() && Preview.ofType(type) != null) return@launch pages.read(item.path)
            if (!OpenFile.open(context, item, type, choose)) noApp = item
        }
    }

    fun openAsText(item: FileItem) = pages.read(item.path)

    fun closePreview() {
        previewing = null
        tapped = null
    }

    fun share(items: List<FileItem>, onShared: () -> Unit = {}) {
        scope.launch {
            val type = withContext(Dispatchers.IO) { Selection.commonType(items.map(OpenFile::typeOf)) }
            if (OpenFile.share(context, items, type)) onShared() else unshared = true
        }
    }

    /** To the trash. A server has none, so there it asks first. [onGoing] hears that it's under way. */
    fun trash(items: List<FileItem>, onGoing: () -> Unit) {
        if (items.any { ServerPath.isOne(it.path) }) {
            deleting = Deleting(items) { work.deleteFar(items); onGoing() }
        } else {
            work.toTrash(items)
            onGoing()
        }
    }

    fun make(new: NameRequest) {
        val here = folder ?: return
        scope.launch { naming = new.copy(name = work.freeName(new.name, here, new.isFolder)) }
    }

    /** One name in a dialog, several on a page of their own. */
    fun rename(items: List<FileItem>, onDone: () -> Unit) {
        val item = items.singleOrNull()
        if (item == null) {
            work.toRename = items
            work.onRenaming = onDone
            return pages.rename()
        }
        renamed = item
        naming = renaming(item, context.getString(R.string.rename))
    }

    /** Asks where, then copies or moves there. */
    fun send(items: List<FileItem>, way: Way) {
        val title = if (way == Way.Copy) R.plurals.copy_to_title else R.plurals.move_to_title
        sending = Sending(
            context.resources.getQuantityString(title, items.size, items.size),
            context.getString(if (way == Way.Copy) R.string.copy_here else R.string.move_here),
            from = items.map { folderOf(it.path) }.distinct().singleOrNull(), canStay = way == Way.Copy,
        ) { work.send(items, way, it) }
    }

    /** Asks where, then takes [only] out of the zips there, or all of them. */
    fun extractTo(zips: List<String>, only: List<String> = emptyList()) {
        sending = Sending(context.getString(R.string.extract_title), context.getString(R.string.extract_here), null, true) { work.extract(zips, it, only) }
    }

    fun compress(items: List<FileItem>) {
        val into = folder ?: folderOf(items.first().path)
        val name = ZipNames.archive(items.map { it.name to it.isFolder }, context.getString(R.string.archive_word))
        scope.launch { compressing = Compressing(items, into, work.freeName(name, into, isFolder = false)) }
    }

    fun showInFolder(item: FileItem) = pages.folder(folderOf(item.path), item.path)

    fun copyPaths(items: List<FileItem>) = OpenFile.copyText(context, items.joinToString("\n") { it.path })

    suspend fun check(asked: NameRequest, name: String) =
        work.checkName(name, asked.current?.let(::folderOf) ?: checkNotNull(folder), asked.current)

    /** Null when it's done, or why it couldn't be. */
    suspend fun name(asked: NameRequest, name: String): Reason? =
        if (asked.current == null) work.make(checkNotNull(folder), name, asked.isFolder) else work.rename(checkNotNull(renamed), name)

    private fun folderOf(path: String) = path.substringBeforeLast('/')
}

@Composable
fun rememberItemActions(
    work: FileWork, folder: String?, pages: Pages,
): ItemActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The open picture is still open once the phone is turned.
    val shown = rememberSaveable { mutableStateOf<String?>(null) }
    val picking = LocalPicking.current
    return remember(context, work, folder, picking) { ItemActions(context, scope, work, folder, pages, shown, picking) }
}

/** The dialogs and sheets of [actions]. [onDone] hears that what was asked of the selection is on its way. */
@Composable
fun ItemDialogs(work: FileWork, actions: ItemActions, onDone: () -> Unit) {
    actions.noApp?.let { item ->
        NoAppDialog(
            onDismiss = { actions.noApp = null },
            onText = { actions.noApp = null; actions.openAsText(item) },
            onShare = { actions.noApp = null; actions.share(listOf(item)) },
        )
    }
    actions.naming?.let { asked ->
        NameDialog(
            asked,
            check = { actions.check(asked, it) },
            onName = { name -> actions.name(asked, name).also { if (it == null && asked.current != null) onDone() } },
            onClose = { actions.naming = null },
        )
    }
    if (actions.properties.isNotEmpty()) PropertiesSheet(actions.properties) { actions.properties = emptyList() }
    actions.sending?.let { sending -> DestinationSheet(sending, work, onSent = onDone) { actions.sending = null } }
    actions.compressing?.let { asked -> CompressSheet(asked, work, onDone) { actions.compressing = null } }
    actions.deleting?.let { asked ->
        AlertDialog(
            onDismissRequest = { actions.deleting = null },
            modifier = Modifier.tagged(),
            title = { Text(pluralStringResource(R.plurals.delete_title, asked.items.size, asked.items.size)) },
            text = { Text(stringResource(R.string.delete_hint_far)) },
            confirmButton = { TextButton({ actions.deleting = null; asked.onYes() }, Modifier.testTag("delete")) { Text(stringResource(R.string.delete_short)) } },
            dismissButton = { TextButton({ actions.deleting = null }, Modifier.testTag("cancel")) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (actions.unshared) {
        AlertDialog(
            onDismissRequest = { actions.unshared = false },
            text = { Text(stringResource(R.string.share_failed)) },
            confirmButton = { TextButton({ actions.unshared = false }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

/** The selection's bar, at the bottom of a list, in place of the paste bar. */
@Composable
fun BoxScope.ChosenBar(work: FileWork, actions: ItemActions, chosen: List<FileItem>, onLeave: () -> Unit, inSearch: Boolean = false) {
    val bars = LocalBars.current
    bars.Take()
    val place = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
    LocalPicking.current?.let { return PickBar(it, chosen, place) }
    val isShare = chosen.any { ServerPath.isShare(it.path) }
    OnShortcut { shortcut ->
        // Nothing takes a whole share away.
        if (isShare && shortcut != Shortcut.Copy) return@OnShortcut false
        when (shortcut) {
            Shortcut.Cut -> { work.cut(chosen); onLeave() }
            Shortcut.Copy -> { work.copy(chosen); onLeave() }
            Shortcut.Trash -> actions.trash(chosen, onLeave)
            Shortcut.Rename -> actions.rename(chosen, onLeave)
            else -> return@OnShortcut false
        }
        true
    }
    val settings = (LocalContext.current.applicationContext as KamiroApp).settings
    val pins by settings.pins.collectAsStateWithLifecycle()
    val one = chosen.singleOrNull()
    val zips = chosen.map { it.path }.takeIf { chosen.all(FileItem::isZip) }
    val choices = buildList {
        fun add(text: Int, tag: String, act: () -> Unit) = add(MenuChoice(text, tag, act))
        if (one != null && inSearch) add(R.string.show_in_folder, "show-in-folder") { actions.showInFolder(one); onLeave() }
        add(R.string.copy_to, "copy-to") { actions.send(chosen, Way.Copy) }
        if (!isShare) add(R.string.move_to, "move-to") { actions.send(chosen, Way.Move) }
        if (!isShare) add(R.string.rename, "rename") { actions.rename(chosen, onLeave) }
        if (!isShare) add(R.string.compress, "compress") { actions.compress(chosen) }
        if (zips != null) {
            add(R.string.extract_here, "extract-here") { work.extract(zips, null); onLeave() }
            add(R.string.extract_to, "extract-to") { actions.extractTo(zips) }
        }
        if (one != null && !one.isFolder) add(R.string.open_with, "open-with") { actions.open(one, choose = true); onLeave() }
        if (one != null && one.isFolder) add(if (one.path in pins) R.string.unpin else R.string.pin_to_home, "pin") { togglePin(settings, work, one.path); onLeave() }
        add(R.string.copy_path, "copy-path") { actions.copyPaths(chosen); onLeave() }
        add(R.string.properties, "properties-of") { actions.properties = chosen }
    }
    SelectionBar(
        chosen, choices, place,
        onCut = { work.cut(chosen); onLeave() },
        onCopy = { work.copy(chosen); onLeave() },
        onShare = { actions.share(chosen, onLeave) },
        onTrash = { actions.trash(chosen, onLeave) },
    )
}

/** Pins the folder to Home, or takes it off, and says so. */
fun togglePin(settings: Settings, work: FileWork, path: String) {
    val isPinned = path in settings.pins.value
    settings.changePins { Pins.toggling(it, path) }
    work.say(if (isPinned) Deed.Unpinned else Deed.Pinned)
}

@Composable
private fun NoAppDialog(onDismiss: () -> Unit, onText: () -> Unit, onShare: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.no_app)) },
        text = { Text(stringResource(R.string.no_app_hint)) },
        confirmButton = { TextButton(onText, Modifier.testTag("as-text")) { Text(stringResource(R.string.open_as_text)) } },
        dismissButton = { TextButton(onShare) { Text(stringResource(R.string.share)) } },
    )
}

/** A page's list, with the preview that can open over it. While it's open, only the preview is read out. */
@Composable
fun WithPreview(work: FileWork, actions: ItemActions, items: List<FileItem>, content: @Composable (Modifier) -> Unit) {
    CompositionLocalProvider(LocalSpots provides actions.spots) {
        Box(Modifier.fillMaxSize()) {
            content(if (actions.previewing != null) Modifier.clearAndSetSemantics { } else Modifier)
            MediaPreview(work, actions, items)
        }
    }
}
