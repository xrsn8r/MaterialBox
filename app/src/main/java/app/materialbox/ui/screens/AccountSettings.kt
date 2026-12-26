package app.materialbox.ui.screens

import app.materialbox.ui.PasskeySetup
import app.materialbox.ui.PasskeySetupDialogs
import app.materialbox.ui.rememberPasskeyDevice
import app.materialbox.ui.rememberPasskeySetup
import android.content.ClipData
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.sp
import app.materialbox.data.sync.SignInCode
import app.materialbox.data.sync.SyncException
import app.materialbox.ui.PASSKEY_WHY
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.mutableLongStateOf
import app.materialbox.ui.GlassSheet
import app.materialbox.ui.PROFILE_COLORS
import app.materialbox.ui.PersonShape
import app.materialbox.ui.ProfileAvatar
import app.materialbox.ui.ProfileCharacters
import app.materialbox.ui.ProfileLookPicker
import app.materialbox.ui.ProfilePicture
import app.materialbox.data.attempt
import androidx.compose.ui.text.input.KeyboardCapitalization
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
        SignInForm(onProfiles = { if (it.size > 1) choosing = it })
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

/** A profile's name, character and colour. [save] throws when the server can't be reached. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileEditorSheet(profile: SyncProfile, onDismiss: () -> Unit, save: suspend (String, Long, String?) -> Unit) {
    val scope = rememberCoroutineScope()
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            ProfileEditor(profile, busy, error) { name, color, avatar ->
                busy = true; error = null
                scope.launch {
                    attempt { save(name, color, avatar) }.onSuccess { onDismiss() }.onFailure { error = it.message ?: "Couldn't save"; busy = false }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileEditor(profile: SyncProfile, busy: Boolean, error: String?, onSave: (String, Long, String?) -> Unit) {
    var name by remember { mutableStateOf(profile.name) }
    var color by remember { mutableLongStateOf(profile.color) }
    var avatar by remember { mutableStateOf(profile.avatar) }
    val shape = PersonShape.toShape()
    Column(verticalArrangement = Arrangement.spacedBy(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ProfilePicture(name, color, avatar, 104.dp, shape)
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        ProfileLookPicker(name, color, avatar, shape, onAvatar = { avatar = it }, onColor = { color = it })
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(onClick = { onSave(name.trim(), color, avatar) }, Modifier.fillMaxWidth(), enabled = !busy && name.isNotBlank()) {
            Text(if (busy) "Saving…" else if (profile.id.isEmpty()) "Add profile" else "Save")
        }
    }
}

/** "just now" for the last minute, then "5 minutes ago", "2 hours ago"… */
private fun ago(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at < 60_000) "just now"
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

/** Until the account has a passkey. */
@Composable
private fun PasskeyCard(setup: PasskeySetup) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Switch to a passkey", style = MaterialTheme.typography.titleMedium)
            Text(PASSKEY_WHY, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = setup::start, enabled = !setup.busy) { Text("Set it up") }
        }
    }
}

private val CodeSaver = listSaver<SignInCode?, Any>(
    save = { c -> if (c == null) emptyList() else listOf(c.server, c.code, c.secret, c.expiresAt, c.intervalMs) },
    restore = { SignInCode(it[0] as String, it[1] as String, it[2] as String, it[3] as Long, it[4] as Long) },
)

/** Signs in with a passkey, a code approved on the web page or another device, or the password while there is one. */
@Composable
internal fun SignInForm(onProfiles: (List<SyncProfile>) -> Unit) {
    val sync = LocalAppContainer.current.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf(state.server?.removePrefix("https://").orEmpty()) }
    var password by remember { mutableStateOf("") }
    var usePassword by rememberSaveable { mutableStateOf(false) }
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
            attempt { block() }.onFailure {
                error = it.message ?: "Couldn't sign in"
                // The password has been turned off.
                if ((it as? SyncException)?.code == 403) usePassword = false
            }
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
        if (usePassword) OutlinedTextField(
            value = password, onValueChange = { password = it; error = null },
            label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (usePassword) {
            Button(
                enabled = !busy && server.isNotBlank() && password.isNotEmpty(),
                onClick = { run { sync.signIn(server, password).also { password = "" }.let(onProfiles) } },
            ) { Text(if (busy) "Signing in…" else "Sign in") }
            TextButton(onClick = { usePassword = false; error = null }) { Text("Sign in another way") }
        } else {
            passkeys?.let { device ->
                Button(enabled = !busy && server.isNotBlank(), onClick = { run { onProfiles(sync.signInWithPasskey(server, device::get)) } }) { Text("Sign in with a passkey") }
            }
            FilledTonalButton(enabled = !busy && server.isNotBlank(), onClick = { run { code = sync.startCodeSignIn(server) } }) { Text("Use a code") }
            TextButton(onClick = { usePassword = true; error = null }) { Text("Use the password") }
        }
    }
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
