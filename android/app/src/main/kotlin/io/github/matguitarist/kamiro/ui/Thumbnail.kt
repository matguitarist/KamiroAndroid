package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.data.Thumbnails
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind

/** Where each thumbnail of a page is, so a preview can grow out of it and go back to it. */
@Stable
class Spots {
    private val places = HashMap<String, LayoutCoordinates>()
    /** The item whose preview is open: its thumbnail isn't drawn, since it's the one that grew. */
    var lifted by mutableStateOf<String?>(null)

    fun put(path: String, place: LayoutCoordinates) { places[path] = place }

    fun remove(path: String) { places.remove(path) }

    /** On the page, even the part that's scrolled past an edge; null when it isn't on screen. */
    fun of(path: String): Rect? = places[path]?.takeIf { it.isAttached }?.let { Rect(it.localToRoot(Offset.Zero), it.size.toSize()) }
}

val LocalSpots = staticCompositionLocalOf { Spots() }

/** For items that aren't files, as in a zip: there's nothing to make a thumbnail from. */
val LocalIconsOnly = staticCompositionLocalOf { false }

/** A small picture of what's in the file, or its icon until it's read and for files that have none. */
@Composable
fun Thumbnail(item: FileItem, modifier: Modifier, big: Boolean = false, iconPart: Float = 0.4f) {
    // Most files have none: their rows cost less.
    if (!Thumbnails.canHave(item) || LocalIconsOnly.current) return ItemIcon(item, modifier, iconPart)
    val thumbnails = (LocalContext.current.applicationContext as KamiroApp).thumbnails
    val picture by produceState(thumbnails.known(item, big), item.path, item.modified, item.size, big) {
        value = thumbnails.of(item, big) ?: value
    }
    val spots = LocalSpots.current
    DisposableEffect(spots, item.path) { onDispose { spots.remove(item.path) } }
    val placed = modifier.onPlaced { spots.put(item.path, it) }.graphicsLayer { alpha = if (spots.lifted == item.path) 0f else 1f }
    val shown = picture
    if (shown == null) return ItemIcon(item, placed, iconPart)
    val shape = MaterialTheme.shapes.medium
    Box(placed.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Image(
            shown, null, Modifier.fillMaxSize().padding(if (item.kind == Kind.App) 4.dp else 0.dp),
            // A page is known by its top.
            alignment = if (item.kind == Kind.Document) Alignment.TopCenter else Alignment.Center,
            contentScale = if (item.kind == Kind.App) ContentScale.Fit else ContentScale.Crop,
        )
    }
}

/** Says a thumbnail is a video's. */
@Composable
fun PlayMark(modifier: Modifier = Modifier) {
    Box(modifier.padding(6.dp).size(24.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), Alignment.Center) {
        Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = Color.White)
    }
}
