package app.materialbox.tv

import app.materialbox.player.isSameAs
import app.materialbox.ui.LocalPageLight
import androidx.compose.ui.draw.drawBehind
import app.materialbox.player.Episodes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.StreamInfo
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.StreamOption
import app.materialbox.ui.components.UiState
import androidx.compose.foundation.shape.CircleShape
import app.materialbox.data.StreamRepository

/** Streams for one episode, in a panel over the right of the page. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun StreamPanel(
    details: Details,
    episode: EpisodeItem,
    state: UiState<StreamRepository.Result>,
    noAddons: Boolean,
    onPick: (StreamOption) -> Unit,
    /** Marked in the list, when switching from it. */
    playing: StreamOption? = null,
) {
    val light = LocalPageLight.current
    Box(Modifier.fillMaxSize().drawBehind {
        val bg = light?.now?.page ?: Color.Black
        drawRect(Brush.horizontalGradient(0f to bg.copy(alpha = 0.4f), 0.45f to bg.copy(alpha = 0.92f), 0.6f to bg))
    }) {
        Column(
            Modifier.align(Alignment.CenterEnd).width(460.dp).fillMaxHeight()
                .padding(top = TvTopMargin, end = TvSideMargin, bottom = TvTopMargin),
        ) {
            Text(
                if (details.movie != null) details.item.title else "${Episodes.label(details, episode)} · ${episode.title}",
                style = MaterialTheme.typography.titleLarge, maxLines = 2,
            )
            Spacer(Modifier.height(12.dp))
            when {
                noAddons -> Text("No addons installed for this profile.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                state is UiState.Loading -> Text("Finding streams…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                state is UiState.Error -> Text(state.message, color = MaterialTheme.colorScheme.error)
                state is UiState.Ready -> {
                    val options = state.data.options.filter { it.playable }
                    if (options.isEmpty()) {
                        Text("No playable streams found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val first = remember { FocusRequester() }
                        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                        val showAddon = options.map { it.addonName }.distinct().size > 1
                        LazyColumn(
                            Modifier.focusRestorer(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                        ) {
                            items(options.size) { i ->
                                StreamRow(options[i], showAddon, options[i].isSameAs(playing), if (i == 0) Modifier.focusRequester(first) else Modifier) { onPick(options[i]) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamRow(option: StreamOption, showAddon: Boolean, playing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val info = remember(option) { StreamInfo.of(option) }
    var focused by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .tvFocus(MaterialTheme.shapes.large, scale = 1.02f, onFocus = { focused = it }, onClick = onClick)
            .background(if (focused) Color.White.copy(alpha = 0.2f) else tvFill(), MaterialTheme.shapes.large)
            .heightIn(min = 64.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            info.quality ?: "—",
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            color = cs.onSurface,
            modifier = Modifier.background(Color.White.copy(alpha = 0.12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(info.title ?: option.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tags = (if (playing) listOf("Playing now") else emptyList()) + (if (showAddon) listOf(option.addonName) else emptyList()) + info.tags
            if (tags.isNotEmpty()) {
                Text(tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
