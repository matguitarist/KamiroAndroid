package io.github.matguitarist.kamiro.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.IconSize
import io.github.matguitarist.kamiro.model.Selection
import io.github.matguitarist.kamiro.model.ShownAs
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A folder's items, as rows or as icons. A tap opens, or selects once something is; holding selects, and dragging from
 * there takes a range. [show] is an item to bring into view when it's there, with a mark; [onShown] hears it was.
 * [follow] is one to keep in view without a mark: what a preview over the list shows. A new [question] starts again from
 * the top. [place] says where each item is; [titles] go above the items they start with. [onMoving] hears when the list
 * moves under a finger, and when it's still again.
 */
@Composable
fun ItemList(
    items: List<FileItem>,
    view: FolderView,
    counts: Map<String, Int>,
    sizes: Map<String, Long>,
    selection: Selection,
    cut: Set<String>,
    bottom: Dp,
    show: String?,
    onShown: () -> Unit,
    onOpen: (FileItem) -> Unit,
    onSelect: (Selection) -> Unit,
    onCount: suspend (FileItem) -> Unit,
    onIconSize: (IconSize) -> Unit,
    follow: String? = null,
    question: String = "",
    place: ((FileItem) -> String)? = null,
    titles: Map<Int, String> = emptyMap(),
    onMoving: (Boolean) -> Unit = {},
) {
    val list = rememberLazyGridState()
    val icons = view.shownAs == ShownAs.Icons
    val cells = remember(titles) { Cells(titles.keys.sorted()) }
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    var marked by remember { mutableStateOf<String?>(null) }

    // At the top, what arrives above the first row shows; anywhere else, the rows stay under the finger.
    val first = items.first().path
    var top by remember { mutableStateOf(first) }
    if (first != top) {
        if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
        top = first
    }

    var asked by rememberSaveable { mutableStateOf(question) }
    if (question != asked) {
        list.requestScrollToItem(0)
        asked = question
    }

    /** Scrolls only when it isn't in plain view already: the list doesn't jump. */
    suspend fun bring(at: Int) {
        val cell = cells.ofItem(at)
        val info = list.layoutInfo
        val seen = info.visibleItemsInfo.firstOrNull { it.index == cell }
        val end = info.viewportEndOffset - info.afterContentPadding
        if (seen == null || seen.offset.y < 0 || seen.offset.y + seen.size.height > end) {
            list.scrollToItem(cell, if (icons) 0 else -info.viewportSize.height / 4)
        }
    }
    LaunchedEffect(items, show) {
        if (show == null || show == shown) return@LaunchedEffect
        val at = items.indexOfFirst { it.path == show }
        if (at < 0) return@LaunchedEffect
        shown = show
        bring(at)
        marked = show
        onShown()
    }
    LaunchedEffect(follow) {
        val at = if (follow == null) -1 else items.indexOfFirst { it.path == follow }
        if (at >= 0) bring(at)
    }
    LaunchedEffect(marked) {
        if (marked != null) {
            delay(2_500)
            marked = null
        }
    }

    val drag = remember { DragRange() }
    drag.items = rememberUpdatedState(items).value
    drag.cells = cells
    drag.onSelect = onSelect
    LaunchedEffect(drag.active) {
        while (drag.active) {
            withFrameNanos { }
            val step = drag.edgeStep(list)
            if (step != 0f) {
                list.scrollBy(step)
                drag.reach(list)
            }
        }
    }
    val half = LocalHalf.current
    if (half != null) DisposableEffect(half, list) {
        val folderAt = { point: Offset -> drag.folderAt(list, point) }
        half.sides.addRows(half.side, folderAt)
        onDispose { half.sides.removeRows(half.side, folderAt) }
    }
    val moving by rememberUpdatedState(onMoving)
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress || drag.active }.collect { moving(it) } }

    val arrival = rememberArrival(list)

    @Composable
    fun Item(at: Int) {
        val item = items[at]
        val isHere by remember(at) { derivedStateOf { arrival.isHere(cells.ofItem(at)) } }
        if (!isHere) return Spacer(Modifier.height(with(LocalDensity.current) { arrival.height.toDp() }.coerceAtLeast(64.dp)))
        if (item.isFolder) LaunchedEffect(item.path, item.modified, view.showHidden) { onCount(item) }
        val state = ItemState(
            counts[item.path], if (item.isFolder) sizes[item.path] else item.size,
            marked = marked == item.path || (item.isFolder && half?.sides?.carry?.drop?.folder == item.path), item in selection, item.path in cut,
            selecting = !selection.isEmpty, place = place?.invoke(item),
        )
        val onClick = { if (selection.isEmpty) onOpen(item) else onSelect(selection.toggling(item)) }
        val onHold = { onSelect(selection.toggling(item)) }
        Box(Modifier.onSizeChanged { arrival.height = it.height }, propagateMinConstraints = true) {
            if (icons) ItemCell(item, state, big = view.iconSize == IconSize.Huge, onClick, onHold) else ItemRow(item, state, onClick, onHold)
        }
    }

    LazyVerticalGrid(
        if (icons) GridCells.Adaptive(view.iconSize.dp.dp) else GridCells.Fixed(1),
        Modifier.fillMaxSize().padding(horizontal = if (icons) 8.dp else 0.dp).testTag("items")
            .pinching(icons, view.iconSize, onIconSize).onGloballyPositioned { drag.place = it }.holdAndDrag(list, drag, selection, half?.sides),
        state = list,
        contentPadding = PaddingValues(bottom = 16.dp + bottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        fun items(from: Int, to: Int) = items(
            to - from, key = { items[from + it].path }, contentType = { if (items[from + it].isFolder) "folder" else "file" },
        ) { Item(from + it) }
        val starts = cells.starts
        items(0, starts.firstOrNull() ?: items.size)
        starts.forEachIndexed { n, from ->
            val text = titles.getValue(from)
            item(key = "title $text", span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                Box(Modifier.padding(horizontal = if (icons) 8.dp else 16.dp)) { SectionTitle(text) }
            }
            items(from, starts.getOrElse(n + 1) { items.size })
        }
    }
}

/**
 * The rows of a list that opens come a few per frame, from the first in view: all at once, with the page around them, they
 * made its first frame late. Nobody sees it: the page is still under the one that leaves, or barely there itself. Until
 * then a row is an empty space, as high as rows are ([height], in pixels), so the list comes back to its place.
 */
private class Arrival(private val first: Int, height: Int) {
    private var here by mutableIntStateOf(0)
    var height = height

    fun isHere(cell: Int) = cell - first < here

    suspend fun run(list: LazyGridState) {
        do {
            withFrameNanos { }
            here += PER_FRAME
        } while (here < list.layoutInfo.visibleItemsInfo.size)
        here = Int.MAX_VALUE
    }

    private companion object {
        const val PER_FRAME = 3
    }
}

@Composable
private fun rememberArrival(list: LazyGridState): Arrival {
    val arrival = rememberSaveable(saver = Saver({ it.height }, { Arrival(list.firstVisibleItemIndex, it) })) { Arrival(list.firstVisibleItemIndex, 0) }
    LaunchedEffect(arrival) { arrival.run(list) }
    return arrival
}

/** What a row says about an item, beside the item itself. [size] of a folder is known once it's measured. */
data class ItemState(
    /** How many items a folder holds, once known. */
    val count: Int?,
    val size: Long?,
    /** Someone asked to see it. */
    val marked: Boolean,
    val selected: Boolean,
    /** It waits to be moved. */
    val cut: Boolean,
    val selecting: Boolean,
    /** The folder it's in, where that isn't plain. */
    val place: String?,
)

/** The list's places: a title, which isn't an item, comes before each item in [starts]. */
private class Cells(val starts: List<Int>) {
    fun ofItem(at: Int): Int = at + starts.count { it <= at }

    /** Null for a title. */
    fun toItem(cell: Int): Int? {
        var titles = 0
        for (start in starts) {
            val title = start + titles
            if (cell == title) return null
            if (cell < title) break
            titles++
        }
        return cell - titles
    }
}

/** A range being dragged: from the item that was held to the one under the finger, added to what was selected before. */
private class DragRange {
    var items: List<FileItem> = emptyList()
    var cells = Cells(emptyList())
    var onSelect: (Selection) -> Unit = {}
    var active by mutableStateOf(false)
    private var before = Selection()
    private var anchor: String? = null
    private var last = -1
    private var finger = Offset.Zero
    /** Where the list is on the screen. */
    var place: LayoutCoordinates? = null

    /** From the list's points to the screen's. */
    fun onScreen(point: Offset): Offset = place?.takeIf { it.isAttached }?.localToRoot(point) ?: point

    fun folderAt(list: LazyGridState, point: Offset): String? {
        val here = place?.takeIf { it.isAttached } ?: return null
        val local = point - here.localToRoot(Offset.Zero)
        val at = list.layoutInfo.visibleItemsInfo.firstOrNull { it.holds(local) }?.index?.let(cells::toItem) ?: return null
        return items.getOrNull(at)?.takeIf { it.isFolder }?.path
    }

    fun start(at: Int, before: Selection, finger: Offset) {
        this.before = before
        anchor = items[at].path
        last = -1
        this.finger = finger
        active = true
        reachIndex(at)
    }

    fun move(list: LazyGridState, finger: Offset) {
        this.finger = finger
        reach(list)
    }

    fun reach(list: LazyGridState) {
        list.cellNear(finger)?.let(cells::toItem)?.takeIf { it in items.indices }?.let(::reachIndex)
    }

    private fun reachIndex(at: Int) {
        if (at == last) return
        last = at
        // By its path: rows may arrive or leave during the drag.
        val from = items.indexOfFirst { it.path == anchor }
        onSelect(before.withRange(items, if (from < 0) at else from, at))
    }

    /** How far to scroll this frame: faster the closer the finger is to an edge. */
    fun edgeStep(list: LazyGridState): Float {
        val height = list.layoutInfo.viewportSize.height
        val zone = height * 0.14f
        return when {
            finger.y < zone -> -(zone - finger.y)
            finger.y > height - zone -> finger.y - (height - zone)
            else -> 0f
        }.coerceIn(-zone, zone) * 0.16f
    }
}

private fun LazyGridItemInfo.holds(point: Offset) =
    point.x >= offset.x && point.x < offset.x + size.width && point.y >= offset.y && point.y < offset.y + size.height

/** The cell under the finger, or the last one before it. */
private fun LazyGridState.cellNear(finger: Offset): Int? {
    val cells = layoutInfo.visibleItemsInfo
    return (cells.firstOrNull { it.holds(finger) }
        ?: cells.lastOrNull { it.offset.y <= finger.y && (it.offset.x <= finger.x || it.offset.y + it.size.height <= finger.y) }
        ?: cells.firstOrNull())?.index
}

/** Two fingers make the icons bigger or smaller, one step at a time. The grid stretches a little, to say it's felt. */
@Composable
private fun Modifier.pinching(on: Boolean, size: IconSize, onSize: (IconSize) -> Unit): Modifier {
    if (!on) return this
    val touch = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(size)
    val change by rememberUpdatedState(onSize)
    val stretch = remember { Animatable(1f) }
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zoom = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } < 2) continue
                zoom *= event.calculateZoom()
                event.changes.forEach { it.consume() }
                val next = if (zoom > 1.25f) now.bigger else if (zoom < 0.8f) now.smaller else now
                if (next != now) {
                    touch.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    change(next)
                }
                if (zoom > 1.25f || zoom < 0.8f) zoom = 1f
                scope.launch { stretch.snapTo(1f + (zoom - 1f) * 0.25f) }
            } while (event.changes.any { it.pressed })
            scope.launch { stretch.animateTo(1f) }
        }
    }.graphicsLayer {
        scaleX = stretch.value
        scaleY = stretch.value
    }
}

/**
 * Holding selects; the finger is then ours until it lifts, so the list doesn't scroll and the row doesn't open. With two
 * folders side by side ([sides]), a finger that leaves sideways, or that held an item already selected, takes the items
 * with it; one that goes up or down selects a range, as it always does.
 */
@Composable
private fun Modifier.holdAndDrag(list: LazyGridState, drag: DragRange, selection: Selection, sides: Sides?): Modifier {
    val touch = LocalHapticFeedback.current
    val now by rememberUpdatedState(selection)
    val wide by rememberUpdatedState(LocalWindowInfo.current.containerSize.width.toFloat())
    return pointerInput(list, sides) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val finger = event.changes.firstOrNull { it.id == down.id }
                    if (finger == null || !finger.pressed || event.changes.size > 1) break
                    if ((finger.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (moved != null) return@awaitEachGesture
            val at = list.layoutInfo.visibleItemsInfo.firstOrNull { it.holds(down.position) }?.index?.let(drag.cells::toItem)
            if (at == null || at !in drag.items.indices) return@awaitEachGesture
            touch.performHapticFeedback(HapticFeedbackType.LongPress)
            val held = drag.items[at]
            val before = now
            drag.start(at, before, down.position)
            var decided = sides?.isSplit != true
            var carries = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val finger = event.changes.firstOrNull { it.id == down.id }
                    event.changes.forEach { it.consume() }
                    if (finger == null || !finger.pressed) {
                        if (carries && sides?.letGo() == true) drag.onSelect(Selection())
                        break
                    }
                    if (!decided) {
                        val way = finger.position - down.position
                        if (way.getDistance() <= viewConfiguration.touchSlop) continue
                        decided = true
                        carries = held in before || abs(way.x) > abs(way.y)
                        if (carries) {
                            drag.active = false
                            sides?.lift(drag.items.filter { it in before || it.path == held.path }, drag.onScreen(finger.position))
                        }
                    }
                    if (carries) sides?.carryTo(drag.onScreen(finger.position), wide) else drag.move(list, finger.position)
                }
            } finally {
                if (carries) sides?.stopCarrying()
                drag.active = false
            }
        }
    }
}
