package io.github.matguitarist.kamiro.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.work.FileWork
import kotlinx.coroutines.delay

/** What the work has to show over any screen: the paste bar, the progress, Undo, and its questions. [folder] is the one on screen, or the left one of [sides]. */
@Composable
fun WorkOverlay(work: FileWork, folder: String?, pasteBar: Boolean, sides: Sides? = null) {
    val bars = LocalBars.current
    val density = LocalDensity.current
    val waiting by work.waiting.collectAsStateWithLifecycle()
    val running by work.running.collectAsStateWithLifecycle()
    val question by work.question.collectAsStateWithLifecycle()
    val locked by work.locked.collectAsStateWithLifecycle()
    val problem by work.problem.collectAsStateWithLifecycle()
    val interrupted by work.interrupted.collectAsStateWithLifecycle()
    var listing by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().navigationBarsPadding(), Alignment.BottomCenter) {
        Column(Modifier.widthIn(max = 640.dp)) {
            News(work)
            Column(
                Modifier.onSizeChanged { bars.room = with(density) { it.height.toDp() } }
                    .padding(bottom = if (bars.taken) BAR_ROOM else 0.dp),
            ) {
                running?.let { TransferCard(it, work::stop) }
                if (waiting.isNotEmpty() && pasteBar && !bars.taken) {
                    val pastes = if (sides?.isSplit == true) listOfNotNull(
                        sides.folders[Side.Left]?.let { PasteChoice(R.string.paste_left, "paste-left") { work.paste(it) } },
                        sides.folders[Side.Right]?.let { PasteChoice(R.string.paste_right, "paste-right") { work.paste(it) } },
                    ) else listOfNotNull(folder?.let { PasteChoice(R.string.paste, "paste") { work.paste(it) } })
                    PasteBar(waiting, running != null, pastes, { listing = true }, work::emptyWaiting)
                }
            }
        }
    }

    if (listing) WaitingSheet(waiting, work::stopWaiting) { listing = false }
    question?.let { ConflictSheet(it) }
    locked?.let { PasswordDialog(it) }
    problem?.let { ProblemDialog(it, work::closeProblem) }
    interrupted?.let { InterruptedDialog(it, work::closeInterrupted) }
    AskForNotifications(running != null && question == null)
}

/** "3 items moved", with Undo. */
@Composable
private fun News(work: FileWork) {
    val news by work.news.collectAsStateWithLifecycle()
    val host = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val undo = stringResource(R.string.undo)
    LaunchedEffect(news) {
        val done = news ?: return@LaunchedEffect
        val answer = host.showSnackbar(
            saidText(resources, done), undo.takeIf { done.changes.isNotEmpty() },
            duration = if (done.changes.isEmpty()) SnackbarDuration.Short else SnackbarDuration.Long,
        )
        if (answer == SnackbarResult.ActionPerformed) work.undo(done)
        work.said(done)
    }
    SnackbarHost(host)
}

/** Asked once, when a transfer lasts: that's when the notification is of use. */
@Composable
private fun AskForNotifications(busy: Boolean) {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(busy) {
        if (!busy || asked) return@LaunchedEffect
        delay(3_000)
        asked = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
