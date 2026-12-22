package app.materialbox.ui.screens

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.SubColor
import app.materialbox.data.SubEdge
import app.materialbox.data.SubtitleStyle
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Offset

@Composable
fun SubtitleStyleSettings() {
    val container = LocalAppContainer.current
    val prefs by container.playerPrefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // Sliders edit a local copy and save on release, so dragging doesn't write on every frame.
    var draft by remember(prefs.subtitleStyle) { mutableStateOf(prefs.subtitleStyle) }
    fun save(s: SubtitleStyle) { draft = s; scope.launch { container.settings.setSubtitleStyle(s) } }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SubtitlePreview(draft)
        Text("Size · ${draft.sizePercent}%", style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = draft.sizePercent.toFloat(),
            onValueChange = { draft = draft.copy(sizePercent = (it / 10).roundToInt() * 10) },
            onValueChangeFinished = { save(draft) },
            valueRange = 50f..200f,
            steps = 14,
        )
        Text("Position · ${draft.bottomPercent}% from the bottom", style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = draft.bottomPercent.toFloat(),
            onValueChange = { draft = draft.copy(bottomPercent = it.roundToInt()) },
            onValueChangeFinished = { save(draft) },
            valueRange = 0f..20f,
            steps = 19,
        )
        Text("Colour", style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubColor.entries.forEach { c ->
                FilterChip(shape = CircleShape, selected = draft.color == c, onClick = { save(draft.copy(color = c)) }, label = { Text(c.label) })
            }
        }
        Text("Edge", style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SubEdge.entries.forEachIndexed { i, e ->
                SegmentedButton(
                    selected = draft.edge == e,
                    onClick = { save(draft.copy(edge = e)) },
                    shape = SegmentedButtonDefaults.itemShape(i, SubEdge.entries.size),
                ) { Text(e.label) }
            }
        }
        Hint("Applies to both players. In mpv, styled anime subtitles (ASS) keep their own look.")
    }
}

@Composable
private fun SubtitlePreview(style: SubtitleStyle) {
    val color = Color(style.color.argb)
    val text = TextStyle(
        color = color,
        fontSize = (18 * style.sizePercent / 100f).sp,
        shadow = when (style.edge) {
            SubEdge.OUTLINE -> Shadow(Color.Black, blurRadius = 6f)
            SubEdge.SHADOW -> Shadow(Color.Black, offset = Offset(3f, 3f), blurRadius = 2f)
            else -> null
        },
    )
    Box(
        Modifier.fillMaxWidth().height(120.dp).background(Color(0xFF3A4A5A), MaterialTheme.shapes.large),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            "The quick brown fox",
            style = text,
            modifier = Modifier
                .padding(bottom = (4 + style.bottomPercent * 1.2f).dp)
                .then(if (style.edge == SubEdge.BOX) Modifier.background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 6.dp) else Modifier),
        )
    }
}

@Composable
fun MpvConfigSettings() {
    val container = LocalAppContainer.current
    val prefs by container.playerPrefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    val lines = prefs.mpvConfig.lines().count { it.isNotBlank() && !it.trimStart().startsWith("#") }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("mpv.conf", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (lines == 0) "Not set" else "$lines option${if (lines == 1) "" else "s"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = { editing = true }) { Text("Edit") }
    }

    if (editing) {
        var text by remember { mutableStateOf(prefs.mpvConfig) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("mpv.conf") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Standard mpv options, one per line (e.g. deband=yes). Loaded each time mpv starts and " +
                            "overrides MaterialBox's defaults. If playback breaks, clear it.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        placeholder = { Text("deband=yes\nscale=ewa_lanczossharp") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp),
                    )
                }
            },
            confirmButton = {
                Button(onClick = { scope.launch { container.settings.setMpvConfig(text.trimEnd() + if (text.isBlank()) "" else "\n") }; editing = false }) {
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun AnimeSkipSettings() {
    val container = LocalAppContainer.current
    val saved by container.settings.animeSkipClientId.collectAsStateWithLifecycle(initialValue = "")
    val scope = rememberCoroutineScope()
    var input by remember(saved) { mutableStateOf(saved) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.trim() },
                label = { Text("anime-skip client ID (optional)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { scope.launch { container.settings.setAnimeSkipClientId(input) } }, enabled = input != saved) { Text("Save") }
        }
        Hint("Skip times come from anime-skip.com (openings, endings, recaps and previews), then AniSkip. Without your own client ID from anime-skip.com, their shared one is used, which can be rate-limited.")
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
