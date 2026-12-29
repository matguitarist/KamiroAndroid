package io.github.matguitarist.kamiro.data

import android.app.UiModeManager
import android.content.Context
import androidx.core.content.edit
import io.github.matguitarist.kamiro.files.Trash
import io.github.matguitarist.kamiro.model.Accent
import io.github.matguitarist.kamiro.model.Destinations
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.FolderViews
import io.github.matguitarist.kamiro.model.Look
import io.github.matguitarist.kamiro.model.SortBy
import io.github.matguitarist.kamiro.model.ThemeChoice
import io.github.matguitarist.kamiro.model.followed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONException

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

    /** Days an item stays in the trash. */
    private val trash = MutableStateFlow(store.getInt(TRASH_DAYS, Trash.DAYS))
    val trashDays: StateFlow<Int> = trash

    fun setTrashDays(days: Int) {
        trash.value = days
        store.edit { putInt(TRASH_DAYS, days) }
    }

    /** Looks for a newer Kamiro by itself. */
    private val updating = MutableStateFlow(store.getBoolean(AUTO_UPDATES, true))
    val autoUpdates: StateFlow<Boolean> = updating

    fun setAutoUpdates(isOn: Boolean) {
        updating.value = isOn
        store.edit { putBoolean(AUTO_UPDATES, isOn) }
    }

    /** When to look again. */
    var updateNext: Long
        get() = store.getLong(UPDATE_NEXT, 0)
        set(time) = store.edit { putLong(UPDATE_NEXT, time) }

    /** The newer version that was found, so Home still says it the next time. */
    var updateFound: String?
        get() = store.getString(UPDATE_FOUND, null)
        set(update) = store.edit { putString(UPDATE_FOUND, update) }

    /** The version Home doesn't mention anymore. */
    private val later = MutableStateFlow(store.getString(UPDATE_LATER, null))
    val laterUpdate: StateFlow<String?> = later

    fun setLaterUpdate(version: String?) {
        later.value = version
        store.edit { putString(UPDATE_LATER, version) }
    }

    /** Kamiro asks who's there before it shows anything. */
    private val lock = MutableStateFlow(store.getBoolean(APP_LOCK, false))
    val appLock: StateFlow<Boolean> = lock

    fun setAppLock(isOn: Boolean) {
        lock.value = isOn
        store.edit { putBoolean(APP_LOCK, isOn) }
    }

    /** The folders on Home, by their paths. Until someone changes them, those a phone comes with. */
    private val pinned = MutableStateFlow(paths(PINS) ?: Storage.pins().map { it.path })
    val pins: StateFlow<List<String>> = pinned

    /** The folders things were last sent to, the latest first. */
    private val sent = MutableStateFlow(paths(DESTINATIONS).orEmpty())
    val destinations: StateFlow<List<String>> = sent

    fun changePins(change: (List<String>) -> List<String>) = changePaths(pinned, PINS, change)

    fun sentTo(folder: String) = changePaths(sent, DESTINATIONS) { Destinations.adding(it, folder) }

    /** An item Kamiro moved or renamed: a folder keeps its view, its pin and its place among the last ones. */
    fun moved(from: String, to: String) {
        changeViews { it.moved(from, to) }
        changePins { followed(it, from, to) }
        changePaths(sent, DESTINATIONS) { followed(it, from, to) }
    }

    @Synchronized
    private fun changePaths(state: MutableStateFlow<List<String>>, key: String, change: (List<String>) -> List<String>) {
        val new = change(state.value)
        if (new == state.value) return
        state.value = new
        store.edit { putString(key, JSONArray(new).toString()) }
    }

    private fun paths(key: String): List<String>? = try {
        store.getString(key, null)?.let(::JSONArray)?.let { saved -> (0 until saved.length()).map(saved::getString) }
    } catch (_: JSONException) {
        null
    }

    private companion object {
        const val TRASH_DAYS = "trash_days"
        const val APP_LOCK = "app_lock"
        const val AUTO_UPDATES = "auto_updates"
        const val UPDATE_NEXT = "update_next"
        const val UPDATE_FOUND = "update_found"
        const val UPDATE_LATER = "update_later"
        const val PINS = "pins"
        const val DESTINATIONS = "destinations"
        const val THEME = "theme"
        const val ACCENT = "accent"
        const val DEFAULT_VIEW = "default_view"
        const val SHOW_HIDDEN = "show_hidden"
    }
}
