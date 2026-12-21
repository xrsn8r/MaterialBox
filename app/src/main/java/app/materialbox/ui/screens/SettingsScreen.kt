package app.materialbox.ui.screens

import app.materialbox.ui.BatterySettings
import app.materialbox.data.StreamSort
import app.materialbox.data.StreamPrefs
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.lazy.itemsIndexed
import app.materialbox.data.arrangeByOrder
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.platform.LocalContext
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalUriHandler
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
                                android.net.Uri.parse(addon.manifestUrl).host ?: "",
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
                val snack = androidx.compose.ui.platform.LocalContext.current
                OutlinedButton(onClick = {
                    container.updates.showWhatsNew(BuildConfig.VERSION_NAME) {
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            android.widget.Toast.makeText(snack, "Release notes aren't available right now", android.widget.Toast.LENGTH_SHORT).show()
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
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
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

/** TMDB key and toggle. The key is stored only on this device. */
@Composable
private fun BackupSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var includeKeys by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<String?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                val text = app.materialbox.data.Backup.export(context, includeKeys)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }
                "Backup saved."
            }.getOrElse { "Couldn't save the backup: ${it.message}" }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                }
                app.materialbox.data.Backup.decode(text) // validate before asking
                pendingRestore = text
            }.onFailure { message = it.message ?: "Couldn't read that file." }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Save your addons, settings, watchlist, history and watched episodes to one file, and restore them on another phone or after reinstalling. Simkl sign-in is never included.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            Modifier.fillMaxWidth().clickable { includeKeys = !includeKeys },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Include API keys", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "TMDB, MDBList and client IDs. Keep the file private if you turn this on.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = includeKeys, onCheckedChange = { includeKeys = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val date = java.time.LocalDate.now().toString()
                exporter.launch("materialbox-backup-$date.json")
            }) { Text("Export") }
            OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Restore") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    }

    pendingRestore?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore backup?") },
            text = { Text("Settings, addons and library entries in the backup replace the ones on this phone. Anything not in the backup is kept.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    scope.launch {
                        message = runCatching { "Restored ${app.materialbox.data.Backup.restore(context, text)} items." }
                            .getOrElse { it.message ?: "Restore failed." }
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun MdbListSettings() {
    val mdblist = LocalAppContainer.current.mdblist
    val saved by mdblist.key.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val current = saved ?: return
    val keyField = rememberTextFieldState(current)
    LaunchedEffect(current) { keyField.setTextAndPlaceCursorAtEnd(current) }
    val key = keyField.text.toString()
    val uriHandler = LocalUriHandler.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Adds Rotten Tomatoes, Metacritic, Letterboxd, MyAnimeList and Trakt scores to details pages.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedSecureTextField(
                state = keyField,
                label = { Text("MDBList API key") },
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = key.trim() != current,
                onClick = { scope.launch { mdblist.saveKey(key) } },
            ) { Text("Save") }
        }
        Text(
            "Get a free key at mdblist.com → Preferences → API. Works for titles with IMDb or TVDB IDs. The key stays on this phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { uriHandler.openUri("https://mdblist.com/preferences/") },
        )
    }
}

@Composable
internal fun TmdbSettings() {
    val tmdb = LocalAppContainer.current.tmdb
    val saved by tmdb.settings.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val current = saved ?: return
    val keyField = rememberTextFieldState(current.key)
    LaunchedEffect(current.key) { keyField.setTextAndPlaceCursorAtEnd(current.key) }
    val key = keyField.text.toString()
    val uriHandler = LocalUriHandler.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Use TMDB for title logos, cast, studios, trailers and more",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = current.enabled,
                onCheckedChange = { on -> scope.launch { tmdb.save(current.key, on) } },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedSecureTextField(
                state = keyField,
                label = { Text("TMDB API key or read access token") },
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = key.trim() != current.key,
                onClick = { scope.launch { tmdb.save(key, current.enabled) } },
            ) { Text("Save") }
        }
        Text(
            "Get a free key at themoviedb.org → Settings → API. Works for titles with IMDb, TMDB or TVDB IDs. Your addon's descriptions and logos are kept; TMDB fills in the rest.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { uriHandler.openUri("https://www.themoviedb.org/settings/api") },
        )
    }
}

/** Audio and subtitle languages to use unless a show has its own remembered pick. */
@Composable
private fun DefaultLanguageSettings() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val langs by container.settings.defaultLanguages.collectAsStateWithLifecycle(initialValue = app.materialbox.player.DefaultLanguages())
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
                Text(app.materialbox.player.LanguageOptions.name(value), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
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
        val options = if (subs) app.materialbox.player.LanguageOptions.subtitles else app.materialbox.player.LanguageOptions.audio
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
                            Text(app.materialbox.player.LanguageOptions.name(code))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text("Close") } },
        )
    }
}

private val QualitySteps = listOf(480, 720, 1080, 2160)
private fun qualityName(q: Int) = if (q == 2160) "4K" else "${q}p"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipLine(label: String, hint: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) { content() }
    }
}

@Composable
private fun SwitchLine(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun StreamSettings() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val prefs by container.settings.streamPrefs.collectAsStateWithLifecycle(initialValue = StreamPrefs())
    val askResume by container.settings.askResume.collectAsStateWithLifecycle(initialValue = true)
    fun save(p: StreamPrefs) { scope.launch { container.settings.setStreamPrefs(p) } }

    Column(Modifier.fillMaxWidth()) {
        SwitchLine(
            "One-tap play",
            "Play and episode taps start the best matching stream straight away. The stream list is one tap away.",
            prefs.oneTap,
        ) { save(prefs.copy(oneTap = it)) }
        if (prefs.oneTap) {
            ChipLine("Preferred resolution", "One-tap aims for this, then the nearest below it.") {
                FilterChip(selected = prefs.preferredQuality == null, onClick = { save(prefs.copy(preferredQuality = null)) }, label = { Text("Best") })
                QualitySteps.forEach { q ->
                    FilterChip(selected = prefs.preferredQuality == q, onClick = { save(prefs.copy(preferredQuality = q)) }, label = { Text(qualityName(q)) })
                }
            }
        }
        SwitchLine(
            "Ask before resuming",
            "When something is part-watched, choose between resuming and starting over.",
            askResume,
        ) { on -> scope.launch { container.settings.setAskResume(on) } }
        ChipLine("Sort streams by") {
            StreamSort.entries.forEach { sort ->
                FilterChip(selected = prefs.sort == sort, onClick = { save(prefs.copy(sort = sort)) }, label = { Text(sort.label) })
            }
        }
        ChipLine("Lowest resolution") {
            FilterChip(selected = prefs.minQuality == null, onClick = { save(prefs.copy(minQuality = null)) }, label = { Text("Any") })
            QualitySteps.forEach { q ->
                FilterChip(selected = prefs.minQuality == q, onClick = { save(prefs.copy(minQuality = q)) }, label = { Text(qualityName(q)) })
            }
        }
        ChipLine("Highest resolution") {
            FilterChip(selected = prefs.maxQuality == null, onClick = { save(prefs.copy(maxQuality = null)) }, label = { Text("Any") })
            QualitySteps.forEach { q ->
                FilterChip(selected = prefs.maxQuality == q, onClick = { save(prefs.copy(maxQuality = q)) }, label = { Text(qualityName(q)) })
            }
        }
        ChipLine("Largest file size") {
            FilterChip(selected = prefs.maxSizeGb == null, onClick = { save(prefs.copy(maxSizeGb = null)) }, label = { Text("Any") })
            listOf(2f, 5f, 10f, 20f, 40f).forEach { gb ->
                FilterChip(selected = prefs.maxSizeGb == gb, onClick = { save(prefs.copy(maxSizeGb = gb)) }, label = { Text("${gb.toInt()} GB") })
            }
        }
        ChipLine("Hide codecs", "Useful if a codec plays badly on this phone.") {
            listOf("AV1", "HEVC", "AVC", "VP9").forEach { codec ->
                val hidden = codec in prefs.hiddenCodecs
                FilterChip(
                    selected = hidden,
                    onClick = { save(prefs.copy(hiddenCodecs = if (hidden) prefs.hiddenCodecs - codec else prefs.hiddenCodecs + codec)) },
                    label = { Text(codec) },
                )
            }
        }
        SwitchLine(
            "Cached streams only",
            "Hide streams your debrid service would still have to download.",
            prefs.cachedOnly,
        ) { save(prefs.copy(cachedOnly = it)) }
        Text(
            "Filters apply to the stream list, one-tap play and Up next. Downloaded copies are never hidden, and \"Show all\" in the stream list brings back anything filtered out.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
