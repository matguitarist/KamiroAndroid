package io.github.matguitarist.kamiro

import android.app.UiModeManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.matguitarist.kamiro.ui.KamiroRoot
import io.github.matguitarist.kamiro.ui.Snapshot
import io.github.matguitarist.kamiro.ui.theme.KamiroTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val snapshot = if (BuildConfig.DEBUG) snapshot() else null
        setContent { KamiroTheme { KamiroRoot(snapshot) } }
    }

    /** What tools/snap-android.sh asks for. Debug and test copies only. */
    private fun snapshot(): Snapshot? {
        intent.getStringExtra("night")?.let { night ->
            getSystemService(UiModeManager::class.java)
                .setApplicationNightMode(if (night == "yes") UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
        }
        val page = intent.getStringExtra("page") ?: return null
        return Snapshot(page, intent.getStringExtra("path"))
    }
}
