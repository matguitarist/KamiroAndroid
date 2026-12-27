package io.github.matguitarist.kamiro.model

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** What Kamiro shows by itself; other files open in another app. */
enum class Preview {
    Picture, Video, Pdf, Text;

    /** Shown full screen, one after the other. The rest is read on a page of its own. */
    val isMedia: Boolean get() = this == Picture || this == Video

    companion object {
        /** What Android has no decoder for. */
        private val UNREADABLE = setOf("svg", "tif", "tiff", "raw")

        fun of(item: FileItem): Preview? = when {
            item.kind == Kind.Image && item.extension !in UNREADABLE -> Picture
            item.kind == Kind.Video -> Video
            item.extension == "pdf" -> Pdf
            item.kind == Kind.Text -> Text
            else -> null
        }

        /** For a file whose name says nothing, by what [FileSignature] says of it. */
        fun ofType(type: String): Preview? = when (type) {
            "application/pdf" -> Pdf
            "text/plain" -> Text
            else -> null
        }
    }
}

/** Reads a text whatever wrote it. */
object TextFile {
    /** How much of a file is shown, in bytes. */
    const val LIMIT = 1_000_000
    private const val LONGEST = 2_000

    /** [cut] when [bytes] are only the start of the file: its last letter may be cut in two. */
    fun decode(bytes: ByteArray, cut: Boolean = false): String {
        fun starts(vararg mark: Int) = bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
        fun text(from: Int, charset: Charset) = String(bytes, from, bytes.size - from, charset)
        return when {
            starts(0xEF, 0xBB, 0xBF) -> text(3, Charsets.UTF_8)
            starts(0xFF, 0xFE) -> text(2, Charsets.UTF_16LE)
            starts(0xFE, 0xFF) -> text(2, Charsets.UTF_16BE)
            else -> withoutMark(bytes)?.let { text(0, it) } ?: strict(bytes, if (cut) 3 else 0) ?: text(0, Charsets.ISO_8859_1)
        }
    }

    /** UTF-16 without its mark: in most texts, every other byte is a zero. */
    private fun withoutMark(bytes: ByteArray): Charset? {
        val seen = minOf(bytes.size, 1_000) / 2 * 2
        if (seen < 4) return null
        val first = (0 until seen step 2).count { bytes[it] == 0.toByte() }
        val second = (1 until seen step 2).count { bytes[it] == 0.toByte() }
        return when {
            second > seen / 6 && first == 0 -> Charsets.UTF_16LE
            first > seen / 6 && second == 0 -> Charsets.UTF_16BE
            else -> null
        }
    }

    /** As UTF-8, or null when it isn't. The last [spare] bytes may be left out. */
    private fun strict(bytes: ByteArray, spare: Int): String? {
        for (less in 0..minOf(spare, bytes.size)) {
            try {
                return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, bytes.size - less)).toString()
            } catch (_: CharacterCodingException) {
                // One byte less, or it isn't UTF-8.
            }
        }
        return null
    }

    /** The lines, for a list that only draws the ones in view. A very long one is shared out over several. */
    fun lines(text: String): List<String> = buildList {
        for (line in text.lineSequence()) {
            var from = 0
            while (line.length - from > LONGEST) {
                val to = from + if (line[from + LONGEST - 1].isHighSurrogate()) LONGEST - 1 else LONGEST
                add(line.substring(from, to))
                from = to
            }
            add(line.substring(from))
        }
    }
}

/** Between a picture as it's stored and as it's meant to be seen, by the EXIF [orientation] (1 to 8). [width] and [height] are the stored ones. */
class Upright(private val orientation: Int, private val width: Int, private val height: Int) {
    private val isTurned = orientation in 5..8
    val shownWidth: Int get() = if (isTurned) height else width
    val shownHeight: Int get() = if (isTurned) width else height

    data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** Where a part of the picture as it's seen is in the stored one. */
    fun stored(seen: Area): Area {
        val (a, b) = stored(seen.left, seen.top)
        val (c, d) = stored(seen.right, seen.bottom)
        return Area(minOf(a, c), minOf(b, d), maxOf(a, c), maxOf(b, d))
    }

    private fun stored(x: Int, y: Int): Pair<Int, Int> = when (orientation) {
        2 -> width - x to y
        3 -> width - x to height - y
        4 -> x to height - y
        5 -> y to x
        6 -> y to height - x
        7 -> width - y to height - x
        8 -> width - y to x
        else -> x to y
    }
}
