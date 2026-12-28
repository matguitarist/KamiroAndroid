package io.github.matguitarist.kamiro.ui

import androidx.compose.ui.platform.LocalResources
import android.util.LruCache
import android.content.Context
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/** "4.2 MB". Android says "2 octet(s)" in French under a kilobyte, so those are ours. */
@Composable
fun sizeText(bytes: Long): String {
    val context = LocalContext.current
    val resources = LocalResources.current
    return Written.text(LocalConfiguration.current.locales[0], "size", bytes) {
        if (bytes < 1000) resources.getQuantityString(R.plurals.bytes, bytes.toInt(), bytes.toInt())
        else Formatter.formatShortFileSize(context, bytes)
    }
}

/** "12 items". */
@Composable
fun countText(items: Int): String {
    val resources = LocalResources.current
    return Written.text(LocalConfiguration.current.locales[0], "items", items.toLong()) { resources.getQuantityString(R.plurals.items, items, items) }
}

/** Texts already written: Android takes half a millisecond for each, and a folder needs one for every row in one frame. */
private object Written {
    private val texts = LruCache<Triple<Locale, String, Long>, String>(2_000)

    fun text(locale: Locale, kind: String, amount: Long, write: () -> String): String {
        val key = Triple(locale, kind, amount)
        return texts[key] ?: write().also { texts.put(key, it) }
    }
}

/** The time for today, "Yesterday", the day this year, or the full date. */
@Composable
fun whenText(millis: Long): String {
    // The shares of a server have no date.
    if (millis == 0L) return ""
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val day = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when {
        day == today -> DateTexts.time(context, locale).format(Date(millis))
        day == today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> {
            val parts = if (day.year == today.year) "MMMd" else "yyyyMMMd"
            DateTexts.day(locale, parts).format(day)
        }
    }
}

/** Working out how a language writes a date takes longer than writing it, and a list needs it for every row. */
private object DateTexts {
    private val days = HashMap<Pair<Locale, String>, DateTimeFormatter>()
    private var time: Triple<Locale, Boolean, java.text.DateFormat>? = null

    fun day(locale: Locale, parts: String): DateTimeFormatter =
        days.getOrPut(locale to parts) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts), locale) }

    fun time(context: Context, locale: Locale): java.text.DateFormat {
        val whole = DateFormat.is24HourFormat(context)
        time?.let { (forLocale, forWhole, format) -> if (forLocale == locale && forWhole == whole) return format }
        return DateFormat.getTimeFormat(context).also { time = Triple(locale, whole, it) }
    }
}

val FileItem.icon: ImageVector
    get() = when (kind) {
        Kind.Folder -> Icons.Filled.Folder
        Kind.Image -> Icons.Outlined.Image
        Kind.Video -> Icons.Outlined.Movie
        Kind.Audio -> Icons.Outlined.AudioFile
        Kind.Document -> if (extension == "pdf") Icons.Outlined.PictureAsPdf else Icons.Outlined.Description
        Kind.Text -> Icons.AutoMirrored.Outlined.TextSnippet
        Kind.Archive -> Icons.Outlined.FolderZip
        Kind.App -> Icons.Outlined.Android
        Kind.Other -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }

/** "PDF", "Folder", or "File" when the name has no extension. */
@Composable
fun kindText(item: FileItem): String = when {
    item.isFolder -> stringResource(R.string.kind_folder)
    item.extension.isEmpty() -> stringResource(R.string.kind_file)
    else -> item.extension.uppercase()
}
