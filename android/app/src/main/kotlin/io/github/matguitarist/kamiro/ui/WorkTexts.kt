package io.github.matguitarist.kamiro.ui

import android.content.Context
import android.content.res.Resources
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.annotation.StringRes
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.files.NameProblem
import io.github.matguitarist.kamiro.files.Reason
import io.github.matguitarist.kamiro.work.Deed
import io.github.matguitarist.kamiro.work.Done
import io.github.matguitarist.kamiro.work.Running

/** "Copying 3 items…" */
fun runningTitle(resources: Resources, running: Running): String {
    if (running.deed == Deed.Extracted) return resources.getString(R.string.extracting)
    val text = when (running.deed) {
        Deed.Moved -> R.plurals.moving
        Deed.Copied -> R.plurals.copying
        Deed.Trashed -> R.plurals.trashing
        Deed.PutBack -> R.plurals.putting_back
        Deed.Deleted -> R.plurals.deleting
        Deed.Undone -> R.plurals.undoing
        Deed.Renamed -> R.plurals.renaming
        Deed.Compressed -> R.plurals.compressing
        Deed.Saved -> R.plurals.saving
        Deed.Pasted, Deed.Made, Deed.Extracted, Deed.Pinned, Deed.Unpinned -> R.plurals.pasting
    }
    val count = running.progress.items
    return resources.getQuantityString(text, count, count)
}

/** "1.2 GB of 5 GB · 0:40 left", or "120 of 3,000 items" when only names change. */
fun runningDetail(context: Context, running: Running, elapsed: Long): String {
    val progress = running.progress
    if (progress.bytes <= 0) {
        return if (progress.items > 1) context.resources.getQuantityString(R.plurals.items_done, progress.items, progress.items, progress.itemsDone) else progress.name
    }
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val amount = context.getString(R.string.progress_bytes, size(progress.bytesDone), size(progress.bytes))
    val left = progress.secondsLeft(elapsed) ?: return amount
    return context.getString(R.string.progress_left, amount, DateUtils.formatElapsedTime(left))
}

/** "3 items moved" */
fun saidText(resources: Resources, done: Done): String {
    val text = when (done.deed) {
        Deed.Renamed -> if (done.count == 1) return resources.getString(R.string.said_renamed) else R.plurals.said_renamed_items
        Deed.Made -> return resources.getString(R.string.said_made)
        Deed.Undone -> return resources.getString(R.string.said_undone)
        Deed.Pinned -> return resources.getString(R.string.said_pinned)
        Deed.Unpinned -> return resources.getString(R.string.said_unpinned)
        Deed.Extracted -> R.plurals.said_extracted
        Deed.Compressed -> R.plurals.said_compressed
        Deed.Saved -> R.plurals.said_saved
        Deed.Moved -> R.plurals.said_moved
        Deed.Copied -> R.plurals.said_copied
        Deed.Pasted -> R.plurals.said_pasted
        Deed.Trashed -> R.plurals.said_trashed
        Deed.PutBack -> R.plurals.said_put_back
        Deed.Deleted -> R.plurals.said_deleted
    }
    return resources.getQuantityString(text, done.count, done.count)
}

/** "Undo move", for the folder's menu. */
@get:StringRes
val Deed.undoLabel: Int
    get() = when (this) {
        Deed.Moved -> R.string.undo_moved
        Deed.Copied -> R.string.undo_copied
        Deed.Pasted -> R.string.undo_pasted
        Deed.Renamed -> R.string.undo_renamed
        Deed.Made -> R.string.undo_made
        Deed.Trashed -> R.string.undo_trashed
        Deed.Extracted -> R.string.undo_extracted
        Deed.Compressed -> R.string.undo_compressed
        Deed.Saved -> R.string.undo_saved
        Deed.PutBack, Deed.Deleted, Deed.Undone, Deed.Pinned, Deed.Unpinned -> R.string.undo
    }

@get:StringRes
val Reason.label: Int
    get() = when (this) {
        Reason.Gone -> R.string.why_gone
        Reason.Taken -> R.string.why_taken
        Reason.Inside -> R.string.why_inside
        Reason.Refused -> R.string.why_refused
        Reason.Full -> R.string.why_full
        Reason.Changed -> R.string.why_changed
        Reason.Damaged -> R.string.why_damaged
        Reason.Password -> R.string.why_password
        Reason.Outside -> R.string.why_outside
        Reason.Link -> R.string.why_link
        Reason.ReadOnly -> R.string.why_read_only
        Reason.TooBig -> R.string.why_too_big
        Reason.Unplugged -> R.string.why_unplugged
        Reason.Away -> R.string.why_away
        Reason.Letters -> R.string.why_letters
        Reason.Other -> R.string.why_other
    }

@get:StringRes
val NameProblem.label: Int
    get() = when (this) {
        NameProblem.Empty -> R.string.name_empty
        NameProblem.Slash -> R.string.name_slash
        NameProblem.Dots -> R.string.name_dots
        NameProblem.TooLong -> R.string.name_too_long
        NameProblem.Taken -> R.string.name_taken
    }
