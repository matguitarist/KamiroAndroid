package io.github.matguitarist.kamiro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.Crumb
import kotlinx.coroutines.launch

/** The path: crumbs to tap, or a field to type in. [onGo] says whether the typed path led somewhere. */
@Composable
fun AddressBar(
    crumbs: List<Crumb>,
    path: String,
    typing: Boolean,
    onTyping: (Boolean) -> Unit,
    onOpen: (String) -> Unit,
    onCopy: () -> Unit,
    onGo: suspend (String) -> Boolean,
) {
    if (typing) PathField(path, { onTyping(false) }, onGo) else CrumbRow(crumbs, onOpen, onCopy) { onTyping(true) }
}

/** Without [onType], holding a crumb does nothing. */
@Composable
fun CrumbRow(crumbs: List<Crumb>, onOpen: (String) -> Unit, onCopy: () -> Unit = {}, onType: (() -> Unit)? = null) {
    val scroll = rememberScrollState()
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(crumbs, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 8.dp).testTag("address"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            crumbs.forEachIndexed { at, crumb ->
                val here = at == crumbs.lastIndex
                val goTo = stringResource(R.string.go_to, crumb.name)
                if (at > 0) {
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    Modifier
                        .clip(MaterialTheme.shapes.small)
                        .combinedClickable(
                            onLongClickLabel = if (onType == null) null else stringResource(R.string.more),
                            onLongClick = if (onType == null) null else ({ menu = true }),
                            onClick = { onOpen(crumb.path) },
                        )
                        .semantics(mergeDescendants = true) { if (!here) contentDescription = goTo }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 8.dp),
                    Alignment.Center,
                ) {
                    Text(
                        crumb.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        if (onType != null) PathMenu(menu, { menu = false }, onCopy, onType)
    }
}

@Composable
fun PathMenu(
    open: Boolean, onClose: () -> Unit, onCopy: () -> Unit, onType: () -> Unit,
    undo: Pair<String, () -> Unit>? = null, pin: Pair<Int, () -> Unit>? = null, onUsage: (() -> Unit)? = null, onProperties: (() -> Unit)? = null,
) {
    DropdownMenu(open, onClose, Modifier.tagged()) {
        if (undo != null) DropdownMenuItem({ Text(undo.first) }, { onClose(); undo.second() }, Modifier.testTag("undo"))
        if (pin != null) DropdownMenuItem({ Text(stringResource(pin.first)) }, { onClose(); pin.second() }, Modifier.testTag("pin-folder"))
        if (onUsage != null) DropdownMenuItem({ Text(stringResource(R.string.disk_usage)) }, { onClose(); onUsage() }, Modifier.testTag("usage-of"))
        DropdownMenuItem({ Text(stringResource(R.string.copy_path)) }, { onClose(); onCopy() })
        DropdownMenuItem({ Text(stringResource(R.string.go_to_path)) }, { onClose(); onType() }, Modifier.testTag("type-path"))
        if (onProperties != null) DropdownMenuItem({ Text(stringResource(R.string.properties)) }, { onClose(); onProperties() }, Modifier.testTag("folder-properties"))
    }
}

@Composable
private fun PathField(path: String, onClose: () -> Unit, onGo: suspend (String) -> Boolean) {
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(path, TextRange(0, path.length))) }
    var nowhere by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(onBack = onClose)
    OutlinedTextField(
        value = text,
        onValueChange = {
            if (it.text != text.text) nowhere = false
            text = it
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus).testTag("path"),
        label = { Text(stringResource(R.string.path)) },
        isError = nowhere,
        supportingText = if (nowhere) ({ Text(stringResource(R.string.path_nowhere)) }) else null,
        trailingIcon = { IconButton(onClose) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { scope.launch { nowhere = !onGo(text.text) } }),
    )
}
