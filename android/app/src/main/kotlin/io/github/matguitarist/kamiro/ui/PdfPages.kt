package io.github.matguitarist.kamiro.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.PdfBook
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The pages of a PDF, one under the other. Only those in view are drawn; two fingers zoom. */
@Composable
fun PdfPages(book: PdfBook) {
    val list = rememberLazyListState()
    // Height over width. Pages mostly have the first one's shape, until each says its own.
    val shapes = remember(book) { mutableStateMapOf<Int, Float>() }
    LaunchedEffect(book) { runCatching { shapes[0] = book.shape(0) } }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var across by rememberSaveable { mutableFloatStateOf(0f) }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).clipToBounds()) {
        val screen = constraints.maxWidth
        // Drawn again once the fingers are still; meanwhile the picture stretches.
        var drawn by remember { mutableIntStateOf((screen * zoom).roundToInt().coerceAtMost(SHARPEST)) }
        LaunchedEffect(zoom, screen) {
            delay(200)
            drawn = (screen * zoom).roundToInt().coerceAtMost(SHARPEST)
        }
        fun limited(x: Float, zoom: Float) = x.coerceIn(0f, screen * (zoom - 1))
        LazyColumn(
            Modifier.fillMaxHeight()
                .zooming { change, moveX, x, y ->
                    val new = (zoom * change).coerceIn(1f, CLOSEST)
                    val by = new / zoom
                    across = limited((across + x) * by - x - moveX, new)
                    if (by != 1f) list.keepUnder(y, by)
                    zoom = new
                }
                .draggable(rememberDraggableState { across = limited(across - it, zoom) }, Orientation.Horizontal, enabled = zoom > 1f)
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .offset { IntOffset(-across.roundToInt(), 0) }
                .requiredWidth(with(LocalDensity.current) { (screen * zoom).toDp() })
                .testTag("pdf"),
            state = list, verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        ) {
            items(book.pages) { at -> Page(book, at, shapes[at] ?: shapes[0] ?: A4, drawn) { shapes[at] = it } }
        }
        PageNumber(list, book.pages, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun Page(book: PdfBook, at: Int, shape: Float, width: Int, onShape: (Float) -> Unit) {
    val picture by produceState<ImageBitmap?>(null, book, width) {
        value = runCatching { book.draw(at, width) }.getOrNull()?.also { onShape(it.height.toFloat() / it.width) } ?: value
    }
    val spoken = stringResource(R.string.position, at + 1, book.pages)
    Box(Modifier.fillMaxWidth().aspectRatio(1 / shape).background(Color.White).semantics { contentDescription = spoken }) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

/** "12 of 300", while the pages move and a little after. */
@Composable
private fun PageNumber(list: LazyListState, pages: Int, modifier: Modifier) {
    // The page in the middle of the screen.
    val at by remember {
        derivedStateOf {
            val info = list.layoutInfo
            val middle = info.viewportSize.height / 2
            info.visibleItemsInfo.lastOrNull { it.offset <= middle }?.index ?: 0
        }
    }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(list.isScrollInProgress) {
        if (list.isScrollInProgress) shown = true
        else {
            delay(1_500)
            shown = false
        }
    }
    AnimatedVisibility(shown, modifier.padding(12.dp), fadeIn(), fadeOut()) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
            Text(
                stringResource(R.string.position, at + 1, pages), Modifier.padding(horizontal = 12.dp, vertical = 6.dp).testTag("page-number"),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** What's [y] pixels down stays there when the pages get [by] times bigger. */
private fun LazyListState.keepUnder(y: Float, by: Float) {
    val item = layoutInfo.visibleItemsInfo.lastOrNull { it.offset <= y } ?: return
    val inside = y - item.offset
    requestScrollToItem(item.index, (inside * by - y).roundToInt())
}

/** Two fingers: how much closer, how far sideways, and around which point. One finger is left to the list. */
private fun Modifier.zooming(onZoom: (change: Float, moveX: Float, x: Float, y: Float) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } < 2) continue
            val at = event.calculateCentroid(useCurrent = false)
            if (at.isSpecified) onZoom(event.calculateZoom(), event.calculatePan().x, at.x, at.y)
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

private const val A4 = 1.414f
private const val CLOSEST = 4f
/** The widest a page is drawn, in pixels: at about 290 dots per inch, letters are sharp, and a page takes 32 MB. */
private const val SHARPEST = 2_400
