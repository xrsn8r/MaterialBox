package app.materialbox.desktop.ui

import androidx.compose.material.icons.rounded.Edit
import app.materialbox.ui.PROFILE_COLORS
import app.materialbox.ui.ProfileCharacters
import app.materialbox.data.attempt
import app.materialbox.desktop.defaultDownloadDir
import javax.swing.JFileChooser
import app.materialbox.data.TmdbRepository
import app.materialbox.data.arrangeByOrder
import app.materialbox.data.SubEdge
import app.materialbox.data.SubColor
import app.materialbox.data.SubtitleStyle
import app.materialbox.data.SkipMode
import app.materialbox.data.StreamSort
import app.materialbox.data.StreamPrefs
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.FlowRow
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
import app.materialbox.data.ThemeMode
import app.materialbox.player.LanguageOptions
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.materialbox.data.SimklBodies
import app.materialbox.data.SimklRepository
import app.materialbox.player.DefaultLanguages
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import kotlinx.coroutines.delay

/** Settings → categories, matching the phone (without ambient mode, which is phone-only). */
internal enum class SettingsCategory(val title: String, val hint: String) {
    APPEARANCE("Appearance", "Theme, colour, pure black"),
    HOME("Home screen", "Rows and banner"),
    SUGGESTIONS("Suggestions", "AI picks through OpenRouter"),
    PLAYBACK("Playback", "mpv, streams, skipping, languages"),
    SUBTITLES("Subtitles", "Size, colour, edge"),
    ADDONS("Addons", "Catalogs and streams"),
    ACCOUNTS("Accounts", "Sync, Simkl, TMDB, MDBList"),
    ADVANCED("Advanced", "mpv.conf"),
    ABOUT("About & updates", "Version and updates"),
}

@Composable
internal fun SettingsScreen(initial: SettingsCategory = SettingsCategory.APPEARANCE) {
    var selected by remember { mutableStateOf(initial) }
    Row(Modifier.fillMaxSize().padding(start = PageMargin, end = PageMargin, top = TopBarHeight), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(260.dp).verticalScroll(rememberScrollState()).padding(bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ScreenTitle("Settings")
            SettingsCategory.entries.forEach { cat ->
                val on = cat == selected
                Surface(
                    onClick = { selected = cat },
                    shape = MaterialTheme.shapes.large,
                    color = if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(cat.title, style = MaterialTheme.typography.titleMedium, color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
                        Text(cat.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        key(selected) {
            LazyColumn(Modifier.weight(1f).fillMaxSize(), contentPadding = PaddingValues(bottom = 140.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                when (selected) {
                    SettingsCategory.APPEARANCE -> item { Card("Appearance") { AppearanceSection() } }
                    SettingsCategory.HOME -> item { Card("Home screen") { HomeSection() } }
                    SettingsCategory.SUGGESTIONS -> item { Card("Suggestions") { SuggestionsSection() } }
                    SettingsCategory.PLAYBACK -> {
                        item { Card("Player") { PlaybackSection() } }
                        item { Card("Streams") { StreamsSection() } }
                        item { Card("Anime openings") { SkipSection() } }
                        item { Card("Downloads") { DownloadsSection() } }
                    }
                    SettingsCategory.SUBTITLES -> item { Card("Subtitles") { SubtitlesSection() } }
                    SettingsCategory.ADDONS -> item { Card("Addons") { AddonsSection() } }
                    SettingsCategory.ACCOUNTS -> {
                        item { Card("Account") { AccountSection() } }
                        item { Card("Simkl") { SimklSection() } }
                        item { Card("TMDB") { TmdbSection() } }
                        item { Card("MDBList ratings") { MdbListSection() } }
                    }
                    SettingsCategory.ADVANCED -> item { Card("mpv.conf") { MpvConfigSection() } }
                    SettingsCategory.ABOUT -> item { Card("About & updates") { UpdatesSection() } }
                }
            }
        }
    }
}

@Composable
internal fun SwitchRow(title: String, hint: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title); if (hint != null) Hint(hint) }
        Switch(on, onChange)
    }
}

@Composable
private fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> Pill(o == selected, label(o)) { onPick(o) } }
    }
}

@Composable
private fun HomeSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val order by c.settings.rowOrder.collectAsState(emptyList())
    val hidden by c.settings.rowsHidden.collectAsState(emptySet())
    val heroHidden by c.settings.heroHidden.collectAsState(emptySet())
    val rows = arrangeByOrder(HomeState.rows.orEmpty(), order) { it.key }
    if (rows.isEmpty()) { Hint("Open Home once to load your catalogs, then arrange them here."); return }
    Text("Rows", style = MaterialTheme.typography.titleMedium)
    Hint("Move rows up or down, and hide ones you don't want. Synced with your other devices.")
    rows.forEachIndexed { i, row ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.title, Modifier.weight(1f), color = if (row.key in hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            fun move(to: Int) = scope.launch {
                val keys = rows.map { it.key }.toMutableList(); keys.add(to, keys.removeAt(i)); c.settings.setRowOrder(keys)
            }
            IconButton(onClick = { move(i - 1) }, enabled = i > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up") }
            IconButton(onClick = { move(i + 1) }, enabled = i < rows.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, "Move down") }
            Switch(row.key !in hidden, { on -> scope.launch { c.settings.setRowShown(row.key, on) } })
        }
    }
    Text("Banner", style = MaterialTheme.typography.titleMedium)
    Hint("Which catalogs feed the big banner at the top of Home.")
    rows.forEach { row ->
        SwitchRow(row.title, null, row.key !in heroHidden) { on -> scope.launch { c.settings.setInHero(row.key, on) } }
    }
}

@Composable
private fun StreamsSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val prefs by c.settings.streamPrefs.collectAsState(StreamPrefs())
    val askResume by c.settings.askResume.collectAsState(true)
    fun set(p: StreamPrefs) = scope.launch { c.settings.setStreamPrefs(p) }
    SwitchRow("One-tap play", "Play the best match straight away instead of showing the stream list.", prefs.oneTap) { set(prefs.copy(oneTap = it)) }
    if (prefs.oneTap) {
        Text("Preferred quality")
        Chips(listOf(null, 2160, 1080, 720), prefs.preferredQuality, { it?.let { q -> if (q == 2160) "4K" else "${q}p" } ?: "Best" }) { set(prefs.copy(preferredQuality = it)) }
    }
    Text("Sort streams by")
    Chips(StreamSort.entries, prefs.sort, { it.label }) { set(prefs.copy(sort = it)) }
    Text("Lowest quality")
    Chips(listOf(null, 480, 720, 1080), prefs.minQuality, { it?.let { q -> "${q}p" } ?: "Any" }) { set(prefs.copy(minQuality = it)) }
    Text("Highest quality")
    Chips(listOf(null, 720, 1080, 2160), prefs.maxQuality, { it?.let { q -> if (q == 2160) "4K" else "${q}p" } ?: "Any" }) { set(prefs.copy(maxQuality = it)) }
    Text("Largest file")
    Chips(listOf(null, 2f, 5f, 10f, 20f), prefs.maxSizeGb, { it?.let { g -> "${g.toInt()} GB" } ?: "No limit" }) { set(prefs.copy(maxSizeGb = it)) }
    Text("Hide codecs")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("AV1", "HEVC", "AVC", "VP9").forEach { codec ->
            val hide = codec in prefs.hiddenCodecs
            Pill(hide, codec) { set(prefs.copy(hiddenCodecs = if (hide) prefs.hiddenCodecs - codec else prefs.hiddenCodecs + codec)) }
        }
    }
    SwitchRow("Cached only", "Hide streams your debrid service hasn't cached.", prefs.cachedOnly) { set(prefs.copy(cachedOnly = it)) }
    SwitchRow("Ask before resuming", "Offer to resume or start over when you've watched part of it.", askResume) { scope.launch { c.settings.setAskResume(it) } }
}

@Composable
private fun SkipSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val autoplay by c.settings.autoplayNext.collectAsState(true)
    val mode by c.settings.skipMode.collectAsState(SkipMode.BUTTON)
    val clientId by c.settings.animeSkipClientId.collectAsState("")
    SwitchRow("Autoplay next episode", "Start the next episode when one ends.", autoplay) { scope.launch { c.settings.setAutoplayNext(it) } }
    Text("Skip openings and endings")
    Chips(SkipMode.entries, mode, { it.label }) { scope.launch { c.settings.setSkipMode(it) } }
    Hint("Times come from anime-skip.com, then AniSkip.")
    var id by remember(clientId) { mutableStateOf(clientId) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(id, { id = it }, Modifier.weight(1f), label = { Text("anime-skip client ID (optional)") }, singleLine = true)
        TextButton(onClick = { scope.launch { c.settings.setAnimeSkipClientId(id) } }, enabled = id.trim() != clientId) { Text("Save") }
    }
}

@Composable
private fun SubtitlesSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val style by c.settings.subtitleStyle.collectAsState(SubtitleStyle())
    fun set(s: SubtitleStyle) = scope.launch { c.settings.setSubtitleStyle(s) }
    Surface(Modifier.fillMaxWidth().height(120.dp), shape = MaterialTheme.shapes.large, color = Color(0xFF2A2A2E)) {
        Box(Modifier.fillMaxSize().padding(bottom = (style.bottomPercent * 1.2f).dp + 4.dp), Alignment.BottomCenter) {
            val text = "The quick brown fox"
            val size = (20 * style.sizePercent / 100f).sp
            val color = Color(style.color.argb)
            when (style.edge) {
                SubEdge.BOX -> Text(text, Modifier.background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 6.dp), color = color, fontSize = size)
                SubEdge.SHADOW -> Text(text, color = color, fontSize = size, style = MaterialTheme.typography.bodyLarge.copy(shadow = Shadow(Color.Black, Offset(2f, 2f), 4f)))
                SubEdge.OUTLINE -> Text(text, color = color, fontSize = size, style = MaterialTheme.typography.bodyLarge.copy(shadow = Shadow(Color.Black, Offset.Zero, 6f)))
                SubEdge.NONE -> Text(text, color = color, fontSize = size)
            }
        }
    }
    Text("Size")
    Chips(listOf(75, 100, 125, 150, 200), style.sizePercent, { "$it%" }) { set(style.copy(sizePercent = it)) }
    Text("Colour")
    Chips(SubColor.entries, style.color, { it.label }) { set(style.copy(color = it)) }
    Text("Edge")
    Chips(SubEdge.entries, style.edge, { it.label }) { set(style.copy(edge = it)) }
    Text("Position")
    Chips(listOf(2, 6, 10, 15), style.bottomPercent, { when (it) { 2 -> "Lowest"; 6 -> "Default"; 10 -> "Higher"; else -> "Highest" } }) { set(style.copy(bottomPercent = it)) }
    Hint("Styled anime subtitles keep their own look. Applies the next time a video starts.")
}

@Composable
private fun TmdbSection() {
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
private fun SimklSection() {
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
private fun MdbListSection() {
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
private fun MpvConfigSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val saved by c.settings.mpvConfig.collectAsState("")
    var text by remember(saved) { mutableStateOf(saved) }
    Hint("Extra mpv options, one per line, like deband=yes. They override MaterialBox's own defaults and apply the next time a video starts. If playback breaks, clear this.")
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 200.dp),
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), placeholder = { Text("deband=yes") })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { scope.launch { c.settings.setMpvConfig(text) } }, enabled = text != saved) { Text("Save") }
        TextButton(onClick = { text = ""; scope.launch { c.settings.setMpvConfig("") } }, enabled = saved.isNotEmpty()) { Text("Clear") }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Surface(Modifier.widthIn(max = 820.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
internal fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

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
        attempt { c.sync.profiles() }.onSuccess { profiles = it }
        attempt { c.sync.devices() }.onSuccess { devices = it }
    }
    LaunchedEffect(state.profileId) { reload() }
    val hasPasskey by c.sync.hasPasskey.collectAsState()
    if (hasPasskey == false) PasskeyHint(state.server.orEmpty())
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

@Composable
private fun AppearanceSection() {
    val c = LocalContainer.current
    val mode by c.settings.themeMode.collectAsState(ThemeMode.SYSTEM)
    val pureBlack by c.settings.pureBlack.collectAsState(false)
    val scope = rememberCoroutineScope()
    Chips(ThemeMode.entries, mode, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { scope.launch { c.settings.setThemeMode(it) } }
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
    val langs by c.settings.defaultLanguages.collectAsState(DefaultLanguages())
    val mpvPath by c.settings.mpvPath.collectAsState("")
    Hint("Videos play inside the app window with MaterialBox's controls. Space or K pauses, arrows skip 10 seconds, F toggles full screen, N and P change episode, Esc closes.")
    val found = remember(mpvPath) { MpvLocator.find(mpvPath) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("mpv")
            Hint(found ?: "Not found. Choose mpv.exe, or install mpv.")
        }
        OutlinedButton(onClick = {
            val dialog = FileDialog(null as Frame?, "Choose mpv", FileDialog.LOAD).apply { isVisible = true }
            val file = dialog.file?.let { File(dialog.directory, it).absolutePath }
            if (file != null) scope.launch { c.settings.setMpvPath(file) }
        }) { Text("Choose…") }
        if (mpvPath.isNotBlank()) TextButton(onClick = { scope.launch { c.settings.setMpvPath("") } }) { Text("Use built-in") }
    }
    Text("Default languages", style = MaterialTheme.typography.titleMedium)
    Hint("Used unless you picked other tracks for a show on any of your devices.")
    LanguageRow("Anime audio", langs.animeAudio, LanguageOptions.audio) { scope.launch { c.settings.setDefaultLanguages(langs.copy(animeAudio = it)) } }
    LanguageRow("Anime subtitles", langs.animeSubs, LanguageOptions.subtitles) { scope.launch { c.settings.setDefaultLanguages(langs.copy(animeSubs = it)) } }
    LanguageRow("Shows & movies audio", langs.otherAudio, LanguageOptions.audio) { scope.launch { c.settings.setDefaultLanguages(langs.copy(otherAudio = it)) } }
    LanguageRow("Shows & movies subtitles", langs.otherSubs, LanguageOptions.subtitles) { scope.launch { c.settings.setDefaultLanguages(langs.copy(otherSubs = it)) } }
}

@Composable
private fun DownloadsSection() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val dir by c.settings.downloadDir.collectAsState("")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Save to")
            Hint(dir.ifBlank { defaultDownloadDir().path })
        }
        OutlinedButton(onClick = {
            val picker = JFileChooser(dir.ifBlank { defaultDownloadDir().path }).apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Save downloads to" }
            if (picker.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) scope.launch { c.settings.setDownloadDir(picker.selectedFile.absolutePath) }
        }) { Text("Choose…") }
        if (dir.isNotBlank()) TextButton(onClick = { scope.launch { c.settings.setDownloadDir("") } }) { Text("Use default") }
    }
    Hint("For new downloads. Ones you already have stay where they are.")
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
            Text("Version ${s.version} is available.", style = MaterialTheme.typography.titleMedium)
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
