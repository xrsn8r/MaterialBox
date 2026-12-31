package app.materialbox.ui.screens

import app.materialbox.ui.components.backIcon
import app.materialbox.common.AppSlider
import app.materialbox.common.seenThroughGlass
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.ui.components.focusRing
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.material3.SliderDefaults
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import coil3.compose.AsyncImage
import app.materialbox.ui.components.RoundButton
import app.materialbox.ui.veil
import app.materialbox.ui.melt
import app.materialbox.ui.glowColour
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.KeepLight
import app.materialbox.ui.AppFont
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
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

/** Subtitles, on a still of the title you were on, so you see what you change. */
@Composable
internal fun SubtitlePage(contentPadding: PaddingValues, onBack: () -> Unit) {
    KeepLight()
    val draft = rememberSubtitleDraft()
    Column(Modifier.fillMaxSize()) {
        // Stays in sight while the rest scrolls.
        Box(Modifier.fillMaxWidth().height(300.dp)) {
            Box(Modifier.seenThroughGlass(Color.Black)) { SubtitleStill(draft.style) }
            RoundButton(backIcon(), "Back", onBack, Modifier.statusBarsPadding().padding(start = 16.dp, top = 16.dp).then(if (LocalLiquidGlass.current) Modifier else Modifier.background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f), CircleShape)), size = 48.dp)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Subtitles", style = MaterialTheme.typography.headlineLarge)
            SubtitleControls(draft)
        }
    }
}

/** The style while it's being changed: sliders save once you let go, so dragging doesn't write on every frame. */
@Stable
private class SubtitleDraft(style: SubtitleStyle, private val write: (SubtitleStyle) -> Unit) {
    var style by mutableStateOf(style)
    fun save(s: SubtitleStyle) { style = s; write(s) }
}

@Composable
private fun rememberSubtitleDraft(): SubtitleDraft {
    val container = LocalAppContainer.current
    val saved = container.playerPrefs.collectAsStateWithLifecycle().value.subtitleStyle
    val scope = rememberCoroutineScope()
    return remember(saved) { SubtitleDraft(saved) { scope.launch { container.settings.setSubtitleStyle(it) } } }
}

/** The same without the page around it, for the TV. */
@Composable
fun SubtitleStyleSettings() {
    val draft = rememberSubtitleDraft()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.large)) { SubtitleStill(draft.style, raise = 12) }
        SubtitleControls(draft)
    }
}

@Composable
private fun SubtitleControls(draft: SubtitleDraft) {
    val style = draft.style
    val glow = glowColour()
    val slider = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.onSurface, activeTrackColor = glow, inactiveTrackColor = veil(0.14f), activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent)
    Column {
        Labelled("Size", "${style.sizePercent}%")
        AppSlider(
            value = style.sizePercent.toFloat(), onValueChange = { draft.style = style.copy(sizePercent = (it / 10).roundToInt() * 10) },
            onValueChangeFinished = { draft.save(style) }, valueRange = 50f..200f, steps = 14, colors = slider, modifier = Modifier.semantics { contentDescription = "Size" },
        )
    }
    Column {
        Labelled("Height", if (style.bottomPercent == 0) "At the bottom" else "${style.bottomPercent}% up")
        AppSlider(
            value = style.bottomPercent.toFloat(), onValueChange = { draft.style = style.copy(bottomPercent = it.roundToInt()) },
            onValueChangeFinished = { draft.save(style) }, valueRange = 0f..20f, steps = 19, colors = slider, modifier = Modifier.semantics { contentDescription = "Height" },
        )
    }
    Column {
        Labelled("Colour", style.color.label)
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SubColor.entries.forEach { c ->
                val on = style.color == c
                Box(
                    Modifier.focusRing(100.dp).size(50.dp).clip(CircleShape).clickable(role = Role.RadioButton) { draft.save(style.copy(color = c)) }.semantics { contentDescription = c.label; selected = on }
                        .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                        .padding(if (on) 6.dp else 0.dp).background(Color(c.argb), CircleShape).border(1.dp, veil(0.2f), CircleShape),
                )
            }
        }
    }
    SettingChoice("Edge", SubEdge.entries.map { it to it.label }, style.edge, { draft.save(style.copy(edge = it)) })
    Hint("Applies to both players. In mpv, styled anime subtitles keep their own look.")
}

@Composable
private fun Labelled(name: String, value: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SubtitleStill(style: SubtitleStyle, raise: Int = 64) {
    val text = TextStyle(
        color = Color(style.color.argb), fontSize = (20 * style.sizePercent / 100f).sp, fontWeight = FontWeight.SemiBold, fontFamily = AppFont,
        shadow = when (style.edge) {
            SubEdge.OUTLINE -> Shadow(Color.Black, blurRadius = 6f)
            SubEdge.SHADOW -> Shadow(Color.Black, offset = Offset(4f, 4f), blurRadius = 3f)
            else -> null
        },
    )
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxSize().melt(0.72f).background(Color(0xFF26323C))) {
            AsyncImage(LocalPageLight.current?.item?.let { it.background ?: it.poster }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(
            "You keep going for family.", style = text, textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = (raise + style.bottomPercent * 4).dp)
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
