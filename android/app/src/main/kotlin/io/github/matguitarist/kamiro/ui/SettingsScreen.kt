package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.androidlib.shell.AppLanguage
import io.github.matguitarist.androidlib.shell.LanguagePickerRows
import io.github.matguitarist.kamiro.BuildConfig
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.UpdateProblem

/** A newer Kamiro: asks now, or by itself. */
@Composable
private fun UpdateSettings() {
    val app = LocalContext.current.applicationContext as KamiroApp
    val updates by app.updates.now.collectAsStateWithLifecycle()
    val isAutomatic by app.settings.autoUpdates.collectAsStateWithLifecycle()
    var showing by rememberSaveable { mutableStateOf(false) }
    val found = updates.found
    val says = when {
        updates.isAsking -> stringResource(R.string.update_asking)
        updates.problem == UpdateProblem.CantAsk -> stringResource(R.string.update_cant_ask)
        found != null -> stringResource(R.string.update_available, found.version)
        updates.isLatest -> stringResource(R.string.update_none)
        else -> null
    }
    SettingRow(
        stringResource(R.string.update_ask), says,
        Modifier.clickable { if (found != null) showing = true else app.updates.ask() }.semantics { liveRegion = LiveRegionMode.Polite }.testTag("update-ask"),
    )
    SettingSwitch(R.string.update_auto, R.string.update_auto_hint, isAutomatic, "update-auto", onChange = app.settings::setAutoUpdates)
    if (showing) UpdateSheet(app.updates) { showing = false }
}

/** How Kamiro looks, what it does with files, its lock, its language, and its log. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenLog: () -> Unit) {
    val context = LocalContext.current
    val settings = (context.applicationContext as KamiroApp).settings
    val look by settings.appearance.collectAsStateWithLifecycle()
    var language by remember { mutableStateOf(AppLanguage.current(context)) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { insets ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(insets)) {
            AppearanceSettings(look, settings::setAppearance)
            FileSettings()
            Column(Modifier.padding(horizontal = 16.dp)) { SectionTitle(stringResource(R.string.language)) }
            LanguagePickerRows(language, {
                language = it
                AppLanguage.apply(context, it)
            })
            Column(Modifier.padding(horizontal = 16.dp)) { SectionTitle(stringResource(R.string.about)) }
            UpdateSettings()
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpenLog).testTag("log")
                    .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Text(stringResource(R.string.log), style = MaterialTheme.typography.bodyLarge) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(stringResource(R.string.version), style = MaterialTheme.typography.bodyLarge)
                Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
