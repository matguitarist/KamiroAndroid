package io.github.matguitarist.kamiro

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.files.Incoming
import io.github.matguitarist.kamiro.files.Naming
import io.github.matguitarist.kamiro.ui.AccessGate
import io.github.matguitarist.kamiro.ui.LockGate
import io.github.matguitarist.kamiro.ui.SaveScreen
import io.github.matguitarist.kamiro.ui.theme.KamiroTheme
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** "Share › Kamiro": saves files from other apps in a folder. */
class SaveActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shared = shared()
        if (shared.isEmpty()) {
            Toast.makeText(this, R.string.save_nothing, Toast.LENGTH_LONG).show()
            return finish()
        }
        setContent {
            val look by (application as KamiroApp).settings.appearance.collectAsStateWithLifecycle()
            // The other app is asked for the names: it may take a moment.
            val items by produceState<List<Incoming>?>(null) { value = withContext(Dispatchers.IO) { shared.map(::incoming) } }
            KamiroTheme(look.accent) {
                LockGate { AccessGate { items?.let { SaveScreen(it, ::finish) } } }
            }
        }
    }

    /** Only what another app really lends: a plain path could point at Kamiro's own files. */
    private fun shared(): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
        else -> emptyList()
    }.filter { it.scheme == ContentResolver.SCHEME_CONTENT }

    private fun incoming(uri: Uri): Incoming {
        var name: String? = null
        var size: Long? = null
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { row ->
                if (row.moveToFirst()) {
                    name = row.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(row::getString)
                    size = row.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !row.isNull(it) }?.let(row::getLong)
                }
            }
        } catch (_: RuntimeException) {
            // Some apps lend a file and can't say its name.
        }
        val known = Naming.safe(name ?: uri.lastPathSegment.orEmpty())
        val end = if (Naming.split(known, false).second.isEmpty()) MimeTypeMap.getSingleton().getExtensionFromMimeType(contentResolver.getType(uri)) else null
        return Incoming(if (end == null) known else "$known.$end", size) {
            try {
                contentResolver.openInputStream(uri) ?: throw FileNotFoundException(known)
            } catch (error: RuntimeException) {
                throw IOException("Permission denied by the other app", error)
            }
        }
    }
}
