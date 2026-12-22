package app.materialbox.ui.screens

import app.materialbox.ui.components.selectedColors
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.player.Episodes
import app.materialbox.ui.frosted
import dev.chrisbanes.haze.HazeState

/** What the page's Play button starts. */
internal class PlayTarget(val episode: EpisodeItem, val label: String, val shortLabel: String, val progress: Float?, val left: String?)

/** Movie, the episode being watched, the next unwatched one, or the first. */
internal fun playTarget(details: Details, resume: WatchEntry?, watched: Set<String>): PlayTarget? {
    val all = details.seasons.flatMap { it.episodes }
    val episode = details.movie ?: all.firstOrNull { it.videoId == resume?.videoId }
        ?: nextUnwatched(details, watched) ?: all.firstOrNull() ?: return null
    val entry = resume?.takeIf { it.videoId == episode.videoId && it.positionMs > 0 }
    val verb = if (entry != null) "Resume" else "Play"
    val minutes = entry?.takeIf { it.durationMs > 0 }?.let { (it.durationMs - it.positionMs) / 60_000 }
    return PlayTarget(
        episode = episode,
        label = if (details.movie == null) "$verb  ·  ${Episodes.label(details, episode)}" else verb,
        shortLabel = verb,
        progress = entry?.takeIf { it.durationMs > 0 }?.progress,
        left = minutes?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min left" else "$it min left" },
    )
}

/**
 * The back button, floating on glass. Once the artwork has scrolled away it stretches into a bar
 * with the title and a Play button, so both stay in reach.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DetailsHeader(
    title: String,
    list: LazyListState,
    haze: HazeState,
    play: PlayTarget?,
    onBack: () -> Unit,
    onPlay: (EpisodeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val threshold = with(LocalDensity.current) { HEADER_AFTER.toPx() }
    val open by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > threshold } }
    val p by animateFloatAsState(if (open) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "header")
    BoxWithConstraints(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val width = HEADER_HEIGHT + (maxWidth - HEADER_HEIGHT) * p.coerceIn(0f, 1f)
        Row(
            Modifier.width(width).height(HEADER_HEIGHT).frosted(haze),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(HEADER_HEIGHT)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
            }
            if (p > 0.05f) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).graphicsLayer { alpha = (p * 2f - 1f).coerceIn(0f, 1f) },
                )
                if (play != null && p > 0.5f) {
                    Button(
                        onClick = { onPlay(play.episode) },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                        modifier = Modifier.padding(horizontal = 8.dp).height(40.dp).graphicsLayer { alpha = (p * 2f - 1f).coerceIn(0f, 1f) },
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(play.shortLabel, maxLines = 1)
                    }
                }
            }
        }
    }
}

private val HEADER_HEIGHT = 56.dp
private val HEADER_AFTER = 340.dp

/** The big Play button (with how far you got), and the smaller actions joined up under it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DetailsActions(
    target: PlayTarget?,
    onWatchlist: Boolean,
    onPlay: (EpisodeItem) -> Unit,
    onToggleWatchlist: () -> Unit,
    onChooseStream: ((EpisodeItem) -> Unit)?,
    onPlayOnTv: ((EpisodeItem) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (target != null) {
            Button(
                onClick = { onPlay(target.episode) },
                shapes = ButtonDefaults.shapes(CircleShape, RoundedCornerShape(20.dp)),
                contentPadding = PaddingValues(horizontal = 24.dp),
                modifier = Modifier.fillMaxWidth().height(72.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f, fill = target.progress != null), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(target.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        target.left?.let {
                            Spacer(Modifier.width(12.dp))
                            Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                    target.progress?.let { done ->
                        val on = MaterialTheme.colorScheme.onPrimary
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(on.copy(alpha = 0.3f))) {
                            Box(Modifier.fillMaxWidth(done.coerceIn(0f, 1f)).fillMaxHeight().background(on, CircleShape))
                        }
                    }
                }
            }
        }
        class Action(val icon: ImageVector, val label: String, val on: Boolean = false, val onClick: () -> Unit)
        val actions = buildList {
            add(Action(if (onWatchlist) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, if (onWatchlist) "Saved" else "Watchlist", onWatchlist, onToggleWatchlist))
            if (target != null && onChooseStream != null) add(Action(Icons.AutoMirrored.Rounded.List, "Streams") { onChooseStream(target.episode) })
            if (target != null && onPlayOnTv != null) add(Action(Icons.Rounded.Tv, "Play on TV") { onPlayOnTv(target.episode) })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            actions.forEachIndexed { i, a ->
                ToggleButton(
                    colors = selectedColors(),
                    checked = a.on,
                    onCheckedChange = { a.onClick() },
                    shapes = when {
                        actions.size == 1 -> ToggleButtonDefaults.shapesFor(52.dp)
                        i == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        i == actions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(a.icon, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Year, runtime, age rating and seasons, as small pills. */
@Composable
internal fun FactPills(facts: List<String>, modifier: Modifier = Modifier) {
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(facts.size) { i ->
            Text(
                facts[i],
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** One site's score: the number large, the site under it in its own colour. */
@Composable
internal fun RatingTile(source: String, value: String, accent: Color) {
    Column(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
            .widthIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).background(accent, CircleShape))
            Text(source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Season picker: the current season is filled, and buttons change shape as they're pressed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SeasonPicker(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(labels.size) { i ->
            ToggleButton(colors = selectedColors(), checked = i == selected, onCheckedChange = { onSelect(i) }, shapes = ToggleButtonDefaults.shapesFor(52.dp)) { Text(labels[i]) }
        }
    }
}
