@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import androidx.compose.material.icons.rounded.Layers
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ListItemDefaults
import app.materialbox.ui.GlassSheet
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.materialbox.data.PlayerEngine

@Composable
internal fun TrackSheet(
    title: String,
    controller: VideoController,
    type: TrackType,
    allowOff: Boolean,
    onPicked: (TrackType, TrackInfo?) -> Unit,
    onDismiss: () -> Unit,
) {
    // Re-read after each pick so the selection mark moves.
    var version by remember { mutableIntStateOf(0) }
    val tracks = remember(version) { controller.tracks(type) }
    PlayerSheet(title, onDismiss) {
        if (tracks.isEmpty()) {
            Text(
                if (type == TrackType.SUBTITLE) "This stream has no subtitles." else "No audio tracks reported yet.",
                modifier = Modifier.padding(24.dp),
            )
            return@PlayerSheet
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (allowOff) {
                item(key = "off") {
                    TrackRow("Off", null, selected = tracks.none { it.selected }) {
                        controller.selectTrack(type, null); onPicked(type, null); version++
                    }
                }
            }
            items(tracks, key = { it.id }) { track ->
                TrackRow(track.label, track.language, track.selected) {
                    controller.selectTrack(type, track.id); onPicked(type, track); version++
                }
            }
        }
    }
}

@Composable
private fun TrackRow(label: String, language: String?, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        supportingContent = language?.takeIf { it != label }?.let { { Text(it) } },
    ) { Text(label) }
}

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

internal fun speedLabel(speed: Float): String =
    (if (speed % 1f == 0f) "${speed.toInt()}" else "$speed".trimEnd('0')) + "×"

@Composable
internal fun SpeedSheet(current: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    PlayerSheet("Playback speed", onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(SPEEDS) { s ->
                TrackRow(if (s == 1f) "Normal" else speedLabel(s), null, selected = s == current) { onPick(s) }
            }
        }
    }
}

@Composable
internal fun SleepSheet(current: SleepTimer?, leftMs: Long?, isShow: Boolean, onPick: (SleepTimer?) -> Unit, onDismiss: () -> Unit) {
    val title = if (leftMs != null) "Sleep timer · ${(leftMs / 60_000) + 1} min left" else "Sleep timer"
    PlayerSheet(title, onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item { TrackRow("Off", null, selected = current == null) { onPick(null) } }
            items(listOf(15, 30, 45, 60, 90)) { min ->
                TrackRow("$min minutes", null, selected = false) {
                    onPick(SleepTimer.At(System.currentTimeMillis() + min * 60_000L))
                }
            }
            item {
                TrackRow(if (isShow) "End of episode" else "End of film", null, selected = current == SleepTimer.EndOfEpisode) {
                    onPick(SleepTimer.EndOfEpisode)
                }
            }
        }
    }
}

@Composable
internal fun EngineSheet(current: PlayerEngine, onPick: (PlayerEngine) -> Unit, onDismiss: () -> Unit) {
    PlayerSheet("Player", onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            PlayerEngine.entries.forEach { engine ->
                ListItem(
                    onClick = { onPick(engine) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { RadioButton(selected = engine == current, onClick = null) },
                    supportingContent = {
                        Text(
                            when (engine) {
                                PlayerEngine.MPV -> "Best for anime: styled subtitles, more codecs"
                                PlayerEngine.EXOPLAYER -> "Lighter, best Android integration"
                            }
                        )
                    },
                ) { Text(engine.label) }
            }
            Text(
                "Switching keeps your position. Defaults per content type are in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}

/** Everything that isn't needed every time. Each line says what it's set to. */
@Composable
internal fun MoreSheet(engine: PlayerEngine, speed: Float, sleepLeftMs: Long?, sleepOn: Boolean, inRoom: Boolean, canSwitch: Boolean, hasStreams: Boolean, onOpen: (Sheet) -> Unit, onDismiss: () -> Unit) {
    PlayerSheet("More", onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (hasStreams) item { MoreRow(Icons.Rounded.Layers, "Switch stream", "") { onOpen(Sheet.STREAMS) } }
            item { MoreRow(Icons.Rounded.Speed, "Playback speed", if (speed == 1f) "Normal" else speedLabel(speed)) { onOpen(Sheet.SPEED) } }
            item { MoreRow(Icons.Rounded.Bedtime, "Sleep timer", if (sleepLeftMs != null) "${sleepLeftMs / 60_000 + 1} min left" else if (sleepOn) "On" else "Off") { onOpen(Sheet.SLEEP) } }
            item { MoreRow(Icons.Rounded.Groups, "Watch Together", if (inRoom) "In a room" else "Off") { onOpen(Sheet.TOGETHER) } }
            if (canSwitch) item { MoreRow(Icons.Rounded.CastConnected, "Switch device", "This phone") { onOpen(Sheet.PLAY_ON) } }
            item { MoreRow(Icons.Rounded.SwapHoriz, "Player", engine.label) { onOpen(Sheet.ENGINE) } }
        }
    }
}

@Composable
private fun MoreRow(icon: ImageVector, label: String, value: String, onClick: () -> Unit) = ListItem(
    onClick = onClick,
    leadingContent = { Icon(icon, null) },
    trailingContent = { Text(value, style = MaterialTheme.typography.bodyMedium) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
) { Text(label) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    GlassSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        content()
    }
}
