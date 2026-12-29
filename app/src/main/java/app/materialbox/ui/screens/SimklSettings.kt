package app.materialbox.ui.screens

import app.materialbox.common.attempt
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.SimklBodies
import app.materialbox.data.SimklRepository
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Simkl account: client ID (unless built in), sign in with a code, sign out. */
@Composable
fun SimklSettings() {
    val container = LocalAppContainer.current
    val simkl = container.simkl
    val account by simkl.account.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var clientIdInput by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf<SimklRepository.Pin?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }
    val acc = account ?: return

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Tracker only: episodes and films you finish, and titles you add to your watchlist, are sent to Simkl. Nothing is read back from it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when {
            acc.signedIn -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Signed in", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { scope.launch { simkl.signOut() } }) { Text("Sign out") }
            }
            acc.clientId.isBlank() -> {
                Text(
                    "Create an app at simkl.com/settings/developer and paste its Client ID here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = clientIdInput,
                    onValueChange = { clientIdInput = it.trim() },
                    label = { Text("Simkl Client ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FilledTonalButton(
                    onClick = { scope.launch { simkl.setClientId(clientIdInput) } },
                    enabled = clientIdInput.length >= 16,
                ) { Text("Save") }
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !starting,
                    onClick = {
                        starting = true
                        error = null
                        scope.launch {
                            attempt { simkl.startPin() }
                                .onSuccess { pin = it }
                                .onFailure { error = it.message ?: "Couldn't reach Simkl" }
                            starting = false
                        }
                    },
                ) { Text("Sign in to Simkl") }
                if (!simkl.builtInClientId) {
                    TextButton(onClick = { scope.launch { simkl.setClientId("") } }) { Text("Change client ID") }
                }
            }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }

    pin?.let { p -> PinDialog(p, onDone = { pin = null }) }
}

@Composable
private fun PinDialog(pin: SimklRepository.Pin, onDone: () -> Unit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf<String?>(null) }

    // Poll until the code is entered, refused or runs out. Simkl may ask us to slow down.
    LaunchedEffect(pin) {
        val deadline = System.currentTimeMillis() + pin.expiresInSec * 1000L
        var interval = pin.intervalSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval)
            when (val r = attempt { container.simkl.pollPin(pin) }.getOrDefault(SimklBodies.Poll.Pending)) {
                is SimklBodies.Poll.Approved -> { onDone(); return@LaunchedEffect }
                SimklBodies.Poll.SlowDown -> interval += 5_000
                is SimklBodies.Poll.Failed -> { failure = r.message; return@LaunchedEffect }
                SimklBodies.Poll.Pending -> Unit
            }
        }
        failure = "The code expired. Close this and try again."
    }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Sign in to Simkl") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(failure ?: "Open simkl.com/pin and enter this code (the button fills it in for you):")
                Text(
                    pin.userCode,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (failure == null) Text("This closes by itself once you've entered it.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = {
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Simkl code", pin.userCode))) }
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pin.verificationUrl))) }
            }) { Text("Copy code & open") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
