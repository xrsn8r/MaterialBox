package app.materialbox.ui.screens

import app.materialbox.data.AppStyle
import app.materialbox.common.LocalLiquidGlass
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.BuildConfig
import app.materialbox.data.ThemeMode
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.LocalAppContainer
import app.materialbox.update.UpdateState
import kotlinx.coroutines.launch
import app.materialbox.data.Backup
import app.materialbox.player.DefaultLanguages
import app.materialbox.player.LanguageOptions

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

/** No boxes, only words on the page's colour, and what each is set to. */
@Composable
internal fun CategoryList(onOpen: (SettingsCategory) -> Unit) {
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

/** Audio and subtitle languages to use unless a show has its own remembered pick. */
@Composable
internal fun DefaultLanguageSettings() {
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
