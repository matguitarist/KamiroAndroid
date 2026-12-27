package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.files.NameCheck
import io.github.matguitarist.kamiro.files.NameProblem
import io.github.matguitarist.kamiro.files.Naming
import io.github.matguitarist.kamiro.files.Reason
import kotlinx.coroutines.launch

/** What a name is asked for: a new item in [folder], or a new name for the item at [current]. */
data class NameRequest(val title: String, val confirm: String, val name: String, val isFolder: Boolean, val current: String? = null)

/**
 * Asks for a name, with the name selected and its extension left alone. [check] runs as the person types; [onName] does
 * it, and says why when it couldn't.
 */
@Composable
fun NameDialog(asked: NameRequest, check: suspend (String) -> NameProblem?, onName: suspend (String) -> Reason?, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val stem = Naming.split(asked.name, asked.isFolder).first
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(asked.name, TextRange(0, stem.length))) }
    var problem by remember { mutableStateOf<NameProblem?>(null) }
    var refused by remember { mutableStateOf<Reason?>(null) }
    var change by remember { mutableStateOf<Pair<String, String>?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun apply(name: String) {
        if (busy) return
        busy = true
        scope.launch {
            // Again just before: the folder may have changed since the last letter.
            problem = check(name)
            if (problem == null) {
                refused = onName(name)
                if (refused == null) onClose()
            }
            change = null
            busy = false
        }
    }

    fun confirm() {
        if (text.text.trim() == asked.current?.substringAfterLast('/')) return onClose()
        val swap = if (asked.current == null || text.text.isBlank()) null else NameCheck.extensionChange(asked.name, text.text, asked.isFolder)
        if (swap == null) apply(text.text) else change = swap
    }

    LaunchedEffect(text.text) {
        refused = null
        problem = check(text.text)
    }

    change?.let { (old, new) ->
        val none = stringResource(R.string.extension_none)
        fun shown(ext: String) = if (ext.isEmpty()) none else ".$ext"
        AlertDialog(
            onDismissRequest = { change = null },
            modifier = Modifier.tagged(),
            title = { Text(stringResource(R.string.extension_title, shown(old), shown(new))) },
            text = { Text(stringResource(R.string.extension_hint)) },
            confirmButton = { TextButton({ apply(text.text) }, Modifier.testTag("use-extension")) { Text(stringResource(R.string.extension_use)) } },
            dismissButton = {
                TextButton({
                    val kept = Naming.split(text.text.trim(), false).first
                    apply(if (old.isEmpty()) kept else "$kept.$old")
                }, Modifier.testTag("keep-extension")) { Text(stringResource(R.string.extension_keep, shown(old))) }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.tagged(),
        title = { Text(asked.title) },
        text = {
            // The reasons are written to follow a name; here they stand alone.
            val why = problem?.let { stringResource(it.label) }
                ?: refused?.let { stringResource(it.label).replaceFirstChar(Char::uppercase) + "." }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.focusRequester(focus).testTag("name"),
                label = { Text(stringResource(R.string.name)) },
                isError = why != null,
                supportingText = if (why == null) null else ({ Text(why) }),
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    // A file's own name is typed as it is.
                    capitalization = if (asked.current == null) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
                    autoCorrectEnabled = false, imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (problem == null) confirm() }),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(::confirm, Modifier.testTag("confirm-name"), enabled = problem == null && !busy) { Text(asked.confirm) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
