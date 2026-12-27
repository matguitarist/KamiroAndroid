package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.DefaultPin
import io.github.matguitarist.kamiro.data.Room
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.work.FileWork

private val DefaultPin.icon: ImageVector
    get() = when (this) {
        DefaultPin.Downloads -> Icons.Outlined.Download
        DefaultPin.Pictures -> Icons.Outlined.Image
        DefaultPin.Documents -> Icons.Outlined.Description
        DefaultPin.Music -> Icons.Outlined.MusicNote
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(work: FileWork, onOpenFolder: (String) -> Unit, onOpenTrash: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    var pins by remember { mutableStateOf(Storage.pins()) }
    var room by remember { mutableStateOf(Storage.room(context)) }
    val trashed by work.trashed.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        pins = Storage.pins()
        room = Storage.room(context)
        work.refreshTrash()
        onPauseOrDispose { }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kamiro", Modifier.semantics { heading() }) },
                actions = {
                    IconButton(onOpenSettings, Modifier.testTag("settings")) {
                        Icon(Icons.Outlined.Settings, stringResource(R.string.settings))
                    }
                },
            )
        },
    ) { insets ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(insets).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        ) {
            if (pins.isNotEmpty()) {
                SectionTitle(stringResource(R.string.pinned))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pins.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { PinTile(it, Modifier.weight(1f)) { onOpenFolder(it.path) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            SectionTitle(stringResource(R.string.locations))
            StorageTile(room) { onOpenFolder(Storage.home) }
            Spacer(Modifier.size(8.dp))
            TrashTile(trashed.size, onOpenTrash)
            Spacer(Modifier.size(LocalBars.current.room))
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun PinTile(pin: DefaultPin, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.testTag("pin-${pin.name}"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(pin.icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            val style = MaterialTheme.typography.titleSmall
            // "Téléchargements" in large type gets a little smaller rather than cut in two.
            Text(
                stringResource(pin.label), style = style, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
            )
        }
    }
}

@Composable
private fun TrashTile(count: Int, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth().testTag("open-trash"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Delete, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.trash), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (count > 0) {
                Text(
                    pluralStringResource(R.plurals.items, count, count),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StorageTile(room: Room?, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth().testTag("storage"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Smartphone, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.internal_storage), style = MaterialTheme.typography.titleMedium)
                if (room != null && room.total > 0) {
                    Spacer(Modifier.size(8.dp))
                    LinearProgressIndicator(
                        progress = { 1f - room.free.toFloat() / room.total },
                        // The line below says it in numbers.
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.room, sizeText(room.free), sizeText(room.total)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
