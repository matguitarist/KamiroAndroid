package io.github.matguitarist.kamiro.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import io.github.matguitarist.androidlib.markdown.MarkdownBody
import io.github.matguitarist.kamiro.BuildConfig
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.UpdateProblem
import io.github.matguitarist.kamiro.data.Updates
import io.github.matguitarist.kamiro.model.UpdateRule
import io.github.matguitarist.kamiro.system.OpenFile

/** On Home, when there's a newer Kamiro. */
@Composable
fun UpdateCard(version: String, onOpen: () -> Unit, onLater: () -> Unit) {
    Surface(onOpen, Modifier.fillMaxWidth().padding(top = 16.dp).testTag("update"), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.SystemUpdate, null)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.update_available, version), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.update_see), style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onLater, Modifier.testTag("update-later")) { Icon(Icons.Outlined.Close, stringResource(R.string.not_now)) }
        }
    }
}

/** What's new, and the button that gets it. Closing the sheet stops the download. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet(updates: Updates, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val now by updates.now.collectAsStateWithLifecycle()
    val update = now.found ?: return
    LaunchedEffect(now.ready) {
        val apk = now.ready ?: return@LaunchedEffect
        // Android opens nothing for an app that's out of sight.
        owner.lifecycle.withResumed {
            updates.handedOver()
            OpenFile.install(context, apk)
        }
    }
    ModalBottomSheet({ updates.stop(); onClose() }, Modifier.tagged(), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Column {
                Text("Kamiro ${update.version}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.update_from, BuildConfig.VERSION_NAME, sizeText(update.size)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val french = LocalConfiguration.current.locales[0].language == "fr"
            MarkdownBody(UpdateRule.notes(update.notes, french), Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).testTag("update-notes"))
            now.problem?.let {
                Text(
                    stringResource(it.label), Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("update-problem"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                )
            }
            val progress = now.progress
            if (progress == null) {
                val isAllowed = context.packageManager.canRequestPackageInstalls()
                Text(stringResource(if (isAllowed) R.string.update_hint else R.string.update_hint_first), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(updates::download, Modifier.fillMaxWidth().testTag("update-get")) { Text(stringResource(R.string.update_get)) }
            } else {
                LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.update_downloading), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(updates::stop, Modifier.testTag("update-stop")) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
}

val UpdateProblem.label: Int
    @StringRes get() = when (this) {
        UpdateProblem.CantAsk -> R.string.update_cant_ask
        UpdateProblem.CantDownload -> R.string.update_cant_download
        UpdateProblem.NoRoom -> R.string.update_no_room
        UpdateProblem.NotOurs -> R.string.update_not_ours
    }
