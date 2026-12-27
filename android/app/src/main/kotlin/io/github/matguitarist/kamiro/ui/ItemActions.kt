package io.github.matguitarist.kamiro.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Preview
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.system.OpenFile
import io.github.matguitarist.kamiro.work.FileWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What can be done with the items of a list, and what it asks on the way. New items go in [folder], when there's one. */
@Stable
class ItemActions(
    private val context: Context,
    private val scope: CoroutineScope,
    private val work: FileWork,
    private val folder: String?,
    private val onOpenFolder: (path: String, show: String?) -> Unit,
    private val onRead: (path: String) -> Unit,
    private val shown: MutableState<String?>,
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
    private var renamed: FileItem? = null

    fun open(item: FileItem, choose: Boolean = false) {
        if (item.isFolder) return onOpenFolder(item.path, null)
        val preview = if (choose) null else Preview.of(item)
        if (preview?.isMedia == true) {
            tapped = item.path
            previewing = item.path
            return
        }
        if (preview != null) return onRead(item.path)
        scope.launch {
            val type = withContext(Dispatchers.IO) { OpenFile.typeOf(item) }
            // A file with no extension is known by its first bytes.
            if (!choose && item.extension.isEmpty() && Preview.ofType(type) != null) return@launch onRead(item.path)
            if (!OpenFile.open(context, item, type, choose)) noApp = item
        }
    }

    fun openAsText(item: FileItem) = onRead(item.path)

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

    fun make(new: NameRequest) {
        val here = folder ?: return
        scope.launch { naming = new.copy(name = work.freeName(new.name, here, new.isFolder)) }
    }

    fun rename(item: FileItem) {
        renamed = item
        naming = renaming(item, context.getString(R.string.rename))
    }

    fun showInFolder(item: FileItem) = onOpenFolder(folderOf(item.path), item.path)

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
    work: FileWork, folder: String?, onOpenFolder: (path: String, show: String?) -> Unit, onRead: (path: String) -> Unit,
): ItemActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The open picture is still open once the phone is turned.
    val shown = rememberSaveable { mutableStateOf<String?>(null) }
    return remember(context, work, folder) { ItemActions(context, scope, work, folder, onOpenFolder, onRead, shown) }
}

/** The dialogs of [actions]. [onRenamed] hears that the selection has a new name. */
@Composable
fun ItemDialogs(actions: ItemActions, onRenamed: () -> Unit) {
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
            onName = { name -> actions.name(asked, name).also { if (it == null && asked.current != null) onRenamed() } },
            onClose = { actions.naming = null },
        )
    }
    if (actions.properties.isNotEmpty()) PropertiesSheet(actions.properties) { actions.properties = emptyList() }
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
    DisposableEffect(bars) {
        bars.taken = true
        onDispose { bars.taken = false }
    }
    SelectionBar(
        chosen, Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        onCut = { work.cut(chosen); onLeave() },
        onCopy = { work.copy(chosen); onLeave() },
        onShare = { actions.share(chosen, onLeave) },
        onTrash = { work.toTrash(chosen); onLeave() },
        onOpenWith = { actions.open(chosen.first(), choose = true); onLeave() },
        onRename = { actions.rename(chosen.first()) },
        onCopyPath = { actions.copyPaths(chosen); onLeave() },
        onProperties = { actions.properties = chosen },
        onShowInFolder = if (inSearch) ({ actions.showInFolder(chosen.first()); onLeave() }) else null,
    )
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
