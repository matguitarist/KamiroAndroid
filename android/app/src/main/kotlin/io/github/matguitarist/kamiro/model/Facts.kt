package io.github.matguitarist.kamiro.model

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.roundToInt

/** What a camera writes in a photo, put the way people say it. */
object Facts {
    private val EXIF_DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    /** "Google Pixel 7 Pro"; the maker once, since some cameras repeat it in the model. */
    fun camera(maker: String?, model: String?): String? {
        val who = maker?.trim().orEmpty()
        val what = model?.trim().orEmpty()
        return if (what.startsWith(who, ignoreCase = true)) what.ifEmpty { null } else "$who $what".trim()
    }

    /** "1/120 s", or "2.5 s" from a third of a second on. */
    fun exposure(seconds: Double, locale: Locale): String? = when {
        seconds <= 0 -> null
        seconds < 0.3 -> "1/${(1 / seconds).roundToInt()} s"
        else -> plain(seconds, locale) + " s"
    }

    /** One digit after the point at most: "1.9", "50". */
    fun plain(value: Double, locale: Locale): String {
        val tenths = (value * 10).roundToInt()
        return if (tenths % 10 == 0) (tenths / 10).toString() else String.format(locale, "%.1f", value)
    }

    /** As EXIF writes it; null for the zeros of a camera whose clock was never set. */
    fun date(text: String?): LocalDateTime? = try {
        text?.let { LocalDateTime.parse(it.trim(), EXIF_DATE) }
    } catch (_: DateTimeParseException) {
        null
    }

    /** "0:07", "12:05" or "1:02:03". */
    fun duration(millis: Long): String {
        val seconds = millis / 1000
        val rest = "%02d".format(Locale.ROOT, seconds % 60)
        return if (seconds < 3600) "${seconds / 60}:$rest" else "${seconds / 3600}:${"%02d".format(Locale.ROOT, seconds / 60 % 60)}:$rest"
    }
}
