package io.github.matguitarist.kamiro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.files.Drop
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.model.FileItem

enum class Side { Left, Right }

/** From this width, two folders fit side by side: a phone on its side, a tablet. */
val WIDE = 840.dp

/** Items held by a finger, on their way to a folder. */
@Stable
class Carry(val items: List<FileItem>, finger: Offset) {
    var finger by mutableStateOf(finger)
    /** What letting go would do now; null when it would do nothing. */
    var drop by mutableStateOf<Drop?>(null)
    var over by mutableStateOf<Side?>(null)
}

/** The two folders side by side: which one is in use, and what's being dragged from one to the other. */
@Stable
class Sides {
    /** Wide enough for two. */
    var isWide by mutableStateOf(false)
    /** Both are on screen. */
    var isSplit by mutableStateOf(false)
    /** The one last touched: the back gesture and a keyboard's keys are for it. */
    var active by mutableStateOf(Side.Left)
    /** The one whose preview covers the screen. */
    var previewing by mutableStateOf<Side?>(null)
    /** The folder each one shows; none on Home. */
    val folders = mutableStateMapOf<Side, String>()
    var carry by mutableStateOf<Carry?>(null)
        private set

    /** The folder whose row is at a point of the screen. */
    private val rows = HashMap<Side, (Offset) -> String?>()
    var storages: List<String> = emptyList()
    var onDrop: (List<FileItem>, Drop) -> Unit = { _, _ -> }

    fun addRows(side: Side, folderAt: (Offset) -> String?) { rows[side] = folderAt }

    fun removeRows(side: Side, folderAt: (Offset) -> String?) { if (rows[side] === folderAt) rows -= side }

    fun lift(items: List<FileItem>, finger: Offset) { carry = Carry(items, finger) }

    /** [wide] is the screen's width. */
    fun carryTo(finger: Offset, wide: Float) {
        val held = carry ?: return
        held.finger = finger
        val side = if (finger.x < wide / 2) Side.Left else Side.Right
        val paths = held.items.map { it.path }
        // A folder under the finger is what's aimed at, even when nothing can go there; anywhere else, the one the side shows.
        val drop = Drop.of(paths, rows[side]?.invoke(finger) ?: folders[side], storages)
        held.drop = drop
        held.over = side.takeIf { drop != null }
    }

    /** Whether the items went somewhere. */
    fun letGo(): Boolean {
        val held = carry ?: return false
        carry = null
        onDrop(held.items, held.drop ?: return false)
        return true
    }

    fun stopCarrying() { carry = null }
}

/** One of the two sides, for what's in it. */
@Stable
class Half(val sides: Sides, val side: Side) {
    val isActive: Boolean get() = !sides.isSplit || sides.active == side
}

/** Null where there's only ever one page, as when picking a file for another app. */
val LocalHalf = staticCompositionLocalOf<Half?> { null }

/** Only this side's half of the screen, all of whose width it's given. */
fun Modifier.halfOf(side: Side): Modifier = layout { measurable, constraints ->
    val wide = if (side == Side.Left) constraints.maxWidth / 2 else constraints.maxWidth - constraints.maxWidth / 2
    val half = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
    layout(constraints.maxWidth, half.height) { half.place(if (side == Side.Left) 0 else constraints.maxWidth - wide, 0) }
}

/** What a side does beyond showing a page: it knows when it's used, keeps to its own edge, and shows what would drop in it. */
@Composable
fun Modifier.asSide(half: Half): Modifier {
    val sides = half.sides
    val side = half.side
    val aimed = sides.carry?.over == side
    val covered = sides.previewing.let { it != null && it != side }
    return this
        .then(if (covered) Modifier.clearAndSetSemantics { } else Modifier.semantics { isTraversalGroup = true })
        .pointerInput(half) {
            awaitPointerEventScope {
                while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) sides.active = side
            }
        }
        .onFocusChanged { if (it.hasFocus) sides.active = side }
        .then(if (aimed) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(if (side == Side.Left) WindowInsetsSides.Left else WindowInsetsSides.Right))
        .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
}

/** Tells the sides that this page's preview is open. */
@Composable
fun Half.TellPreview(isOpen: Boolean) {
    if (isOpen) DisposableEffect(this) {
        sides.previewing = side
        onDispose { if (sides.previewing == side) sides.previewing = null }
    }
}

/** What's being dragged, beside the finger: "Move 3 items to Photos". */
@Composable
fun BoxScope.CarryLabel(sides: Sides) {
    val carry = sides.carry ?: return
    val drop = carry.drop
    val touch = LocalHapticFeedback.current
    LaunchedEffect(drop) { if (drop != null) touch.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    val count = carry.items.size
    val text = when (drop?.way) {
        null -> pluralStringResource(R.plurals.items, count, count)
        Way.Move -> pluralStringResource(R.plurals.carry_move, count, count, folderLabel(drop.folder))
        Way.Copy -> pluralStringResource(R.plurals.carry_copy, count, count, folderLabel(drop.folder))
    }
    Surface(
        Modifier.align(Alignment.TopStart).layout { measurable, constraints ->
            val label = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                // Above the finger, which would hide it; below when there's no room.
                val gap = 28.dp.roundToPx()
                val above = carry.finger.y.toInt() - gap - label.height
                val y = if (above >= gap) above else carry.finger.y.toInt() + gap
                val x = (carry.finger.x.toInt() - label.width / 2).coerceIn(0, (constraints.maxWidth - label.width).coerceAtLeast(0))
                label.place(x, y)
            }
        }.widthIn(max = 360.dp).testTag("carry").semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = if (drop == null) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.primary,
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = when (drop?.way) {
                null -> Icons.Outlined.TouchApp
                Way.Move -> Icons.AutoMirrored.Outlined.DriveFileMove
                Way.Copy -> Icons.Outlined.ContentCopy
            }
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The line between the two. */
@Composable
fun BoxScope.Divide() {
    VerticalDivider(Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.outlineVariant)
}

/** Back in a sheet. A sheet is a window of its own, with its own back: not the one of the side it was opened from. */
@Composable
fun SheetBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val own = LocalView.current.findViewTreeNavigationEventDispatcherOwner() ?: return BackHandler(enabled, onBack)
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides own) { BackHandler(enabled, onBack) }
}
