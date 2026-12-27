package io.github.matguitarist.kamiro.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import io.github.matguitarist.androidlib.log.AppLog
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A PDF, drawn page by page. Android's renderer has one page open at a time, so everything goes in turn. */
class PdfBook private constructor(private val renderer: PdfRenderer) {
    private val turn = Dispatchers.IO.limitedParallelism(1)
    val pages: Int = renderer.pageCount

    /** Height over width. */
    suspend fun shape(page: Int): Float = withContext(turn) {
        renderer.openPage(page).use { it.height.toFloat() / it.width }
    }

    /** The page, [width] pixels wide. */
    suspend fun draw(page: Int, width: Int): ImageBitmap = withContext(turn) {
        renderer.openPage(page).use {
            val picture = createBitmap(width, (width.toLong() * it.height / it.width).toInt().coerceIn(1, width * TALLEST))
            picture.eraseColor(Color.WHITE)
            it.render(picture, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            (picture.copy(Bitmap.Config.HARDWARE, false) ?: picture).asImageBitmap()
        }
    }

    /** After whatever is being drawn. */
    fun close() {
        CoroutineScope(turn).launch { renderer.close() }
    }

    sealed interface Opening {
        class Ready(val book: PdfBook) : Opening
        data object Locked : Opening
        data object Broken : Opening
    }

    companion object {
        private const val TALLEST = 4

        suspend fun open(path: String): Opening = withContext(Dispatchers.IO) {
            try {
                Opening.Ready(PdfBook(PdfRenderer(ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY))))
            } catch (_: SecurityException) {
                Opening.Locked
            } catch (error: IOException) {
                AppLog.w("Preview", "Not a PDF Android can read", error)
                Opening.Broken
            }
        }
    }
}
