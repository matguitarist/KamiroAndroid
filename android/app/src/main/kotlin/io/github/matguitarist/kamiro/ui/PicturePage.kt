package io.github.matguitarist.kamiro.ui

import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Picture
import io.github.matguitarist.kamiro.data.PictureDetail
import io.github.matguitarist.kamiro.data.Pictures
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Upright
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How close a picture is looked at. 1 is all of it on screen. */
@Stable
class Zoom {
    var scale by mutableFloatStateOf(1f)
        private set
    /** From the middle of the screen, in pixels. */
    var offset by mutableStateOf(Offset.Zero)
        private set
    var box by mutableStateOf(Size.Zero)
    /** The picture's own size, in pixels. */
    var picture by mutableStateOf(Size.Zero)
    val isIn: Boolean get() = scale > 1.01f

    /** What it covers at 1. */
    val fitted: Size get() {
        if (picture.isEmpty() || box.isEmpty()) return box
        val part = min(box.width / picture.width, box.height / picture.height)
        return picture * part
    }
    /** Up to twice its own pixels, and never less than four times. */
    private val most: Float get() = if (picture.isEmpty()) 4f else max(4f, 2 * picture.width / fitted.width)
    /** What two taps go to: the whole screen covered, or closer. */
    private val closer: Float get() = max(2.5f, max(box.width / fitted.width, box.height / fitted.height)).coerceAtMost(most)

    private fun limited(offset: Offset, scale: Float): Offset {
        val x = max(0f, (fitted.width * scale - box.width) / 2)
        val y = max(0f, (fitted.height * scale - box.height) / 2)
        return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
    }

    /** What's under [at] stays under it. */
    fun by(change: Float, move: Offset, at: Offset) {
        val new = (scale * change).coerceIn(1f, most)
        val point = at - Offset(box.width / 2, box.height / 2)
        offset = limited(point + (offset - point) * (new / scale) + move, new)
        scale = new
    }

    suspend fun toggle(at: Offset) {
        val from = scale
        val to = if (isIn) 1f else closer
        val goal = if (isIn) Offset(box.width / 2, box.height / 2) else at
        Animatable(from).animateTo(to, tween(250)) { by(value / scale, Offset.Zero, goal) }
    }

    suspend fun fling(speed: Offset) {
        var last = Offset.Zero
        Animatable(Offset.Zero, Offset.VectorConverter).animateDecay(speed, exponentialDecay(1.5f)) {
            by(1f, value - last, Offset.Zero)
            last = value
        }
    }

    suspend fun reset() {
        if (scale != 1f) Animatable(scale).animateTo(1f, tween(200)) { by(value / scale, Offset.Zero, Offset(box.width / 2, box.height / 2)) }
    }

    /** The part of the picture on screen, in its own pixels. */
    fun seen(): Rect {
        val part = fitted.width * scale / picture.width
        val left = (box.width - fitted.width * scale) / 2 + offset.x
        val top = (box.height - fitted.height * scale) / 2 + offset.y
        return Rect(-left / part, -top / part, (box.width - left) / part, (box.height - top) / part).intersect(Rect(Offset.Zero, picture))
    }
}

/**
 * A finger on a page: two of them zoom, one moves what's zoomed in, and otherwise down puts the page back where it came
 * from. Sideways is left to the pages.
 */
@Composable
fun Modifier.previewTouch(flight: Flight, scope: CoroutineScope, zoom: Zoom?, onClose: () -> Unit, onTap: () -> Unit): Modifier {
    val close by rememberUpdatedState(onClose)
    val tap by rememberUpdatedState(onTap)
    return pointerInput(zoom) {
        detectTapGestures(onDoubleTap = if (zoom == null) null else ({ at -> scope.launch { zoom.toggle(at) } }), onTap = { tap() })
    }.pointerInput(zoom) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val speed = VelocityTracker()
            var total = Offset.Zero
            var zooming = false
            var dragging = false
            while (true) {
                val event = awaitPointerEvent()
                val fingers = event.changes.count { it.pressed }
                if (fingers == 0) break
                val move = event.calculatePan()
                event.changes.firstOrNull { it.id == down.id }?.let { speed.addPosition(it.uptimeMillis, it.position) }
                if (!zooming && !dragging) {
                    // The pages, or a slider, have it already.
                    if (event.changes.any { it.isConsumed }) break
                    total += move
                    val far = total.getDistance() > viewConfiguration.touchSlop
                    when {
                        zoom != null && fingers > 1 -> zooming = true
                        !far -> continue
                        zoom?.isIn == true -> zooming = true
                        total.y > abs(total.x) -> dragging = true
                        else -> break
                    }
                }
                if (zooming && zoom != null) {
                    val at = event.calculateCentroid(useCurrent = false)
                    if (at.isSpecified) zoom.by(event.calculateZoom(), move, at)
                } else {
                    scope.launch { flight.drag.snapTo(flight.drag.value + move) }
                }
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            val pace = speed.calculateVelocity().let { Offset(it.x, it.y) }
            if (zooming && zoom?.isIn == true) scope.launch { zoom.fling(pace) }
            if (dragging) {
                if (flight.drag.value.y > 96.dp.toPx() || pace.y > 1_200.dp.toPx()) close()
                else scope.launch { flight.drag.animateTo(Offset.Zero) }
            }
        }
    }
}

@Composable
fun PicturePage(item: FileItem, state: PreviewState, current: Boolean, onClose: () -> Unit, onOpenElsewhere: () -> Unit) {
    val scope = rememberCoroutineScope()
    val zoom = remember { Zoom() }
    val thumbnails = (LocalContext.current.applicationContext as KamiroApp).thumbnails
    val small = remember(item) { thumbnails.known(item, big = true) }
    var failed by remember(item) { mutableStateOf(false) }
    val picture by produceState<Picture?>(null, item, zoom.box) {
        val box = zoom.box
        if (box.isEmpty()) return@produceState
        value = withContext(Dispatchers.IO) { Pictures.read(item.path, box.width.roundToInt(), box.height.roundToInt()) } ?: value
        failed = value == null
        value?.let {
            zoom.picture = Size(it.width.toFloat(), it.height.toFloat())
            state.aspects[item.path] = it.width.toFloat() / it.height
        }
    }
    var detail by remember(item) { mutableStateOf<Pair<Rect, ImageBitmap>?>(null) }
    LaunchedEffect(current) { if (!current) { zoom.reset(); detail = null } }
    // Close up, the bars leave the picture alone.
    LaunchedEffect(current) { if (current) snapshotFlow { zoom.isIn }.drop(1).collect { state.bars = !it } }
    // Going back to the thumbnail from close up: the whole picture goes.
    LaunchedEffect(Unit) { snapshotFlow { state.flight.open.targetValue == 0f && state.flight.open.isRunning }.collect { if (it) zoom.reset() } }
    if (current && picture?.image != null) Sharpen(item, zoom, picture) { detail = it }

    Box(
        Modifier.fillMaxSize().onSizeChanged { zoom.box = it.toSize() }
            .previewTouch(state.flight, scope, zoom.takeIf { !failed }, onClose) { state.bars = !state.bars }
            .semantics { contentDescription = item.name }.testTag("preview-picture"),
        Alignment.Center,
    ) {
        val moving = picture?.moving
        if (failed) CantShow(R.string.picture_failed, onOpenElsewhere)
        else if (moving != null) Moving(moving, Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom.scale
            scaleY = zoom.scale
            translationX = zoom.offset.x
            translationY = zoom.offset.y
        })
        else Canvas(Modifier.fillMaxSize()) {
            val whole = picture?.image ?: small ?: return@Canvas
            // Before the picture is read, its thumbnail has the same shape.
            val fitted = if (picture != null) zoom.fitted else Size(whole.width.toFloat(), whole.height.toFloat()).let { it * min(size.width / it.width, size.height / it.height) }
            val shown = fitted * zoom.scale
            val corner = Offset((size.width - shown.width) / 2, (size.height - shown.height) / 2) + zoom.offset
            draw(whole, Rect(corner, shown))
            detail?.let { (area, sharp) ->
                val part = shown.width / zoom.picture.width
                draw(sharp, Rect(corner + area.topLeft * part, area.size * part))
            }
        }
    }
}

private fun DrawScope.draw(image: ImageBitmap, area: Rect) = drawImage(
    image, dstOffset = IntOffset(area.left.roundToInt(), area.top.roundToInt()),
    dstSize = IntSize(area.width.roundToInt(), area.height.roundToInt()), filterQuality = FilterQuality.Medium,
)

/** Close up, and once the fingers are still, reads the part in view again at the size it's seen. */
@Composable
private fun Sharpen(item: FileItem, zoom: Zoom, picture: Picture?, onRead: (Pair<Rect, ImageBitmap>?) -> Unit) {
    val image = picture?.image ?: return
    // It has all its pixels already.
    if (image.width >= picture.width) return
    val told by rememberUpdatedState(onRead)
    var decoder by remember(item) { mutableStateOf<PictureDetail?>(null) }
    LaunchedEffect(item, picture) {
        snapshotFlow { zoom.scale to zoom.offset }.collectLatest {
            if (!zoom.isIn) return@collectLatest told(null)
            delay(150)
            val reader = decoder ?: withContext(Dispatchers.IO) { PictureDetail.of(item.path, picture.width, picture.height) }?.also { decoder = it }
            val seen = zoom.seen()
            val area = Upright.Area(
                seen.left.toInt(), seen.top.toInt(),
                (seen.right.toInt() + 1).coerceAtMost(picture.width), (seen.bottom.toInt() + 1).coerceAtMost(picture.height),
            )
            if (reader == null || area.right <= area.left || area.bottom <= area.top) return@collectLatest
            val across = min(zoom.box.width, zoom.fitted.width * zoom.scale).roundToInt()
            val sharp = withContext(Dispatchers.IO) { runCatching { reader.read(area, across) }.getOrNull() } ?: return@collectLatest
            told(Rect(area.left.toFloat(), area.top.toFloat(), area.right.toFloat(), area.bottom.toFloat()) to sharp)
        }
    }
    DisposableEffect(item) { onDispose { decoder?.let { old -> CoroutineScope(Dispatchers.IO).launch { old.close() } } } }
}

/** A GIF or a WebP that moves. */
@Composable
private fun Moving(picture: AnimatedImageDrawable, modifier: Modifier) {
    AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, modifier) { view ->
        if (view.drawable !== picture) {
            view.setImageDrawable(picture)
            picture.start()
        }
    }
    DisposableEffect(picture) { onDispose { picture.stop() } }
}

/** On the black page: what's wrong, and another app for it. */
@Composable
fun CantShow(text: Int, onOpenElsewhere: () -> Unit) {
    Column(Modifier.padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        Text(stringResource(text), color = Color.White, textAlign = TextAlign.Center)
        OutlinedButton(onOpenElsewhere, Modifier.testTag("preview-elsewhere")) { Text(stringResource(R.string.open_with), color = Color.White) }
    }
}
