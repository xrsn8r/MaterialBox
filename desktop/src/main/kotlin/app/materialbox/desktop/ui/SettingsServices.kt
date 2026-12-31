package app.materialbox.desktop.ui

import app.materialbox.common.ProfileCharacters
import app.materialbox.common.PROFILE_COLORS
import androidx.compose.material.icons.rounded.Edit
import app.materialbox.common.attempt
import app.materialbox.data.TmdbRepository
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.materialbox.data.sync.SyncDevice
import app.materialbox.data.sync.SyncProfile
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.materialbox.data.SimklBodies
import app.materialbox.data.SimklRepository
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import kotlinx.coroutines.delay

@Composable
internal fun TmdbSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val tmdb by c.tmdb.settings.collectAsState(TmdbRepository.Settings("", true))
    val key = tmdb.key
    Hint("Optional. With your own TMDB API key, MaterialBox shows title logos and sharper artwork. With a MaterialBox account, the key syncs through your own server.")
    var text by remember(key) { mutableStateOf(key) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it }, Modifier.weight(1f), label = { Text("TMDB API key") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation())
        TextButton(onClick = { scope.launch { c.tmdb.save(text, tmdb.enabled) } }, enabled = text.trim() != key) { Text("Save") }
    }
    SwitchRow("Title logos", "Show the title's logo instead of plain text.", tmdb.enabled) { scope.launch { c.tmdb.save(key, it) } }
}

@Composable
internal fun SimklSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val account by c.simkl.account.collectAsState(null)
    var pin by remember { mutableStateOf<SimklRepository.Pin?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val acc = account ?: return
    Hint("Simkl is a tracker only: episodes you finish and titles you add to your watchlist are sent to Simkl. Your progress itself syncs through your MaterialBox account.")
    if (acc.signedIn) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Signed in", Modifier.weight(1f))
            OutlinedButton(onClick = { scope.launch { c.simkl.signOut() } }) { Text("Sign out") }
        }
        return
    }
    if (acc.clientId.isBlank()) {
        Hint("Create an app at simkl.com/settings/developer and paste its Client ID here.")
        var id by remember { mutableStateOf("") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(id, { id = it }, Modifier.weight(1f), label = { Text("Simkl client ID") }, singleLine = true)
            TextButton(onClick = { scope.launch { c.simkl.setClientId(id) } }, enabled = id.isNotBlank()) { Text("Save") }
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { scope.launch {
            error = null
            attempt { c.simkl.startPin() }.onSuccess { pin = it }.onFailure { error = it.message ?: "Couldn't reach Simkl" }
        } }) { Text("Sign in to Simkl") }
        if (!c.simkl.builtInClientId) TextButton(onClick = { scope.launch { c.simkl.setClientId("") } }) { Text("Change client ID") }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    pin?.let { p -> SimklPinDialog(p) { pin = null } }
}

@Composable
private fun SimklPinDialog(pin: SimklRepository.Pin, onDone: () -> Unit) {
    val c = LocalContainer.current
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pin) {
        val deadline = System.currentTimeMillis() + pin.expiresInSec * 1000L
        var interval = pin.intervalSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval)
            when (val r = attempt { c.simkl.pollPin(pin) }.getOrDefault(SimklBodies.Poll.Pending)) {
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
                Text(failure ?: "Open simkl.com/pin and enter this code (the button copies it and opens the page):")
                Text(pin.userCode, style = MaterialTheme.typography.displaySmall, modifier = Modifier.align(Alignment.CenterHorizontally))
                if (failure == null) Hint("This closes by itself once you've entered it.")
            }
        },
        confirmButton = {
            Button(onClick = {
                runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(pin.userCode), null) }
                runCatching { Desktop.getDesktop().browse(URI(pin.verificationUrl)) }
            }) { Text("Copy code & open") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

@Composable
internal fun MdbListSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val saved by c.mdblist.key.collectAsState("")
    var text by remember(saved) { mutableStateOf(saved) }
    Hint("Optional. Adds Rotten Tomatoes, Metacritic, Letterboxd and other scores to details pages. Get a free key at mdblist.com → Preferences → API. With a MaterialBox account, the key syncs through your own server.")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it }, Modifier.weight(1f), label = { Text("MDBList API key") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation())
        TextButton(onClick = { scope.launch { c.mdblist.saveKey(text) } }, enabled = text.trim() != saved) { Text("Save") }
    }
}

@Composable
internal fun AccountSection() {
    val c = LocalContainer.current
    val state by c.sync.state.collectAsState()
    val scope = rememberCoroutineScope()
    if (!state.signedIn) {
        Hint("Sign in to your MaterialBox server to keep progress, watched episodes, your watchlist and addons in step with your phone and TV.")
        SignInForm()
        return
    }
    var profiles by remember { mutableStateOf<List<SyncProfile>>(emptyList()) }
    var devices by remember { mutableStateOf<List<SyncDevice>>(emptyList()) }
    suspend fun reload() {
        attempt { c.sync.profiles() }.onSuccess { profiles = it }
        attempt { c.sync.devices() }.onSuccess { devices = it }
    }
    LaunchedEffect(state.profileId) { reload() }
    Text(state.server?.removePrefix("https://").orEmpty(), fontWeight = FontWeight.SemiBold)
    Text(
        when {
            state.syncing -> "Syncing…"
            state.error != null -> state.error!!
            state.lastSyncAt > 0 -> "Last synced ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(state.lastSyncAt))}"
            else -> "Not synced yet"
        },
        color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton(onClick = { scope.launch { attempt { c.sync.syncNow() }; reload() } }, enabled = !state.syncing) { Text("Sync now") }
        OutlinedButton(onClick = { scope.launch { c.sync.signOut() } }) { Text("Sign out") }
    }
    var editing by remember { mutableStateOf<SyncProfile?>(null) }
    Text("Profiles", style = MaterialTheme.typography.titleMedium)
    profiles.forEach { p ->
        val active = p.id == state.profileId
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(p, 44.dp)
            Text(p.name, Modifier.weight(1f), fontWeight = if (active) FontWeight.SemiBold else null)
            // A locked one asks for its PIN on "Who's watching?".
            if (active) Text("In use", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else TextButton(onClick = { if (p.locked) ProfileSwitcher.open = true else scope.launch { attempt { c.sync.switchTo(p) } } }) { Text(if (p.locked) "Unlock" else "Switch") }
            IconButton(onClick = { editing = p }) { Icon(Icons.Rounded.Edit, "Edit ${p.name}") }
        }
    }
    TextButton(onClick = {
        val color = PROFILE_COLORS.firstOrNull { x -> profiles.none { it.color == x } } ?: PROFILE_COLORS[profiles.size % PROFILE_COLORS.size]
        editing = SyncProfile("", "", color, avatar = ProfileCharacters.all.firstOrNull { x -> profiles.none { it.avatar == x.id } }?.id)
    }) { Text("Add profile") }
    editing?.let { p ->
        ProfileEditor(p, onDismiss = { editing = null }) { name, color, avatar ->
            if (p.id.isEmpty()) c.sync.createProfile(name, color, avatar) else c.sync.updateProfile(p.id, name, color, avatar)
            reload()
        }
    }
    if (devices.isNotEmpty()) {
        Text("Signed-in devices", style = MaterialTheme.typography.titleMedium)
        devices.forEach { d ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name + if (d.current) " (this computer)" else "", Modifier.weight(1f))
                if (!d.current) TextButton(onClick = { scope.launch { attempt { c.sync.removeDevice(d.id) }; reload() } }) { Text("Sign out") }
            }
        }
    }
}

@Composable
internal fun AddonsSection() {
    val c = LocalContainer.current
    val addons by c.addons.addons.collectAsState(emptyList())
    val state by c.sync.state.collectAsState()
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Hint(if (state.signedIn) "Addons belong to your profile and sync with your other devices." else "Paste an addon's manifest URL, e.g. your AIOStreams configuration link.")
    addons.forEach { a ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(a.manifest.name, fontWeight = FontWeight.Medium)
                Text(runCatching { URI(a.manifestUrl).host }.getOrNull().orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { scope.launch { c.addons.remove(a.manifestUrl) } }) { Icon(Icons.Rounded.Delete, "Remove ${a.manifest.name}") }
        }
    }
    fun add() {
        if (busy || url.isBlank()) return
        busy = true; error = null
        scope.launch { attempt { c.addons.add(url) }.onSuccess { url = "" }.onFailure { error = it.message }; busy = false }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(url, { url = it; error = null }, Modifier.weight(1f).onEnter(::add), placeholder = { Text("Manifest URL") }, singleLine = true)
        Button(onClick = ::add, enabled = !busy && url.isNotBlank()) { Text(if (busy) "Adding…" else "Add") }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
