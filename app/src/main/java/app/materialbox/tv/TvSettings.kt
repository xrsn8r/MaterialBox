package app.materialbox.tv

import app.materialbox.data.attempt
import androidx.compose.material.icons.rounded.AutoAwesome
import app.materialbox.ui.screens.SuggestionSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.BuildConfig
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SkipMode
import app.materialbox.data.arrangeByOrder
import app.materialbox.data.model.MediaKind
import app.materialbox.player.DefaultLanguages
import app.materialbox.player.LanguageOptions
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.screens.AnimeSkipSettings
import app.materialbox.ui.screens.MdbListSettings
import app.materialbox.ui.screens.MpvConfigSettings
import app.materialbox.ui.screens.SimklSettings
import app.materialbox.ui.screens.StreamSettings
import app.materialbox.ui.screens.SubtitleStyleSettings
import app.materialbox.ui.screens.TmdbSettings
import app.materialbox.update.UpdateState
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.FlowRow
import app.materialbox.ui.ProfilePickerTrigger

/** The same categories as the phone's settings, minus what a TV doesn't use (ambient mode, battery, backup files). */
enum class TvSettingsCategory(val title: String, val summary: String, val icon: ImageVector) {
    APPEARANCE("Appearance", "Pure black", Icons.Rounded.Palette),
    HOME("Home screen", "Rows and banner", Icons.Rounded.Home),
    SUGGESTIONS("Suggestions", "AI picks through OpenRouter", Icons.Rounded.AutoAwesome),
    PLAYBACK("Playback", "Players, streams, skipping, languages", Icons.Rounded.PlayCircle),
    SUBTITLES("Subtitles", "Size, colour, edge and position", Icons.Rounded.ClosedCaption),
    ADDONS("Addons", "Catalogs and streams", Icons.Rounded.Extension),
    ACCOUNTS("Accounts", "Sync, Simkl, TMDB and MDBList", Icons.Rounded.AccountCircle),
    ADVANCED("Advanced", "mpv.conf", Icons.Rounded.Tune),
    ABOUT("About & updates", "Version and app updates", Icons.Rounded.Info),
}

/**
 * Settings for the remote: categories on the left (moving onto one shows it), its settings on the
 * right. The phone's own setting controls are reused here, with a strong focus highlight.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvSettings() {
    var selected by rememberSaveable { mutableStateOf(TvSettingsCategory.APPEARANCE) }
    val categories = remember { TvSettingsCategory.entries.associateWith { FocusRequester() } }
    val content = remember { FocusRequester() }
    // The phone controls show focus with their ripple; make it bold enough to see across a room.
    val focusRipple = RippleConfiguration(
        color = MaterialTheme.colorScheme.primary,
        rippleAlpha = RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.38f, hoveredAlpha = 0.12f, pressedAlpha = 0.24f),
    )
    Row(Modifier.fillMaxSize().padding(start = TvSideMargin, end = TvSideMargin, top = 16.dp)) {
        Column(
            // Coming from the side bar lands on the open category, not on whichever is level with it.
            Modifier.width(300.dp).fillMaxHeight().focusRestorer(categories.getValue(selected)).focusGroup().verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 10.dp))
            TvSettingsCategory.entries.forEach { c ->
                CategoryItem(c, selected == c, Modifier.focusRequester(categories.getValue(c)), onFocus = { selected = c }) { runCatching { content.requestFocus() } }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 32.dp)) {
            CompositionLocalProvider(LocalRippleConfiguration provides focusRipple) {
                key(selected) {
                    Column(
                        Modifier.fillMaxSize().focusRequester(content).focusGroup().verticalScroll(rememberScrollState())
                            .padding(top = 8.dp, bottom = 60.dp, end = 8.dp)
                            .testTag("tv-settings-content"),
                        verticalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        Text(selected.title, style = MaterialTheme.typography.headlineSmall)
                        when (selected) {
                            TvSettingsCategory.APPEARANCE -> AppearancePage()
                            TvSettingsCategory.HOME -> HomePage()
                            TvSettingsCategory.SUGGESTIONS -> SuggestionSettings()
                            TvSettingsCategory.PLAYBACK -> PlaybackPage()
                            TvSettingsCategory.SUBTITLES -> SubtitleStyleSettings()
                            TvSettingsCategory.ADDONS -> AddonsPage()
                            TvSettingsCategory.ACCOUNTS -> AccountsPage()
                            TvSettingsCategory.ADVANCED -> AdvancedPage()
                            TvSettingsCategory.ABOUT -> AboutPage()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryItem(c: TvSettingsCategory, selected: Boolean, modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val bg = when {
        focused -> cs.onSurface
        selected -> Color.White.copy(alpha = 0.16f)
        else -> cs.surface.copy(alpha = 0f)
    }
    val fg = when {
        focused -> cs.surface
        else -> cs.onSurface
    }
    Row(
        modifier.fillMaxWidth()
            .tvFocus(MaterialTheme.shapes.large, scale = 1.03f, onFocus = { focused = it; if (it) onFocus() }, onClick = onClick)
            .background(bg, MaterialTheme.shapes.large)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(c.icon, null, tint = fg, modifier = Modifier.size(24.dp))
        Column {
            Text(c.title, style = MaterialTheme.typography.titleMedium, color = fg)
            Text(c.summary, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.75f), maxLines = 1)
        }
    }
}

// ---------- Pages ----------

@Composable
private fun AppearancePage() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val pureBlack by container.settings.pureBlack.collectAsStateWithLifecycle(initialValue = true)
    Line("Theme", "TVs always use the dark theme. Light and System only apply on your phone.")
    Choice("Pure black", listOf("On", "Off"), if (pureBlack) 0 else 1) { i -> scope.launch { container.settings.setPureBlack(i == 0) } }
    Hint("True black backgrounds instead of dark grey. Shared with your phone when you're signed in.")
}

@Composable
private fun HomePage() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val addons by container.addons.addons.collectAsStateWithLifecycle(initialValue = emptyList())
    val rowOrder by container.settings.rowOrder.collectAsStateWithLifecycle(initialValue = emptyList())
    val rowsHidden by container.settings.rowsHidden.collectAsStateWithLifecycle(initialValue = emptySet())
    val heroHidden by container.settings.heroHidden.collectAsStateWithLifecycle(initialValue = emptySet())
    val catalogs = container.content.homeCatalogs(addons)
    if (catalogs.isEmpty()) {
        Line("No catalogs yet", "Add an addon with catalogs to arrange Home.")
        return
    }
    Section("Rows") {
        Hint("Reorder Home's catalog rows or hide the ones you don't want.")
        val rows = arrangeByOrder(catalogs, rowOrder) { it.first }
        rows.forEachIndexed { index, (key, title) ->
            val shown = key !in rowsHidden
            fun move(by: Int) {
                val keys = rows.map { it.first }.toMutableList()
                keys.add((index + by).coerceIn(0, keys.lastIndex), keys.removeAt(index))
                scope.launch { container.settings.setRowOrder(keys) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                    color = if (shown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (index > 0) TvButton("Up") { move(-1) }
                if (index < rows.lastIndex) TvButton("Down") { move(1) }
                TvButton(if (shown) "Shown" else "Hidden", selected = shown) { scope.launch { container.settings.setRowShown(key, !shown) } }
            }
        }
    }
    Section("Banner") {
        Hint("Which catalogs the big banner at the top of Home picks titles from.")
        catalogs.forEach { (key, title) ->
            val shown = key !in heroHidden
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TvButton(if (shown) "In banner" else "Not in banner", selected = shown) { scope.launch { container.settings.setInHero(key, !shown) } }
            }
        }
    }
}

@Composable
private fun PlaybackPage() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val engines by container.settings.engines.collectAsStateWithLifecycle(initialValue = emptyMap())
    val autoplay by container.settings.autoplayNext.collectAsStateWithLifecycle(initialValue = true)
    val skipMode by container.settings.skipMode.collectAsStateWithLifecycle(initialValue = SkipMode.BUTTON)
    val langs by container.settings.defaultLanguages.collectAsStateWithLifecycle(initialValue = DefaultLanguages())
    Section("Players") {
        for (kind in listOf(MediaKind.ANIME, MediaKind.SERIES, MediaKind.MOVIE)) {
            val engine = engines[kind] ?: container.settings.defaultEngine(kind)
            val label = when (kind) { MediaKind.ANIME -> "Anime"; MediaKind.SERIES -> "Shows"; MediaKind.MOVIE -> "Movies" }
            Choice(label, PlayerEngine.entries.map { it.label }, PlayerEngine.entries.indexOf(engine)) { i ->
                scope.launch { container.settings.setEngine(kind, PlayerEngine.entries[i]) }
            }
        }
        Hint("mpv handles styled anime subtitles; ExoPlayer uses the TV's own decoder and copes best with 4K HDR.")
    }
    Section("Streams") { StreamSettings() }
    Section("While watching") {
        Choice("Autoplay next", listOf("On", "Off"), if (autoplay) 0 else 1) { i -> scope.launch { container.settings.setAutoplayNext(i == 0) } }
        Choice("Skip openings", SkipMode.entries.map { it.label }, SkipMode.entries.indexOf(skipMode)) { i ->
            scope.launch { container.settings.setSkipMode(SkipMode.entries[i]) }
        }
        AnimeSkipSettings()
    }
    Section("Default languages") {
        val lo = LanguageOptions
        Choice("Anime audio", lo.audio.map(lo::name), lo.audio.indexOf(langs.animeAudio).coerceAtLeast(0)) { i ->
            scope.launch { container.settings.setDefaultLanguages(langs.copy(animeAudio = lo.audio[i])) }
        }
        Choice("Anime subtitles", lo.subtitles.map(lo::name), lo.subtitles.indexOf(langs.animeSubs).coerceAtLeast(0)) { i ->
            scope.launch { container.settings.setDefaultLanguages(langs.copy(animeSubs = lo.subtitles[i])) }
        }
        Choice("Shows & movies audio", lo.audio.map(lo::name), lo.audio.indexOf(langs.otherAudio).coerceAtLeast(0)) { i ->
            scope.launch { container.settings.setDefaultLanguages(langs.copy(otherAudio = lo.audio[i])) }
        }
        Choice("Shows & movies subtitles", lo.subtitles.map(lo::name), lo.subtitles.indexOf(langs.otherSubs).coerceAtLeast(0)) { i ->
            scope.launch { container.settings.setDefaultLanguages(langs.copy(otherSubs = lo.subtitles[i])) }
        }
        Hint("A track you pick while watching a show is remembered for that show and wins over these.")
    }
}

@Composable
private fun AddonsPage() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val addons by container.addons.addons.collectAsStateWithLifecycle(initialValue = emptyList())
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    Hint("Catalogs, details and streams come from these. When you're signed in they belong to your profile and sync to your other devices.")
    if (addons.isEmpty()) Line("No addons yet", "Add one below, or sign in to bring your profile's addons.")
    addons.forEach { a ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Configured URLs often embed API keys, so only the host is shown.
            Column(Modifier.weight(1f)) {
                Text(a.manifest.name, style = MaterialTheme.typography.titleMedium)
                Text(a.manifestUrl.substringAfter("://").substringBefore('/'), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TvButton("Remove") { scope.launch { container.addons.remove(a.manifestUrl) } }
        }
    }
    Section("Add an addon") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                input, { input = it; message = null },
                label = { Text("Manifest URL") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                modifier = Modifier.width(520.dp),
            )
            TvButton(if (busy) "Adding…" else "Add", primary = true) {
                if (busy || input.isBlank()) return@TvButton
                busy = true
                scope.launch {
                    message = attempt { container.addons.add(input) }.fold({ input = ""; "Added $it" }, { "Couldn't add: ${it.message}" })
                    busy = false
                }
            }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun AccountsPage() {
    val container = LocalAppContainer.current
    val account by container.sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Section("MaterialBox account") {
        if (account.signedIn) {
            Line("Signed in to ${account.server?.removePrefix("https://")}", "Profile: ${account.profileName ?: "—"}")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Sync now") { container.sync.requestSync() }
                TvButton("Switch profile") { ProfilePickerTrigger.request() }
                TvButton("Sign out") { scope.launch { container.sync.signOut() } }
            }
            val hasPasskey by container.sync.hasPasskey.collectAsStateWithLifecycle()
            if (hasPasskey == false) Hint("This account has no passkey yet. To add one, open ${account.server?.removePrefix("https://")} on your phone or computer.")
        } else {
            SignInForm()
        }
    }
    if (account.signedIn) Section("Watch Together") { TvWatchTogether() }
    Section("Simkl") { SimklSettings() }
    Section("TMDB enrichment") { TmdbSettings() }
    Section("Ratings (MDBList)") { MdbListSettings() }
}

@Composable
private fun AdvancedPage() {
    MpvConfigSettings()
    Hint("Backups are made on your phone (Settings → Advanced → Backup). When you're signed in, your account already keeps everything in sync.")
}

@Composable
private fun AboutPage() {
    val container = LocalAppContainer.current
    val update by container.updates.state.collectAsStateWithLifecycle()
    val text = when (val u = update) {
        is UpdateState.Checking -> "Checking…"
        is UpdateState.UpToDate -> "You're up to date"
        is UpdateState.Available -> "Version ${u.info.version} is available"
        is UpdateState.Downloading -> "Downloading… ${(u.progress * 100).toInt()}%"
        is UpdateState.NeedsPermission -> "Allow MaterialBox to install apps, then come back"
        is UpdateState.Installing -> "Installing…"
        is UpdateState.Failed -> u.message
        else -> "Version ${BuildConfig.VERSION_NAME}"
    }
    Line(text, null)
    var notesMissing by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val u = update
        // One button whose label changes, so focus stays on it when an update turns up.
        TvButton(
            if (u is UpdateState.Available) "Install ${u.info.version}" else "Check for updates",
            primary = u is UpdateState.Available,
        ) {
            if (u is UpdateState.Available) container.updates.install(u.info) else container.updates.check(manual = true)
        }
        TvButton("What's new in ${BuildConfig.VERSION_NAME}") {
            notesMissing = false
            container.updates.showWhatsNew(BuildConfig.VERSION_NAME) { notesMissing = true }
        }
    }
    if (notesMissing) Hint("Release notes aren't available right now.")
    Line("MaterialBox ${BuildConfig.VERSION_NAME} for TV", "Updates come from signed releases on GitHub.")
}

// ---------- Pieces ----------

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
}

@Composable
internal fun Line(title: String, subtitle: String?) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A label with options as pills; the selected one is filled. */
@Composable
internal fun Choice(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(240.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            options.forEachIndexed { i, o -> TvButton(o, selected = i == selected) { onSelect(i) } }
        }
    }
}
