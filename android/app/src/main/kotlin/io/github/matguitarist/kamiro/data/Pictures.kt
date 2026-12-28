package io.github.matguitarist.kamiro.data

import android.content.res.AssetFileDescriptor
import io.github.matguitarist.kamiro.server.ServerPath
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.media.ExifInterface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.matguitarist.kamiro.model.Upright
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/** A picture ready to show. [width] and [height] are the file's own, upright: what's in memory is smaller. */
class Picture(val image: ImageBitmap?, val moving: AnimatedImageDrawable?, val width: Int, val height: Int)

/** Pictures, never bigger in memory than the screen needs. Not for the main thread. */
object Pictures {
    fun source(path: String): ImageDecoder.Source = if (!ServerPath.isOne(path)) ImageDecoder.createSource(File(path))
    else ImageDecoder.createSource { AssetFileDescriptor(OpenedFile.read(path), 0, AssetFileDescriptor.UNKNOWN_LENGTH) }

    /** The whole picture, to fit in [boxWidth] by [boxHeight] pixels. Null when Android can't read it. */
    fun read(path: String, boxWidth: Int, boxHeight: Int): Picture? = try {
        var width = 0
        var height = 0
        val drawable = ImageDecoder.decodeDrawable(source(path)) { decoder, about, _ ->
            width = about.size.width
            height = about.size.height
            val scale = min(boxWidth.toFloat() / width, boxHeight.toFloat() / height)
            if (scale < 1) decoder.setTargetSize(max(1, (width * scale).toInt()), max(1, (height * scale).toInt()))
            // A file that was cut short still shows what it has.
            decoder.setOnPartialImageListener { true }
        }
        when (drawable) {
            is AnimatedImageDrawable -> Picture(null, drawable, width, height)
            is BitmapDrawable -> Picture(drawable.bitmap.asImageBitmap(), null, width, height)
            else -> null
        }
    } catch (_: IOException) {
        null
    }
}

/** The part of a big picture that's in view, as sharp as the file has it. */
class PictureDetail private constructor(private val decoder: BitmapRegionDecoder, private val orientation: Int) {
    private val upright = Upright(orientation, decoder.width, decoder.height)

    /** The part [seen], given in the upright picture's own pixels, for a space [across] pixels wide. */
    fun read(seen: Upright.Area, across: Int): ImageBitmap? {
        val stored = upright.stored(seen)
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while ((seen.right - seen.left) / (inSampleSize * 2) >= across) inSampleSize *= 2
        }
        val part = synchronized(decoder) {
            if (decoder.isRecycled) return null
            decoder.decodeRegion(Rect(stored.left, stored.top, stored.right, stored.bottom), options)
        } ?: return null
        if (orientation == 1) return part.asImageBitmap()
        val turn = Matrix().apply {
            when (orientation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
        }
        return Bitmap.createBitmap(part, 0, 0, part.width, part.height, turn, true).asImageBitmap()
    }

    fun close() = synchronized(decoder) { decoder.recycle() }

    companion object {
        /** Null when Android can't read this file by parts. [shownWidth] and [shownHeight] are those of the upright picture. */
        fun of(path: String, shownWidth: Int, shownHeight: Int): PictureDetail? = try {
            val (decoder, notes) = OpenedFile.read(path).use { BitmapRegionDecoder.newInstance(it) to ExifInterface(it.fileDescriptor) }
            val told = notes.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1).takeIf { it in 1..8 } ?: 1
            val turned = Upright(told, decoder.width, decoder.height)
            when {
                turned.shownWidth == shownWidth && turned.shownHeight == shownHeight -> PictureDetail(decoder, told)
                // Some decoders have already turned it.
                decoder.width == shownWidth && decoder.height == shownHeight -> PictureDetail(decoder, 1)
                else -> { decoder.recycle(); null }
            }
        } catch (_: IOException) {
            null
        }
    }
}
