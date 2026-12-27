package io.github.matguitarist.kamiro.ui

import android.content.ClipDescription
import android.webkit.MimeTypeMap
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.system.OpenFile

/** Another app waits for a file: Kamiro lends its pages to find it. */
@Stable
class Picking(private val types: List<String>, val several: Boolean, val onPick: (List<FileItem>) -> Unit) {
    /** Whether it's what the other app asked for. A folder always is: the file may be in it. */
    fun fits(item: FileItem): Boolean {
        if (item.isFolder) return true
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.extension) ?: OpenFile.UNKNOWN
        return types.any { ClipDescription.compareMimeTypes(type, it) }
    }

    /** What's shown faded. */
    fun unfit(items: List<FileItem>): Set<String> = items.filterNot(::fits).mapTo(HashSet()) { it.path }
}

/** Null when Kamiro is used for itself. */
val LocalPicking = staticCompositionLocalOf<Picking?> { null }

/** In place of the selection's bar. */
@Composable
fun PickBar(picking: Picking, chosen: List<FileItem>, modifier: Modifier) {
    val files = chosen.filter { !it.isFolder && picking.fits(it) }
    FloatingBar(modifier) {
        Button({ picking.onPick(files) }, Modifier.fillMaxWidth().padding(8.dp).heightIn(min = 48.dp).testTag("pick"), enabled = files.isNotEmpty()) {
            Text(pluralStringResource(R.plurals.choose_count, files.size, files.size))
        }
    }
}
