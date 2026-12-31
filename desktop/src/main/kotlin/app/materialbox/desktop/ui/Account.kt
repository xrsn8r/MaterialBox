package app.materialbox.desktop.ui

import app.materialbox.data.sync.signInWithCode
import app.materialbox.common.attempt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** First launch: sign in to the server with a code from the phone, or skip and add addons by hand. */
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

/** The phone shows a code, which is typed here. */
@Composable
fun SignInForm() {
    val sync = LocalContainer.current.sync
    val state by sync.state.collectAsState()
    var server by remember { mutableStateOf(state.server?.removePrefix("https://").orEmpty()) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ready = !busy && server.isNotBlank() && code.count(Char::isLetterOrDigit) == 8

    fun signIn() {
        if (!ready) return
        busy = true; error = null
        scope.launch { attempt { sync.signInWithCode(server, code) }.onFailure { error = it.message ?: "Couldn't sign in" }; busy = false }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("On your phone, open Settings \u2192 Accounts \u2192 Sign in a device, and enter the code it shows.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(server, { server = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Server") }, placeholder = { Text("sync.example.com") }, singleLine = true)
        OutlinedTextField(
            code, { v -> code = v.uppercase().filter { it.isLetterOrDigit() || it == '-' }.take(9); error = null }, Modifier.fillMaxWidth().onEnter(::signIn),
            label = { Text("Code") }, placeholder = { Text("ABCD-EFGH") }, singleLine = true,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = ::signIn, enabled = ready) { Text(if (busy) "Signing in\u2026" else "Sign in") }
    }
}
