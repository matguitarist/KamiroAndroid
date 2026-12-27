package io.github.matguitarist.kamiro.data

import android.app.UiModeManager
import android.content.Context
import androidx.core.content.edit
import io.github.matguitarist.kamiro.model.Accent
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.Look
import io.github.matguitarist.kamiro.model.SortBy
import io.github.matguitarist.kamiro.model.ThemeChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the person chose, kept in the app's preferences. */
class Settings(context: Context) {
    private val app = context.applicationContext
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val shown = MutableStateFlow(
        FolderView(
            sortBy = SortBy.entries.firstOrNull { it.name == store.getString(SORT, null) } ?: SortBy.Name,
            reversed = store.getBoolean(REVERSED, false),
            foldersOnTop = store.getBoolean(FOLDERS_ON_TOP, true),
            showHidden = store.getBoolean(SHOW_HIDDEN, false),
        ),
    )
    val folderView: StateFlow<FolderView> = shown

    fun setFolderView(view: FolderView) {
        shown.value = view
        store.edit {
            putString(SORT, view.sortBy.name)
            putBoolean(REVERSED, view.reversed)
            putBoolean(FOLDERS_ON_TOP, view.foldersOnTop)
            putBoolean(SHOW_HIDDEN, view.showHidden)
        }
    }

    private val look = MutableStateFlow(
        Look(
            theme = ThemeChoice.entries.firstOrNull { it.name == store.getString(THEME, null) } ?: ThemeChoice.System,
            accent = Accent.entries.firstOrNull { it.name == store.getString(ACCENT, null) } ?: Accent.Wallpaper,
        ),
    )
    val appearance: StateFlow<Look> = look

    fun setAppearance(new: Look) {
        val old = look.value
        look.value = new
        store.edit {
            putString(THEME, new.theme.name)
            putString(ACCENT, new.accent.name)
        }
        // Android keeps it, so the first frame at the next start is already right.
        if (new.theme != old.theme) {
            app.getSystemService(UiModeManager::class.java).setApplicationNightMode(
                when (new.theme) {
                    ThemeChoice.System -> UiModeManager.MODE_NIGHT_AUTO
                    ThemeChoice.Light -> UiModeManager.MODE_NIGHT_NO
                    ThemeChoice.Dark -> UiModeManager.MODE_NIGHT_YES
                },
            )
        }
    }

    private companion object {
        const val THEME = "theme"
        const val ACCENT = "accent"
        const val SORT = "sort"
        const val REVERSED = "sort_reversed"
        const val FOLDERS_ON_TOP = "folders_on_top"
        const val SHOW_HIDDEN = "show_hidden"
    }
}
