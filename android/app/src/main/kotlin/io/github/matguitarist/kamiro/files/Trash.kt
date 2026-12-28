package io.github.matguitarist.kamiro.files

import io.github.matguitarist.kamiro.server.isOnServer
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

    /** Days before it's deleted: all of [days] at first, never less than 0. */
    fun daysLeft(now: Long, days: Int = Trash.DAYS): Int =
        (days - TimeUnit.MILLISECONDS.toDays((now - since).coerceAtLeast(0))).coerceAtLeast(0).toInt()
}

/** Where items go instead of being deleted. */
interface Bin {
    fun put(item: Path): Trashed
    /** Moves the items here, past those that can't be. [each] hears how it went and can stop it by throwing. */
    fun put(items: List<Path>, each: (Path, Result<Trashed>) -> Unit)
    /**
     * Puts it back where it was, making the missing folders again; beside what took its name meanwhile. Returns its path.
     * After many, call [tidy] once rather than each time.
     */
    fun putBack(item: Trashed, tidy: Boolean = true): Path
    /** Removes the places nothing is left in. */
    fun tidy()
    /** What replaced [item] is in its place. False when it couldn't stay here: it's gone for good. */
    fun settle(item: Trashed): Boolean = true
}

/** A server has no trash. What's replaced there only steps aside, under a hidden name, until the new item is in its place. */
class Aside(private val disk: Disk) : Bin {
    override fun put(item: Path): Trashed {
        val hidden = item.resolveSibling(".Kamiro-old-" + UUID.randomUUID())
        disk.rename(item, hidden)
        return Trashed(hidden, item, System.currentTimeMillis())
    }

    override fun put(items: List<Path>, each: (Path, Result<Trashed>) -> Unit) =
        items.forEach { each(it, Result.failure(IOException("Not permitted: a server has no trash"))) }

    override fun putBack(item: Trashed, tidy: Boolean): Path = item.origin.also { disk.rename(item.path, it) }

    override fun tidy() = Unit

    override fun settle(item: Trashed): Boolean {
        disk.deleteTree(item.path)
        return false
    }
}

/**
 * Kamiro's trash: a hidden folder on the phone's storage, so moving there is a change of name, whatever the size.
 * What's trashed together from one folder shares a place, "files/<id>/", and a note, "info/<id>", that says when and from
 * where: written first, so that's never unknown. Each item then costs one change of name. [home] is where an item goes
 * back to if its note is lost.
 */
class Trash(val folder: Path, val home: Path, private val disk: Disk = Disk(), private val now: () -> Long = System::currentTimeMillis) : Bin {
    private val files = folder.resolve("files")
    private val info = folder.resolve("info")

    override fun put(item: Path): Trashed {
        var done: Trashed? = null
        put(listOf(item)) { _, result -> done = result.getOrThrow() }
        return checkNotNull(done)
    }

    @Synchronized
    override fun put(items: List<Path>, each: (Path, Result<Trashed>) -> Unit) {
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

    @Synchronized
    override fun putBack(item: Trashed, tidy: Boolean): Path {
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

    @Synchronized
    override fun tidy() {
        if (disk.isFolder(files)) disk.list(files).forEach(::forgetIfEmpty)
    }

    /** Deletes what has been here for more than [days]. Returns how many items went. */
    @Synchronized
    fun purge(days: Int = DAYS): Int = list().filter { now() - it.since > TimeUnit.DAYS.toMillis(days.toLong()) }
        .count { item -> runCatching { delete(item, tidy = false) }.isSuccess }.also { tidy() }

    /** Only when nothing is left in it, and the note only after its place. */
    private fun forgetIfEmpty(place: Path) {
        val gone = !disk.exists(place) || runCatching { disk.deleteIfEmpty(place) }.getOrDefault(false)
        if (gone) runCatching { Files.deleteIfExists(info.resolve(place.fileName.toString())) }
    }

    companion object {
        const val DAYS = 30
    }
}

/** The trash of the phone and one on each drive: an item stays on the storage it's on, so trashing it is quick and takes no room. */
class Trashes(private val main: Trash, private val aside: Bin = Aside(Disk()), private val drives: () -> List<Trash> = { emptyList() }) : Bin {
    private fun all() = listOf(main) + drives()

    private fun of(path: Path): Trash = all().filter { path.startsWith(it.home) }.maxByOrNull { it.home.nameCount } ?: main

    fun holds(path: Path): Boolean = all().any { path.startsWith(it.folder) }

    override fun put(item: Path): Trashed = if (item.isOnServer) aside.put(item) else of(item).put(item)

    override fun settle(item: Trashed): Boolean = !item.path.isOnServer || aside.settle(item)

    override fun put(items: List<Path>, each: (Path, Result<Trashed>) -> Unit) {
        val (far, near) = items.partition { it.isOnServer }
        aside.put(far, each)
        near.groupBy(::of).forEach { (trash, group) -> trash.put(group, each) }
    }

    override fun putBack(item: Trashed, tidy: Boolean): Path = if (item.path.isOnServer) aside.putBack(item, tidy) else of(item.path).putBack(item, tidy)

    override fun tidy() = all().forEach { trash -> runCatching { trash.tidy() } }

    fun delete(item: Trashed, tidy: Boolean = true) = of(item.path).delete(item, tidy)

    /** What's in all of them, the latest first. */
    fun list(): List<Trashed> = all().flatMap { trash -> runCatching { trash.list() }.getOrDefault(emptyList()) }.sortedByDescending { it.since }

    fun purge(days: Int): Int = all().sumOf { trash -> runCatching { trash.purge(days) }.getOrDefault(0) }
}
