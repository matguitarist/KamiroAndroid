package io.github.matguitarist.kamiro.data

import java.nio.file.Files
import java.io.FileDescriptor
import android.system.OsConstants
import android.system.Os
import io.github.matguitarist.kamiro.server.pathOf
import io.github.matguitarist.kamiro.server.ServerPath
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import io.github.matguitarist.kamiro.model.Facts
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** What a file says about itself, beyond its name, its size and its date. */
data class Details(
    val width: Int = 0,
    val height: Int = 0,
    val taken: LocalDateTime? = null,
    val camera: String? = null,
    /** "f/1.9 · 1/120 s · ISO 64 · 6.8 mm" */
    val exposure: String? = null,
    /** Latitude and longitude, as a map takes them. */
    val place: String? = null,
    val duration: Long = 0,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val app: String? = null,
    val version: String? = null,
    val packageName: String? = null,
    /** The version of the same app already on the phone. */
    val installed: String? = null,
) {
    companion object {
        suspend fun of(context: Context, item: FileItem): Details = withContext(Dispatchers.IO) {
            // Anything can be in a file: one that can't be read only says less.
            runCatching {
                when {
                    item.kind == Kind.Image -> OpenedFile.read(item.path).use { photo(it.fileDescriptor) }
                    item.kind == Kind.Video || item.kind == Kind.Audio -> OpenedFile.read(item.path).use { recording(it.fileDescriptor) }
                    // Android wants a file of the phone for this one.
                    item.extension == "apk" && !ServerPath.isOne(item.path) -> app(context, item.path)
                    else -> Details()
                }
            }.getOrDefault(Details())
        }

        private fun photo(file: FileDescriptor): Details {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFileDescriptor(file, null, size)
            val plain = Details(size.outWidth.coerceAtLeast(0), size.outHeight.coerceAtLeast(0))
            val notes = try { Os.lseek(file, 0, OsConstants.SEEK_SET); ExifInterface(file) } catch (_: IOException) { return plain }
            val turned = notes.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) in 5..8
            val locale = Locale.getDefault()
            fun number(tag: String) = notes.getAttributeDouble(tag, 0.0).takeIf { it > 0 }
            val where = FloatArray(2)
            return plain.copy(
                width = if (turned) plain.height else plain.width,
                height = if (turned) plain.width else plain.height,
                taken = Facts.date(notes.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)),
                camera = Facts.camera(notes.getAttribute(ExifInterface.TAG_MAKE), notes.getAttribute(ExifInterface.TAG_MODEL)),
                exposure = listOfNotNull(
                    number(ExifInterface.TAG_F_NUMBER)?.let { "f/" + Facts.plain(it, locale) },
                    number(ExifInterface.TAG_EXPOSURE_TIME)?.let { Facts.exposure(it, locale) },
                    notes.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0).takeIf { it > 0 }?.let { "ISO $it" },
                    number(ExifInterface.TAG_FOCAL_LENGTH)?.let { Facts.plain(it, locale) + " mm" },
                ).joinToString(" · ").ifEmpty { null },
                place = if (notes.getLatLong(where)) String.format(Locale.ROOT, "%.5f, %.5f", where[0], where[1]) else null,
            )
        }

        private fun recording(from: FileDescriptor): Details = MediaMetadataRetriever().use { file ->
            file.setDataSource(from)
            fun text(key: Int) = file.extractMetadata(key)?.trim()?.ifEmpty { null }
            fun number(key: Int) = text(key)?.toIntOrNull() ?: 0
            val turned = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            Details(
                width = if (turned) height else width,
                height = if (turned) width else height,
                duration = text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = text(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            )
        }

        private fun app(context: Context, path: String): Details {
            val manager = context.packageManager
            val inside = manager.getPackageArchiveInfo(path, 0) ?: return Details()
            val about = inside.applicationInfo?.apply { sourceDir = path; publicSourceDir = path }
            return Details(
                app = about?.loadLabel(manager)?.toString(),
                version = "${inside.versionName ?: "?"} (${inside.longVersionCode})",
                packageName = inside.packageName,
                installed = try {
                    manager.getPackageInfo(inside.packageName, 0).let { "${it.versionName ?: "?"} (${it.longVersionCode})" }
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                },
            )
        }

        /** SHA-256 of the whole file; null when it can't be read. */
        suspend fun fingerprint(path: String): String? = withContext(Dispatchers.IO) {
            val work = currentCoroutineContext()
            try {
                val sum = MessageDigest.getInstance("SHA-256")
                Files.newInputStream(pathOf(path)).use { file ->
                    val part = ByteArray(1 shl 20)
                    while (true) {
                        work.ensureActive()
                        val read = file.read(part)
                        if (read < 0) break
                        sum.update(part, 0, read)
                    }
                }
                sum.digest().joinToString("") { "%02x".format(it) }
            } catch (_: IOException) {
                null
            }
        }
    }
}
