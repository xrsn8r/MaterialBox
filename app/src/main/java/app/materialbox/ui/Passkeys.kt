package app.materialbox.ui

import app.materialbox.data.sync.signInWays
import app.materialbox.data.sync.addPasskey
import app.materialbox.data.sync.confirmOwner
import app.materialbox.data.sync.confirmOwnerWithPasskey
import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.domerrors.DomError
import androidx.credentials.exceptions.domerrors.InvalidStateError
import androidx.credentials.exceptions.domerrors.SecurityError
import androidx.credentials.exceptions.publickeycredential.CreatePublicKeyCredentialDomException
import androidx.credentials.exceptions.publickeycredential.GetPublicKeyCredentialDomException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.common.attempt
import app.materialbox.data.sync.SignInWays
import app.materialbox.data.sync.SyncException
import app.materialbox.data.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Makes and uses passkeys on this device. Both take the server's options and return the answer, as WebAuthn's JSON. */
internal interface PasskeyDevice {
    suspend fun create(options: String): String
    suspend fun get(options: String): String
}

/** Android's own prompt: Google Password Manager, or whichever password app is chosen in Android's settings. */
private class AndroidPasskeys(private val activity: Activity) : PasskeyDevice {
    private val manager = CredentialManager.create(activity)

    override suspend fun create(options: String): String = try {
        (manager.createCredential(activity, CreatePublicKeyCredentialRequest(options)) as CreatePublicKeyCredentialResponse).registrationResponseJson
    } catch (e: CreateCredentialException) {
        throw SyncException(
            when {
                e is CreateCredentialCancellationException -> CANCELLED
                e is CreateCredentialNoCreateOptionException -> "Choose a password app in Android's settings first, such as Google Password Manager."
                e is CreatePublicKeyCredentialDomException -> explain(e.domError)
                else -> null
            } ?: "Android couldn't make a passkey (${e.type.substringAfterLast('.')})."
        )
    }

    override suspend fun get(options: String): String = try {
        (manager.getCredential(activity, GetCredentialRequest(listOf(GetPublicKeyCredentialOption(options)))).credential as PublicKeyCredential).authenticationResponseJson
    } catch (e: GetCredentialException) {
        throw SyncException(
            when {
                e is GetCredentialCancellationException -> CANCELLED
                e is NoCredentialException -> "There's no passkey for this server on this phone. Sign in with a code, then add one in Settings → Accounts."
                e is GetPublicKeyCredentialDomException -> explain(e.domError)
                else -> null
            } ?: "Android couldn't use a passkey (${e.type.substringAfterLast('.')})."
        )
    }

    private fun explain(error: DomError): String? = when (error) {
        is InvalidStateError -> "This phone already has a passkey for MaterialBox."
        is SecurityError -> "Android couldn't check that this app belongs to your server. Update the server, then try again in a few minutes."
        else -> null
    }

    private companion object { const val CANCELLED = "Cancelled. You can try again any time." }
}

/** Stands in for Android's prompt in tests. */
internal val LocalPasskeyDevice = staticCompositionLocalOf<PasskeyDevice?> { null }

@Composable
internal fun rememberPasskeyDevice(): PasskeyDevice? {
    val activity = LocalActivity.current
    return LocalPasskeyDevice.current ?: remember(activity) { activity?.let(::AndroidPasskeys) }
}

/** Adding a passkey on this phone: Android's prompt, confirming it's the owner when the server asks, and what's next. */
@Stable
internal class PasskeySetup(private val sync: SyncManager, private val device: PasskeyDevice?, private val scope: CoroutineScope) {
    var busy by mutableStateOf(false); private set
    var added by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    /** Set while asking whether it's the owner: the ways to say so. */
    var confirming by mutableStateOf<SignInWays?>(null)

    private fun run(block: suspend (PasskeyDevice) -> Unit) {
        val device = device
        if (busy || device == null) return
        busy = true; error = null
        scope.launch {
            attempt { block(device) }.onFailure { error = it.message ?: "Couldn't add a passkey" }
            busy = false
        }
    }

    private suspend fun add(device: PasskeyDevice) {
        attempt { sync.addPasskey(device::create) }
            .onSuccess { confirming = null; added = true }
            .onFailure { if ((it as? SyncException)?.code == SyncManager.CONFIRM) confirming = sync.signInWays() else { confirming = null; throw it } }
    }

    fun start() = run(::add)
    fun confirm(code: String) = run { sync.confirmOwner(code); add(it) }
    fun confirmWithPasskey() = run { sync.confirmOwnerWithPasskey(it::get); add(it) }
}

@Composable
internal fun rememberPasskeySetup(): PasskeySetup {
    val sync = LocalAppContainer.current.sync
    val device = rememberPasskeyDevice()
    val scope = rememberCoroutineScope()
    return remember(sync, device) { PasskeySetup(sync, device, scope) }
}

@Composable
internal fun ConfirmFields(setup: PasskeySetup, ways: SignInWays, code: String, onCode: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (ways.passkeys) "Use a passkey you already have to add this one."
            else "This is the first passkey, so enter a recovery code, or one from your server: run sign-in-code.sh in its server folder."
        )
        if (!ways.passkeys) OutlinedTextField(
            code, onCode, Modifier.fillMaxWidth(), label = { Text("Code") }, placeholder = { Text("ABCD-EFGH-JKMN-PQRS") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        setup.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun PasskeySetupDialogs(setup: PasskeySetup) {
    val ways = setup.confirming
    if (ways != null) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { setup.confirming = null; setup.error = null },
            title = { Text("Confirm it's you") },
            text = {
                ConfirmFields(setup, ways, code) { code = it }
            },
            confirmButton = {
                if (ways.passkeys) Button(onClick = setup::confirmWithPasskey, enabled = !setup.busy) { Text("Use a passkey") }
                else Button(onClick = { setup.confirm(code) }, enabled = !setup.busy && code.isNotBlank()) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { setup.confirming = null; setup.error = null }) { Text("Cancel") } },
        )
    } else setup.error?.let { message ->
        AlertDialog(
            onDismissRequest = { setup.error = null },
            title = { Text("No passkey added") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { setup.error = null }) { Text("OK") } },
        )
    }
    val account by LocalAppContainer.current.sync.state.collectAsStateWithLifecycle()
    val server = account.server
    if (setup.added && server != null) {
        val browser = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = { setup.added = false },
            title = { Text("Passkey added") },
            text = { Text("It works here and in your phone's browser. Next, save recovery codes on your server's web page, in case you ever lose your passkeys.") },
            confirmButton = { Button(onClick = { setup.added = false; runCatching { browser.openUri(SyncManager.passkeyPage(server)) } }) { Text("Get codes") } },
            dismissButton = { TextButton(onClick = { setup.added = false }) { Text("Later") } },
        )
    }
}
