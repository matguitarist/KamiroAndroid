package io.github.matguitarist.kamiro.files

import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID
import java.util.concurrent.TimeUnit

/** An item in the trash: where it is now, where it came from, and when it was put there. */
data class Trashed(val path: Path, val origin: Path, val since: Long) {
    val name: String get() = path.fileName.toString()

    /** Days before it's deleted: 30 at first, never less than 0. */
    fun daysLeft(now: Long): Int =
        (Trash.DAYS - TimeUnit.MILLISECONDS.toDays((now - since).coerceAtLeast(0))).coerceAtLeast(0).toInt()
}

/**
 * Kamiro's trash: a hidden folder on the phone's storage, so moving there is a change of name, whatever the size.
 * What's trashed together from one folder shares a place, "files/<id>/", and a note, "info/<id>", that says when and from
 * where: written first, so that's never unknown. Each item then costs one change of name. [home] is where an item goes
 * back to if its note is lost.
 */
class Trash(val folder: Path, private val home: Path, private val disk: Disk = Disk(), private val now: () -> Long = System::currentTimeMillis) {
    private val files = folder.resolve("files")
    private val info = folder.resolve("info")

    fun put(item: Path): Trashed {
        var done: Trashed? = null
        put(listOf(item)) { _, result -> done = result.getOrThrow() }
        return checkNotNull(done)
    }

    /** Moves the items here, past those that can't be. [each] hears how it went and can stop it by throwing. */
    @Synchronized
    fun put(items: List<Path>, each: (Path, Result<Trashed>) -> Unit) {
        for ((parent, group) in items.groupBy { it.parent }) {
            val since = now()
            val id = "$since-${UUID.randomUUID()}"
            val place = files.resolve(id)
            try {
                val ready = try {
                    // What's in the trash is already there.
                    if (parent == null || disk.holds(folder, parent)) throw IOException("Not permitted: it's in the trash")
                    prepare(id, since, parent)
                    null
                } catch (error: IOException) {
                    error
                }
                // Only a folder on the way to the trash could hold it.
                val near = parent != null && disk.holds(parent, folder)
                for (item in group) each(item, ready?.let { Result.failure(it) } ?: move(item, place, since, near))
            } finally {
                forgetIfEmpty(place)
            }
        }
    }

    private fun prepare(id: String, since: Long, parent: Path) {
        Files.createDirectories(files)
        Files.createDirectories(info)
        // Keeps the gallery out.
        folder.resolve(".nomedia").let { if (!disk.exists(it)) Files.createFile(it) }
        Files.write(info.resolve(id), "$since\n$parent".toByteArray(), CREATE_NEW, WRITE)
        Files.createDirectory(files.resolve(id))
    }

    private fun move(item: Path, place: Path, since: Long, near: Boolean): Result<Trashed> = try {
        if (!disk.exists(item)) throw NoSuchFileException(item.toString())
        if (near && disk.holds(item, folder)) throw IOException("Not permitted: the trash is in it")
        val path = place.resolve(item.fileName.toString())
        disk.rename(item, path)
        Result.success(Trashed(path, item, since))
    } catch (error: IOException) {
        Result.failure(error)
    }

    /** What's in the trash, the latest first. */
    @Synchronized
    fun list(): List<Trashed> {
        if (!disk.isFolder(files)) return emptyList()
        return disk.list(files).flatMap { place ->
            val id = place.fileName.toString()
            val note = runCatching { Files.readAllBytes(info.resolve(id)).toString(Charsets.UTF_8) }.getOrNull()
            val since = note?.substringBefore('\n')?.toLongOrNull() ?: id.substringBefore('-').toLongOrNull() ?: now()
            val parent = note?.substringAfter('\n', "")?.takeIf { it.startsWith("/") }?.let { Paths.get(it) } ?: home
            runCatching { disk.list(place) }.getOrDefault(emptyList()).map { Trashed(it, parent.resolve(it.fileName.toString()), since) }
        }.sortedByDescending { it.since }
    }

    /**
     * Puts it back where it was, making the missing folders again; beside what took its name meanwhile. Returns its path.
     * After many, call [tidy] once rather than each time.
     */
    @Synchronized
    fun putBack(item: Trashed, tidy: Boolean = true): Path {
        if (!disk.exists(item.path)) throw NoSuchFileException(item.name)
        val parent = item.origin.parent
        if (!disk.exists(parent)) Files.createDirectories(parent)
        val target = if (!disk.exists(item.origin)) item.origin
        else parent.resolve(Naming.free(item.name, disk.isFolder(item.path)) { disk.exists(parent.resolve(it)) })
        disk.rename(item.path, target)
        if (tidy) forgetIfEmpty(item.path.parent)
        return target
    }

    /** Deletes it for good. */
    @Synchronized
    fun delete(item: Trashed, tidy: Boolean = true) {
        if (disk.exists(item.path)) disk.deleteTree(item.path)
        if (tidy) forgetIfEmpty(item.path.parent)
    }

    /** Removes the places nothing is left in. */
    @Synchronized
    fun tidy() {
        if (disk.isFolder(files)) disk.list(files).forEach(::forgetIfEmpty)
    }

    /** Deletes what has been here for more than 30 days. Returns how many items went. */
    @Synchronized
    fun purge(): Int = list().filter { now() - it.since > TimeUnit.DAYS.toMillis(DAYS) }
        .count { item -> runCatching { delete(item, tidy = false) }.isSuccess }.also { tidy() }

    /** Only when nothing is left in it, and the note only after its place. */
    private fun forgetIfEmpty(place: Path) {
        val gone = !disk.exists(place) || runCatching { disk.deleteIfEmpty(place) }.getOrDefault(false)
        if (gone) runCatching { Files.deleteIfExists(info.resolve(place.fileName.toString())) }
    }

    companion object {
        const val DAYS = 30L
    }
}
