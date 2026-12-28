package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.DrawerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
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
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.placeHolding
import io.github.matguitarist.kamiro.server.ServerPath
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A folder's page, [content], with the person's places in a panel that slides over it: from the storage to a server in
 * two taps. Only a button opens it, since the edge of the screen is Android's own back gesture. [path] is the folder shown.
 */
@Composable
fun WithPlaces(state: DrawerState, path: String, pages: Pages, modifier: Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    // The panel waits beside the page while it's closed: nothing of it is drawn there, nor read out, nor made for nothing.
    val isSeen by remember(state) { derivedStateOf { state.isOpen || state.targetValue != state.currentValue || state.isAnimationRunning } }
    ModalNavigationDrawer(
        drawerContent = {
            ModalDrawerSheet(state, Modifier.width(WIDTH).testTag("places"), drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                if (isSeen) Places(path, pages) { go -> scope.launch { state.close() }; go() }
            }
        },
        // With two folders side by side, it would show over the other one.
        modifier = modifier.clipToBounds(),
        drawerState = state,
        gesturesEnabled = state.isOpen,
        content = content,
    )
    // The bar of what waits to be pasted would cover the last places.
    if (isSeen) LocalBars.current.Take()
}

@Composable
private fun Places(path: String, pages: Pages, onGo: (() -> Unit) -> Unit) {
    val app = LocalContext.current.applicationContext as KamiroApp
    val pins by app.settings.pins.collectAsStateWithLifecycle()
    val drives by app.drives.all.collectAsStateWithLifecycle()
    val servers by app.servers.all.collectAsStateWithLifecycle()
    val answering by app.servers.answering.collectAsStateWithLifecycle()
    val gone by produceState(emptySet<String>(), pins) {
        value = withContext(Dispatchers.IO) { pins.filterNotTo(HashSet()) { ServerPath.isOne(it) || File(it).isDirectory } }
    }
    LaunchedEffect(Unit) { app.servers.look() }
    val here = placeHolding(path, pins + Storage.home + drives.map { it.path } + servers.map { it.path })

    @Composable
    fun Folder(to: String, name: String, icon: ImageVector, tag: String, about: String? = null, dimmed: Boolean = false) = Place(
        name, icon, tag, to == here, about, dimmed,
    ) { onGo { if (to != path) pages.folder(to, null) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 12.dp + LocalBars.current.room)) {
        Spacer(Modifier.height(12.dp))
        Place(stringResource(R.string.home), Icons.Outlined.Home, "place-home") { onGo(pages.home) }
        // First: on a phone on its side, they're what fits without scrolling.
        Group(stringResource(R.string.locations))
        Folder(Storage.home, stringResource(R.string.internal_storage), folderIcon(Storage.home), "place-storage")
        drives.forEach { Folder(it.path, it.name, if (it.isCard) Icons.Outlined.SdCard else Icons.Outlined.Usb, "place-drive") }
        servers.forEach {
            val isAway = answering[it.host] == false
            Folder(it.path, it.name, folderIcon(it.path), "place-server", if (isAway) stringResource(R.string.server_unreachable) else null, isAway)
        }
        if (pins.isNotEmpty()) Group(stringResource(R.string.pinned))
        pins.forEach { Folder(it, folderLabel(it), folderIcon(it), "place-pin", dimmed = it in gone) }
        // Choosing a file for another app: nothing in the trash can be given.
        if (LocalPicking.current == null) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
            Place(stringResource(R.string.trash), Icons.Outlined.Delete, "place-trash") { onGo(pages.trash) }
        }
    }
}

@Composable
private fun Group(title: String) = Text(
    title, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
)

@Composable
private fun Place(name: String, icon: ImageVector, tag: String, isHere: Boolean = false, about: String? = null, dimmed: Boolean = false, onClick: () -> Unit) =
    NavigationDrawerItem(
        label = {
            Column {
                Text(name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        selected = isHere,
        onClick = onClick,
        modifier = Modifier.testTag(tag),
        icon = { Icon(icon, null, Modifier.alpha(if (dimmed) 0.38f else 1f)) },
        colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )

/** Always leaves some of the page in view, even in half a screen. */
private val WIDTH = 304.dp
