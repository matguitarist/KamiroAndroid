package io.github.matguitarist.kamiro.data

import android.media.MediaMetadataRetriever
import android.graphics.ImageDecoder
import io.github.matguitarist.kamiro.server.ServerPath
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.ThumbnailUtils
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Small pictures of files: photos, videos, a PDF's first page, an album's cover, an app's icon. Made once, then kept in
 * the app's cache, where Android can take the room back. A file that changes gets a new one.
 */
class Thumbnails(private val app: Context, private val isNear: () -> Boolean) {
    private val folder = File(app.cacheDir, "thumbnails")
    private val seen = object : LruCache<String, ImageBitmap>(MEMORY) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    /** Files that gave nothing: they aren't tried again. */
    private val none: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val reading = Dispatchers.IO.limitedParallelism(4)
    private val trimmed = AtomicBoolean()

    /** The one in memory, for the first frame. Nothing is read. */
    fun known(item: FileItem, big: Boolean = false): ImageBitmap? = seen[key(item, big)] ?: if (big) seen[key(item, false)] else null

    /** Null when the file has no picture to show. */
    suspend fun of(item: FileItem, big: Boolean = false): ImageBitmap? {
        val key = key(item, big)
        seen[key]?.let { return it }
        if (!canHave(item) || key in none) return null
        val isFar = ServerPath.isOne(item.path)
        return withContext(reading) {
            val kept = File(folder, nameOf(key))
            val picture = runCatching { read(kept) ?: when {
                !isFar -> make(item, if (big) BIG else SMALL)
                // Reading a server's files for their pictures would use up a mobile plan.
                isNear() -> makeFar(item, if (big) BIG else SMALL)
                else -> null
            }?.also { keep(it, kept, item) } }.getOrNull()
            // The graphics chip's own memory: drawing it costs the list nothing.
            val shown = picture?.let { it.copy(Bitmap.Config.HARDWARE, false) ?: it }?.asImageBitmap()
            if (shown == null) { if (!isFar || isNear()) none += key } else seen.put(key, shown)
            shown
        }
    }

    private fun key(item: FileItem, big: Boolean) = "${item.path} ${item.modified} ${item.size}${if (big) " big" else ""}"

    private fun nameOf(key: String) = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun read(kept: File): Bitmap? = if (kept.exists()) BitmapFactory.decodeFile(kept.path) else null

    private fun make(item: FileItem, edge: Int): Bitmap? {
        val file = File(item.path)
        val size = Size(edge, edge)
        return when {
            item.kind == Kind.Image -> ThumbnailUtils.createImageThumbnail(file, size, null)
            item.kind == Kind.Video -> ThumbnailUtils.createVideoThumbnail(file, size, null)
            item.kind == Kind.Audio -> ThumbnailUtils.createAudioThumbnail(file, size, null)
            item.extension == "pdf" -> firstPage(item.path, edge)
            item.extension == "apk" -> appIcon(item.path)
            else -> null
        }
    }

    private fun makeFar(item: FileItem, edge: Int): Bitmap? = when {
        item.kind == Kind.Image -> ImageDecoder.decodeBitmap(Pictures.source(item.path)) { decoder, about, _ ->
            val scale = edge.toFloat() / minOf(about.size.width, about.size.height)
            if (scale < 1) decoder.setTargetSize((about.size.width * scale).toInt().coerceAtLeast(1), (about.size.height * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        item.kind == Kind.Video || item.kind == Kind.Audio -> OpenedFile.read(item.path).use { file ->
            MediaMetadataRetriever().use { from ->
                from.setDataSource(file.fileDescriptor)
                if (item.kind == Kind.Audio) from.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                else from.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, edge, edge)
            }
        }
        item.extension == "pdf" -> firstPage(item.path, edge)
        else -> null
    }

    private fun firstPage(path: String, edge: Int): Bitmap =
        OpenedFile.pdf(path).use { book ->
            book.openPage(0).use { page ->
                val scale = edge.toFloat() / maxOf(page.width, page.height)
                createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1)).also {
                    it.eraseColor(Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }

    private fun appIcon(path: String): Bitmap? {
        val manager = app.packageManager
        val about = manager.getPackageArchiveInfo(path, 0)?.applicationInfo ?: return null
        // Without these, Android looks for the icon of an installed app.
        about.sourceDir = path
        about.publicSourceDir = path
        return about.loadIcon(manager).toBitmap(ICON, ICON)
    }

    /** Whole or not at all: it's written aside, then gets its name. */
    private fun keep(picture: Bitmap, kept: File, item: FileItem) {
        // Reading a small picture again is as quick as reading its thumbnail.
        if (item.kind == Kind.Image && item.size < LITTLE && !ServerPath.isOne(item.path)) return
        try {
            folder.mkdirs()
            val aside = File.createTempFile("new", null, folder)
            aside.outputStream().use {
                if (picture.hasAlpha()) picture.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) else picture.compress(Bitmap.CompressFormat.JPEG, 85, it)
            }
            if (!aside.renameTo(kept)) aside.delete()
            if (!trimmed.getAndSet(true)) trim()
        } catch (error: IOException) {
            AppLog.w("Thumbnails", "Not kept", error)
        }
    }

    /** Once at each start, the oldest ones go when there are too many. */
    private fun trim() {
        val files = folder.listFiles().orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        if (total < MOST) return
        for (file in files) {
            if (total < MOST * 2 / 3) break
            total -= file.length()
            file.delete()
        }
    }

    companion object {
        /** The long side, in pixels: enough for four in a row, and for two. */
        private const val SMALL = 384
        private const val BIG = 768
        private const val ICON = 192
        private const val MEMORY = 96 * 1024 * 1024
        private const val LITTLE = 100_000L
        private const val MOST = 300_000_000L

        fun canHave(item: FileItem): Boolean =
            item.kind == Kind.Image || item.kind == Kind.Video || item.kind == Kind.Audio || item.extension == "pdf" || item.extension == "apk"
    }
}
