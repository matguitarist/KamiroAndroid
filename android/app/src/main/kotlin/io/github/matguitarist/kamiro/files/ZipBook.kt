package io.github.matguitarist.kamiro.files

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.text.Normalizer
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.FileHeader
import net.lingala.zip4j.model.enums.EncryptionMethod

/** The zip, or what one of its items holds, can't be read. */
class ZipDamaged(cause: Throwable? = null) : IOException("Damaged zip", cause)

class ZipPassword : IOException("Not the zip's password")

/** Something in the zip asks to be put outside the folder it's extracted to. */
class ZipOutside : IOException("Outside the folder")

/** An item in a zip. [path] goes from the top of the zip, with "/" between names. */
class ZipItem(
    val path: String, val isFolder: Boolean, val size: Long, val modified: Long,
    val isLocked: Boolean = false, val isLink: Boolean = false, internal val header: FileHeader? = null,
) {
    val name: String get() = path.substringAfterLast('/')
    val parent: String get() = path.substringBeforeLast('/', "")
}

/** What's in a zip, read once. [bytes] is where they are, when it's a copy of [file]. The only place, with [Pack], that knows how zips are made. */
class ZipBook(val file: Path, bytes: Path = file) {
    private val zip = ZipFile(bytes.toFile()).apply {
        // Each byte as it is: ZipNames knows better what they mean.
        charset = Charsets.ISO_8859_1
        bufferSize = BUFFER
    }

    /** The right one, once it was given: it's asked for once. */
    @Volatile var password: String? = null

    /** Something was left out, because it would go outside the folder it's extracted to. */
    val goesOutside: Boolean

    /** Every item, folders too, even those the zip only names on the way to what's in them. */
    val items: List<ZipItem>

    private val byFolder: Map<String, List<ZipItem>>

    init {
        // Without this, a zip that's gone would look empty.
        if (!Files.exists(bytes)) throw NoSuchFileException(file.toString())
        val headers = try {
            zip.fileHeaders.also { if (zip.isSplitArchive) throw ZipException("In several parts") }
        } catch (error: ZipException) {
            throw ZipDamaged(error)
        } catch (error: RuntimeException) {
            throw ZipDamaged(error)
        }
        var outside = false
        // A name that comes back is a newer version of the item.
        val named = LinkedHashMap<String, ZipItem>()
        for (header in headers) {
            val path = ZipNames.path(ZipNames.decode(header.fileName.toByteArray(Charsets.ISO_8859_1), header.isFileNameUTF8Encoded))
            if (path == null) outside = true
            else if (path.isNotEmpty() && !ZipNames.isMacNote(path)) named[path] = item(path, header)
        }
        val folders = LinkedHashMap<String, Long>()
        for (item in named.values) {
            var at = item.parent
            while (at.isNotEmpty()) {
                if (at !in named) folders.merge(at, item.modified, ::maxOf)
                at = at.substringBeforeLast('/', "")
            }
        }
        folders.forEach { (path, modified) -> named[path] = ZipItem(path, true, 0, modified) }
        goesOutside = outside
        items = named.values.toList()
        byFolder = items.groupBy { it.parent }
    }

    val isLocked: Boolean get() = items.any { it.isLocked }

    /** What's in one of its folders; "" is the top. */
    fun list(folder: String): List<ZipItem> = byFolder[folder].orEmpty()

    /** What's at [path] and in it. */
    fun under(path: String): List<ZipItem> = items.filter { it.path == path || it.path.startsWith("$path/") }

    /** Bytes in the files of [items], once out. */
    fun weigh(items: List<ZipItem>): Long = items.sumOf { if (it.isFolder || it.isLink) 0 else it.size }

    private fun item(path: String, header: FileHeader): ZipItem {
        // Zips made on a Mac or Linux say what an item is in the attributes' upper half.
        val facts = header.externalFileAttributes
        val mode = if (facts == null || facts.size < 4) 0 else (facts[3].toInt() and 0xFF shl 8) or (facts[2].toInt() and 0xFF)
        val isFolder = header.isDirectory || header.fileName.endsWith("/") || header.fileName.endsWith("\\")
        return ZipItem(
            path, isFolder, if (isFolder) 0 else header.uncompressedSize, header.lastModifiedTimeEpoch,
            isLocked = header.isEncrypted && !isFolder, isLink = mode and 0xF000 == 0xA000, header,
        )
    }

    /** Reads [item] from start to end. It hears about more than the zip said only as an error. */
    fun read(item: ZipItem, password: String?, each: (ByteArray, Int) -> Unit) {
        val header = item.header ?: throw ZipDamaged()
        val source = synchronized(zip) {
            zip.setPassword(password?.toCharArray())
            reading(item) { zip.getInputStream(header) }
        }
        source.use {
            val bytes = ByteArray(BUFFER)
            while (true) {
                val count = reading(item) { source.read(bytes) }
                if (count < 0) return
                each(bytes, count)
            }
        }
    }

    /** What goes wrong here is the zip's, not the storage's it's extracted to. */
    private fun <T> reading(item: ZipItem, act: () -> T): T = try {
        act()
    } catch (error: ZipException) {
        throw if (error.type == ZipException.Type.WRONG_PASSWORD) ZipPassword() else ZipDamaged(error)
    } catch (error: IOException) {
        throw if (item.isLocked && item.header?.encryptionMethod == EncryptionMethod.ZIP_STANDARD) ZipPassword() else ZipDamaged(error)
    } catch (error: RuntimeException) {
        throw ZipDamaged(error)
    }

    /** Whether it's the right password: it's tried on the smallest item that needs one. */
    fun opensWith(password: String): Boolean {
        if (password.isEmpty()) return false
        val locked = items.filter { it.isLocked }
        val item = locked.filter { it.size > 0 }.minByOrNull { it.size } ?: locked.firstOrNull() ?: return true
        var seen = 0L
        try {
            read(item, password) { _, count ->
                seen += count
                // Enough of a very big one: a wrong password shows long before.
                if (seen > ENOUGH) throw Stopped()
            }
        } catch (_: Stopped) {
            return true
        } catch (_: ZipPassword) {
            return false
        }
        return true
    }

    private companion object {
        const val BUFFER = 1 shl 16
        const val ENOUGH = 16L shl 20
    }
}

object ZipNames {
    /**
     * A name as it was written. New zips say when it's UTF-8; Macs write UTF-8 without saying so; older ones use the
     * letters of DOS.
     */
    fun decode(bytes: ByteArray, isUtf8: Boolean): String {
        if (isUtf8) return String(bytes, Charsets.UTF_8)
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            // Android has no table for these.
            bytes.map { if (it >= 0) it.toInt().toChar() else DOS[it.toInt() and 0x7F] }.joinToString("")
        }
    }

    /** The path from the top of the zip, or null when it leads out of it. */
    fun path(name: String): String? {
        // Some Windows apps separate with "\".
        val plain = if ('/' in name) name else name.replace('\\', '/')
        val parts = plain.split('/').filter { it.isNotEmpty() && it != "." }
        if (".." in parts || plain.any { it.code == 0 }) return null
        return Normalizer.normalize(parts.joinToString("/"), Normalizer.Form.NFC)
    }

    /** What Macs add for themselves beside each file. */
    fun isMacNote(path: String): Boolean = path.substringBefore('/') == "__MACOSX" || path.substringAfterLast('/') == ".DS_Store"

    /** "report.zip" for one file, "My.Project.zip" for a folder, "Archive.zip" for several, with [several] in the person's language. */
    fun archive(items: List<Pair<String, Boolean>>, several: String): String =
        (items.singleOrNull()?.let { (name, isFolder) -> Naming.split(name, isFolder).first } ?: several) + ".zip"

    /** The upper half of code page 850, for Western Europe. */
    private const val DOS =
        "ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜø£Ø×ƒáíóúñÑªº¿®¬½¼¡«»░▒▓│┤ÁÂÀ©╣║╗╝¢¥┐" +
            "└┴┬├─┼ãÃ╚╔╩╦╠═╬¤ðÐÊËÈıÍÎÏ┘┌█▄¦Ì▀ÓßÔÒõÕµþÞÚÛÙýÝ¯´­±‗¾¶§÷¸°¨·¹³²■ "
}
