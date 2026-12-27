package io.github.matguitarist.kamiro

import android.app.UiModeManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.model.Accent
import io.github.matguitarist.kamiro.ui.KamiroRoot
import io.github.matguitarist.kamiro.ui.Snapshot
import io.github.matguitarist.kamiro.ui.theme.KamiroTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val snapshot = if (BuildConfig.DEBUG) snapshot() else null
        val settings = (application as KamiroApp).settings
        setContent {
            val look by settings.appearance.collectAsStateWithLifecycle()
            KamiroTheme(look.accent) { KamiroRoot(snapshot) }
        }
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
        intent.getStringExtra("trash")?.let { (application as KamiroApp).work.useTrash(it) }
        val page = intent.getStringExtra("page") ?: return null
        return Snapshot(page, intent.getStringExtra("path"))
    }
}
