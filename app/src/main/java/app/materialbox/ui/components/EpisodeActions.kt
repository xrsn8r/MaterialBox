package app.materialbox.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import app.materialbox.data.model.EpisodeItem

/** What a long-press on an episode can mark, as the episodes affected and watched or not. */
data class EpisodeMark(val label: String, val icon: ImageVector, val episodes: List<EpisodeItem>, val watched: Boolean)

/** The marking options for [episode] in [season] (its episodes), given which are [watched] (video IDs). */
fun episodeMarks(episode: EpisodeItem, season: List<EpisodeItem>, watched: Set<String>): List<EpisodeMark> {
    val isWatched = episode.videoId in watched
    val upTo = season.filter { it.number <= episode.number }
    val marks = mutableListOf(
        if (isWatched) EpisodeMark("Mark as unwatched", Icons.Rounded.RadioButtonUnchecked, listOf(episode), false)
        else EpisodeMark("Mark as watched", Icons.Rounded.CheckCircle, listOf(episode), true)
    )
    if (upTo.size > 1 && upTo.any { it.videoId !in watched }) {
        marks += EpisodeMark("Mark watched up to here", Icons.Rounded.VerticalAlignTop, upTo, true)
    }
    if (season.size > 1 && season.any { it.videoId !in watched }) {
        marks += EpisodeMark("Mark season watched", Icons.Rounded.DoneAll, season, true)
    }
    if (season.size > 1 && season.count { it.videoId in watched } > if (isWatched) 1 else 0) {
        marks += EpisodeMark("Mark season unwatched", Icons.Rounded.RemoveDone, season, false)
    }
    return marks
}

/** Bottom sheet of [episodeMarks] for a long-pressed episode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeActionsSheet(
    title: String,
    marks: List<EpisodeMark>,
    onMark: (EpisodeMark) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            marks.forEach { mark ->
                ListItem(
                    headlineContent = { Text(mark.label) },
                    supportingContent = if (mark.episodes.size > 1) {
                        { Text("${mark.episodes.size} episodes") }
                    } else null,
                    leadingContent = { Icon(mark.icon, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onMark(mark); onDismiss() },
                )
            }
        }
    }
}
