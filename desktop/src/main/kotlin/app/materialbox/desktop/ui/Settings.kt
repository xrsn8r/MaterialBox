package app.materialbox.desktop.ui

import app.materialbox.common.pureBlack
import app.materialbox.ui.veil
import androidx.compose.runtime.key
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.materialbox.desktop.BuildInfo
import app.materialbox.desktop.DesktopUpdater
import app.materialbox.data.ThemeMode
import kotlinx.coroutines.launch

/** Settings → categories, matching the phone. */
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
                    color = if (on) veil(0.16f) else Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(cat.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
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
internal fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> Pill(o == selected, label(o)) { onPick(o) } }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Surface(Modifier.widthIn(max = 820.dp).fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = veil(0.08f)) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
internal fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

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
        Column(Modifier.weight(1f)) { Text("Pure black"); Hint("Pages fade to true black in dark mode.") }
        Switch(pureBlack, { scope.launch { c.settings.setPureBlack(it) } })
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
