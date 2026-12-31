package app.materialbox.ui.screens

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import app.materialbox.ui.AppStylePicker
import app.materialbox.data.AppStyle
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.ui.familySheet
import app.materialbox.common.FamilyPicture
import app.materialbox.ui.ProfilePickerTrigger
import app.materialbox.ui.KeepLight
import app.materialbox.common.attempt
import app.materialbox.ui.components.ScreenTitle
import app.materialbox.ui.BatterySettings
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.lazy.itemsIndexed
import app.materialbox.data.arrangeByOrder
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Home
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

/** Who's watching, at the top of Settings. Tapping it asks again, and holding it shows the other apps. */
@Composable
private fun Watching() {
    val container = LocalAppContainer.current
    val account by container.sync.state.collectAsStateWithLifecycle()
    val profiles by container.sync.cachedProfiles.collectAsStateWithLifecycle(initialValue = emptyList())
    val me = profiles.firstOrNull { it.id == account.profileId }
    FamilyPicture(container.family, me?.name, me?.color ?: 0, me?.avatar, onTap = if (me == null) null else ProfilePickerTrigger::request, "Switch profile".takeIf { me != null }, familySheet)
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(top = 20.dp),
    )
}
