package app.materialbox.ui.screens

import app.materialbox.ui.ContinueWithAccount
import app.materialbox.common.ProfileCharacters
import app.materialbox.common.PROFILE_COLORS
import app.materialbox.ui.PasskeySetupDialogs
import app.materialbox.ui.rememberPasskeySetup
import androidx.compose.runtime.saveable.listSaver
import app.materialbox.data.sync.SignInCode
import androidx.compose.material.icons.rounded.Edit
import app.materialbox.ui.ProfileAvatar
import app.materialbox.common.attempt
import androidx.compose.material.icons.rounded.Lock
import app.materialbox.data.sync.SyncManager
import androidx.compose.material3.Switch
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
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

/** Settings → Accounts → MaterialBox account: sign in to your sync server, profiles, devices. */
@Composable
fun AccountSettings() {
    val container = LocalAppContainer.current
    val sync = container.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf<List<SyncProfile>?>(null) }

    if (!state.signedIn) {
        Column {
            if (!container.isTv) ContinueWithAccount()
            SignInForm(onProfiles = { if (it.size > 1) choosing = it })
        }
    } else {
        var profiles by remember { mutableStateOf<List<SyncProfile>>(emptyList()) }
        var devices by remember { mutableStateOf<List<SyncDevice>>(emptyList()) }
        // An empty id is a new one.
        var editing by remember { mutableStateOf<SyncProfile?>(null) }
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
            val hasPasskey by sync.hasPasskey.collectAsStateWithLifecycle()
            val passkey = rememberPasskeySetup()
            PasskeySetupDialogs(passkey)
            if (hasPasskey == false) PasskeyCard(passkey)
            var pairing by remember { mutableStateOf(false) }
            FilledTonalButton(onClick = { pairing = true }) { Text("Sign in a device") }
            if (hasPasskey == true) FilledTonalButton(onClick = passkey::start, enabled = !passkey.busy) { Text("Add a passkey on this phone") }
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
                    ProfileAvatar(p, 44.dp)
                    Text(p.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (p.locked) Icon(Icons.Rounded.Lock, "Locked with a PIN", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (active) Icon(Icons.Rounded.Check, "Active profile", tint = MaterialTheme.colorScheme.primary)
                    IconButton(onClick = { editing = p }) { Icon(Icons.Rounded.Edit, "Edit ${p.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            TextButton(onClick = {
                val color = PROFILE_COLORS.firstOrNull { c -> profiles.none { it.color == c } } ?: PROFILE_COLORS[profiles.size % PROFILE_COLORS.size]
                val character = ProfileCharacters.all.firstOrNull { c -> profiles.none { it.avatar == c.id } }
                editing = SyncProfile("", "", color, avatar = character?.id)
            }) { Text("Add profile") }
            if (profiles.size > 1) {
                val ask by sync.askAtLaunch.collectAsStateWithLifecycle(initialValue = true)
                SettingSwitch("Ask who's watching", "Choose a profile each time the app starts.", ask, { on -> scope.launch { sync.setAskAtLaunch(on) } })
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

        editing?.let { p ->
            ProfileEditorSheet(p, onDismiss = { editing = null }) { name, color, avatar ->
                if (p.id.isEmpty()) sync.createProfile(name, color, avatar) else sync.updateProfile(p.id, name, color, avatar)
                reload()
            }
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
                        ) { ProfileAvatar(p, 44.dp); Text(p.name, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            },
            confirmButton = {},
        )
    }
}

/** "just now" for the last minute, then "5 minutes ago", "2 hours ago"… */
private fun ago(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at < 60_000) "just now"
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

internal val CodeSaver = listSaver<SignInCode?, Any>(
    save = { c -> if (c == null) emptyList() else listOf(c.server, c.code, c.secret, c.expiresAt, c.intervalMs) },
    restore = { SignInCode(it[0] as String, it[1] as String, it[2] as String, it[3] as Long, it[4] as Long) },
)

/** Device-only switch: unlock PIN-locked profiles with this phone's fingerprint. Hidden when none is enrolled. */
@Composable
private fun FingerprintUnlockSetting() {
    val context = LocalContext.current
    if (!remember { Biometrics.available(context) }) return
    val settings = LocalAppContainer.current.settings
    val scope = rememberCoroutineScope()
    val on by settings.biometricUnlock.collectAsStateWithLifecycle(initialValue = false)
    SettingSwitch("Unlock profiles with fingerprint", "Locked profiles open with this phone's fingerprint instead of the PIN. Only affects this phone.", on, { want ->
        if (!want) scope.launch { settings.setBiometricUnlock(false) }
        else Biometrics.prompt(context, title = "Turn on fingerprint unlock", cancelLabel = "Cancel") { scope.launch { settings.setBiometricUnlock(true) } }
    })
}
