package app.materialbox.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.veil
import app.materialbox.common.attempt
import androidx.compose.foundation.onClick
import androidx.compose.material.icons.rounded.Download
import app.materialbox.data.Downloads
import app.materialbox.player.Episodes
import app.materialbox.data.StreamRanking
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.StreamInfo
import app.materialbox.data.StreamRepository
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.StreamOption
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The streams for an episode, in a panel over the right of the page, as on TV. A click beside it or Esc closes it. */
@Composable
internal fun StreamPicker(nav: Nav, d: Details, ep: EpisodeItem, onDismiss: () -> Unit, onPick: (StreamOption, byHand: Boolean) -> Unit) {
    val c = LocalContainer.current
    val prefs by c.settings.streamPrefs.collectAsState(null)
    var result by remember(ep.videoId) { mutableStateOf<StreamRepository.Result?>(null) }
    var showAll by remember(ep.videoId) { mutableStateOf(false) }
    val offline = remember(ep.videoId) { c.downloads.offline(d.item.id, ep.videoId) }
    var note by remember(ep.videoId) { mutableStateOf<String?>(null) }
    // One-tap play: when on, start the best match straight away; the list only shows if nothing fits.
    var oneTapTried by remember(ep.videoId) { mutableStateOf(false) }
    LaunchedEffect(ep.videoId) { result = c.streams.streams(c.addons.addons.first(), d, ep) }
    LaunchedEffect(result, prefs) {
        val p = prefs ?: return@LaunchedEffect
        if (p.oneTap && offline != null && !oneTapTried) { oneTapTried = true; onPick(offline, false); return@LaunchedEffect }
        val r = result ?: return@LaunchedEffect
        if (oneTapTried) return@LaunchedEffect
        oneTapTried = true
        if (p.oneTap) StreamRanking.pick(r.options, p, c.settings.streamHabit.first())?.let { onPick(it, false) }
    }
    if (prefs?.oneTap == true && !oneTapTried) {
        // Asking the addons can take a while.
        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.BottomCenter) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.inverseOnSurface, strokeWidth = 2.dp)
                    Text("Finding a stream…")
                }
            }
        }
        return
    }
    DisposableEffect(Unit) { nav.over = onDismiss; onDispose { if (nav.over === onDismiss) nav.over = null } }
    val p = prefs ?: return
    val r = result
    StreamPanel(
        title = if (d.movie != null) d.item.title else "${Episodes.label(d, ep)} · ${ep.title}",
        options = r?.let { if (showAll) it.options else StreamRanking.apply(it.options, p) },
        hidden = if (r == null || showAll) 0 else StreamRanking.hiddenCount(r.options, p),
        failed = r?.failedAddons.orEmpty(), offline = offline, note = note,
        onShowAll = { showAll = true }, onDismiss = onDismiss, onPick = onPick,
    ) { o ->
        c.scope.launch {
            note = attempt { c.downloads.enqueue(d, ep, o) }.fold({ "Downloading. Follow it in Library → Downloads." }, { it.message ?: "Couldn't start the download" })
        }
    }
}

/** [options] is null while the addons are still being asked; [hidden] says how many the filters in Settings leave out. */
@Composable
internal fun StreamPanel(
    title: String, options: List<StreamOption>?, hidden: Int, failed: List<String>, offline: StreamOption?, note: String?,
    onShowAll: () -> Unit, onDismiss: () -> Unit, onPick: (StreamOption, byHand: Boolean) -> Unit, onDownload: (StreamOption) -> Unit,
) {
    val light = LocalPageLight.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val plain = MaterialTheme.colorScheme.background
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(shown, enter = fadeIn(), exit = fadeOut()) { Box(
        Modifier.fillMaxSize().drawBehind {
            val bg = light?.now?.page ?: plain
            val edge = size.width - PanelWidth.toPx()
            drawRect(Brush.horizontalGradient(0f to bg.copy(alpha = 0.2f), 0.6f to bg.copy(alpha = 0.85f), 1f to bg, startX = edge - 420.dp.toPx(), endX = edge))
        }.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = onDismiss),
    ) {
        // Clicks in the panel itself stay in it.
        Column(Modifier.align(Alignment.CenterEnd).width(PanelWidth).fillMaxHeight().pointerInput(Unit) { detectTapGestures {} }.padding(top = TopBarHeight, end = PageMargin)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                RoundButton(Icons.Rounded.Close, "Close", size = 36.dp, onClick = onDismiss)
            }
            note?.let { Text(it, Modifier.padding(top = 8.dp), color = quiet) }
            LazyColumn(contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Playable at once, before the addons answer (or without a connection).
                if (offline != null) item { StreamLine({ onPick(offline, false) }, "Saved", "Play the downloaded copy", listOfNotNull(offline.detail)) }
                when {
                    options == null -> item { Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp); Text("Finding streams…", color = quiet) } }
                    options.isEmpty() && hidden > 0 -> item { Text("Your stream filters hide all $hidden streams.", color = quiet) }
                    options.isEmpty() -> item { Text("No playable streams found." + if (failed.isNotEmpty()) " Couldn't reach: ${failed.joinToString()}." else "", color = quiet) }
                }
                val many = options.orEmpty().map { it.addonName }.distinct().size > 1
                items(options.orEmpty()) { o ->
                    val info = remember(o) { StreamInfo.of(o) }
                    val flags = listOfNotNull(
                        info.audioFlags.takeIf { it.isNotEmpty() }?.let { "Audio ${it.joinToString(" ")}" },
                        info.subtitleFlags.takeIf { it.isNotEmpty() }?.let { "Subs ${it.joinToString(" ")}" },
                        info.bitrate, o.addonName.takeIf { many },
                    )
                    StreamLine({ onPick(o, true) }, info.quality ?: "—", info.title ?: o.label, listOf(info.tags.joinToString(" · "), flags.joinToString("   ")).filter { it.isNotBlank() }) {
                        if (Downloads.canDownload(o)) RoundButton(Icons.Rounded.Download, "Download", fill = Color.Transparent) { onDownload(o) }
                    }
                }
                if (hidden > 0) item { PageButton("Show all ($hidden hidden)", onClick = onShowAll) }
            }
        }
    } }
}

@Composable
private fun StreamLine(onClick: () -> Unit, quality: String, title: String, lines: List<String>, action: @Composable () -> Unit = {}) {
    val interaction = remember { MutableInteractionSource() }
    val on = interaction.isOn()
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(veil(if (on) 0.2f else 0.1f))
            .clickable(interaction, null, role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(quality, Modifier.background(veil(0.12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        action()
    }
}
