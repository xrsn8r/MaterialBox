package app.materialbox.desktop.ui

import androidx.compose.material3.AlertDialog
import app.materialbox.data.sync.SyncException
import app.materialbox.data.sync.SyncManager
import java.awt.Desktop
import java.net.URI
import app.materialbox.data.attempt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.data.sync.SignInCode
import kotlinx.coroutines.launch

/** First launch: sign in to the server (with a code, or the password), or skip and add addons by hand. */
@Composable
fun Welcome(onSkip: () -> Unit) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Welcome to MaterialBox", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Sign in to your MaterialBox server to bring your profiles, addons, watchlist and progress to this computer.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            SignInForm()
            TextButton(onClick = onSkip) { Text("Not now") }
        }
    }
}

@Composable
fun SignInForm() {
    val sync = LocalContainer.current.sync
    val state by sync.state.collectAsState()
    var server by remember { mutableStateOf(state.server?.removePrefix("https://").orEmpty()) }
    var password by remember { mutableStateOf("") }
    var usePassword by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf<SignInCode?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        attempt { sync.awaitCodeSignIn(c) }.onFailure { error = it.message }
        code = null
    }

    code?.let { c ->
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("On your phone, open Settings → Accounts → Sign in a device and enter:")
            Text(c.code, style = MaterialTheme.typography.displayMedium, letterSpacing = 6.sp)
            Text("Or enter it on your server's web page. Waiting for approval…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { code = null }) { Text("Cancel") }
        }
        return
    }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch { attempt { block() }.onFailure { error = it.message ?: "Couldn't sign in"; if ((it as? SyncException)?.code == 403) usePassword = false }; busy = false }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(server, { server = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Server") }, placeholder = { Text("sync.example.com") }, singleLine = true)
        if (usePassword) {
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth().onEnter { run { sync.signIn(server, password); password = "" } },
                label = { Text("Account password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (usePassword) {
                Button(onClick = { run { sync.signIn(server, password); password = "" } }, enabled = !busy && server.isNotBlank() && password.isNotEmpty()) { Text(if (busy) "Signing in…" else "Sign in") }
                OutlinedButton(onClick = { usePassword = false; error = null }) { Text("Use a code instead") }
            } else {
                Button(onClick = { run { code = sync.startCodeSignIn(server) } }, enabled = !busy && server.isNotBlank()) { Text(if (busy) "Getting a code…" else "Sign in with a code") }
                OutlinedButton(onClick = { usePassword = true; error = null }) { Text("Use password") }
            }
        }
    }
}

private const val PASSKEY_WHY = "Sign in with your fingerprint, face or device PIN. The password will be removed in a future update."

private fun openPasskeyPage(server: String) { runCatching { Desktop.getDesktop().browse(URI(SyncManager.passkeyPage(server))) } }

/** Once a week until the account has a passkey: asks to set one up, on the server's web page. */
@Composable
internal fun PasskeyNotice() {
    val c = LocalContainer.current
    val ask by c.sync.askForPasskey.collectAsState(false)
    val server = c.sync.state.collectAsState().value.server ?: return
    if (!ask) return
    fun close() { c.scope.launch { c.sync.askForPasskeyLater() } }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("Switch to a passkey") },
        text = { Text("$PASSKEY_WHY\n\nYou set it up on your server's web page. This computer stays signed in.") },
        confirmButton = { Button(onClick = { close(); openPasskeyPage(server) }) { Text("Set it up") } },
        dismissButton = { TextButton(onClick = ::close) { Text("Later") } },
    )
}

/** The same, in Settings, for as long as there's no passkey. */
@Composable
internal fun PasskeyHint(server: String) {
    Text("Switch to a passkey", style = MaterialTheme.typography.titleMedium)
    Hint(PASSKEY_WHY)
    Button(onClick = { openPasskeyPage(server) }) { Text("Set it up") }
}
