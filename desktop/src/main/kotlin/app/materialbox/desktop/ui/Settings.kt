package app.materialbox.desktop.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.materialbox.data.sync.SyncDevice
import app.materialbox.data.sync.SyncProfile
import app.materialbox.desktop.BuildInfo
import app.materialbox.desktop.DesktopUpdater
import app.materialbox.desktop.MpvLocator
import app.materialbox.desktop.ThemeMode
import app.materialbox.player.LanguageOptions
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame

@Composable
fun SettingsScreen() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = TopBarHeight, bottom = 140.dp), verticalArrangement = Arrangement.spacedBy(20.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        item { Card("Account") { AccountSection() } }
        item { Card("Addons") { AddonsSection() } }
        item { Card("Appearance") { AppearanceSection() } }
        item { Card("Playback") { PlaybackSection() } }
        item { Card("Updates") { UpdatesSection() } }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Surface(Modifier.widthIn(max = 820.dp).fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun AccountSection() {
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
        runCatching { c.sync.profiles() }.onSuccess { profiles = it }
        runCatching { c.sync.devices() }.onSuccess { devices = it }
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
        FilledTonalButton(onClick = { scope.launch { runCatching { c.sync.syncNow() }; reload() } }, enabled = !state.syncing) { Text("Sync now") }
        OutlinedButton(onClick = { scope.launch { c.sync.signOut() } }) { Text("Sign out") }
    }
    if (profiles.size > 1) {
        Text("Profile", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            profiles.forEach { p ->
                val active = p.id == state.profileId
                Surface(
                    onClick = { if (!active && !p.locked) scope.launch { c.sync.switchTo(p) } }, shape = CircleShape,
                    color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).padding(0.dp)) { Surface(Modifier.fillMaxSize(), shape = CircleShape, color = Color(p.color)) {} }
                        Spacer(Modifier.width(8.dp)); Text(p.name + if (p.locked && !active) " 🔒" else "")
                    }
                }
            }
        }
        if (profiles.any { it.locked && it.id != state.profileId }) Hint("To open a locked profile, restart the app and pick it on the “Who's watching?” screen.")
    }
    if (devices.isNotEmpty()) {
        Text("Signed-in devices", fontWeight = FontWeight.SemiBold)
        devices.forEach { d ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name + if (d.current) " (this computer)" else "", Modifier.weight(1f))
                if (!d.current) TextButton(onClick = { scope.launch { runCatching { c.sync.removeDevice(d.id) }; reload() } }) { Text("Sign out") }
            }
        }
    }
}

@Composable
private fun AddonsSection() {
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
                Text(runCatching { java.net.URI(a.manifestUrl).host }.getOrNull().orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { scope.launch { c.addons.remove(a.manifestUrl) } }) { Icon(Icons.Rounded.Delete, "Remove ${a.manifest.name}") }
        }
    }
    fun add() {
        if (busy || url.isBlank()) return
        busy = true; error = null
        scope.launch { runCatching { c.addons.add(url) }.onSuccess { url = "" }.onFailure { error = it.message }; busy = false }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(url, { url = it; error = null }, Modifier.weight(1f).onEnter(::add), placeholder = { Text("Manifest URL") }, singleLine = true)
        Button(onClick = ::add, enabled = !busy && url.isNotBlank()) { Text(if (busy) "Adding…" else "Add") }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun AppearanceSection() {
    val c = LocalContainer.current
    val mode by c.settings.themeMode.collectAsState(ThemeMode.SYSTEM)
    val pureBlack by c.settings.pureBlack.collectAsState(false)
    val scope = rememberCoroutineScope()
    SingleChoiceSegmentedButtonRow {
        ThemeMode.entries.forEachIndexed { i, m ->
            SegmentedButton(selected = mode == m, onClick = { scope.launch { c.settings.setThemeMode(m) } }, shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) {
                Text(m.name.lowercase().replaceFirstChar { it.uppercase() })
            }
        }
    }
    val accentName by c.settings.accent.collectAsState("VIOLET")
    Text("Colour")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Accent.entries.forEach { a ->
            val selected = a.name == accentName
            val swatch = remember(a) { schemeFor(a.seed.toInt(), dark = true).primary }
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(swatch)
                        .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                        .clickable { scope.launch { c.settings.setAccent(a.name) } }
                        .semantics { contentDescription = a.label },
                    Alignment.Center,
                ) {
                    if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = Color.Black.copy(alpha = 0.75f))
                }
        }
        Text(Accent.entries.firstOrNull { it.name == accentName }?.label ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("Pure black"); Hint("True black backgrounds in dark mode.") }
        Switch(pureBlack, { scope.launch { c.settings.setPureBlack(it) } })
    }
}

@Composable
private fun PlaybackSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val langs by c.settings.defaultLanguages.collectAsState(app.materialbox.player.DefaultLanguages())
    val mpvPath by c.settings.mpvPath.collectAsState("")
    Hint("Videos play in their own player window with MaterialBox's controls. Space or K pauses, arrows skip 10 seconds, F toggles full screen, N and P change episode, Esc closes.")
    val found = remember(mpvPath) { MpvLocator.find(mpvPath) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("mpv")
            Hint(found ?: "Not found. Choose mpv.exe, or install mpv.")
        }
        OutlinedButton(onClick = {
            val dialog = FileDialog(null as Frame?, "Choose mpv", FileDialog.LOAD).apply { isVisible = true }
            val file = dialog.file?.let { java.io.File(dialog.directory, it).absolutePath }
            if (file != null) scope.launch { c.settings.setMpvPath(file) }
        }) { Text("Choose…") }
        if (mpvPath.isNotBlank()) TextButton(onClick = { scope.launch { c.settings.setMpvPath("") } }) { Text("Use built-in") }
    }
    Text("Default languages", fontWeight = FontWeight.SemiBold)
    Hint("Used unless you picked other tracks for a show on any of your devices.")
    LanguageRow("Anime audio", langs.animeAudio, LanguageOptions.audio) { scope.launch { c.settings.setDefaultLanguages(langs.copy(animeAudio = it)) } }
    LanguageRow("Anime subtitles", langs.animeSubs, LanguageOptions.subtitles) { scope.launch { c.settings.setDefaultLanguages(langs.copy(animeSubs = it)) } }
    LanguageRow("Shows & movies audio", langs.otherAudio, LanguageOptions.audio) { scope.launch { c.settings.setDefaultLanguages(langs.copy(otherAudio = it)) } }
    LanguageRow("Shows & movies subtitles", langs.otherSubs, LanguageOptions.subtitles) { scope.launch { c.settings.setDefaultLanguages(langs.copy(otherSubs = it)) } }
}

@Composable
private fun LanguageRow(label: String, value: String?, options: List<String?>, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }) { Text(LanguageOptions.name(value)) }
            DropdownMenu(open, { open = false }) {
                options.forEach { o -> DropdownMenuItem(text = { Text(LanguageOptions.name(o)) }, onClick = { open = false; onPick(o) }) }
            }
        }
    }
}

@Composable
private fun UpdatesSection() {
    val c = LocalContainer.current
    val state by c.updates.state.collectAsState()
    Text("MaterialBox ${BuildInfo.VERSION}")
    when (val s = state) {
        is DesktopUpdater.State.Available -> {
            Text("Version ${s.version} is available.", fontWeight = FontWeight.Medium)
            if (s.notes.isNotBlank()) Hint(s.notes.take(600))
            Button(onClick = { c.updates.install(s) }) { Text("Install ${s.version}") }
            Hint("The app closes while the installer updates it.")
        }
        is DesktopUpdater.State.Downloading -> {
            Text("Downloading ${s.version}…")
            LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth())
        }
        else -> {
            when (s) {
                DesktopUpdater.State.UpToDate -> Hint("You're up to date.")
                is DesktopUpdater.State.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
            FilledTonalButton(onClick = { c.updates.check() }, enabled = s != DesktopUpdater.State.Checking) {
                Text(if (s == DesktopUpdater.State.Checking) "Checking…" else "Check for updates")
            }
        }
    }
}
