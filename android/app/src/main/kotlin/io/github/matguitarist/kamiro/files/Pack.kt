package io.github.matguitarist.kamiro.files

import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import java.io.BufferedOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.text.Normalizer
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.EncryptionMethod

/**
 * Makes a zip. It has a hidden name until it's whole, and it's whole or it isn't made: an item that can't be read stops
 * it, so nobody finds out later that something is missing.
 */
class Pack(
    private val disk: Disk,
    private val journal: Journal? = null,
    private val stopped: () -> Boolean = { false },
    private val progress: (Progress) -> Unit = {},
) {
    private var state = Progress()
    private val bytes = ByteArray(BUFFER)

    /** Puts [items] in a new zip called [name], in [folder]. */
    fun run(items: List<Path>, folder: Path, name: String, password: String?): Outcome {
        val hidden = folder.resolve(Disk.hiddenName())
        var at = ""
        try {
            state = Progress(items.size, bytes = items.sumOf { if (disk.exists(it)) disk.measure(it, stopped) else 0 })
            progress(state)
            journal?.start(items.map { Load(it.toString(), Way.Copy) }, folder)
            journal?.part(hidden)
            val used = HashSet<String>()
            ZipOutputStream(BufferedOutputStream(disk.output(hidden), BUFFER), password?.toCharArray(), Charsets.UTF_8).use { zip ->
                for (item in items) {
                    at = item.fileName.toString()
                    // Items from several folders can have the same name.
                    val top = Naming.free(at, disk.isFolder(item)) { it.lowercase() in used }
                    used += top.lowercase()
                    add(item, top, zip, !password.isNullOrEmpty())
                    state = state.copy(itemsDone = state.itemsDone + 1)
                }
            }
            val to = folder.resolve(Naming.free(name, false) { disk.exists(folder.resolve(it)) })
            disk.rename(hidden, to)
            return Outcome(listOf(Change.Made(to)), listOf(to))
        } catch (_: Stopped) {
            return Outcome(stopped = true)
        } catch (error: IOException) {
            return Outcome(failures = listOf(Failure(at.ifEmpty { name }, reasonOf(error))))
        } finally {
            if (disk.exists(hidden)) runCatching { Files.delete(hidden) }
            journal?.end()
        }
    }

    private fun add(item: Path, name: String, zip: ZipOutputStream, isLocked: Boolean) {
        if (stopped()) throw Stopped()
        // This very zip, when it's made in a folder that goes in it.
        if (Disk.isHiddenCopy(item)) return
        val facts = Files.readAttributes(item, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        // Accents in one piece, as everything but a Mac writes them.
        val path = Normalizer.normalize(name, Normalizer.Form.NFC)
        if (facts.isDirectory) {
            zip.putNextEntry(about(path + "/", facts))
            zip.closeEntry()
            for (child in disk.list(item)) add(child, "$name/${child.fileName}", zip, isLocked)
        } else if (facts.isRegularFile) {
            state = state.copy(name = item.fileName.toString())
            progress(state)
            addFile(item, facts, zip, about(path, facts).apply {
                entrySize = facts.size()
                // What's compressed already hardly gets smaller: it isn't worth the wait.
                compressionLevel = if (isTight(path)) CompressionLevel.FASTEST else CompressionLevel.NORMAL
                if (isLocked) {
                    isEncryptFiles = true
                    encryptionMethod = EncryptionMethod.AES
                    aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                }
            })
        }
    }

    private fun about(path: String, facts: BasicFileAttributes) = ZipParameters().apply {
        fileNameInZip = path
        lastModifiedFileTime = facts.lastModifiedTime().toMillis()
    }

    private fun addFile(item: Path, before: BasicFileAttributes, zip: ZipOutputStream, about: ZipParameters) {
        var read = 0L
        Files.newInputStream(item).use { input ->
            zip.putNextEntry(about)
            while (true) {
                if (stopped()) throw Stopped()
                val count = input.read(bytes)
                if (count < 0) break
                zip.write(bytes, 0, count)
                read += count
                state = state.copy(bytesDone = state.bytesDone + count)
                progress(state)
            }
            zip.closeEntry()
        }
        val after = Files.readAttributes(item, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (read != before.size() || after.lastModifiedTime() != before.lastModifiedTime()) throw ChangedMeanwhile(item)
    }

    private fun isTight(path: String): Boolean = when (Kind.of(FileItem.extensionOf(path.substringAfterLast('/')))) {
        Kind.Image, Kind.Video, Kind.Audio, Kind.Archive, Kind.App -> true
        else -> false
    }

    private companion object {
        const val BUFFER = 1 shl 17
    }
}
