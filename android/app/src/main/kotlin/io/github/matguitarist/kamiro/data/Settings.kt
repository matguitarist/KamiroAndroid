package io.github.matguitarist.kamiro.data

import android.app.UiModeManager
import android.content.Context
import androidx.core.content.edit
import io.github.matguitarist.kamiro.model.Accent
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.FolderViews
import io.github.matguitarist.kamiro.model.Look
import io.github.matguitarist.kamiro.model.SortBy
import io.github.matguitarist.kamiro.model.ThemeChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the person chose, kept in the app's preferences. */
class Settings(context: Context) {
    private val app = context.applicationContext
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** One entry for each folder that has a view of its own, by its path. */
    private val ownViews = context.getSharedPreferences("views", Context.MODE_PRIVATE)

    private val shown = MutableStateFlow(
        FolderViews(
            home = Storage.home,
            own = ownViews.all.mapNotNull { (path, saved) -> FolderView.of(saved.toString())?.let { path to it } }.toMap(),
            default = store.getString(DEFAULT_VIEW, null)?.let(FolderView::of) ?: FolderView(
                // As 0.3 kept it, when every folder had the same.
                sortBy = SortBy.entries.firstOrNull { it.name == store.getString("sort", null) } ?: SortBy.Name,
                reversed = store.getBoolean("sort_reversed", false),
                foldersOnTop = store.getBoolean("folders_on_top", true),
            ),
            showHidden = store.getBoolean(SHOW_HIDDEN, false),
        ),
    )
    val folderViews: StateFlow<FolderViews> = shown

    @Synchronized
    fun changeViews(change: (FolderViews) -> FolderViews) {
        val old = shown.value
        val new = change(old)
        if (new == old) return
        shown.value = new
        ownViews.edit {
            (old.own.keys - new.own.keys).forEach(::remove)
            new.own.forEach { (path, view) -> if (old.own[path] != view) putString(path, view.saved()) }
        }
        store.edit {
            putString(DEFAULT_VIEW, new.default.saved())
            putBoolean(SHOW_HIDDEN, new.showHidden)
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
        look.value = new
        store.edit {
            putString(THEME, new.theme.name)
            putString(ACCENT, new.accent.name)
        }
        // Android keeps it, so the first frame at the next start is already right. Told every time: the two can differ.
        app.getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (new.theme) {
                ThemeChoice.System -> UiModeManager.MODE_NIGHT_AUTO
                ThemeChoice.Light -> UiModeManager.MODE_NIGHT_NO
                ThemeChoice.Dark -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    private companion object {
        const val THEME = "theme"
        const val ACCENT = "accent"
        const val DEFAULT_VIEW = "default_view"
        const val SHOW_HIDDEN = "show_hidden"
    }
}
