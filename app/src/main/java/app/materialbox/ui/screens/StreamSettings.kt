package app.materialbox.ui.screens

import app.materialbox.ui.components.Pick
import app.materialbox.data.StreamSort
import app.materialbox.data.StreamPrefs
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.launch

private val QualitySteps = listOf(480, 720, 1080, 2160)

private fun qualityName(q: Int) = if (q == 2160) "4K" else "${q}p"

/** "Any" (or [none]) and the usual resolutions. */
@Composable
private fun QualityChoice(title: String, chosen: Int?, none: String = "Any", onPick: (Int?) -> Unit) =
    SettingChoice(title, listOf<Pair<Int?, String>>(null to none) + QualitySteps.map { it to qualityName(it) }, chosen, onPick)

@Composable
internal fun StreamSettings() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val prefs by container.settings.streamPrefs.collectAsStateWithLifecycle(initialValue = StreamPrefs())
    val askResume by container.settings.askResume.collectAsStateWithLifecycle(initialValue = true)
    fun save(p: StreamPrefs) { scope.launch { container.settings.setStreamPrefs(p) } }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingSwitch("One-tap play", "Play and episode taps start the best matching stream straight away. The stream list is one tap away.", prefs.oneTap, { save(prefs.copy(oneTap = it)) })
        if (prefs.oneTap) QualityChoice("Aim for", prefs.preferredQuality, "Best") { save(prefs.copy(preferredQuality = it)) }
        SettingSwitch("Ask before resuming", "When something is part-watched, choose between resuming and starting over.", askResume, { on -> scope.launch { container.settings.setAskResume(on) } })
        SettingChoice("Sort streams by", StreamSort.entries.map { it to it.label }, prefs.sort, { save(prefs.copy(sort = it)) })
        QualityChoice("Lowest resolution", prefs.minQuality) { save(prefs.copy(minQuality = it)) }
        QualityChoice("Highest resolution", prefs.maxQuality) { save(prefs.copy(maxQuality = it)) }
        SettingChoice("Largest file size", listOf<Pair<Float?, String>>(null to "Any") + listOf(2f, 5f, 10f, 20f, 40f).map { it to "${it.toInt()} GB" }, prefs.maxSizeGb, { save(prefs.copy(maxSizeGb = it)) })
        Column(Modifier.padding(vertical = 8.dp)) {
            Text("Hide codecs", style = MaterialTheme.typography.titleMedium)
            SettingNote("Useful if a codec plays badly on this phone.", Modifier.padding(top = 2.dp, bottom = 10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("AV1", "HEVC", "AVC", "VP9").forEach { codec ->
                    val hidden = codec in prefs.hiddenCodecs
                    Pick(codec, hidden, { save(prefs.copy(hiddenCodecs = if (hidden) prefs.hiddenCodecs - codec else prefs.hiddenCodecs + codec)) })
                }
            }
        }
        SettingSwitch("Cached streams only", "Hide streams your debrid service would still have to download.", prefs.cachedOnly, { save(prefs.copy(cachedOnly = it)) })
        SettingNote("Filters apply to the stream list, one-tap play and Up next. Downloaded copies are never hidden, and \"Show all\" in the stream list brings back anything filtered out.")
    }
}
