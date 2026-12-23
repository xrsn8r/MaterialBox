package app.materialbox.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.player.TrackInfo
import app.materialbox.player.TrackMatcher
import app.materialbox.player.TrackType
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

/**
 * Audio, subtitles and how they look, side by side at the top of the screen so the subtitles stay in
 * view underneath. Opens on the subtitles in use and stays until Back.
 */
@Composable
internal fun TvTrackMenu(
    audio: List<TrackInfo>,
    subtitles: List<TrackInfo>,
    sizePercent: Int,
    delayMs: Long,
    onPick: (TrackType, TrackInfo?) -> Unit,
    onSize: (Int) -> Unit,
    onDelay: (Long) -> Unit,
) {
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.92f), 0.8f to Color.Black.copy(alpha = 0.8f), 1f to Color.Transparent))
            // The remote stays in the menu until Back.
            .focusProperties { onExit = { cancelFocusChange() } }.focusGroup(),
    ) {
        Row(
            Modifier.padding(start = TvSideMargin, end = TvSideMargin, top = TvTopMargin, bottom = 48.dp).height(300.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Tracks("Audio", audio, Modifier.weight(1f), start = subtitles.isEmpty()) { onPick(TrackType.AUDIO, it) }
            Tracks("Subtitles", if (subtitles.isEmpty()) emptyList() else listOf(null) + subtitles, Modifier.weight(1f), start = true) { onPick(TrackType.SUBTITLE, it) }
            Column(Modifier.weight(0.8f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Subtitle size", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Stepper("$sizePercent%", "Smaller", "Bigger", { onSize((sizePercent - 10).coerceAtLeast(50)) }, { onSize((sizePercent + 10).coerceAtMost(200)) })
                Text("Subtitle timing", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.padding(top = 16.dp))
                Stepper(timing(delayMs), "Earlier", "Later", { onDelay((delayMs - 250).coerceAtLeast(-10_000)) }, { onDelay((delayMs + 250).coerceAtMost(10_000)) })
            }
        }
    }
}

/** "On time", "0.5 s later". */
internal fun timing(delayMs: Long) = when {
    delayMs == 0L -> "On time"
    else -> String.format(Locale.US, "%.2f", abs(delayMs) / 1000.0).removeSuffix("0") + " s " + if (delayMs > 0) "later" else "earlier"
}

@Composable
private fun Tracks(title: String, rows: List<TrackInfo?>, modifier: Modifier, start: Boolean, onPick: (TrackInfo?) -> Unit) {
    // Off is in use when no track is.
    fun inUse(t: TrackInfo?) = t?.selected ?: rows.none { it?.selected == true }
    val opening = remember { rows.indexOfFirst(::inUse).coerceAtLeast(0) }
    val list = rememberLazyListState((opening - 1).coerceAtLeast(0))
    val focus = remember { FocusRequester() }
    if (start) LaunchedEffect(Unit) { delay(50); runCatching { focus.requestFocus() } }
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White)
        if (rows.isEmpty()) Text("None in this video", style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = 12.dp))
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
            itemsIndexed(rows, key = { _, t -> t?.id ?: "off" }) { i, t ->
                val (name, detail) = t?.let(TrackMatcher::describe) ?: ("Off" to null)
                Choice(name, detail, inUse(t), if (i == opening) Modifier.focusRequester(focus) else Modifier) { onPick(t) }
            }
        }
    }
}

@Composable
private fun Choice(name: String, detail: String?, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val ink = when { focused -> Color.Black; on -> cs.onSecondaryContainer; else -> Color.White }
    Row(
        modifier.fillMaxWidth()
            .semantics { selected = on }
            .tvFocus(MaterialTheme.shapes.medium, scale = 1.02f, onFocus = { focused = it }, onClick = onClick)
            .background(when { focused -> Color.White; on -> cs.secondaryContainer; else -> Color.White.copy(alpha = 0.08f) }, MaterialTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (on) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = ink)
    }
}

@Composable
private fun Stepper(value: String, less: String, more: String, onLess: () -> Unit, onMore: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        StepButton(Icons.Rounded.Remove, less, onLess)
        Text(value, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
        StepButton(Icons.Rounded.Add, more, onMore)
    }
}

@Composable
private fun StepButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.size(44.dp).tvFocus(CircleShape, scale = 1.08f, onFocus = { focused = it }, onClick = onClick)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = if (focused) Color.Black else Color.White) }
}
