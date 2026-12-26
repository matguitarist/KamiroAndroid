package io.github.matguitarist.kamiro.model

/** Knows a file by its first bytes, for the ones whose name says nothing. */
object FileSignature {
    /** How many bytes [typeOf] wants to see. */
    const val LENGTH = 512

    /** The MIME type, or null when the bytes say nothing either. */
    fun typeOf(start: ByteArray): String? {
        fun has(text: String, at: Int = 0) =
            start.size >= at + text.length && text.indices.all { start[at + it] == text[it].code.toByte() }
        fun hasBytes(vararg bytes: Int) = start.size >= bytes.size && bytes.indices.all { start[it] == bytes[it].toByte() }
        return when {
            has("%PDF") -> "application/pdf"
            hasBytes(0x89, 0x50, 0x4E, 0x47) -> "image/png"
            hasBytes(0xFF, 0xD8, 0xFF) -> "image/jpeg"
            has("GIF8") -> "image/gif"
            has("RIFF") && has("WEBP", 8) -> "image/webp"
            has("RIFF") && has("WAVE", 8) -> "audio/x-wav"
            has("ftyphei", 4) || has("ftyphev", 4) || has("ftypmif1", 4) -> "image/heic"
            has("ftypM4A", 4) -> "audio/mp4"
            has("ftyp", 4) -> "video/mp4"
            has("ID3") -> "audio/mpeg"
            has("fLaC") -> "audio/flac"
            has("OggS") -> "audio/ogg"
            hasBytes(0x50, 0x4B, 0x03, 0x04) -> "application/zip"
            start.isNotEmpty() && start.none { it in 0..8 || it in 14..26 } -> "text/plain"
            else -> null
        }
    }
}
