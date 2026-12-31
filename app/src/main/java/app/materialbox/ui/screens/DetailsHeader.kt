package app.materialbox.ui.screens

import app.materialbox.ui.components.SmallButton
import androidx.compose.foundation.layout.Column
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.ui.components.backIcon
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Tune
import app.materialbox.ui.veil
import app.materialbox.ui.components.left
import app.materialbox.ui.components.RoundButton
import app.materialbox.ui.components.MainButton
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.player.Episodes

/** What the page's Play button starts. */
internal class PlayTarget(val episode: EpisodeItem, val label: String, val shortLabel: String, val progress: Float?, val left: String?)

/** Movie, the episode being watched, the next unwatched one, or the first. */
internal fun playTarget(details: Details, resume: WatchEntry?, watched: Set<String>): PlayTarget? {
    val all = details.seasons.flatMap { it.episodes }
    val episode = details.movie ?: all.firstOrNull { it.videoId == resume?.videoId }
        ?: nextUnwatched(details, watched) ?: all.firstOrNull() ?: return null
    val entry = resume?.takeIf { it.videoId == episode.videoId && it.positionMs > 0 }
    val verb = if (entry != null) "Resume" else "Play"
    return PlayTarget(
        episode = episode,
        label = if (details.movie == null) "$verb ${Episodes.label(details, episode)}" else verb,
        shortLabel = verb,
        progress = entry?.takeIf { it.durationMs > 0 }?.progress,
        left = entry?.left(),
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
    /** Draws the glass it floats on. */
    glass: Modifier,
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
            Modifier.width(width).height(HEADER_HEIGHT).then(glass),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(HEADER_HEIGHT)) {
                Icon(backIcon(), "Back", Modifier.size(if (LocalLiquidGlass.current) 21.dp else 24.dp))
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
                        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface),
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

/** Play, and round buttons for the rest. */
@Composable
internal fun DetailsActions(
    target: PlayTarget?,
    onWatchlist: Boolean,
    onPlay: (EpisodeItem) -> Unit,
    onToggleWatchlist: () -> Unit,
    onChooseStream: ((EpisodeItem) -> Unit)?,
    onPlayOnTv: ((EpisodeItem) -> Unit)?,
    modifier: Modifier = Modifier,
    /** Its music in MB Music, when that's on this phone. */
    onSoundtrack: (() -> Unit)? = null,
    /** The book it comes from in MB Books, once that found one. */
    onBook: (() -> Unit)? = null,
) = Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (target != null) MainButton(target.label, { onPlay(target.episode) }, Modifier.weight(1f, fill = false), Icons.Rounded.PlayArrow)
        RoundButton(
            if (onWatchlist) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
            if (onWatchlist) "Remove from watchlist" else "Add to watchlist", onToggleWatchlist, on = onWatchlist,
        )
        if (target != null && onChooseStream != null) RoundButton(Icons.Rounded.Tune, "Choose quality", { onChooseStream(target.episode) })
        if (target != null && onPlayOnTv != null) RoundButton(Icons.Rounded.Tv, "Play on TV", { onPlayOnTv(target.episode) })
    }
    if (onSoundtrack != null || onBook != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onBook != null) SmallButton(Icons.AutoMirrored.Rounded.MenuBook, "Read the book", onBook)
        if (onSoundtrack != null) SmallButton(Icons.Rounded.MusicNote, "Soundtrack", onSoundtrack)
    }
}

/** One site's score: the number large, the site under it in its own colour. */
@Composable
internal fun RatingTile(source: String, value: String, accent: Color) {
    Column(
        Modifier
            .background(veil(0.1f), RoundedCornerShape(20.dp))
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
