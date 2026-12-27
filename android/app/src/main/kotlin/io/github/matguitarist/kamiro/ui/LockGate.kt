package io.github.matguitarist.kamiro.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.androidlib.shell.AppLock
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R

/** What Kamiro shows, or, while it's locked, only the way to open it. The page and its place are kept meanwhile. */
@Composable
fun LockGate(show: Boolean = false, content: @Composable () -> Unit) {
    if (show) return LockPage { }
    val app = LocalContext.current.applicationContext as KamiroApp
    val isOn by app.settings.appLock.collectAsStateWithLifecycle()
    val isLocked by app.isLocked.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    // Blank among the recent apps; screenshots still work.
    LaunchedEffect(isOn, activity) { activity?.setRecentsScreenshotEnabled(!isOn) }
    val kept = rememberSaveableStateHolder()
    if (isLocked) LockScreen(app::unlock) else kept.SaveableStateProvider("app") { content() }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    val activity = LocalActivity.current ?: return
    val title = stringResource(R.string.unlock_title)
    fun ask() {
        // The phone's own lock was turned off since: there's nothing left to ask.
        if (!AppLock.canAuthenticate(activity)) onUnlock() else AppLock.authenticate(activity, title, onSuccess = onUnlock)
    }
    LifecycleResumeEffect(Unit) {
        if (!AppLock.isOwnPrompt()) ask()
        onPauseOrDispose { }
    }
    LockPage(::ask)
}

@Composable
private fun LockPage(onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize().tagged(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(R.string.locked_app), Modifier.padding(vertical = 16.dp).testTag("locked").semantics { heading() },
                style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            )
            Button(onUnlock, Modifier.testTag("unlock-app")) { Text(stringResource(R.string.unlock)) }
        }
    }
}
