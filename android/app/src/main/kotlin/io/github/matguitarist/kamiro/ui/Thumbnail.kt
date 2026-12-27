package io.github.matguitarist.kamiro.ui

import android.media.ThumbnailUtils
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The picture of an image or a video, small; its icon until it's read, and for anything else. */
@Composable
fun Thumbnail(item: FileItem, modifier: Modifier) {
    val key = "${item.path} ${item.modified}"
    val picture by produceState(pictures[key], key) {
        if (value == null) value = withContext(reading) { read(item) }?.also { pictures.put(key, it) }
    }
    val shown = picture
    if (shown == null) ItemIcon(item, modifier)
    else Image(shown, null, modifier.clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
}

private fun read(item: FileItem): ImageBitmap? = runCatching {
    when (item.kind) {
        Kind.Image -> ThumbnailUtils.createImageThumbnail(File(item.path), SIZE, null)
        Kind.Video -> ThumbnailUtils.createVideoThumbnail(File(item.path), SIZE, null)
        else -> null
    }
}.getOrNull()?.asImageBitmap()

private val SIZE = Size(256, 256)
/** The last ones seen, so coming back to a page doesn't flash icons. */
private val pictures = LruCache<String, ImageBitmap>(48)
private val reading = Dispatchers.IO.limitedParallelism(4)
