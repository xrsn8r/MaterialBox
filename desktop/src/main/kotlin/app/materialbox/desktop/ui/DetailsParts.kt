package app.materialbox.desktop.ui

import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.Person
import app.materialbox.data.model.RelatedTitle
import app.materialbox.ui.veil
import androidx.compose.foundation.shape.GenericShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.onClick
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import app.materialbox.data.EpisodeMark
import app.materialbox.data.DownloadStatus
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import coil3.compose.AsyncImage
import androidx.compose.ui.graphics.FilterQuality

/** Cast, the film's series, similar titles and facts. */
@Composable
internal fun MoreAbout(d: Details, extra: ExtraInfo, onRelated: (RelatedTitle) -> Unit) {
    @Composable
    fun related(title: String, list: List<RelatedTitle>) {
        if (list.isEmpty()) return
        Spacer(Modifier.height(24.dp))
        ScrollRow(title, list, key = { it.tmdbId }) { t -> PosterCard(t.preview(), onRest = {}) { onRelated(t) } }
    }
    val cast = extra.cast.distinctBy { it.name + it.role }.take(24)
    if (cast.isNotEmpty()) {
        Spacer(Modifier.height(24.dp))
        ScrollRow("Cast", cast, key = { it.name + it.role }) { CastCard(it) }
    }
    related(extra.collectionName ?: "Collection", extra.collection)
    related("More like this", extra.similar)
    val facts = listOfNotNull(
        extra.directors.takeIf { it.isNotEmpty() }?.let { "Directed by" to it.joinToString() },
        extra.creators.takeIf { it.isNotEmpty() }?.let { "Created by" to it.joinToString() },
        extra.writers.takeIf { it.isNotEmpty() }?.let { "Written by" to it.take(4).joinToString() },
    ) + extra.facts + listOfNotNull(extra.companies.takeIf { it.isNotEmpty() }?.let { "Production" to it.take(3).joinToString { c -> c.name } })
    if (facts.isNotEmpty()) Column(Modifier.padding(horizontal = PageMargin, vertical = 24.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(if (d.movie != null) "Movie details" else "Show details", Modifier.padding(bottom = 4.dp))
        facts.forEach { (label, value) ->
            Row {
                Text(label, Modifier.width(180.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, Modifier.weight(1f))
            }
        }
    }
}

/** The nine-sided cookie people have on the phone and TV, which Compose for desktop doesn't include. */
private val PersonShape = GenericShape { size, _ ->
    for (i in 0 until 180) {
        val a = i / 180f * 2f * PI.toFloat()
        val r = size.minDimension / 2f * (0.94f + 0.06f * cos(9f * a))
        val x = size.width / 2f + r * sin(a); val y = size.height / 2f - r * cos(a)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

@Composable
private fun CastCard(person: Person) = Column(Modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(92.dp).clip(PersonShape).background(veil()), Alignment.Center) {
        if (person.photo != null) AsyncImage(person.photo, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.High, contentScale = ContentScale.Crop)
        else Text(person.name.split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString(""), style = MaterialTheme.typography.titleMedium)
    }
    Spacer(Modifier.height(8.dp))
    Text(person.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    person.role?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeCard(
    ep: EpisodeItem, d: Details, done: Boolean, progress: Float?, download: DownloadStatus?,
    marks: List<EpisodeMark>, onMark: (EpisodeMark) -> Unit, onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // Right-click opens the same menu as the ⋮ button.
    Column(Modifier.width(248.dp).onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary)) { menu = true }) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).card(scale = 1.05f, onClick = onClick).background(veil())) {
            AsyncImage(ep.thumbnail ?: d.background, null, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (done) Icon(Icons.Rounded.CheckCircle, "Watched", Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape), tint = Color.White)
            if (progress != null && progress > 0f && !done) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${ep.number}. ${ep.title}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (download != null) DownloadBadge(download)
            Box {
                IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Rounded.MoreVert, "Episode options", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                DropdownMenu(menu, onDismissRequest = { menu = false }, shape = MaterialTheme.shapes.large) {
                    marks.forEach { mark ->
                        DropdownMenuItem(
                            text = { Text(if (mark.episodes.size > 1) "${mark.label} (${mark.episodes.size})" else mark.label) },
                            leadingIcon = { Icon(if (mark.watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null) },
                            onClick = { menu = false; onMark(mark) },
                        )
                    }
                }
            }
        }
        ep.overview?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** A small tick for a downloaded episode, or a ring while it downloads. */
@Composable
private fun DownloadBadge(st: DownloadStatus) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        st.state == DownloadStatus.State.DONE -> Icon(Icons.Rounded.DownloadDone, "Downloaded", Modifier.size(18.dp), tint = tint)
        st.active -> CircularProgressIndicator(progress = { st.progress }, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}
