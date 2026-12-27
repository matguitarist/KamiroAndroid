package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Selection
import kotlinx.coroutines.delay

/**
 * A folder's rows. A tap opens, or selects once something is; holding selects, and dragging from there takes a range.
 * [show] is an item to bring into view when it's there; [onShown] hears it was. A new [question] starts again from the
 * top. [place] says where each item is; [header] goes above a row, as part of it.
 */
@Composable
fun ItemList(
    items: List<FileItem>,
    counts: Map<String, Int>,
    hidden: Boolean,
    selection: Selection,
    cut: Set<String>,
    bottom: Dp,
    show: String?,
    onShown: () -> Unit,
    onOpen: (FileItem) -> Unit,
    onSelect: (Selection) -> Unit,
    onCount: suspend (FileItem) -> Unit,
    question: String = "",
    place: ((FileItem) -> String)? = null,
    header: @Composable (Int) -> Unit = {},
) {
    val list = rememberLazyListState()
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

    LaunchedEffect(items, show) {
        if (show == null || show == shown) return@LaunchedEffect
        val at = items.indexOfFirst { it.path == show }
        if (at < 0) return@LaunchedEffect
        shown = show
        val seen = list.layoutInfo.visibleItemsInfo
        // Already in plain view: only the mark, the list doesn't jump.
        if (at !in seen.drop(1).dropLast(2).map { it.index }) list.scrollToItem((at - 2).coerceAtLeast(0))
        marked = show
        onShown()
    }
    LaunchedEffect(marked) {
        if (marked != null) {
            delay(2_500)
            marked = null
        }
    }

    val drag = remember { DragRange() }
    drag.items = rememberUpdatedState(items).value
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

    LazyColumn(
        Modifier.fillMaxSize().testTag("items").holdAndDrag(list, drag, selection),
        state = list,
        contentPadding = PaddingValues(bottom = 16.dp + bottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        itemsIndexed(items, key = { _, item -> item.path }, contentType = { _, item -> item.isFolder }) { at, item ->
            if (item.isFolder) {
                LaunchedEffect(item.path, item.modified, hidden) { onCount(item) }
            }
            Column {
                header(at)
                ItemRow(
                    item, counts[item.path], marked == item.path, item in selection, item.path in cut,
                    onClick = { if (selection.isEmpty) onOpen(item) else onSelect(selection.toggling(item)) },
                    onSelect = { onSelect(selection.toggling(item)) },
                    selecting = !selection.isEmpty,
                    place = place?.invoke(item),
                )
            }
        }
    }
}

/** A range being dragged: from the item that was held to the one under the finger, added to what was selected before. */
private class DragRange {
    var items: List<FileItem> = emptyList()
    var onSelect: (Selection) -> Unit = {}
    var active by mutableStateOf(false)
    private var before = Selection()
    private var anchor: String? = null
    private var last = -1
    private var y = 0f

    fun start(at: Int, before: Selection, y: Float) {
        this.before = before
        anchor = items[at].path
        last = -1
        this.y = y
        active = true
        reachIndex(at)
    }

    fun move(list: LazyListState, y: Float) {
        this.y = y
        reach(list)
    }

    fun reach(list: LazyListState) {
        list.indexAt(y)?.let(::reachIndex)
    }

    private fun reachIndex(at: Int) {
        if (at == last) return
        last = at
        // By its path: rows may arrive or leave during the drag.
        val from = items.indexOfFirst { it.path == anchor }
        onSelect(before.withRange(items, if (from < 0) at else from, at))
    }

    /** How far to scroll this frame: faster the closer the finger is to an edge. */
    fun edgeStep(list: LazyListState): Float {
        val height = list.layoutInfo.viewportSize.height
        val zone = height * 0.14f
        return when {
            y < zone -> -(zone - y)
            y > height - zone -> y - (height - zone)
            else -> 0f
        }.coerceIn(-zone, zone) * 0.16f
    }
}

private fun LazyListState.indexAt(y: Float): Int? {
    val rows = layoutInfo.visibleItemsInfo
    return (rows.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: if (y < 0) rows.firstOrNull() else rows.lastOrNull())?.index
}

/** Holding selects; the finger is then ours until it lifts, so the list doesn't scroll and the row doesn't open. */
@Composable
private fun Modifier.holdAndDrag(list: LazyListState, drag: DragRange, selection: Selection): Modifier {
    val touch = LocalHapticFeedback.current
    val now by rememberUpdatedState(selection)
    return pointerInput(list) {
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
            val at = list.layoutInfo.visibleItemsInfo.firstOrNull { down.position.y >= it.offset && down.position.y < it.offset + it.size }?.index
            if (at == null || at !in drag.items.indices) return@awaitEachGesture
            touch.performHapticFeedback(HapticFeedbackType.LongPress)
            drag.start(at, now, down.position.y)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val finger = event.changes.firstOrNull { it.id == down.id }
                    event.changes.forEach { it.consume() }
                    if (finger == null || !finger.pressed) break
                    drag.move(list, finger.position.y)
                }
            } finally {
                drag.active = false
            }
        }
    }
}
