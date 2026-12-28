package io.github.matguitarist.kamiro.ui

import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.files.Load
import io.github.matguitarist.kamiro.files.Way
import io.github.matguitarist.kamiro.work.Running
import kotlinx.coroutines.delay

/** What the bars at the bottom of the app share with the screens. */
class BottomBars {
    /** A screen shows a bar of its own, so the paste bar waits. */
    val taken: Boolean get() = takers > 0
    /** Counted: a page that leaves goes after the next one has come. */
    private var takers by mutableIntStateOf(0)

    /** While it's shown, a page has a bar of its own at the bottom. */
    @Composable
    fun Take() = DisposableEffect(this) {
        takers++
        onDispose { takers-- }
    }

    /** The room the app's bars take: lists scroll past it. */
    var room by mutableStateOf(0.dp)
}

val LocalBars = compositionLocalOf { BottomBars() }

/** Room for a floating bar and its margins. */
val BAR_ROOM: Dp = 96.dp

/** A bar that floats over the list. */
@Composable
fun FloatingBar(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 6.dp,
        content = content,
    )
}

/** An icon with its word. [spoken] says more when the word is short. */
@Composable
fun BarButton(
    icon: ImageVector, label: String, tag: String, modifier: Modifier = Modifier, spoken: String = label, enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit,
) {
    val tint = color.copy(alpha = if (enabled) 1f else 0.38f)
    Surface(
        onClick, modifier.testTag(tag).semantics { contentDescription = spoken }, enabled,
        shape = MaterialTheme.shapes.large, color = Color.Transparent,
    ) {
        Column(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 2.dp, vertical = 8.dp).clearAndSetSemantics { },
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Icon(icon, null, tint = tint)
            Spacer(Modifier.size(4.dp))
            val style = MaterialTheme.typography.labelMedium
            // One long word, in large type, gets smaller rather than cut off.
            Text(
                label, color = tint, style = style, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
            )
        }
    }
}

/** A place to paste in. */
class PasteChoice(@param:StringRes val text: Int, val tag: String, val act: () -> Unit)

/** What was cut or copied, following from folder to folder. [pastes] are the folders on screen; none where nothing can be pasted. */
@Composable
fun PasteBar(waiting: List<Load>, busy: Boolean, pastes: List<PasteChoice>, onList: () -> Unit, onEmpty: () -> Unit) {
    FloatingBar(Modifier.testTag("paste-bar")) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp).heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onEmpty, Modifier.testTag("empty-waiting")) { Icon(Icons.Outlined.Close, stringResource(R.string.empty_waiting)) }
            Column(Modifier.weight(1f).clickable(onClick = onList).testTag("waiting").heightIn(min = 48.dp).padding(horizontal = 4.dp), Arrangement.Center) {
                val count = waiting.size
                val text = when {
                    waiting.all { it.way == Way.Move } -> R.plurals.waiting_cut
                    waiting.all { it.way == Way.Copy } -> R.plurals.waiting_copy
                    else -> R.plurals.waiting
                }
                Text(pluralStringResource(text, count, count), style = MaterialTheme.typography.titleSmall)
                if (pastes.isEmpty()) {
                    Text(
                        stringResource(R.string.paste_elsewhere), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            pastes.forEach { choice ->
                Spacer(Modifier.width(8.dp))
                Button(choice.act, Modifier.testTag(choice.tag), enabled = !busy) {
                    // With two, their words say more than the same icon twice.
                    if (pastes.size == 1) {
                        Icon(Icons.Outlined.ContentPaste, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(choice.text), maxLines = 1)
                }
            }
        }
    }
}

/** How far a transfer is. It only shows past half a second: most are over before that. */
@Composable
fun TransferCard(running: Running, onStop: () -> Unit) {
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(running.since) {
        while (true) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    if (now - running.since < 500) return
    FloatingBar(Modifier.testTag("transfer")) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    runningTitle(LocalResources.current, running), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.size(8.dp))
                val part = running.progress.part
                if (part == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ part }, Modifier.fillMaxWidth())
                Spacer(Modifier.size(8.dp))
                Text(
                    runningDetail(LocalContext.current, running, now - running.since), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onStop, Modifier.testTag("stop")) { Text(stringResource(R.string.stop)) }
        }
    }
}
