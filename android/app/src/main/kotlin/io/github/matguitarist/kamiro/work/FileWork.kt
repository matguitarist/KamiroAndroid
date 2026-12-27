package io.github.matguitarist.kamiro.work

import android.content.Context
import android.media.MediaScannerConnection
import android.os.SystemClock
import androidx.core.content.edit
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.FolderReader
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.files.Answer
import io.github.matguitarist.kamiro.files.Change
import io.github.matguitarist.kamiro.files.Choice
import io.github.matguitarist.kamiro.files.Conflict
import io.github.matguitarist.kamiro.files.Disk
import io.github.matguitarist.kamiro.files.Failure
import io.github.matguitarist.kamiro.files.Interrupted
import io.github.matguitarist.kamiro.files.Journal
import io.github.matguitarist.kamiro.files.Load
import io.github.matguitarist.kamiro.files.NameCheck
import io.github.matguitarist.kamiro.files.NameProblem
import io.github.matguitarist.kamiro.files.Naming
import io.github.matguitarist.kamiro.files.Progress
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.files.Stopped
import io.github.matguitarist.kamiro.files.Transfer
import io.github.matguitarist.kamiro.files.Trash
import io.github.matguitarist.kamiro.files.Trashed
import io.github.matguitarist.kamiro.files.Undo
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.files.reasonOf
import io.github.matguitarist.kamiro.model.FileItem
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

enum class Deed { Moved, Copied, Pasted, Renamed, Made, Trashed, PutBack, Deleted, Undone }

/** Something that was done, to say it and to undo it. */
class Done(val deed: Deed, val count: Int, val changes: List<Change> = emptyList())

/** What couldn't be done, item by item, or the bytes missing to begin. */
class Problem(val failures: List<Failure>, val missing: Long = 0)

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

/** An item in the trash, with what a row shows. */
class TrashRow(val trashed: Trashed, val item: FileItem) {
    val id: String get() = item.path
}

/**
 * Everything that changes files. It belongs to the app, not to a screen: it goes on whatever is shown. Transfers go one
 * at a time; what's quick (a name, a new folder, the trash, Undo) doesn't wait for them.
 */
class FileWork(private val app: Context, private val onMoved: (from: String, to: String) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turn = Mutex()
    private val disk = Disk()
    private val home = Paths.get(Storage.home)
    private var trash = Trash(home.resolve(trashName()), home, disk)
    private val journal = Journal(File(app.filesDir, "transfer"))
    private val store = app.getSharedPreferences("work", Context.MODE_PRIVATE)
    private val stopping = AtomicBoolean()
    private val done = ArrayDeque<Done>()
    /** When the work at hand began, on the phone's clock. */
    private var since = 0L

    /** What was cut or copied and waits to be pasted. */
    val waiting: StateFlow<List<Load>> field = MutableStateFlow(savedWaiting())
    val running: StateFlow<Running?> field = MutableStateFlow<Running?>(null)
    val question: StateFlow<Question?> field = MutableStateFlow<Question?>(null)
    /** The last thing done, to say it once. */
    val news: StateFlow<Done?> field = MutableStateFlow<Done?>(null)
    val problem: StateFlow<Problem?> field = MutableStateFlow<Problem?>(null)
    /** What Undo would undo. */
    val undoable: StateFlow<Done?> field = MutableStateFlow<Done?>(null)
    /** An item to bring into view. */
    val reveal: StateFlow<String?> field = MutableStateFlow<String?>(null)
    val interrupted: StateFlow<Interrupted?> field = MutableStateFlow<Interrupted?>(null)
    /** The paths something was done to, as it's done. */
    val changed: SharedFlow<List<String>> field = MutableSharedFlow<List<String>>(extraBufferCapacity = 64)
    val trashed: StateFlow<List<TrashRow>> field = MutableStateFlow<List<TrashRow>>(emptyList())

    init {
        job(turn) {
            journal.read()?.let { cut ->
                AppLog.w("Work", "A transfer was cut short: ${cut.left.size} items left")
                journal.clean(cut, disk)
                if (cut.left.isNotEmpty()) interrupted.value = cut
            }
            val gone = trash.purge()
            if (gone > 0) AppLog.i("Work", "$gone items left the trash after ${Trash.DAYS} days")
        }
    }

    /** Debug and test copies keep their own trash, so trying things never touches the real one. */
    private fun trashName() = ".Kamiro-trash" + app.packageName.substringAfter("kamiro").replace('.', '-')

    fun isInTrash(path: String): Boolean = trash.folder.toString().let { path == it || path.startsWith("$it/") }

    /** For tools/test-android.py: a trash inside the sample folder. */
    fun useTrash(folder: String) {
        trash = Trash(Paths.get(folder), home, disk)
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
        val deed = if (loads.all { it.way == Way.Move }) Deed.Moved else if (loads.all { it.way == Way.Copy }) Deed.Copied else Deed.Pasted
        setWaiting(emptyList())
        job(turn) {
            val outcome = running(deed, loads.size) { progress ->
                Transfer(disk, trash, app.getString(R.string.copy_word), journal, stopping::get, ::ask, progress).run(loads, Paths.get(folder))
            }
            // Nothing was touched: the items wait again.
            if (outcome.missing > 0) setWaiting(loads + waiting.value)
            finish(Done(deed, outcome.placed.size, outcome.changes), outcome.failures, outcome.missing)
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

    // One item

    suspend fun checkName(name: String, folder: String, current: String?): NameProblem? = withContext(Dispatchers.IO) {
        NameCheck.problem(name, Paths.get(folder), current?.let { Paths.get(it) }, disk)
    }

    /** The name itself, or "name 2" when it's taken in the folder. */
    suspend fun freeName(name: String, folder: String, isFolder: Boolean): String = withContext(Dispatchers.IO) {
        Naming.free(name, isFolder) { disk.exists(Paths.get(folder).resolve(it)) }
    }

    /** Null when it's done, or why it couldn't be. */
    suspend fun rename(item: FileItem, name: String): Reason? = one {
        val from = Paths.get(item.path)
        val to = from.resolveSibling(name.trim())
        disk.rename(from, to)
        finish(Done(Deed.Renamed, 1, listOf(Change.Moved(from, to))))
        reveal.value = to.toString()
    }

    suspend fun make(folder: String, name: String, isFolder: Boolean): Reason? = one {
        val path = Paths.get(folder).resolve(name.trim())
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
                trash.put(items.map { Paths.get(it.path) }) { path, result ->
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
            val failures = shown(Deed.Undone, 1) { Undo(disk, trash).run(what.changes) }
            scan(what.changes.flatMap(::paths))
            what.changes.asReversed().forEach { if (it is Change.Moved && !disk.exists(it.to)) onMoved(it.to.toString(), it.from.toString()) }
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

    private fun finish(what: Done, failures: List<Failure> = emptyList(), missing: Long = 0) {
        if (what.changes.isNotEmpty()) {
            remember(what)
            what.changes.forEach { if (it is Change.Moved) onMoved(it.from.toString(), it.to.toString()) }
            news.value = what
            scan(what.changes.flatMap(::paths))
        }
        tell(failures, missing)
    }

    private fun tell(failures: List<Failure>, missing: Long = 0) {
        if (failures.isEmpty() && missing == 0L) return
        AppLog.w("Work", "Not done: ${failures.groupingBy { it.reason }.eachCount()}, missing $missing bytes")
        problem.value = Problem(failures, missing)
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
        paths.chunked(500).forEach { MediaScannerConnection.scanFile(app, it.toTypedArray(), null, null) }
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
    }
}
