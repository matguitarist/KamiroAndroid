package io.github.matguitarist.kamiro

import android.app.UiModeManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.model.Accent
import io.github.matguitarist.kamiro.ui.KamiroRoot
import io.github.matguitarist.kamiro.ui.LocalShortcuts
import io.github.matguitarist.kamiro.ui.LockGate
import io.github.matguitarist.kamiro.ui.Shortcut
import io.github.matguitarist.kamiro.ui.Shortcuts
import io.github.matguitarist.kamiro.ui.Snapshot
import io.github.matguitarist.kamiro.ui.theme.KamiroTheme

class MainActivity : ComponentActivity() {
    private val shortcuts = Shortcuts()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val snapshot = if (BuildConfig.DEBUG) snapshot() else null
        val settings = (application as KamiroApp).settings
        setContent {
            val look by settings.appearance.collectAsStateWithLifecycle()
            KamiroTheme(look.accent) {
                CompositionLocalProvider(LocalShortcuts provides shortcuts) { LockGate(show = snapshot?.page == "locked") { KamiroRoot(snapshot) } }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = shortcuts.press(event) || super.onKeyDown(keyCode, event)

    /** Android's own list, shown when the Search key and / are pressed. */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data += KeyboardShortcutGroup(
            getString(R.string.keys_files), Shortcut.entries.map { KeyboardShortcutInfo(getString(it.label), it.key, if (it.withCtrl) KeyEvent.META_CTRL_ON else 0) },
        )
    }

    /** What tools/snap-android.sh asks for. Debug and test copies only. */
    private fun snapshot(): Snapshot? {
        intent.getStringExtra("night")?.let { night ->
            getSystemService(UiModeManager::class.java)
                .setApplicationNightMode(if (night == "yes") UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
        }
        intent.getStringExtra("accent")?.let { name ->
            val settings = (application as KamiroApp).settings
            settings.setAppearance(settings.appearance.value.copy(accent = Accent.valueOf(name)))
        }
        intent.getStringExtra("updates")?.let { (application as KamiroApp).updates.useFeed(it) }
        intent.getStringExtra("trash")?.let { (application as KamiroApp).work.useTrash(it) }
        val page = intent.getStringExtra("page") ?: return null
        return Snapshot(page, intent.getStringExtra("path"), intent.getStringExtra("other"))
    }
}
