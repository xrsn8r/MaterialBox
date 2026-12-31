package app.materialbox.desktop.ui

import app.materialbox.desktop.defaultDownloadDir
import javax.swing.JFileChooser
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import app.materialbox.desktop.MpvLocator
import app.materialbox.player.LanguageOptions
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import app.materialbox.player.DefaultLanguages
import java.io.File

@Composable
internal fun HomeSection() {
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
internal fun StreamsSection() {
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
internal fun SkipSection() {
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
internal fun SubtitlesSection() {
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
internal fun MpvConfigSection() {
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
internal fun PlaybackSection() {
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
internal fun DownloadsSection() {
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
