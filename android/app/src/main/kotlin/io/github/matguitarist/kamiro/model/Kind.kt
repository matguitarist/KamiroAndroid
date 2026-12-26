package io.github.matguitarist.kamiro.model

/** What a file is, from its extension. The order is the one Kind sorts by. */
enum class Kind(vararg val extensions: String) {
    Folder,
    Image("jpg", "jpeg", "png", "heic", "heif", "webp", "gif", "avif", "bmp", "svg", "dng", "raw", "tif", "tiff"),
    Video("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "ts", "mpg", "mpeg", "wmv"),
    Audio("mp3", "m4a", "flac", "wav", "ogg", "oga", "opus", "aac", "wma", "aiff", "mid", "midi", "amr"),
    Document("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "epub", "pages", "numbers", "key"),
    Text("txt", "md", "markdown", "json", "xml", "yaml", "yml", "csv", "log", "html", "htm", "css", "js", "ts", "kt", "java", "py", "sh", "swift", "rs", "ini", "conf", "toml", "srt"),
    Archive("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst"),
    App("apk", "apks", "xapk", "apkm", "aab"),
    Other;

    companion object {
        private val byExtension = entries.reversed().flatMap { kind -> kind.extensions.map { it to kind } }.toMap()

        /** The first kind that claims [extension] (lowercase): "ts" is a video before it's a script. */
        fun of(extension: String): Kind = byExtension[extension] ?: Other
    }
}
