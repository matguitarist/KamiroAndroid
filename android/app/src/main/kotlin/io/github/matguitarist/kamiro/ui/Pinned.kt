package io.github.matguitarist.kamiro.ui

import androidx.compose.material.icons.outlined.Dns
import io.github.matguitarist.kamiro.server.ServerPath
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.DefaultPin
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.Pins
import kotlin.math.roundToInt

private fun defaultPin(path: String): DefaultPin? = DefaultPin.entries.firstOrNull { it.path == path }

/** A folder as people call it: "Downloads" for Download, "Internal storage" for /storage/emulated/0. */
@Composable
fun folderLabel(path: String): String =
    defaultPin(path)?.let { stringResource(it.label) } ?: rememberRoots().firstOrNull { it.path == path }?.name ?: path.substringAfterLast('/')

fun folderIcon(path: String): ImageVector = when (defaultPin(path)) {
    DefaultPin.Downloads -> Icons.Outlined.Download
    DefaultPin.Pictures -> Icons.Outlined.Image
    DefaultPin.Documents -> Icons.Outlined.Description
    DefaultPin.Music -> Icons.Outlined.MusicNote
    null -> when {
        path == Storage.home -> Icons.Outlined.Smartphone
        ServerPath.isOne(path) && ServerPath.of(path).share == null -> Icons.Outlined.Dns
        else -> Icons.Outlined.Folder
    }
}

/** The folders the person put on Home, that [onEditing] lets them change. [gone] are those that aren't there anymore. */
@Composable
fun PinnedSection(pins: List<String>, gone: Set<String>, editing: Boolean, onEditing: ((Boolean) -> Unit)?, onChange: ((List<String>) -> List<String>) -> Unit, onOpen: (String) -> Unit) {
    if (pins.isEmpty() && !editing) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.pinned)) }
        if (onEditing != null) TextButton({ onEditing(!editing) }, Modifier.padding(top = 12.dp).offset(x = 12.dp).testTag("edit-pins")) {
            // A button is wider than a short word: it stays on the side of "See all".
            Text(stringResource(if (editing) R.string.done else R.string.edit), Modifier.widthIn(min = 34.dp), textAlign = TextAlign.End)
        }
    }
    if (editing) {
        if (pins.isEmpty()) {
            Text(stringResource(R.string.pins_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else EditPins(pins, onChange)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        pins.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { path -> PinTile(path, path in gone, Modifier.weight(1f)) { onOpen(path) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PinTile(path: String, isGone: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tag = defaultPin(path)?.name ?: path.substringAfterLast('/')
    Surface(
        onClick, modifier.testTag("pin-$tag"), enabled = !isGone,
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(folderIcon(path), null, Modifier.alpha(if (isGone) DIMMED else 1f), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column {
                Box(Modifier.alpha(if (isGone) DIMMED else 1f)) {
                    // A phone's own folders have short names that must be read whole.
                    if (defaultPin(path) != null) FittingText(folderLabel(path), MaterialTheme.typography.titleSmall)
                    else Text(folderLabel(path), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                }
                if (isGone) Text(
                    stringResource(R.string.pin_gone), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One under the other, to drag by the handle or take off. */
@Composable
private fun EditPins(pins: List<String>, onChange: ((List<String>) -> List<String>) -> Unit) {
    val touch = LocalHapticFeedback.current
    var held by remember { mutableStateOf<String?>(null) }
    var pulled by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(1f) }
    val now by rememberUpdatedState(pins)
    fun move(path: String, by: Int) = onChange { Pins.moving(it, it.indexOf(path), it.indexOf(path) + by) }

    Column {
        pins.forEachIndexed { at, path ->
            key(path) {
                val name = folderLabel(path)
                val up = stringResource(R.string.move_up)
                val down = stringResource(R.string.move_down)
                val handle = stringResource(R.string.move_named, name)
                val isHeld = held == path
                Surface(
                    Modifier.fillMaxWidth().onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }.zIndex(if (isHeld) 1f else 0f).graphicsLayer { translationY = if (isHeld) pulled else 0f }.testTag("edit-pin"),
                    shape = MaterialTheme.shapes.large,
                    color = if (isHeld) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface,
                    shadowElevation = if (isHeld) 6.dp else 0.dp,
                ) {
                    Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(48.dp).testTag("drag-pin")
                                .semantics {
                                    contentDescription = handle
                                    customActions = listOfNotNull(
                                        if (at > 0) CustomAccessibilityAction(up) { move(path, -1); true } else null,
                                        if (at < pins.lastIndex) CustomAccessibilityAction(down) { move(path, 1); true } else null,
                                    )
                                }
                                .pointerInput(path) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            held = path
                                            pulled = 0f
                                            touch.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragEnd = { held = null },
                                        onDragCancel = { held = null },
                                    ) { change, by ->
                                        change.consume()
                                        pulled += by
                                        val here = now.indexOf(path)
                                        val steps = (pulled / height).roundToInt().coerceIn(-here, now.lastIndex - here)
                                        if (steps != 0) {
                                            move(path, steps)
                                            // It keeps its place under the finger.
                                            pulled -= steps * height
                                            touch.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        }
                                    }
                                },
                            Alignment.Center,
                        ) { Icon(Icons.Outlined.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Icon(folderIcon(path), null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(16.dp))
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        IconButton({ onChange { it - path } }, Modifier.testTag("unpin")) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.unpin_named, name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private const val DIMMED = 0.45f
