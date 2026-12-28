package io.github.matguitarist.kamiro.ui

import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.material.icons.outlined.Android
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.matguitarist.kamiro.R

/** What a keyboard's keys do in a list. */
enum class Shortcut(val key: Int, val withCtrl: Boolean, @param:StringRes val label: Int) {
    Cut(KeyEvent.KEYCODE_X, true, R.string.cut),
    Copy(KeyEvent.KEYCODE_C, true, R.string.copy),
    Paste(KeyEvent.KEYCODE_V, true, R.string.paste),
    Undo(KeyEvent.KEYCODE_Z, true, R.string.undo),
    SelectAll(KeyEvent.KEYCODE_A, true, R.string.select_all),
    Find(KeyEvent.KEYCODE_F, true, R.string.key_find),
    Rename(KeyEvent.KEYCODE_F2, false, R.string.rename),
    Trash(KeyEvent.KEYCODE_FORWARD_DEL, false, R.string.move_to_trash),
    /** Handled by the row that has the focus: it's here for Android's list of shortcuts. */
    Select(KeyEvent.KEYCODE_SPACE, false, R.string.key_select);

    companion object {
        fun of(event: KeyEvent): Shortcut? = entries.firstOrNull { it != Select && it.key == event.keyCode && it.withCtrl == event.isCtrlPressed && !event.isAltPressed }
    }
}

/** Gives each shortcut to the page in front. Keys come here only when nothing on it took them, such as a field being typed in. */
@Stable
class Shortcuts {
    private val pages = mutableListOf<(Shortcut) -> Boolean>()

    fun press(event: KeyEvent): Boolean {
        val shortcut = Shortcut.of(event) ?: return false
        return pages.asReversed().any { it(shortcut) }
    }

    fun add(page: (Shortcut) -> Boolean) { pages += page }

    fun remove(page: (Shortcut) -> Boolean) { pages -= page }
}

val LocalShortcuts = staticCompositionLocalOf { Shortcuts() }

/** [act] says whether it did something with the shortcut. Only while the page is in front. */
@Composable
fun OnShortcut(act: (Shortcut) -> Boolean) {
    val shortcuts = LocalShortcuts.current
    val now by rememberUpdatedState(act)
    val half = LocalHalf.current
    LifecycleResumeEffect(shortcuts, half) {
        // Of two folders side by side, the one in use.
        val page: (Shortcut) -> Boolean = { half?.isActive != false && now(it) }
        shortcuts.add(page)
        onPauseOrDispose { shortcuts.remove(page) }
    }
}
