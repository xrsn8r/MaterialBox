package app.materialbox.ui.components

import app.materialbox.ui.GlassSheet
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import app.materialbox.data.EpisodeMark

private val EpisodeMark.icon: ImageVector get() = when (kind) {
    EpisodeMark.Kind.WATCHED -> Icons.Rounded.CheckCircle
    EpisodeMark.Kind.UNWATCHED -> Icons.Rounded.RadioButtonUnchecked
    EpisodeMark.Kind.UP_TO_HERE -> Icons.Rounded.VerticalAlignTop
    EpisodeMark.Kind.SEASON_WATCHED -> Icons.Rounded.DoneAll
    EpisodeMark.Kind.SEASON_UNWATCHED -> Icons.Rounded.RemoveDone
}

/** Bottom sheet of [episodeMarks] for a long-pressed episode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeActionsSheet(
    title: String,
    about: String?,
    marks: List<EpisodeMark>,
    onMark: (EpisodeMark) -> Unit,
    onDismiss: () -> Unit,
) {
    GlassSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            if (!about.isNullOrBlank()) Text(
                about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 8, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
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
