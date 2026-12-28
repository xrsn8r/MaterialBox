package app.materialbox.ui.screens

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.materialbox.data.ThemeMode
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.Tones
import app.materialbox.ui.components.Pick
import app.materialbox.ui.veil

/** On or off, with what it does under it. The whole line can be tapped. */
@Composable
internal fun SettingSwitch(title: String, about: String?, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (about != null) SettingNote(about, Modifier.padding(top = 2.dp))
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** One of a few, all in sight. */
@Composable
internal fun <T> SettingChoice(title: String?, options: List<Pair<T, String>>, chosen: T, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, label) -> Pick(label, value == chosen, { onPick(value) }) }
        }
    }
}

@Composable
internal fun SettingNote(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The three themes as small pages, in the colour the app has right now. */
@Composable
internal fun ThemeTiles(chosen: ThemeMode, pureBlack: Boolean, onPick: (ThemeMode) -> Unit) {
    val seed = LocalPageLight.current?.seed
    val dark = Tones.of(seed, pureBlack, phone = true)
    val light = Tones.of(seed, false, dark = false)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ThemeMode.entries.forEach { mode ->
            val on = mode == chosen
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(28.dp)).clickable(role = Role.RadioButton) { onPick(mode) }.semantics(mergeDescendants = true) { selected = on },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    Modifier.fillMaxWidth().height(168.dp).clip(RoundedCornerShape(28.dp))
                        .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.onSurface else veil(0.2f), RoundedCornerShape(28.dp)),
                ) {
                    if (mode != ThemeMode.DARK) SmallPage(light, Color.Black, Modifier.weight(1f))
                    if (mode != ThemeMode.LIGHT) SmallPage(dark, Color.White, Modifier.weight(1f))
                }
                Text(mode.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 10.dp))
            }
        }
    }
}

@Composable
private fun SmallPage(tones: Tones, ink: Color, modifier: Modifier) = Column(
    modifier.height(168.dp).background(Brush.verticalGradient(listOf(tones.page, tones.foot))),
) {
    Box(Modifier.fillMaxWidth().height(76.dp).background(Brush.verticalGradient(listOf(tones.glow.copy(alpha = 0.55f), tones.glow.copy(alpha = 0f)))))
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Spacer(Modifier.fillMaxWidth(0.75f).height(9.dp).background(ink, CircleShape))
        Spacer(Modifier.fillMaxWidth(0.5f).height(5.dp).background(ink.copy(alpha = 0.4f), CircleShape))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Spacer(Modifier.size(22.dp, 13.dp).background(ink, CircleShape))
            Spacer(Modifier.size(13.dp).background(tones.lit, CircleShape))
        }
    }
}
