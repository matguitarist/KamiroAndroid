package io.github.matguitarist.kamiro.ui

import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.files.NameProblem
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.work.FileWork
import io.github.matguitarist.kamiro.work.Locked

/** Items on their way to a zip, in [folder]. */
class Compressing(val items: List<FileItem>, val folder: String, val name: String)

/** The zip's name, and a password for those who want one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompressSheet(asked: Compressing, work: FileWork, onDone: () -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(asked.name, TextRange(0, asked.name.length - EXTENSION.length)))
    }
    var password by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<NameProblem?>(null) }
    val whole = name.text.trim().let { if (it.endsWith(EXTENSION, ignoreCase = true) || it.isEmpty()) it else it + EXTENSION }
    LaunchedEffect(whole) { problem = work.checkName(whole, asked.folder, null) }
    fun go() {
        if (problem != null || whole.isEmpty()) return
        onClose()
        onDone()
        work.compress(asked.items, asked.folder, whole, password)
    }
    ModalBottomSheet(onClose, Modifier.tagged(), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp).padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.compress_do), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth().testTag("zip-name"),
                label = { Text(stringResource(R.string.name)) }, isError = problem != null,
                supportingText = problem?.let { { Text(stringResource(it.label)) } }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
            )
            PasswordField(password, { password = it }, stringResource(R.string.password_optional), Modifier.fillMaxWidth(), onDone = ::go)
            if (password.isNotEmpty()) Text(
                stringResource(R.string.password_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(::go, Modifier.fillMaxWidth().testTag("zip-make"), enabled = problem == null) { Text(stringResource(R.string.compress_do)) }
        }
    }
}

@Composable
private fun PasswordField(text: String, onText: (String) -> Unit, label: String, modifier: Modifier = Modifier, wrong: String? = null, onDone: () -> Unit) {
    var seen by rememberSaveable { mutableStateOf(false) }
    // A zip isn't an account: the phone's password manager has nothing to offer here, nor to save.
    val view = LocalView.current
    LaunchedEffect(view) { view.rootView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS }
    OutlinedTextField(
        text, onText, modifier.testTag("password"), label = { Text(label) }, isError = wrong != null,
        supportingText = wrong?.let { { Text(it) } }, singleLine = true,
        visualTransformation = if (seen) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton({ seen = !seen }) {
                Icon(if (seen) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, stringResource(if (seen) R.string.password_hide else R.string.password_show))
            }
        },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

/** Stays until the password is the right one, or the person gives up. */
@Composable
fun PasswordDialog(locked: Locked) {
    var typed by rememberSaveable { mutableStateOf("") }
    // What's wrong is said until the next letter.
    var tried by remember(locked) { mutableStateOf(locked.wrong) }
    val focus = remember { FocusRequester() }
    fun answer() { if (typed.isNotEmpty()) locked.answer(typed) }
    AlertDialog(
        onDismissRequest = { locked.answer(null) },
        modifier = Modifier.tagged(),
        title = { Text(stringResource(R.string.locked_title, locked.name)) },
        text = {
            PasswordField(
                typed, { typed = it; tried = false }, stringResource(R.string.password), Modifier.focusRequester(focus),
                wrong = if (tried) stringResource(R.string.password_wrong) else null, onDone = ::answer,
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(::answer, Modifier.testTag("unlock"), enabled = typed.isNotEmpty()) { Text(stringResource(R.string.open)) } },
        dismissButton = { TextButton({ locked.answer(null) }, Modifier.testTag("unlock-cancel")) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val EXTENSION = ".zip"
