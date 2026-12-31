package app.materialbox.tv

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.toShape
import app.materialbox.ui.PersonShape
import app.materialbox.player.Episodes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import coil3.compose.AsyncImage
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextAlign
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.Person
import app.materialbox.data.model.RelatedTitle

@Composable
internal fun SeasonChip(label: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Text(
        label,
        color = when { focused -> cs.surface; selected -> cs.onSecondaryContainer; else -> cs.onSurfaceVariant },
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier
            .tvFocus(CircleShape, scale = 1.05f, onFocus = { focused = it }, onClick = onClick)
            .background(when { focused -> cs.onSurface; selected -> cs.secondaryContainer; else -> tvFill() }, CircleShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
internal fun EpisodeCard(details: Details, ep: EpisodeItem, isWatched: Boolean, progress: Float?, onClick: () -> Unit) {
    Column(Modifier.width(196.dp)) {
        Box(
            Modifier.width(196.dp).height(110.dp)
                .tvFocus(glow = true, onClick = onClick)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            val art = ep.thumbnail ?: details.background
            if (art != null) AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (isWatched) {
                Icon(Icons.Rounded.CheckCircle, "Watched", tint = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(22.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape))
            }
            if (progress != null && progress > 0.02f) {
                ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(Episodes.label(details, ep), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(ep.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TvSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = TvSideMargin, top = 28.dp, bottom = 10.dp),
    )
}

/** Cast, crew, related titles and facts: the same TMDB/addon data the phone shows, sized for a TV. */
@Composable
internal fun TvExtraSections(details: Details, extra: ExtraInfo, onRelated: (RelatedTitle) -> Unit) {
    val crew = buildList {
        if (extra.directors.isNotEmpty()) add("Directed by" to extra.directors.joinToString(", "))
        if (extra.creators.isNotEmpty()) add("Created by" to extra.creators.joinToString(", "))
        if (extra.writers.isNotEmpty()) add("Written by" to extra.writers.take(4).joinToString(", "))
    }
    if (extra.cast.isNotEmpty()) {
        TvSectionTitle("Cast")
        LazyRow(
            Modifier.focusRestorer(),
            contentPadding = PaddingValues(horizontal = TvSideMargin, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(extra.cast.distinctBy { it.name + it.role }.take(20), key = { it.name + it.role }) { person -> CastCard(person) }
        }
    }
    if (extra.collection.isNotEmpty()) {
        TvSectionTitle(extra.collectionName ?: "Collection")
        RelatedRow(extra.collection, onRelated)
    }
    if (extra.similar.isNotEmpty()) {
        TvSectionTitle("More like this")
        RelatedRow(extra.similar, onRelated)
    }
    val facts = crew + extra.facts + listOfNotNull(
        extra.companies.takeIf { it.isNotEmpty() }?.let { "Production" to it.take(3).joinToString(", ") { c -> c.name } },
    )
    if (facts.isNotEmpty()) {
        TvSectionTitle(if (details.movie != null) "Movie details" else "Show details")
        // Focusable so the remote can scroll down to it.
        Column(
            Modifier.padding(horizontal = TvSideMargin).width(720.dp)
                .tvFocus(onClick = {}, shape = MaterialTheme.shapes.large)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            facts.forEach { (label, value) ->
                Row {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(180.dp))
                    Text(value, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun RelatedRow(titles: List<RelatedTitle>, onRelated: (RelatedTitle) -> Unit) {
    LazyRow(
        Modifier.focusRestorer(),
        contentPadding = PaddingValues(horizontal = TvSideMargin, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(titles.distinctBy { it.tmdbId }, key = { it.tmdbId }) { t -> TvPosterCard(t.preview(), onFocus = {}, onClick = { onRelated(t) }) }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun CastCard(person: Person) {
    Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(88.dp).tvFocus(onClick = {}, shape = PersonShape.toShape())
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (person.photo != null) {
                AsyncImage(
                    model = person.photo, contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(person.name.split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString(""), style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(person.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        person.role?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}
