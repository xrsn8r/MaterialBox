package app.materialbox.ui.screens

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import app.materialbox.ui.AppStylePicker
import app.materialbox.data.AppStyle
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.ui.familySheet
import app.materialbox.common.FamilyPicture
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import app.materialbox.ui.ProfilePickerTrigger
import app.materialbox.ui.KeepLight
import app.materialbox.common.attempt
import androidx.compose.material.icons.rounded.AutoAwesome
import app.materialbox.ui.components.ScreenTitle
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.BuildConfig
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SkipMode
import app.materialbox.data.ThemeMode
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.statusText
import app.materialbox.update.UpdateState
import kotlinx.coroutines.launch
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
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
    if (category == SettingsCategory.SUBTITLES) { SubtitlePage(contentPadding, onBack); return }
    KeepLight()
    val glass = LocalLiquidGlass.current
    var input by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val updateState by container.updates.state.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize().then(if (glass) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(top = if (glass) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp, start = 16.dp, end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenTitle(category?.title ?: "Settings", onBack = onBack.takeIf { category != null }) { if (category == null) Watching() } }
        when (category) {
            null -> item { CategoryList(onOpenCategory) }
            SettingsCategory.APPEARANCE -> item {
                val pureBlack by container.settings.pureBlack.collectAsStateWithLifecycle(initialValue = false)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("App style", style = MaterialTheme.typography.titleMedium)
                    AppStylePicker(if (glass) AppStyle.GLASS else AppStyle.MATERIAL) { scope.launch { container.settings.setAppStyle(it) } }
                    if (glass) SettingNote("Always dark, on pure black. This phone keeps its own style.")
                    else ThemeTiles(themeMode, pureBlack) { scope.launch { container.settings.setThemeMode(it) } }
                    if (!glass) SettingSwitch("Pure black", "The page stays black whenever the app is dark, and only the artwork and buttons have colour. Saves power on AMOLED screens.", pureBlack, { scope.launch { container.settings.setPureBlack(it) } })
                }
            }
            SettingsCategory.HOME -> {
            item {
                val trailers by container.settings.heroTrailers.collectAsStateWithLifecycle(initialValue = false)
                SettingSwitch("Trailer previews", "A muted trailer plays behind a featured title after a few seconds. Wi-Fi only; needs your TMDB key.", trailers, { scope.launch { container.settings.setHeroTrailers(it) } })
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
            item { SectionTitle("Featured") }
            item {
                Text(
                    "Choose which catalogs the cards at the top of Home come from, after what you're watching. Their rows still appear below.",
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
                SettingSwitch(title, null, shown, { scope.launch { container.settings.setInHero(key, it) } })
            }
            }
            SettingsCategory.SUGGESTIONS -> item { SuggestionSettings() }
            SettingsCategory.PLAYBACK -> {
            item { SectionTitle("Players") }
            items(MediaKind.entries) { kind ->
                SettingChoice(
                    when (kind) { MediaKind.ANIME -> "Anime"; MediaKind.MOVIE -> "Films"; MediaKind.SERIES -> "Shows" },
                    PlayerEngine.entries.map { it to it.label }, engines[kind] ?: container.settings.defaultEngine(kind),
                    { scope.launch { container.settings.setEngine(kind, it) } },
                )
            }
            item { SettingNote("mpv handles styled anime subtitles and more codecs; ExoPlayer is lighter and integrates best with Android.") }
            item { SectionTitle("Streams") }
            item { StreamSettings() }
            item { SectionTitle("While watching") }
            item { SettingSwitch("Autoplay next episode", "Up Next appears at the credits; with autoplay it starts after a 10-second countdown.", autoplay, { scope.launch { container.settings.setAutoplayNext(it) } }) }
            item { SettingChoice("Skip anime openings and endings", SkipMode.entries.map { it to it.label }, skipMode, { scope.launch { container.settings.setSkipMode(it) } }) }
            item { AnimeSkipSettings() }
            item { SectionTitle("Default languages") }
            item { DefaultLanguageSettings() }
            }
            SettingsCategory.SUBTITLES -> Unit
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
                                message = attempt { container.addons.add(input) }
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
    APPEARANCE("Appearance", "App style, theme and pure black", Icons.Rounded.Palette),
    HOME("Home screen", "Rows and featured titles", Icons.Rounded.Home),
    SUGGESTIONS("Suggestions", "AI picks through OpenRouter", Icons.Rounded.AutoAwesome),
    PLAYBACK("Playback", "Players, autoplay and skipping", Icons.Rounded.PlayCircle),
    SUBTITLES("Subtitles", "Size, colour, edge and position", Icons.Rounded.ClosedCaption),
    ADDONS("Addons", "Catalogs and streams", Icons.Rounded.Extension),
    ACCOUNTS("Accounts", "Sync, Simkl, TMDB and MDBList", Icons.Rounded.AccountCircle),
    ADVANCED("Advanced", "Backup and mpv.conf", Icons.Rounded.Tune),
    ABOUT("About & updates", "Version and app updates", Icons.Rounded.Info),
}

/** Who's watching, at the top of Settings. Tapping it asks again, and holding it shows the other apps. */
@Composable
private fun Watching() {
    val container = LocalAppContainer.current
    val account by container.sync.state.collectAsStateWithLifecycle()
    val profiles by container.sync.cachedProfiles.collectAsStateWithLifecycle(initialValue = emptyList())
    val me = profiles.firstOrNull { it.id == account.profileId }
    FamilyPicture(container.family, me?.name, me?.color ?: 0, me?.avatar, onTap = if (me == null) null else ProfilePickerTrigger::request, "Switch profile".takeIf { me != null }, familySheet)
}

/** No boxes, only words on the page's colour, and what each is set to. */
@Composable
private fun CategoryList(onOpen: (SettingsCategory) -> Unit) {
    val now = settingValues()
    if (LocalLiquidGlass.current) return GlassCategories(now, onOpen)
    Column {
        SettingsCategory.entries.forEach { cat ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) { onOpen(cat) }.padding(horizontal = 4.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Icon(cat.icon, null, Modifier.size(27.dp))
                Column(Modifier.weight(1f)) {
                    Text(cat.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp))
                    Text(now[cat] ?: cat.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

/** What each category is set to right now, in a few words. */
@Composable
private fun settingValues(): Map<SettingsCategory, String> {
    val c = LocalAppContainer.current
    val theme by c.settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val black by c.settings.pureBlack.collectAsStateWithLifecycle(initialValue = false)
    val addons by c.addons.addons.collectAsStateWithLifecycle(initialValue = emptyList())
    val hidden by c.settings.rowsHidden.collectAsStateWithLifecycle(initialValue = emptySet())
    val engines by c.settings.engines.collectAsStateWithLifecycle(initialValue = emptyMap())
    val autoplay by c.settings.autoplayNext.collectAsStateWithLifecycle(initialValue = true)
    val model by c.suggestions.model.collectAsStateWithLifecycle(initialValue = null)
    val key by c.suggestions.key.collectAsStateWithLifecycle(initialValue = "")
    val account by c.sync.state.collectAsStateWithLifecycle()
    val style = c.playerPrefs.collectAsStateWithLifecycle().value.subtitleStyle
    val update by c.updates.state.collectAsStateWithLifecycle()
    val rows = c.content.homeCatalogs(addons).count { it.first !in hidden }
    val names = MediaKind.entries.map { (engines[it] ?: c.settings.defaultEngine(it)).label }.distinct()
    return mapOf(
        SettingsCategory.APPEARANCE to if (LocalLiquidGlass.current) AppStyle.GLASS.label else theme.label + if (black) ", pure black" else "",
        SettingsCategory.HOME to if (rows == 1) "1 row" else "$rows rows",
        SettingsCategory.SUGGESTIONS to if (key.isBlank()) "Off" else model?.name?.substringAfter(": ") ?: "On",
        SettingsCategory.PLAYBACK to names.joinToString(" and ") + if (autoplay) ", autoplay" else "",
        SettingsCategory.SUBTITLES to "${style.color.label}, ${style.sizePercent}%, ${style.edge.label.lowercase()}",
        SettingsCategory.ADDONS to if (addons.isEmpty()) "None yet" else addons.joinToString(", ") { it.manifest.name },
        SettingsCategory.ACCOUNTS to if (account.signedIn) "Signed in and synced" else "Not signed in",
        SettingsCategory.ABOUT to if (update is UpdateState.Available) "An update is ready" else "Version ${BuildConfig.VERSION_NAME}",
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(top = 20.dp),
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
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { editing = i }.padding(vertical = 10.dp),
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
