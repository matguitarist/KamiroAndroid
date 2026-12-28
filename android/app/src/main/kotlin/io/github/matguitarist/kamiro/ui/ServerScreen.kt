package io.github.matguitarist.kamiro.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.matguitarist.androidlib.discovery.LocalNetworkAccess
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.Server
import io.github.matguitarist.kamiro.server.Trouble

/** Where a server is and who asks: a new one, or one that's changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerScreen(onBack: () -> Unit, onAdded: (Server) -> Unit, model: ServerViewModel = viewModel()) {
    val old = model.old
    val access = rememberNetworkAccess()
    val keyboard = LocalSoftwareKeyboardController.current
    // The question comes with the page that needs it, once.
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (access.isMissing && !asked) access.ask()
        asked = true
    }
    fun connect() {
        keyboard?.hide()
        if (access.isMissing) access.insist() else model.connect { if (old == null) onAdded(it) else onBack() }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (old == null) R.string.server_add else R.string.server_edit), Modifier.semantics { heading() }) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(top = insets.calculateTopPadding()).verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                .padding(horizontal = 16.dp).padding(bottom = 24.dp).widthIn(max = 640.dp),
        ) {
            if (access.isMissing) NetworkNote(access)
            else if (old == null) Around(model)
            if (old == null) SectionTitle(stringResource(R.string.server))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val wrong = when {
                    model.isAddressWrong -> R.string.server_address_wrong
                    model.trouble != Trouble.Password -> model.trouble?.text
                    else -> null
                }
                OutlinedTextField(
                    model.address, model::type, Modifier.fillMaxWidth().testTag("server-address"),
                    label = { Text(stringResource(R.string.server_address)) }, isError = wrong != null,
                    supportingText = { Text(stringResource(wrong ?: R.string.server_address_hint), Modifier.semantics { if (wrong != null) liveRegion = LiveRegionMode.Polite }) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                )
                if (old != null) OutlinedTextField(
                    model.name, { model.name = it }, Modifier.fillMaxWidth().testTag("server-name"), label = { Text(stringResource(R.string.server_name)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    model.user, model::typeUser, Modifier.fillMaxWidth().testTag("server-user").semantics { contentType = ContentType.Username },
                    label = { Text(stringResource(R.string.server_user)) }, isError = model.trouble == Trouble.Password, singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                )
                PasswordField(
                    model.password, model::typePassword, stringResource(if (model.isPasswordKept) R.string.server_password_kept else R.string.password),
                    Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                    wrong = if (model.trouble == Trouble.Password) stringResource(R.string.server_password_wrong) else null, onDone = ::connect,
                )
                Text(
                    stringResource(R.string.server_guest_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(::connect, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("server-connect"), enabled = !model.isTrying && model.address.isNotBlank()) {
                    if (model.isTrying) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(if (model.isTrying) R.string.server_connecting else if (old == null) R.string.server_connect else R.string.save))
                }
            }
        }
    }
}

/** The servers that announce themselves. */
@Composable
private fun Around(model: ServerViewModel) {
    val found by model.around.collectAsState(emptyList())
    SectionTitle(stringResource(R.string.server_around))
    if (found.isEmpty()) return Text(
        stringResource(R.string.server_looking), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    found.forEach { server ->
        Row(
            Modifier.fillMaxWidth().clickable { model.pick(server) }.heightIn(min = 56.dp).padding(vertical = 8.dp).testTag("server-found"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Dns, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(server.name, style = MaterialTheme.typography.bodyLarge)
                Text(server.address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Android 17 asks the person before an app reaches their own network. */
class NetworkAccess(missing: Boolean, val ask: () -> Unit, val insist: () -> Unit) {
    var isMissing by mutableStateOf(missing)
}

@Composable
fun rememberNetworkAccess(onAllowed: () -> Unit = {}): NetworkAccess {
    val context = LocalContext.current
    // What to do once the person has said no: Android doesn't ask a third time, and only its settings can change it.
    val then = remember { arrayOf<() -> Unit>({ }) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onAllowed() else then[0]() }
    val access = remember {
        NetworkAccess(
            LocalNetworkAccess.isMissing(context),
            ask = {
                then[0] = { }
                launcher.launch(LocalNetworkAccess.PERMISSION)
            },
            insist = {
                then[0] = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
                launcher.launch(LocalNetworkAccess.PERMISSION)
            },
        )
    }
    LifecycleResumeEffect(Unit) {
        access.isMissing = LocalNetworkAccess.isMissing(context)
        onPauseOrDispose { }
    }
    return access
}

@Composable
private fun NetworkNote(access: NetworkAccess) {
    Text(stringResource(R.string.server_no_access), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(access.insist, Modifier.testTag("server-allow")) { Text(stringResource(R.string.allow)) }
}

/** In place of a list, when the server doesn't let Kamiro in: why, and what to do about it. */
@Composable
fun OutOfServer(why: Trouble, host: String, pages: Pages, onAgain: () -> Unit) {
    val access = rememberNetworkAccess(onAllowed = onAgain)
    val isKept = why == Trouble.Password || why == Trouble.Refused
    Message(
        if (isKept) Icons.Outlined.Lock else Icons.Outlined.CloudOff,
        stringResource(if (access.isMissing) R.string.server_no_access else if (why == Trouble.Password) R.string.server_password_wrong else why.text),
    ) {
        Spacer(Modifier.size(16.dp))
        when {
            access.isMissing -> Button(access.insist, Modifier.testTag("server-allow")) { Text(stringResource(R.string.allow)) }
            why == Trouble.Unknown -> Button({ pages.server(null) }) { Text(stringResource(R.string.server_add)) }
            else -> Button(onAgain, Modifier.testTag("try-again")) { Text(stringResource(R.string.try_again)) }
        }
        if (!access.isMissing && isKept) TextButton({ pages.server(host) }, Modifier.testTag("server-edit")) { Text(stringResource(R.string.server_edit)) }
    }
}

private val Trouble.text: Int
    get() = when (this) {
        Trouble.Away -> R.string.server_away
        Trouble.Password -> R.string.server_password_wrong
        Trouble.OldProtocol -> R.string.server_old
        Trouble.Refused -> R.string.server_refused
        Trouble.Unknown -> R.string.server_unknown
        Trouble.Other -> R.string.server_failed
    }
