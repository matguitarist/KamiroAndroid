package io.github.matguitarist.kamiro.ui

import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.androidlib.shell.AppLock
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R

/** Hidden files, the order, the trash, and the lock. */
@Composable
fun FileSettings() {
    val context = LocalContext.current
    val app = context.applicationContext as KamiroApp
    val settings = app.settings
    val views by settings.folderViews.collectAsStateWithLifecycle()
    val days by settings.trashDays.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }
    Column {
        Box(Modifier.padding(horizontal = 16.dp)) { SectionTitle(stringResource(R.string.files_section)) }
        SettingSwitch(R.string.show_hidden, null, views.showHidden, "show-hidden") { on -> settings.changeViews { it.copy(showHidden = on) } }
        SettingSwitch(R.string.folders_on_top, R.string.folders_on_top_hint, views.default.foldersOnTop, "folders-on-top") { on ->
            settings.changeViews { it.copy(default = it.default.copy(foldersOnTop = on)) }
        }
        Box {
            SettingRow(stringResource(R.string.trash_after), pluralStringResource(R.plurals.days, days, days), Modifier.clickable { choosing = true }.testTag("trash-days"))
            DropdownMenu(choosing, { choosing = false }, Modifier.tagged(), offset = DpOffset(16.dp, 0.dp)) {
                TRASH_DAYS.forEach { choice ->
                    DropdownMenuItem(
                        { Text(pluralStringResource(R.plurals.days, choice, choice)) }, { choosing = false; settings.setTrashDays(choice) },
                        Modifier.testTag("days-$choice"), trailingIcon = if (choice == days) ({ Icon(Icons.Outlined.Check, null) }) else null,
                    )
                }
            }
        }
        LockSetting()
    }
}

@Composable
private fun LockSetting() {
    val activity = LocalActivity.current ?: return
    val app = activity.applicationContext as KamiroApp
    val isOn by app.settings.appLock.collectAsStateWithLifecycle()
    var can by remember { mutableStateOf(AppLock.canAuthenticate(activity)) }
    LifecycleResumeEffect(Unit) {
        can = AppLock.canAuthenticate(activity)
        onPauseOrDispose { }
    }
    val title = stringResource(R.string.lock_confirm)
    Box(Modifier.padding(horizontal = 16.dp)) { SectionTitle(stringResource(R.string.privacy)) }
    SettingSwitch(R.string.app_lock, if (can || isOn) R.string.app_lock_hint else R.string.app_lock_none, isOn, "app-lock", enabled = can || isOn) { on ->
        // Whoever turns it on can open it, and whoever turns it off is the owner. Without a lock on the phone, nothing can be asked.
        if (can) AppLock.authenticate(activity, title) { app.settings.setAppLock(on) } else app.settings.setAppLock(on)
    }
}

private val TRASH_DAYS = listOf(7, 30, 90)

@Composable
private fun SettingSwitch(@StringRes text: Int, @StringRes hint: Int?, on: Boolean, tag: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    SettingRow(
        stringResource(text), hint?.let { stringResource(it) }, Modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).testTag(tag), enabled,
    ) { Switch(on, null, enabled = enabled) }
}

@Composable
private fun SettingRow(text: String, hint: String?, modifier: Modifier, enabled: Boolean = true, end: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(text, Modifier.alpha(if (enabled) 1f else 0.5f), style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        end()
    }
}
