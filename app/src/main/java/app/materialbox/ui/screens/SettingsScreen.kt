package app.materialbox.ui.screens

import app.materialbox.ui.BatterySettings
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.lazy.itemsIndexed
import app.materialbox.data.arrangeByOrder
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.BuildConfig
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SkipMode
import app.materialbox.data.ThemeMode
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.HeaderFont
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.statusText
import app.materialbox.update.UpdateState
import kotlinx.coroutines.launch
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.ui.text.style.TextAlign
import app.materialbox.data.Backup
import app.materialbox.player.DefaultLanguages
import app.materialbox.player.LanguageOptions

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    category: SettingsCategory? = null,
    onOpenCategory: (SettingsCategory) -> Unit = {},
    onBack: () -> Unit = {},
) {
    val container = LocalAppContainer.current
    val addons by container.addons.addons.collectAsStateWithLifecycle(initialValue = emptyList())
    val engines by container.settings.engines.collectAsStateWithLifecycle(initialValue = emptyMap())
    val themeMode by container.settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val heroHidden by container.settings.heroHidden.collectAsStateWithLifecycle(initialValue = emptySet())
    val rowOrder by container.settings.rowOrder.collectAsStateWithLifecycle(initialValue = emptyList())
    val rowsHidden by container.settings.rowsHidden.collectAsStateWithLifecycle(initialValue = emptySet())
    val autoplay by container.settings.autoplayNext.collectAsStateWithLifecycle(initialValue = true)
    val skipMode by container.settings.skipMode.collectAsStateWithLifecycle(initialValue = SkipMode.BUTTON)
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val updateState by container.updates.state.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SettingsHeader(category, onBack) }
        when (category) {
            null -> item { CategoryList(onOpenCategory) }
            SettingsCategory.APPEARANCE -> {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { i, mode ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { scope.launch { container.settings.setThemeMode(mode) } },
                            shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                        ) { Text(mode.label) }
                    }
                }
            }
                item {
                    val pureBlack by container.settings.pureBlack.collectAsStateWithLifecycle(initialValue = false)
                    Row(
                        Modifier.fillMaxWidth().clickable { scope.launch { container.settings.setPureBlack(!pureBlack) } },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Pure black", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "True black backgrounds whenever the app is dark, including System mode at night. Saves power on AMOLED screens.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = pureBlack, onCheckedChange = { on -> scope.launch { container.settings.setPureBlack(on) } })
                    }
                }
            }
            SettingsCategory.HOME -> {
            item {
                val trailers by container.settings.heroTrailers.collectAsStateWithLifecycle(initialValue = false)
                Row(
                    Modifier.fillMaxWidth().clickable { scope.launch { container.settings.setHeroTrailers(!trailers) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Trailer previews", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "A muted trailer plays in the banner after a few seconds. Wi-Fi only; needs your TMDB key.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = trailers, onCheckedChange = { on -> scope.launch { container.settings.setHeroTrailers(on) } })
                }
            }
            item { SectionTitle("Rows") }
            item {
                Text(
                    "Reorder Home's catalog rows or hide the ones you don't want.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val rowCatalogs = arrangeByOrder(container.content.homeCatalogs(addons), rowOrder) { it.first }
            itemsIndexed(rowCatalogs, key = { _, c -> "row:" + c.first }) { index, (key, title) ->
                val shown = key !in rowsHidden
                fun move(by: Int) {
                    val keys = rowCatalogs.map { it.first }.toMutableList()
                    val to = (index + by).coerceIn(0, keys.lastIndex)
                    keys.add(to, keys.removeAt(index))
                    scope.launch { container.settings.setRowOrder(keys) }
                }
                Row(Modifier.fillMaxWidth().animateItem(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (shown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { move(-1) }, enabled = index > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Move $title up") }
                    IconButton(onClick = { move(1) }, enabled = index < rowCatalogs.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, "Move $title down") }
                    Switch(checked = shown, onCheckedChange = { on -> scope.launch { container.settings.setRowShown(key, on) } })
                }
            }
            item { SectionTitle("Banner") }
            item {
                Text(
                    "Choose which catalogs the big rotating banner on Home picks titles from. Their rows still appear below it.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val catalogs = container.content.homeCatalogs(addons)
            if (catalogs.isEmpty()) {
                item {
                    Text(
                        "Add an addon with catalogs to choose from.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(catalogs, key = { "hero:" + it.first }) { (key, title) ->
                val shown = key !in heroHidden
                Row(
                    Modifier.fillMaxWidth().clickable { scope.launch { container.settings.setInHero(key, !shown) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = shown, onCheckedChange = { on -> scope.launch { container.settings.setInHero(key, on) } })
                }
            }
            }
            SettingsCategory.PLAYBACK -> {
            item { SectionTitle("Players") }
            items(MediaKind.entries) { kind ->
                val selected = engines[kind] ?: container.settings.defaultEngine(kind)
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        when (kind) {
                            MediaKind.ANIME -> "Anime"
                            MediaKind.MOVIE -> "Movies"
                            MediaKind.SERIES -> "TV series"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        PlayerEngine.entries.forEachIndexed { i, engine ->
                            SegmentedButton(
                                selected = selected == engine,
                                onClick = { scope.launch { container.settings.setEngine(kind, engine) } },
                                shape = SegmentedButtonDefaults.itemShape(i, PlayerEngine.entries.size),
                            ) { Text(engine.label) }
                        }
                    }
                }
            }
            item {
                Text(
                    "mpv handles styled anime subtitles and more codecs; ExoPlayer is lighter and integrates best with Android.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { SectionTitle("Streams") }
            item { StreamSettings() }
            item { SectionTitle("While watching") }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Autoplay next episode", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Up Next appears at the credits; with autoplay it starts after a 10-second countdown.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = autoplay, onCheckedChange = { on -> scope.launch { container.settings.setAutoplayNext(on) } })
                }
            }
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text("Skip anime openings and endings", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 6.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SkipMode.entries.forEachIndexed { i, mode ->
                            SegmentedButton(
                                selected = skipMode == mode,
                                onClick = { scope.launch { container.settings.setSkipMode(mode) } },
                                shape = SegmentedButtonDefaults.itemShape(i, SkipMode.entries.size),
                            ) { Text(mode.label) }
                        }
                    }
                }
            }
            item { AnimeSkipSettings() }
            item { SectionTitle("Default languages") }
            item { DefaultLanguageSettings() }
            item {
                val prefs by container.playerPrefs.collectAsStateWithLifecycle()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Ambient mode", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Softly glows the picture's colours into the black bars around it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = prefs.ambient, onCheckedChange = { on -> scope.launch { container.settings.setAmbient(on) } })
                }
            }
            }
            SettingsCategory.SUBTITLES -> {
            item { SubtitleStyleSettings() }
            }
            SettingsCategory.ADDONS -> {
            item {
                Text(
                    "Catalogs, details and streams all come from the addons you add here, such as your AIOStreams instance. " +
                        "Paste the manifest URL from its configuration page, or tap Install there.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it; message = null },
                        label = { Text("Manifest URL") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = input.isNotBlank() && !adding,
                        onClick = {
                            adding = true
                            scope.launch {
                                message = runCatching { container.addons.add(input) }
                                    .fold({ input = ""; "Added $it" }, { "Couldn't add: ${it.message}" })
                                adding = false
                            }
                        },
                    ) { Text(if (adding) "Adding…" else "Add") }
                }
            }
            message?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) } }
            if (addons.isEmpty()) {
                item {
                    Text(
                        "No addons yet. Add one to start browsing.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(addons, key = { it.manifestUrl }) { addon ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(addon.manifest.name, style = MaterialTheme.typography.titleMedium)
                            // Configured URLs often embed API keys, so only the host is shown.
                            Text(
                                Uri.parse(addon.manifestUrl).host ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { scope.launch { container.addons.remove(addon.manifestUrl) } }) {
                            Icon(Icons.Rounded.Delete, "Remove ${addon.manifest.name}")
                        }
                    }
                }
            }
            }
            SettingsCategory.ACCOUNTS -> {
            item { SectionTitle("MaterialBox account") }
            item { AccountSettings() }
            item { SectionTitle("Simkl") }
            item { SimklSettings() }
            item { SectionTitle("TMDB enrichment") }
            item { TmdbSettings() }
            item { SectionTitle("Ratings (MDBList)") }
            item { MdbListSettings() }
            }
            SettingsCategory.ADVANCED -> {
            item { SectionTitle("Battery") }
            item { BatterySettings() }
            item { SectionTitle("Backup") }
            item { BackupSettings() }
            item { MpvConfigSettings() }
            }
            SettingsCategory.ABOUT -> {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        updateState.statusText(),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    when (val s = updateState) {
                        is UpdateState.Available -> Button(onClick = { container.updates.install(s.info) }) { Text("Update") }
                        is UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Installing -> Unit
                        else -> OutlinedButton(
                            enabled = !BuildConfig.DEBUG,
                            onClick = { container.updates.check() },
                        ) { Text("Check now") }
                    }
                }
            }
            item {
                Text(
                    if (BuildConfig.DEBUG) "Debug builds don't update. Install a release from GitHub to get updates."
                    else "Updates come from signed releases on GitHub and are checked automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                val snack = LocalContext.current
                OutlinedButton(onClick = {
                    container.updates.showWhatsNew(BuildConfig.VERSION_NAME) {
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(snack, "Release notes aren't available right now", Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text("What's new in ${BuildConfig.VERSION_NAME}") }
            }
            }
        }
    }
}

enum class SettingsCategory(val title: String, val summary: String, val icon: ImageVector) {
    APPEARANCE("Appearance", "Theme and pure black", Icons.Rounded.Palette),
    HOME("Home screen", "Which catalogs feed the hero", Icons.Rounded.Home),
    PLAYBACK("Playback", "Players, autoplay, skipping, ambient mode", Icons.Rounded.PlayCircle),
    SUBTITLES("Subtitles", "Size, colour, edge and position", Icons.Rounded.ClosedCaption),
    ADDONS("Addons", "Catalogs and streams", Icons.Rounded.Extension),
    ACCOUNTS("Accounts", "Sync, Simkl, TMDB and MDBList", Icons.Rounded.AccountCircle),
    ADVANCED("Advanced", "Backup and mpv.conf", Icons.Rounded.Tune),
    ABOUT("About & updates", "Version and app updates", Icons.Rounded.Info),
}

/** Groups on the main page, Android 16 style: rounded group cards with tight gaps. */
private val categoryGroups = listOf(
    listOf(SettingsCategory.APPEARANCE, SettingsCategory.HOME),
    listOf(SettingsCategory.PLAYBACK, SettingsCategory.SUBTITLES),
    listOf(SettingsCategory.ADDONS, SettingsCategory.ACCOUNTS),
    listOf(SettingsCategory.ADVANCED, SettingsCategory.ABOUT),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsHeader(category: SettingsCategory?, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (category != null) {
            FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        }
        Text(category?.title ?: "Settings", style = MaterialTheme.typography.headlineLarge)
    }
}

@Composable
private fun CategoryList(onOpen: (SettingsCategory) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        categoryGroups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                group.forEachIndexed { i, cat ->
                    val big = 24.dp
                    val small = 6.dp
                    val shape = RoundedCornerShape(
                        topStart = if (i == 0) big else small, topEnd = if (i == 0) big else small,
                        bottomStart = if (i == group.lastIndex) big else small, bottomEnd = if (i == group.lastIndex) big else small,
                    )
                    Surface(
                        onClick = { onOpen(cat) },
                        shape = shape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Box(
                                Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { Icon(cat.icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                            Column(Modifier.weight(1f)) {
                                Text(cat.title, style = MaterialTheme.typography.titleMedium)
                                Text(cat.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        Text(
            "MaterialBox ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium.copy(fontFamily = HeaderFont, fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp),
    )
}

/** Audio and subtitle languages to use unless a show has its own remembered pick. */
@Composable
private fun DefaultLanguageSettings() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val langs by container.settings.defaultLanguages.collectAsStateWithLifecycle(initialValue = DefaultLanguages())
    var editing by remember { mutableStateOf<Int?>(null) }
    val rows = listOf(
        "Anime audio" to langs.animeAudio,
        "Anime subtitles" to langs.animeSubs,
        "Shows & movies audio" to langs.otherAudio,
        "Shows & movies subtitles" to langs.otherSubs,
    )
    Column(Modifier.fillMaxWidth()) {
        rows.forEachIndexed { i, (label, value) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { editing = i }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(LanguageOptions.name(value), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        Text(
            "Used by both players. Picking a different track while watching a show is remembered for that show and wins over these.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    editing?.let { i ->
        val subs = i % 2 == 1
        val options = if (subs) LanguageOptions.subtitles else LanguageOptions.audio
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(rows[i].first) },
            text = {
                LazyColumn {
                    items(options.size) { j ->
                        val code = options[j]
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val updated = when (i) {
                                    0 -> langs.copy(animeAudio = code)
                                    1 -> langs.copy(animeSubs = code)
                                    2 -> langs.copy(otherAudio = code)
                                    else -> langs.copy(otherSubs = code)
                                }
                                scope.launch { container.settings.setDefaultLanguages(updated) }
                                editing = null
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = code == rows[i].second, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(LanguageOptions.name(code))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text("Close") } },
        )
    }
}
