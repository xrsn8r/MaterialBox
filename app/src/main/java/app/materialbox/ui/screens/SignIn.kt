package app.materialbox.ui.screens

import app.materialbox.data.sync.signInWithPasskey
import app.materialbox.data.sync.startCodeSignIn
import app.materialbox.data.sync.awaitCodeSignIn
import app.materialbox.data.sync.offerCode
import app.materialbox.data.sync.awaitTyped
import app.materialbox.data.sync.lookupDeviceCode
import app.materialbox.data.sync.approveDeviceCode
import app.materialbox.ui.PasskeySetup
import app.materialbox.ui.rememberPasskeyDevice
import android.content.ClipData
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.sp
import app.materialbox.ui.PASSKEY_WHY
import app.materialbox.common.attempt
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.materialbox.data.sync.SyncManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.sync.SyncProfile
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.launch

/** Until the account has a passkey. */
@Composable
internal fun PasskeyCard(setup: PasskeySetup) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Add a passkey", style = MaterialTheme.typography.titleMedium)
            Text(PASSKEY_WHY, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = setup::start, enabled = !setup.busy) { Text("Set it up") }
        }
    }
}

/** Signs in with a passkey, a code approved on the web page or another device, or the password while there is one. */
@Composable
internal fun SignInForm(onProfiles: (List<SyncProfile>) -> Unit) {
    val sync = LocalAppContainer.current.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf(state.server?.removePrefix("https://").orEmpty()) }
    // Kept if Android closes the app while the web page is open.
    var code by rememberSaveable(stateSaver = CodeSaver) { mutableStateOf(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(state.error) }
    val passkeys = rememberPasskeyDevice()

    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        val result = attempt { sync.awaitCodeSignIn(c) }
        code = null
        result.fold(onProfiles) { error = it.message }
    }
    fun run(block: suspend () -> Unit) {
        busy = true; error = null
        scope.launch {
            attempt { block() }.onFailure { error = it.message ?: "Couldn't sign in" }
            busy = false
        }
    }

    code?.let { c ->
        val browser = LocalUriHandler.current
        val clipboard = LocalClipboard.current
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Enter this code on your server's web page, or on a device that's signed in under Settings → Accounts → Sign in a device.", style = MaterialTheme.typography.bodyMedium)
            Text(c.code, style = MaterialTheme.typography.displaySmall, letterSpacing = 4.sp)
            Text("Waiting for approval…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = {
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Sign-in code", c.code))) }
                runCatching { browser.openUri(SyncManager.approvePage(c.server)) }
            }) { Text("Copy code and open the page") }
            TextButton(onClick = { code = null }) { Text("Cancel") }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Sign in to your own MaterialBox server to keep your progress, watched episodes, watchlist and settings in step across devices.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = server, onValueChange = { server = it; error = null },
            label = { Text("Server address") }, placeholder = { Text("sync.yourdomain.com") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        passkeys?.let { device ->
            Button(enabled = !busy && server.isNotBlank(), onClick = { run { onProfiles(sync.signInWithPasskey(server, device::get)) } }) { Text("Sign in with a passkey") }
        }
        FilledTonalButton(enabled = !busy && server.isNotBlank(), onClick = { run { code = sync.startCodeSignIn(server) } }) { Text("Use a code") }
    }
}

/** Enter the code a TV or computer shows, check which device it is, then sign it in. */
@Composable
internal fun ApproveDeviceDialog(onDismiss: () -> Unit, onApproved: () -> Unit) {
    val sync = LocalAppContainer.current.sync
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // A computer takes a code from this phone; a TV shows its own, which is easier than typing there.
    var typing by remember { mutableStateOf(false) }
    if (!typing) {
        OfferCodeDialog(onDismiss, onApproved, onType = { typing = true })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(deviceName?.let { "Sign in $it?" } ?: "Enter its code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (deviceName == null) {
                    Text("On the other device, choose Sign in with a code, then enter the code it shows.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = code,
                        onValueChange = { v -> code = v.uppercase().filter { it.isLetterOrDigit() || it == '-' }.take(9); error = null },
                        label = { Text("Code") }, placeholder = { Text("ABCD-EFGH") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text("It will get your profiles, addons and progress. Only approve devices you own.", style = MaterialTheme.typography.bodyMedium)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && code.count { it.isLetterOrDigit() } >= 8,
                onClick = {
                    busy = true
                    scope.launch {
                        if (deviceName == null) {
                            attempt { sync.lookupDeviceCode(code) }
                                .onSuccess { deviceName = it }
                                .onFailure { error = it.message ?: "Couldn't find that device" }
                        } else {
                            attempt { sync.approveDeviceCode(code) }
                                .onSuccess { onApproved(); onDismiss() }
                                .onFailure { error = it.message ?: "Couldn't sign it in"; deviceName = null }
                        }
                        busy = false
                    }
                },
            ) { Text(if (deviceName == null) "Find device" else "Sign in") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Shows a code to type on a computer, and says so once it was. A new one replaces it when it expires. */
@Composable
internal fun OfferCodeDialog(onDismiss: () -> Unit, onSignedIn: () -> Unit, onType: () -> Unit) {
    val sync = LocalAppContainer.current.sync
    val server = remember { sync.state.value.server?.removePrefix("https://").orEmpty() }
    var code by remember { mutableStateOf<String?>(null) }
    var device by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (device == null && error == null) attempt { sync.offerCode().let { code = it.code; sync.awaitTyped(it) } }
            .onSuccess { device = it; onSignedIn() }
            .onFailure { code = null; if (it.message != SyncManager.CODE_EXPIRED) error = it.message ?: "Couldn't get a code" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (device != null) "Signed in" else "Sign in a device") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (device != null) Text("$device now has your profiles, addons and progress.", style = MaterialTheme.typography.bodyMedium)
                else if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                else {
                    Text("On your computer, enter $server and this code:", style = MaterialTheme.typography.bodyMedium)
                    Text(code ?: "\u2026", style = MaterialTheme.typography.displaySmall, letterSpacing = 2.sp, maxLines = 1)
                    Text("It works once, for five minutes. Only type it on a device you own.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onType) { Text("My TV shows a code") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (device != null) "Done" else "Close") } },
    )
}
