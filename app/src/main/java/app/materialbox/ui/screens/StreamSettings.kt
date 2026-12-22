package app.materialbox.ui.screens

import androidx.compose.foundation.shape.CircleShape
import app.materialbox.data.StreamSort
import app.materialbox.data.StreamPrefs
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.launch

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
                FilterChip(shape = CircleShape, selected = prefs.preferredQuality == null, onClick = { save(prefs.copy(preferredQuality = null)) }, label = { Text("Best") })
                QualitySteps.forEach { q ->
                    FilterChip(shape = CircleShape, selected = prefs.preferredQuality == q, onClick = { save(prefs.copy(preferredQuality = q)) }, label = { Text(qualityName(q)) })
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
                FilterChip(shape = CircleShape, selected = prefs.sort == sort, onClick = { save(prefs.copy(sort = sort)) }, label = { Text(sort.label) })
            }
        }
        ChipLine("Lowest resolution") {
            FilterChip(shape = CircleShape, selected = prefs.minQuality == null, onClick = { save(prefs.copy(minQuality = null)) }, label = { Text("Any") })
            QualitySteps.forEach { q ->
                FilterChip(shape = CircleShape, selected = prefs.minQuality == q, onClick = { save(prefs.copy(minQuality = q)) }, label = { Text(qualityName(q)) })
            }
        }
        ChipLine("Highest resolution") {
            FilterChip(shape = CircleShape, selected = prefs.maxQuality == null, onClick = { save(prefs.copy(maxQuality = null)) }, label = { Text("Any") })
            QualitySteps.forEach { q ->
                FilterChip(shape = CircleShape, selected = prefs.maxQuality == q, onClick = { save(prefs.copy(maxQuality = q)) }, label = { Text(qualityName(q)) })
            }
        }
        ChipLine("Largest file size") {
            FilterChip(shape = CircleShape, selected = prefs.maxSizeGb == null, onClick = { save(prefs.copy(maxSizeGb = null)) }, label = { Text("Any") })
            listOf(2f, 5f, 10f, 20f, 40f).forEach { gb ->
                FilterChip(shape = CircleShape, selected = prefs.maxSizeGb == gb, onClick = { save(prefs.copy(maxSizeGb = gb)) }, label = { Text("${gb.toInt()} GB") })
            }
        }
        ChipLine("Hide codecs", "Useful if a codec plays badly on this phone.") {
            listOf("AV1", "HEVC", "AVC", "VP9").forEach { codec ->
                val hidden = codec in prefs.hiddenCodecs
                FilterChip(
                    shape = CircleShape,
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
