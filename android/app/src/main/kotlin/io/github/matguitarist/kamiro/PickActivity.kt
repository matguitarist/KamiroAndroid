package io.github.matguitarist.kamiro

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.system.OpenFile
import io.github.matguitarist.kamiro.ui.KamiroRoot
import io.github.matguitarist.kamiro.ui.LockGate
import io.github.matguitarist.kamiro.ui.Picking
import io.github.matguitarist.kamiro.ui.theme.KamiroTheme

/** An app asks for a file: it's chosen in Kamiro, and lent to that app only. */
class PickActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()?.filterNotNull()?.ifEmpty { null } ?: listOf(intent.type ?: "*/*")
        setContent {
            val look by (application as KamiroApp).settings.appearance.collectAsStateWithLifecycle()
            val picking = remember {
                Picking(types, intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)) { items ->
                    setResult(RESULT_OK, OpenFile.lending(this, items))
                    finish()
                }
            }
            KamiroTheme(look.accent) { LockGate { KamiroRoot(null, picking, onClose = ::finish) } }
        }
    }
}
