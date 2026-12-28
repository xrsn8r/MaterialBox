package app.materialbox.ui.screens

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.CheckCircle
import java.time.format.DateTimeFormatter
import java.time.LocalDate
import app.materialbox.ui.components.left
import app.materialbox.ui.components.MediaLine
import app.materialbox.data.WatchEntry
import app.materialbox.ui.PersonShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.toShape
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.font.FontWeight
import app.materialbox.data.model.Company
import app.materialbox.data.model.Person
import app.materialbox.data.model.Trailer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.EpisodeItem
import coil3.compose.AsyncImage

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp),
    )
}

@Composable
internal fun LabelValue(label: String, value: String) {
    Row {
        Text(
            "$label:",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun ExpandableText(text: String, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var overflows by remember { mutableStateOf(false) }
    Column(modifier.animateContentSize()) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (overflows || expanded) {
            Text(
                if (expanded) "Show less" else "Show more",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp).clickable { expanded = !expanded },
            )
        }
    }
}

/** One episode of the season. [next] is the one the page's button plays. */
@Composable
internal fun EpisodeLine(
    episode: EpisodeItem,
    entry: WatchEntry?,
    watched: Boolean,
    downloaded: Boolean,
    next: Boolean,
    runtime: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDownload: () -> Unit,
) {
    MediaLine(
        episode.thumbnail, "${episode.number}. ${episode.title}",
        when {
            entry != null -> entry.left() ?: "Started"
            watched -> "Watched"
            else -> airs(episode.released) ?: runtime
        },
        onClick, progress = entry?.progress, on = next, dim = watched && entry == null,
        onLongClick = onLongClick, longClickLabel = "Watched options",
    ) {
        if (watched && entry == null) Icon(Icons.Rounded.CheckCircle, null, Modifier.padding(end = 10.dp).size(24.dp).graphicsLayer { alpha = 0.7f })
        else if (downloaded) Icon(Icons.Rounded.DownloadDone, "Downloaded", Modifier.padding(end = 10.dp).size(24.dp))
        else IconButton(onDownload) { Icon(Icons.Rounded.Download, "Download episode ${episode.number}", Modifier.size(24.dp)) }
    }
}

/** "Airs 12 Jan" for an episode that isn't out yet. */
private fun airs(released: String?): String? {
    val day = released?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
    return if (day > LocalDate.now()) "Airs ${day.format(DateTimeFormatter.ofPattern("d MMM"))}" else null
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CastMember(person: Person) {
    Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(92.dp).clip(PersonShape.toShape()).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            // Initials show until (or instead of) the photo.
            Text(
                person.name.split(" ").mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (person.photo != null) {
                AsyncImage(
                    model = person.photo,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            person.name,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
        person.role?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun TrailerCard(trailer: Trailer, onClick: () -> Unit) {
    Column(Modifier.width(240.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onClick)) {
        Box(contentAlignment = Alignment.Center) {
            AsyncImage(
                model = trailer.thumbnail,
                contentDescription = trailer.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Box(
                Modifier.size(44.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White) }
        }
        Text(
            trailer.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
        )
        trailer.year?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

@Composable
internal fun CompanyCard(company: Company) {
    // Studio logos are mostly dark-on-transparent, so they sit on a light card like Nuvio's.
    Box(
        Modifier
            .width(150.dp)
            .height(84.dp)
            .clip(MaterialTheme.shapes.large)
            .background(Color(0xFFEDEDED))
            .padding(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        var failed by remember(company.logo) { mutableStateOf(company.logo == null) }
        if (!failed) {
            AsyncImage(
                model = company.logo,
                contentDescription = company.name,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                company.name,
                style = MaterialTheme.typography.titleSmall,
                color = Color(0xFF1F1F1F),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
