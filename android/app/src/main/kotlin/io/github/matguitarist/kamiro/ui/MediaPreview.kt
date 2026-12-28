package io.github.matguitarist.kamiro.ui

import io.github.matguitarist.kamiro.server.ServerPath
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.androidlib.shell.rememberReduceMotion
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Preview
import io.github.matguitarist.kamiro.work.FileWork
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How far a preview is from its thumbnail (0) to the whole screen (1), and what a finger or the back gesture does to it
 * meanwhile. It moves the page as one, so nothing is laid out again.
 */
@Stable
class Flight {
    val open = Animatable(0f)
    val drag = Animatable(Offset.Zero, Offset.VectorConverter)
    /** The back gesture, 0 to 1. */
    var leaving by mutableFloatStateOf(0f)
    var box by mutableStateOf(Size.Zero)
    /** Where the thumbnail is; null when it isn't on screen. */
    var from by mutableStateOf<Rect?>(null)
    /** Width over height of what's shown; the screen's own when it isn't known. */
    var aspect by mutableFloatStateOf(0f)

    val isAtRest: Boolean get() = open.value == 1f && drag.value == Offset.Zero && leaving == 0f
    private val dragged: Float get() = if (box.height == 0f) 0f else (abs(drag.value.y) / box.height).coerceAtMost(1f)
    /** How much of the page behind is covered. */
    val cover: Float get() = open.value * (1f - max(dragged * 1.4f, leaving * 0.5f)).coerceIn(0f, 1f)

    /** What the picture covers once it's open. */
    private fun fitted(): Size {
        if (aspect == 0f || box.isEmpty()) return box
        val width = min(box.width, box.height * aspect)
        return Size(width, width / aspect)
    }

    fun apply(layer: GraphicsLayerScope) = with(layer) {
        if (isAtRest || box.isEmpty()) return@with
        val part = open.value
        val whole = fitted()
        val middle = Offset(box.width / 2, box.height / 2)
        val held = 1f - dragged * 0.4f - leaving * 0.12f
        val start = from
        val small = if (start == null) 0.85f else max(start.width / whole.width, start.height / whole.height)
        val scale = lerp(small, held, part)
        val place = lerp(start?.center ?: middle, middle + drag.value, part)
        scaleX = scale
        scaleY = scale
        translationX = place.x - middle.x
        translationY = place.y - middle.y
        if (start == null) alpha = part
        else if (part < 1f) {
            // The thumbnail is a square cut from the picture: the cut opens as it grows.
            val seen = lerp(start.size, whole * held, part) / scale
            shape = Cut(Rect(middle - Offset(seen.width / 2, seen.height / 2), seen), (1f - part) * 12.dp.toPx() / scale)
            clip = true
        }
    }

    private class Cut(val area: Rect, val corner: Float) : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
            Outline.Rounded(RoundRect(area, CornerRadius(corner)))
    }
}

/** What a page tells the preview it's in. */
@Stable
class PreviewState(val flight: Flight) {
    /** The bars above and below. */
    var bars by mutableStateOf(true)
    /** Width over height of each item, once known. */
    val aspects = mutableStateMapOf<String, Float>()
    /** The video on screen. */
    var player by mutableStateOf<Player?>(null)
}

/**
 * The pictures and videos of a page, full screen, one after the other. It grows out of the thumbnail in [Spots] and goes
 * back into it. [items] are the page's own, in its order.
 */
@Composable
fun MediaPreview(work: FileWork, actions: ItemActions, items: List<FileItem>) {
    val opened = actions.previewing ?: return
    // What was just put in the trash leaves at once; if Undo brings it back, the list has it again.
    var going by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(items) { going = going.filterTo(HashSet()) { path -> items.any { it.path == path } } }
    val problem by work.problem.collectAsStateWithLifecycle()
    LaunchedEffect(problem) { if (problem != null) going = emptySet() }
    val media = remember(items, going) { items.filter { Preview.of(it)?.isMedia == true && it.path !in going } }
    var hadSome by remember { mutableStateOf(false) }
    if (media.isEmpty()) {
        // The list may still be on its way.
        LaunchedEffect(hadSome) { if (hadSome) actions.closePreview() }
        return
    }
    hadSome = true
    // What was opened in a zip is only a copy.
    val isCopy = work.isLook(opened)
    Media(actions, media, opened, isCopy, onTrash = { item ->
        actions.trash(listOf(item)) { going = going + item.path }
    })
}

@Composable
private fun Media(actions: ItemActions, media: List<FileItem>, opened: String, isCopy: Boolean, onTrash: (FileItem) -> Unit) {
    val scope = rememberCoroutineScope()
    val still = rememberReduceMotion()
    val state = remember { PreviewState(Flight()) }
    val flight = state.flight
    val spots = actions.spots
    val thumbnails = (LocalContext.current.applicationContext as KamiroApp).thumbnails
    val pages = rememberPagerState(remember { media.indexOfFirst { it.path == opened }.coerceAtLeast(0) }) { media.size }
    val here = media[pages.currentPage.coerceIn(media.indices)]
    var closing by remember { mutableStateOf(false) }

    fun aspectOf(item: FileItem) =
        state.aspects[item.path] ?: thumbnails.known(item, big = true)?.let { it.width.toFloat() / it.height } ?: 0f

    fun close() {
        if (closing) return
        closing = true
        state.bars = false
        scope.launch {
            flight.from = if (still) null else spots.of(here.path)
            flight.aspect = aspectOf(here)
            flight.open.animateTo(0f, tween(MOVE, easing = SMOOTH))
            actions.closePreview()
        }
    }

    LaunchedEffect(flight.box != Size.Zero) {
        if (flight.box == Size.Zero || flight.open.value == 1f) return@LaunchedEffect
        flight.from = if (still) null else spots.of(here.path)
        flight.aspect = aspectOf(here)
        flight.open.animateTo(1f, tween(MOVE, easing = SMOOTH))
    }
    LaunchedEffect(here.path) {
        actions.previewing = here.path
        // The list behind follows, so there's a thumbnail to go back to.
        spots.lifted = here.path
    }
    DisposableEffect(Unit) { onDispose { spots.lifted = null } }
    PredictiveBackHandler(!closing) { gesture ->
        try {
            gesture.collect { if (!still) flight.leaving = it.progress }
            close()
        } catch (cancelled: CancellationException) {
            flight.leaving = 0f
            throw cancelled
        }
    }

    val bars = LocalBars.current
    bars.Take()
    SystemBars(dark = !closing, shown = state.bars || closing)
    HideSoon(state)

    Box(
        Modifier.fillMaxSize().onSizeChanged { flight.box = it.toSize() }.testTag("preview")
            // Read when it's drawn: the page isn't laid out again at each frame.
            .drawBehind { drawRect(Color.Black, alpha = flight.cover) }
            // Nothing gets through to the list behind.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        HorizontalPager(
            pages, Modifier.fillMaxSize().graphicsLayer { flight.apply(this) }, key = { media[it].path },
            pageSpacing = 16.dp, beyondViewportPageCount = 1, userScrollEnabled = flight.isAtRest,
        ) { at ->
            val item = media[at]
            val current = at == pages.settledPage
            if (Preview.of(item) == Preview.Video) VideoPage(item, state, current, starts = item.path == actions.tapped, ::close) { actions.open(item, choose = true) }
            else PicturePage(item, state, current, ::close) { actions.open(item, choose = true) }
        }
        Bars(state, item = here, at = pages.currentPage, of = media.size, onClose = ::close, actions, isCopy, onTrash)
    }
}

@Composable
private fun BoxScope.Bars(state: PreviewState, item: FileItem, at: Int, of: Int, onClose: () -> Unit, actions: ItemActions, isCopy: Boolean, onTrash: (FileItem) -> Unit) {
    val shown = state.bars && state.flight.isAtRest
    AnimatedVisibility(shown, Modifier.align(Alignment.TopCenter), fadeIn(), fadeOut()) {
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(SHADE, Color.Transparent)))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClose, Modifier.testTag("preview-close")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), tint = Color.White)
            }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    item.name, Modifier.testTag("preview-name").semantics { heading() }, Color.White,
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                )
                Text(
                    listOfNotNull(if (of > 1) stringResource(R.string.position, at + 1, of) else null, whenText(item.modified), sizeText(item.size)).joinToString(" · "),
                    color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    AnimatedVisibility(shown, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
        Column(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, SHADE)))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(start = 12.dp, end = 12.dp, top = 32.dp, bottom = 8.dp),
        ) {
            state.player?.let { PlayerBar(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val each = Modifier.weight(1f)
                BarButton(Icons.Outlined.Share, stringResource(R.string.share_short), "preview-share", each, color = Color.White) { actions.share(listOf(item)) }
                BarButton(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.open_with_short), "preview-open", each, color = Color.White) {
                    actions.open(item, choose = true)
                }
                if (isCopy) return@Row
                BarButton(Icons.Outlined.Info, stringResource(R.string.properties), "preview-properties", each, color = Color.White) {
                    actions.properties = listOf(item)
                }
                BarButton(
                    Icons.Outlined.Delete, stringResource(if (ServerPath.isOne(item.path)) R.string.delete_short else R.string.trash_short), "preview-trash", each,
                    spoken = stringResource(if (ServerPath.isOne(item.path)) R.string.delete_now else R.string.move_to_trash), color = Color.White,
                ) { onTrash(item) }
            }
        }
    }
}

/** While a video plays, the bars leave after three seconds; not for someone who hears the screen rather than sees it. */
@Composable
private fun HideSoon(state: PreviewState) {
    val context = LocalContext.current
    val player = state.player
    LaunchedEffect(player?.isPlaying, player?.isSeeking, state.bars) {
        if (player?.isPlaying != true || player.isSeeking || !state.bars) return@LaunchedEffect
        if (context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled) return@LaunchedEffect
        delay(3_000)
        state.bars = false
    }
}

/** White icons at the top of the phone while the page is black, and none at all when the preview's own bars are hidden. */
@Composable
private fun SystemBars(dark: Boolean, shown: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    val before = remember { controller.isAppearanceLightStatusBars to controller.isAppearanceLightNavigationBars }
    LaunchedEffect(dark, shown) {
        controller.isAppearanceLightStatusBars = !dark && before.first
        controller.isAppearanceLightNavigationBars = !dark && before.second
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (shown) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(controller) {
        onDispose {
            controller.isAppearanceLightStatusBars = before.first
            controller.isAppearanceLightNavigationBars = before.second
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private const val MOVE = 320
private val SMOOTH = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val SHADE = Color.Black.copy(alpha = 0.6f)
