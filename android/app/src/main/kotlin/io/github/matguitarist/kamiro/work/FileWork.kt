package io.github.matguitarist.kamiro.work

import java.nio.file.attribute.BasicFileAttributes
import io.github.matguitarist.kamiro.files.Aside
import io.github.matguitarist.kamiro.data.Servers
import io.github.matguitarist.kamiro.server.isOnServer
import io.github.matguitarist.kamiro.server.ServerPath
import io.github.matguitarist.kamiro.server.pathOf
import android.content.Context
import android.media.MediaScannerConnection
import android.os.SystemClock
import androidx.core.content.edit
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Drives
import io.github.matguitarist.kamiro.data.FolderReader
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.files.Answer
import io.github.matguitarist.kamiro.files.Change
import io.github.matguitarist.kamiro.files.Choice
import io.github.matguitarist.kamiro.files.Conflict
import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.files.Failure
import io.github.matguitarist.kamiro.files.Incoming
import io.github.matguitarist.kamiro.files.Interrupted
import io.github.matguitarist.kamiro.files.Journal
import io.github.matguitarist.kamiro.files.Load
import io.github.matguitarist.kamiro.files.NameCheck
import io.github.matguitarist.kamiro.files.NameProblem
import io.github.matguitarist.kamiro.files.Naming
import io.github.matguitarist.kamiro.files.Pack
import io.github.matguitarist.kamiro.files.Progress
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.Receive
import io.github.matguitarist.kamiro.files.RenameBatch
import io.github.matguitarist.kamiro.files.RenameLine
import io.github.matguitarist.kamiro.files.Stopped
import io.github.matguitarist.kamiro.files.Transfer
import io.github.matguitarist.kamiro.files.Trash
import io.github.matguitarist.kamiro.files.Trashed
import io.github.matguitarist.kamiro.files.Trashes
import io.github.matguitarist.kamiro.files.Undo
import io.github.matguitarist.kamiro.files.Unpack
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.files.ZipBook
import io.github.matguitarist.kamiro.files.ZipItem
import io.github.matguitarist.kamiro.files.reasonOf
import io.github.matguitarist.kamiro.model.FileItem
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

enum class Deed { Moved, Copied, Pasted, Renamed, Made, Trashed, PutBack, Deleted, Undone, Extracted, Compressed, Saved, Pinned, Unpinned }

/** Something that was done, to say it and to undo it. */
class Done(val deed: Deed, val count: Int, val changes: List<Change> = emptyList())

/** What couldn't be done, item by item, or the bytes missing to begin. */
class Problem(val failures: List<Failure>, val missing: Long = 0, val deed: Deed? = null)

class Running(val deed: Deed, val progress: Progress, val since: Long)

/** A name that's taken: the transfer waits for the answer. */
class Question(
    val arriving: FileItem, val existing: FileItem, val bothFolders: Boolean, val more: Boolean,
    private val reply: CompletableDeferred<Answer>,
) {
    fun answer(choice: Choice, forAll: Boolean = false) {
        reply.complete(Answer(choice, forAll))
    }
}

/** A zip that needs a password to go on. [wrong]: the last one wasn't it. */
class Locked(val name: String, val wrong: Boolean, private val reply: CompletableDeferred<String?>) {
    /** Null gives up. */
    fun answer(password: String?) {
        reply.complete(password)
    }
}

/** An item in the trash, with what a row shows. */
class TrashRow(val trashed: Trashed, val item: FileItem) {
    val id: String get() = item.path
}

/**
 * Everything that changes files. It belongs to the app, not to a screen: it goes on whatever is shown. Transfers go one
 * at a time; what's quick (a name, a new folder, the trash, Undo) doesn't wait for them.
 */
class FileWork(
    private val app: Context,
    /** An item went from one path to another. */
    private val onMoved: (from: String, to: String) -> Unit,
    /** Something was sent to a folder. */
    private val onSent: (folder: String) -> Unit,
    private val drives: Drives,
    private val servers: Servers,
    private val trashDays: () -> Int,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turn = Mutex()
    /** One password at a time. */
    private val asking = Mutex()
    private val disk = Disk()
    private val home = pathOf(Storage.home)
    private var trash = trashes(home.resolve(trashName()))
    private val journal = Journal(File(app.filesDir, "transfer"))
    private val store = app.getSharedPreferences("work", Context.MODE_PRIVATE)
    private val stopping = AtomicBoolean()
    /** Copies of what was opened in zips. */
    private val looks = File(app.cacheDir, "zip")
    private val done = ArrayDeque<Done>()
    /** When the work at hand began, on the phone's clock. */
    private var since = 0L

    /** What was cut or copied and waits to be pasted. */
    val waiting: StateFlow<List<Load>> field = MutableStateFlow(savedWaiting())
    val running: StateFlow<Running?> field = MutableStateFlow<Running?>(null)
    val question: StateFlow<Question?> field = MutableStateFlow<Question?>(null)
    /** The last thing done, to say it once. */
    val news: StateFlow<Done?> field = MutableStateFlow<Done?>(null)
    val locked: StateFlow<Locked?> field = MutableStateFlow<Locked?>(null)
    val problem: StateFlow<Problem?> field = MutableStateFlow<Problem?>(null)
    /** What Undo would undo. */
    val undoable: StateFlow<Done?> field = MutableStateFlow<Done?>(null)
    /** An item to bring into view. */
    val reveal: StateFlow<String?> field = MutableStateFlow<String?>(null)
    val interrupted: StateFlow<Interrupted?> field = MutableStateFlow<Interrupted?>(null)
    /** The paths something was done to, as it's done. */
    val changed: SharedFlow<List<String>> field = MutableSharedFlow<List<String>>(extraBufferCapacity = 64)
    val trashed: StateFlow<List<TrashRow>> field = MutableStateFlow<List<TrashRow>>(emptyList())

    private val cleaning = Any()

    init {
        job(turn) {
            journal.read()?.let { cut ->
                AppLog.w("Work", "A transfer was cut short: ${cut.left.size} items left")
                // A server may be out of reach now, or the drive still out: the unfinished copy goes when it's back.
                val part = cut.part
                if (part != null && (part.isOnServer || isUnplugged(part.toString()))) keepLeftovers(listOf(part))
                journal.clean(cut, disk)
                if (cut.left.isNotEmpty()) interrupted.value = cut
            }
            // What was looked at in zips.
            looks.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > DAY }?.forEach { it.deleteRecursively() }
            val gone = trash.purge(trashDays())
            if (gone > 0) AppLog.i("Work", "$gone items left the trash after ${trashDays()} days")
        }
        scope.launch {
            drives.all.collect {
                cleanDrives()
                readTrash()
            }
        }
        scope.launch { servers.answering.collect { if (true in it.values) cleanDrives() } }
    }

    /** Debug and test copies keep their own trash, so trying things never touches the real one. */
    private fun trashName() = ".Kamiro-trash" + app.packageName.substringAfter("kamiro").replace('.', '-')

    private fun trashes(folder: Path) = Trashes(Trash(folder, home, disk), Aside(disk)) {
        drives.all.value.filter { it.isOpen }.map { drive -> pathOf(drive.path).let { Trash(it.resolve(trashName()), it, disk) } }
    }

    fun isInTrash(path: String): Boolean = trash.holds(pathOf(path))

    /** Removes the unfinished copies left on drives that were pulled out, or on servers out of reach, once they're back. */
    private fun cleanDrives() = synchronized(cleaning) {
        val left = store.getStringSet(LEFTOVERS, null).orEmpty().toSet()
        val cleaned = left.filterTo(HashSet()) { name ->
            val path = pathOf(name)
            try {
                if (isUnplugged(name) || isAway(name)) return@filterTo false
                if (Disk.isHiddenCopy(path) && disk.exists(path)) disk.deleteTree(path)
                !disk.exists(path)
            } catch (_: IOException) {
                false
            }
        }
        if (cleaned.isNotEmpty()) store.edit { putStringSet(LEFTOVERS, store.getStringSet(LEFTOVERS, null).orEmpty() - cleaned) }
    }

    private fun keepLeftovers(paths: List<Path>) {
        if (paths.isNotEmpty()) store.edit { putStringSet(LEFTOVERS, store.getStringSet(LEFTOVERS, null).orEmpty() + paths.map { it.toString() }) }
    }

    /** Whether [path] is on a drive that isn't there now. */
    private fun isUnplugged(path: String) = path.startsWith("/storage/") && !path.startsWith("/storage/emulated/") &&
        drives.all.value.none { path == it.path || path.startsWith(it.path + "/") }

    private fun isAway(path: String) = ServerPath.isOne(path) && servers.answering.value[ServerPath.of(path).host] != true

    /** What fails when a drive leaves gives all sorts of errors: the person is told about the drive. */
    private fun named(failures: List<Failure>, places: List<String>): List<Failure> {
        if (failures.isEmpty()) return failures
        drives.refresh()
        return if (places.any(::isUnplugged)) failures.map { it.copy(reason = Reason.Unplugged) } else failures
    }

    /** For tools/test-android.py: a trash inside the sample folder. */
    fun useTrash(folder: String) {
        trash = trashes(pathOf(folder))
        refreshTrash()
    }

    // Cut, copy, paste

    fun cut(items: List<FileItem>) = wait(items, Way.Move)

    fun copy(items: List<FileItem>) = wait(items, Way.Copy)

    /** Adds to what's already waiting; an item waits once, the last way it was asked. */
    private fun wait(items: List<FileItem>, way: Way) {
        val new = items.mapTo(HashSet()) { it.path }
        setWaiting(waiting.value.filter { it.path !in new } + items.map { Load(it.path, way) })
    }

    fun stopWaiting(load: Load) = setWaiting(waiting.value - load)

    fun emptyWaiting() = setWaiting(emptyList())

    private fun setWaiting(loads: List<Load>) {
        waiting.value = loads
        store.edit { putString(WAITING, JSONArray(loads.flatMap { listOf(it.way.name, it.path) }).toString()) }
    }

    private fun savedWaiting(): List<Load> = try {
        val saved = JSONArray(store.getString(WAITING, "[]"))
        (0 until saved.length() step 2).map { Load(saved.getString(it + 1), Way.valueOf(saved.getString(it))) }
    } catch (_: JSONException) {
        emptyList()
    }

    fun paste(folder: String) {
        val loads = waiting.value
        if (loads.isEmpty() || running.value != null) return
        setWaiting(emptyList())
        // When nothing was touched, the items wait again.
        transfer(loads, folder) { setWaiting(loads + waiting.value) }
    }

    /** Straight to [folder], past the paste bar. */
    fun send(items: List<FileItem>, way: Way, folder: String) = transfer(items.map { Load(it.path, way) }, folder) { }

    private fun transfer(loads: List<Load>, folder: String, onUntouched: () -> Unit) {
        val deed = if (loads.all { it.way == Way.Move }) Deed.Moved else if (loads.all { it.way == Way.Copy }) Deed.Copied else Deed.Pasted
        onSent(folder)
        job(turn) {
            val outcome = running(deed, loads.size) { progress ->
                Transfer(disk, trash, app.getString(R.string.copy_word), journal, stopping::get, ::ask, progress).run(loads, pathOf(folder))
            }
            if (outcome.missing > 0) onUntouched()
            keepLeftovers(outcome.leftovers)
            finish(Done(deed, outcome.placed.size, outcome.changes), named(outcome.failures, loads.map { it.path } + folder), outcome.missing)
            outcome.placed.lastOrNull()?.let { reveal.value = it.toString() }
        }
    }

    /** Shows the progress and, past half a second, keeps Android from putting Kamiro to sleep. */
    private suspend fun <T> running(deed: Deed, items: Int, act: suspend (progress: (Progress) -> Unit) -> T): T {
        since = SystemClock.elapsedRealtime()
        stopping.set(false)
        running.value = Running(deed, Progress(items), since)
        val keeping = scope.launch {
            delay(500)
            TransferService.start(app)
        }
        try {
            return act { running.value = Running(deed, it, since) }
        } finally {
            keeping.cancel()
            running.value = null
            question.value = null
        }
    }

    private suspend fun ask(conflict: Conflict): Answer {
        val arriving = FolderReader.item(conflict.source)
        val existing = FolderReader.item(conflict.existing)
        if (arriving == null || existing == null) return Answer(Choice.Skip)
        val reply = CompletableDeferred<Answer>()
        question.value = Question(arriving, existing, conflict.bothFolders, conflict.more, reply)
        val asked = SystemClock.elapsedRealtime()
        val answer = reply.await()
        // The time spent on a question isn't the transfer's.
        since += SystemClock.elapsedRealtime() - asked
        question.value = null
        return answer
    }

    fun stop() {
        stopping.set(true)
        question.value?.answer(Choice.Stop)
    }

    /** Saves what another app shares. Ends once it's done; true when every file is there. */
    suspend fun save(items: List<Incoming>, folder: String): Boolean {
        onSent(folder)
        var whole = false
        job(turn) {
            val outcome = running(Deed.Saved, items.size) { progress -> Receive(disk, journal, stopping::get, progress).run(items, pathOf(folder)) }
            keepLeftovers(outcome.leftovers)
            finish(Done(Deed.Saved, outcome.placed.size, outcome.changes), named(outcome.failures, listOf(folder)), outcome.missing)
            whole = outcome.placed.size == items.size
        }.join()
        return whole
    }

    // Zips

    private val books = LinkedHashMap<String, ZipBook>()

    /** What's in the zip at [path]. The last ones stay open: going from one of their folders to another reads nothing. */
    fun book(path: String): ZipBook = synchronized(books) {
        val key = bookKey(path)
        books[key]?.let { return it }
        val start = SystemClock.elapsedRealtime()
        val file = pathOf(path)
        ZipBook(file, if (file.isOnServer) fetched(file, key) else file).also {
            AppLog.d("Zip", "read ${it.items.size} items in ${SystemClock.elapsedRealtime() - start} ms")
            if (books.size >= OPEN_BOOKS) books.remove(books.keys.first())
            books[key] = it
        }
    }

    private fun bookKey(path: String) = Files.readAttributes(pathOf(path), BasicFileAttributes::class.java).let { "$path ${it.lastModifiedTime().toMillis()} ${it.size()}" }

    private fun lookFolder(key: String) =
        File(looks, MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })

    /** A server's zip, copied where only Kamiro goes: a zip is read here and there, which takes a file of the phone. */
    private fun fetched(file: Path, key: String): Path {
        val folder = File(lookFolder(key).path + "-zip").apply { mkdirs() }
        val whole = File(folder, "whole.zip")
        if (!whole.exists()) {
            if (Files.size(file) > folder.usableSpace) throw IOException("No space left on the phone")
            val part = File(folder, "part")
            Files.newInputStream(file).use { input -> part.outputStream().use { input.copyTo(it, 1 shl 20) } }
            part.renameTo(whole)
        }
        return whole.toPath()
    }

    /** Asks for the password until it's the right one. False when the person gives up. */
    private suspend fun unlock(book: ZipBook): Boolean {
        if (!book.isLocked) return true
        asking.withLock {
            var wrong = false
            try {
                while (book.password == null) {
                    val reply = CompletableDeferred<String?>()
                    locked.value = Locked(book.file.fileName.toString(), wrong, reply)
                    val typed = reply.await() ?: return false
                    if (book.opensWith(typed)) book.password = typed
                    wrong = true
                }
                return true
            } finally {
                locked.value = null
            }
        }
    }

    /** Takes [only] out of a zip, or all of each zip when it's empty: in [into], or beside each zip when that's null. */
    fun extract(zips: List<String>, into: String?, only: List<String> = emptyList()) {
        if (into != null) onSent(into)
        job {
            val failures = mutableListOf<Failure>()
            val ready = zips.mapNotNull { path ->
                try {
                    book(path).takeIf { unlock(it) }
                } catch (error: IOException) {
                    failures += Failure(path.substringAfterLast('/'), reasonOf(error))
                    null
                }
            }
            turn.withLock {
                val changes = mutableListOf<Change>()
                var missing = 0L
                for (book in ready) {
                    val outcome = running(Deed.Extracted, 1) { progress ->
                        Unpack(disk, journal, stopping::get, progress).run(book, only, into?.let { pathOf(it) } ?: book.file.parent, book.password)
                    }
                    changes += outcome.changes
                    failures += outcome.failures
                    missing = maxOf(missing, outcome.missing)
                    outcome.placed.firstOrNull()?.let { reveal.value = it.toString() }
                    if (outcome.stopped) break
                }
                finish(Done(Deed.Extracted, changes.size, changes), failures, missing)
            }
        }
    }

    /** Files of a zip, copied where only Kamiro goes, to look at them or hand them to another app. Null when it can't be, which is said. */
    suspend fun lookAt(path: String, items: List<ZipItem>): List<FileItem>? = withContext(Dispatchers.IO) {
        try {
            val book = book(path)
            if (!unlock(book)) return@withContext null
            val folder = lookFolder(bookKey(path))
            val new = items.filter { File(folder, it.path).length() != it.size || !File(folder, it.path).exists() }
            val missing = book.weigh(new) - app.cacheDir.usableSpace
            if (missing > 0) {
                tell(emptyList(), missing, Deed.Extracted)
                return@withContext null
            }
            for (item in new) {
                val to = File(folder, item.path)
                to.parentFile?.mkdirs()
                val part = File(to.path + ".part")
                part.outputStream().use { output ->
                    book.read(item, book.password) { bytes, count ->
                        ensureActive()
                        output.write(bytes, 0, count)
                    }
                }
                part.setLastModified(item.modified)
                part.renameTo(to)
            }
            items.mapNotNull { FolderReader.item(File(folder, it.path).toPath()) }
        } catch (error: IOException) {
            tell(listOf(Failure(items.singleOrNull()?.name ?: path.substringAfterLast('/'), reasonOf(error))), deed = Deed.Extracted)
            null
        }
    }

    /** Whether it's a copy of something in a zip: changing it changes nothing. */
    fun isLook(path: String): Boolean = path.startsWith("$looks/")

    fun compress(items: List<FileItem>, folder: String, name: String, password: String) = job(turn) {
        val outcome = running(Deed.Compressed, items.size) { progress ->
            Pack(disk, journal, stopping::get, progress).run(items.map { pathOf(it.path) }, pathOf(folder), name.trim(), password.ifEmpty { null })
        }
        finish(Done(Deed.Compressed, items.size, outcome.changes), outcome.failures, outcome.missing)
        outcome.placed.firstOrNull()?.let { reveal.value = it.toString() }
    }

    // Names

    /** What the page that renames several items is about, and who hears that it's done. */
    var toRename: List<FileItem> = emptyList()
    var onRenaming: () -> Unit = {}

    fun renameAll(lines: List<RenameLine>) = job {
        val count = lines.count { it.isChanged }
        val (changes, failures) = shown(Deed.Renamed, count) { progress -> RenameBatch.rename(lines, disk) { progress(Progress(count, it)) } }
        finish(Done(Deed.Renamed, (count - failures.size).coerceAtLeast(1), changes), failures)
        lines.firstOrNull { it.isChanged }?.let { reveal.value = pathOf(it.item.path).resolveSibling(it.new).toString() }
    }

    /** What isn't about files, to say it the same way. */
    fun say(deed: Deed) { news.value = Done(deed, 1) }

    suspend fun checkName(name: String, folder: String, current: String?): NameProblem? = withContext(Dispatchers.IO) {
        // What a server has to say about it comes when the name is given.
        try { NameCheck.problem(name, pathOf(folder), current?.let { pathOf(it) }, disk) } catch (_: IOException) { null }
    }

    /** The name itself, or "name 2" when it's taken in the folder. */
    suspend fun freeName(name: String, folder: String, isFolder: Boolean): String = withContext(Dispatchers.IO) {
        try { Naming.free(name, isFolder) { disk.exists(pathOf(folder).resolve(it)) } } catch (_: IOException) { name }
    }

    /** Null when it's done, or why it couldn't be. */
    suspend fun rename(item: FileItem, name: String): Reason? = one {
        val from = pathOf(item.path)
        val to = from.resolveSibling(name.trim())
        disk.rename(from, to)
        finish(Done(Deed.Renamed, 1, listOf(Change.Moved(from, to))))
        reveal.value = to.toString()
    }

    suspend fun make(folder: String, name: String, isFolder: Boolean): Reason? = one {
        val path = pathOf(folder).resolve(name.trim())
        if (isFolder) Files.createDirectory(path) else Files.createFile(path)
        finish(Done(Deed.Made, 1, listOf(Change.Made(path))))
        reveal.value = path.toString()
    }

    private suspend fun one(act: () -> Unit): Reason? = withContext(Dispatchers.IO) {
        try {
            act()
            null
        } catch (error: IOException) {
            AppLog.w("Work", "Refused", error)
            reasonOf(error)
        }
    }

    // Trash

    fun toTrash(items: List<FileItem>) = job {
        val changes = mutableListOf<Change>()
        val failures = mutableListOf<Failure>()
        val alone = running.value == null
        shown(Deed.Trashed, items.size) { progress ->
            var at = 0
            try {
                trash.put(items.map { pathOf(it.path) }) { path, result ->
                    result.onSuccess { changes += Change.ToTrash(it) }.onFailure { failures += Failure(path.fileName.toString(), reasonOf(it)) }
                    progress(Progress(items.size, ++at, name = path.fileName.toString()))
                    if (alone && stopping.get()) throw Stopped()
                }
            } catch (_: Stopped) {
                // What went to the trash stays there, with its Undo.
            }
        }
        finish(Done(Deed.Trashed, changes.size, changes), failures)
    }

    fun putBack(rows: List<TrashRow>) = job {
        val back = mutableListOf<String>()
        val failures = each(Deed.PutBack, rows, { it.item.name }) { back += trash.putBack(it.trashed, tidy = false).toString() }
        trash.tidy()
        scan(back)
        news.value = Done(Deed.PutBack, back.size).takeIf { back.isNotEmpty() }
        tell(failures)
    }

    /** For good. The page asked first. */
    fun delete(rows: List<TrashRow>) = job {
        val failures = each(Deed.Deleted, rows, { it.item.name }) { trash.delete(it.trashed, tidy = false) }
        trash.tidy()
        val count = rows.size - failures.size
        news.value = Done(Deed.Deleted, count).takeIf { count > 0 }
        tell(failures)
    }

    /** Items of a server, for good: there's no trash there. The page asked first. */
    fun deleteFar(items: List<FileItem>) = job {
        val gone = mutableListOf<String>()
        val failures = each(Deed.Deleted, items, { it.name }) {
            disk.deleteTree(pathOf(it.path))
            gone += it.path
        }
        scan(gone)
        news.value = Done(Deed.Deleted, gone.size).takeIf { gone.isNotEmpty() }
        tell(failures)
    }

    fun refreshTrash() {
        scope.launch { readTrash() }
    }

    private fun readTrash() {
        trashed.value = trash.list().mapNotNull { row -> FolderReader.item(row.path)?.let { TrashRow(row, it) } }
    }

    /** One item after the other, past those that fail. Stop leaves the rest alone, unless it's a transfer's. */
    private suspend fun <T> each(deed: Deed, items: List<T>, name: (T) -> String, act: (T) -> Unit): List<Failure> {
        val alone = running.value == null
        return shown(deed, items.size) { progress ->
            val failures = mutableListOf<Failure>()
            for ((at, item) in items.withIndex()) {
                if (alone && stopping.get()) break
                progress(Progress(items.size, at, name = name(item)))
                try {
                    act(item)
                } catch (error: IOException) {
                    failures += Failure(name(item), reasonOf(error))
                }
            }
            failures
        }
    }

    /** With its progress, or without when a transfer already shows its own. */
    private suspend fun <T> shown(deed: Deed, items: Int, act: suspend (progress: (Progress) -> Unit) -> T): T =
        if (running.value == null) running(deed, items, act) else act { }

    // Undo

    fun undo(what: Done? = undoable.value) {
        if (what == null) return
        job {
            if (!forget(what)) return@job
            val failures = shown(Deed.Undone, 1) { Undo(disk, trash).run(what.changes) { if (it is Change.Moved) onMoved(it.to.toString(), it.from.toString()) } }
            scan(what.changes.flatMap(::paths))
            if (failures.size < what.changes.size) news.value = Done(Deed.Undone, what.count)
            tell(failures)
        }
    }

    @Synchronized
    private fun remember(what: Done) {
        done += what
        undoable.value = what
    }

    /** False when it's already undone. */
    @Synchronized
    private fun forget(what: Done): Boolean = done.remove(what).also { undoable.value = done.lastOrNull() }

    // Said once, then forgotten

    fun said(what: Done) = news.update { if (it === what) null else it }

    fun closeProblem() { problem.value = null }

    fun closeInterrupted() { interrupted.value = null }

    fun revealed() { reveal.value = null }

    private fun finish(all: Done, failures: List<Failure> = emptyList(), missing: Long = 0) {
        if (all.changes.isNotEmpty()) {
            // Undoing a new item puts it in the trash, and a server has none: rather no Undo than one that deletes.
            val what = Done(all.deed, all.count, all.changes.filterNot { it is Change.Made && it.path.isOnServer })
            if (what.changes.isNotEmpty()) remember(what)
            what.changes.forEach { if (it is Change.Moved) onMoved(it.from.toString(), it.to.toString()) }
            news.value = what
            scan(all.changes.flatMap(::paths))
        }
        tell(failures, missing, all.deed)
    }

    private fun tell(failures: List<Failure>, missing: Long = 0, deed: Deed? = null) {
        if (failures.isEmpty() && missing == 0L) return
        AppLog.w("Work", "Not done: ${failures.groupingBy { it.reason }.eachCount()}, missing $missing bytes")
        problem.value = Problem(failures, missing, deed)
    }

    private fun paths(change: Change): List<String> = when (change) {
        is Change.Moved -> listOf(change.from, change.to)
        is Change.Made -> listOf(change.path)
        is Change.ToTrash -> listOf(change.item.origin)
        is Change.FolderGone -> listOf(change.path)
    }.map(Path::toString)

    /** Tells Android's index, so the gallery and the other apps see the change. */
    private fun scan(paths: List<String>) {
        changed.tryEmit(paths)
        paths.filterNot(ServerPath::isOne).chunked(500).forEach { MediaScannerConnection.scanFile(app, it.toTypedArray(), null, null) }
    }

    /** With [after], it waits for its turn. */
    private fun job(after: Mutex? = null, act: suspend () -> Unit): Job = scope.launch {
        after?.lock()
        try {
            act()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLog.e("Work", "It went wrong", error)
            problem.value = Problem(listOf(Failure("", Reason.Other)))
        } finally {
            after?.unlock()
        }
        readTrash()
    }

    private companion object {
        const val WAITING = "waiting"
        const val LEFTOVERS = "leftovers"
        const val OPEN_BOOKS = 3
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
