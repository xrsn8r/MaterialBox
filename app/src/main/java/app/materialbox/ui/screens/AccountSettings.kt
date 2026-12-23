package app.materialbox.ui.screens

import app.materialbox.data.attempt
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material.icons.rounded.Lock
import app.materialbox.data.sync.SyncManager
import androidx.compose.material3.Switch
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.sync.SyncDevice
import app.materialbox.data.sync.SyncProfile
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import app.materialbox.ui.Biometrics
import app.materialbox.ui.WatchTogetherSheet

private val PROFILE_COLORS = listOf(0xFF6B45E0, 0xFF0B8A6B, 0xFFC2410C, 0xFF2563EB, 0xFFBE185D, 0xFF7C6F00)

/** Settings → Accounts → MaterialBox account: sign in to your sync server, profiles, devices. */
@Composable
fun AccountSettings() {
    val container = LocalAppContainer.current
    val sync = container.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf<List<SyncProfile>?>(null) }

    if (!state.signedIn) {
        var server by remember { mutableStateOf(state.server?.removePrefix("https://").orEmpty()) }
        var password by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf(state.error) }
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
            OutlinedTextField(
                value = password, onValueChange = { password = it; error = null },
                label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                enabled = !busy && server.isNotBlank() && password.isNotEmpty(),
                onClick = {
                    busy = true
                    scope.launch {
                        attempt { sync.signIn(server, password) }
                            .onSuccess { profiles -> password = ""; if (profiles.size > 1) choosing = profiles }
                            .onFailure { error = it.message ?: "Couldn't sign in" }
                        busy = false
                    }
                },
            ) { Text(if (busy) "Signing in…" else "Sign in") }
        }
    } else {
        var profiles by remember { mutableStateOf<List<SyncProfile>>(emptyList()) }
        var devices by remember { mutableStateOf<List<SyncDevice>>(emptyList()) }
        var adding by remember { mutableStateOf(false) }
        var switching by remember { mutableStateOf<SyncProfile?>(null) }
        suspend fun reload() {
            attempt { sync.profiles() }.onSuccess { profiles = it }
            attempt { sync.devices() }.onSuccess { devices = it }
        }
        LaunchedEffect(state.profileId) { reload() }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.server?.removePrefix("https://").orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                when {
                    state.syncing -> "Syncing…"
                    state.error != null -> state.error!!
                    state.lastSyncAt > 0 -> "Synced " + ago(state.lastSyncAt)
                    else -> "Not synced yet"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { scope.launch { attempt { sync.syncNow() }; reload() } }, enabled = !state.syncing) { Text("Sync now") }
                OutlinedButton(onClick = { scope.launch { sync.signOut() } }) { Text("Sign out") }
            }
            var pairing by remember { mutableStateOf(false) }
            FilledTonalButton(onClick = { pairing = true }) { Text("Sign in a device") }
            var together by remember { mutableStateOf(false) }
            FilledTonalButton(onClick = { together = true }) { Text("Watch Together") }
            if (together) WatchTogetherSheet { together = false }
            if (pairing) ApproveDeviceDialog(onDismiss = { pairing = false }, onApproved = { scope.launch { reload() } })

            FingerprintUnlockSetting()
            Text("Profiles", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            profiles.forEach { p ->
                val active = p.id == state.profileId
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(enabled = !active) { switching = p }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ProfileDot(p)
                    Text(p.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (p.locked) Icon(Icons.Rounded.Lock, "Locked with a PIN", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (active) Icon(Icons.Rounded.Check, "Active profile", tint = MaterialTheme.colorScheme.primary)
                }
            }
            TextButton(onClick = { adding = true }) { Text("Add profile") }
            if (profiles.size > 1) {
                val ask by sync.askAtLaunch.collectAsStateWithLifecycle(initialValue = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Ask who's watching", style = MaterialTheme.typography.bodyLarge)
                        Text("Choose a profile each time the app starts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = ask, onCheckedChange = { on -> scope.launch { sync.setAskAtLaunch(on) } })
                }
            }

            if (devices.isNotEmpty()) {
                Text("Signed-in devices", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                devices.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name + if (d.current) " (this phone)" else "", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Last seen " + ago(d.lastSeen),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!d.current) IconButton(onClick = { scope.launch { attempt { sync.removeDevice(d.id) }; reload() } }) {
                            Icon(Icons.Rounded.Delete, "Sign out ${d.name}")
                        }
                    }
                }
            }
        }

        if (adding) {
            var name by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { adding = false },
                title = { Text("Add profile") },
                text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
                confirmButton = {
                    TextButton(enabled = name.isNotBlank(), onClick = {
                        adding = false
                        scope.launch { attempt { sync.createProfile(name.trim(), PROFILE_COLORS[profiles.size % PROFILE_COLORS.size]) }; reload() }
                    }) { Text("Add") }
                },
                dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
            )
        }
        switching?.let { p ->
            var pin by remember(p.id) { mutableStateOf("") }
            var pinError by remember(p.id) { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { switching = null },
                title = { Text("Switch to ${p.name}?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("This phone's library is replaced by ${p.name}'s. Everything from the current profile is already saved on your server.")
                        if (p.locked) OutlinedTextField(
                            pin, { pin = it.filter(Char::isDigit).take(4); pinError = null },
                            label = { Text("${app.materialbox.ui.possessive(p.name)} PIN") }, singleLine = true, isError = pinError != null,
                            supportingText = pinError?.let { e -> { Text(e) } },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        )
                    }
                },
                confirmButton = {
                    TextButton(enabled = !p.locked || pin.length == 4, onClick = {
                        scope.launch {
                            if (p.locked) {
                                pinError = when (sync.checkPin(p.id, pin)) {
                                    SyncManager.PinResult.OK -> null
                                    SyncManager.PinResult.WRONG -> "Wrong PIN"
                                    SyncManager.PinResult.TOO_MANY -> "Too many tries. Wait a minute."
                                    SyncManager.PinResult.OFFLINE -> "Can't check the PIN without a connection"
                                }
                                if (pinError != null) { pin = ""; return@launch }
                            }
                            switching = null
                            sync.switchTo(p)
                        }
                    }) { Text("Switch") }
                },
                dismissButton = { TextButton(onClick = { switching = null }) { Text("Cancel") } },
            )
        }
    }

    choosing?.let { list ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Who's watching?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    list.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                                .clickable { choosing = null; scope.launch { sync.useProfile(p, keepLocal = true) } }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) { ProfileDot(p); Text(p.name, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            },
            confirmButton = {},
        )
    }
}

@Composable
internal fun ProfileDot(p: SyncProfile) {
    Box(Modifier.size(32.dp).clip(CircleShape).background(Color(p.color)), contentAlignment = Alignment.Center) {
        Text(p.name.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

/** "just now" for the last minute, then "5 minutes ago", "2 hours ago"… */
private fun ago(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at < 60_000) "just now"
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

/** Enter the code a TV or computer shows, check which device it is, then sign it in. */
@Composable
private fun ApproveDeviceDialog(onDismiss: () -> Unit, onApproved: () -> Unit) {
    val sync = LocalAppContainer.current.sync
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(deviceName?.let { "Sign in $it?" } ?: "Sign in a device") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (deviceName == null) {
                    Text("On the TV or computer, choose Sign in with a code, then enter the code it shows.", style = MaterialTheme.typography.bodyMedium)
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

/** Device-only switch: unlock PIN-locked profiles with this phone's fingerprint. Hidden when none is enrolled. */
@Composable
private fun FingerprintUnlockSetting() {
    val context = LocalContext.current
    if (!remember { Biometrics.available(context) }) return
    val settings = LocalAppContainer.current.settings
    val scope = rememberCoroutineScope()
    val on by settings.biometricUnlock.collectAsStateWithLifecycle(initialValue = false)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Unlock profiles with fingerprint", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Locked profiles open with this phone's fingerprint instead of the PIN. Only affects this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = on, onCheckedChange = { want ->
            if (!want) scope.launch { settings.setBiometricUnlock(false) }
            else Biometrics.prompt(context, title = "Turn on fingerprint unlock", cancelLabel = "Cancel") {
                scope.launch { settings.setBiometricUnlock(true) }
            }
        })
    }
}
