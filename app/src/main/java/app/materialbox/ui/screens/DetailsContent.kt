package app.materialbox.ui.screens

import app.materialbox.ui.components.Pick
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import app.materialbox.player.Episodes
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.automirrored.rounded.List
import kotlinx.coroutines.flow.filter
import app.materialbox.ui.components.PosterCard
import app.materialbox.data.model.RelatedTitle
import app.materialbox.data.model.ScoreRating
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.Trailer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import kotlinx.coroutines.flow.first
import android.content.ActivityNotFoundException

/** Which part of the page is open, when it isn't a season. */
private const val ABOUT = -1

/** Episodes before the one you're on that stay visible. */
private const val BEFORE = 2

@Composable
internal fun DetailsContent(
    details: Details,
    list: LazyListState,
    extra: ExtraInfo,
    backdrop: String?,
    logo: String?,
    resume: WatchEntry?,
    watched: Set<String>,
    downloaded: Set<String>,
    onWatchlist: Boolean,
    onToggleWatchlist: () -> Unit,
    ratings: List<ScoreRating>,
    onRelated: (RelatedTitle) -> Unit,
    onToggleWatched: (EpisodeItem) -> Unit,
    onEpisode: (EpisodeItem) -> Unit,
    /** With one-tap play on: open the stream list instead of playing straight away. */
    onChooseStream: ((EpisodeItem) -> Unit)? = null,
    /** Shown when a TV is online: plays this episode there instead. */
    onPlayOnTv: ((EpisodeItem) -> Unit)? = null,
    onSoundtrack: (() -> Unit)? = null,
    onBook: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var seasonIndex by rememberSaveable(details.item.id) {
        mutableIntStateOf(
            // Open on the season of the last-watched episode, else the first real season.
            details.seasons.indexOfFirst { s -> s.episodes.any { it.videoId == resume?.videoId } }
                .takeIf { it >= 0 }
                ?: details.seasons.indexOfFirst { it.number > 0 }.coerceAtLeast(0)
        )
    }
    val season = details.seasons.getOrNull(seasonIndex).takeIf { details.movie == null }
    // A long season opens near the episode you're on, with the earlier ones a tap away.
    var fromStart by rememberSaveable(details.item.id, seasonIndex) { mutableStateOf(false) }
    val episodes = season?.episodes.orEmpty()
    val at = episodes.indexOfFirst { it.videoId == resume?.videoId }
    val earlier = if (fromStart || at <= BEFORE + 1) 0 else at - BEFORE
    val target = playTarget(details, resume, watched)
    fun openTrailer(t: Trailer) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(t.url)))
        } catch (_: ActivityNotFoundException) {
            // No browser or YouTube app; nothing sensible to do.
        }
    }

    LazyColumn(
        state = list,
        contentPadding = PaddingValues(bottom = 32.dp),
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
    ) {
        val seasons = details.seasons.count { it.number > 0 }.takeIf { details.movie == null && it > 1 }
        // MDBList's IMDb score replaces the addon's when both exist.
        val imdb = ratings.firstOrNull { it.source == "IMDb" } ?: details.rating?.let { ScoreRating("IMDb", it, 0xFFF5C518) }
        item(key = "top") {
            TitleTop(
                details.item, backdrop, logo,
                lit = listOfNotNull(target?.left),
                facts = listOfNotNull(
                    details.year, seasons?.let { "$it seasons" } ?: details.runtime, imdb?.let { "IMDb ${it.value}" },
                    details.genres.take(2).joinToString(", ").ifBlank { null },
                ),
                about = details.description ?: extra.overview,
            )
        }
        item(key = "actions") {
            DetailsActions(
                target = target,
                onWatchlist = onWatchlist,
                onPlay = onEpisode,
                onToggleWatchlist = onToggleWatchlist,
                onChooseStream = onChooseStream,
                onPlayOnTv = onPlayOnTv,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 18.dp),
                onSoundtrack = onSoundtrack,
                onBook = onBook,
            )
        }

        if (season != null || seasonIndex == ABOUT) item(key = "seasons") {
            LazyRow(
                Modifier.padding(top = 26.dp, bottom = 10.dp),
                state = rememberLazyListState(seasonIndex.coerceAtLeast(0)),
                contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(details.seasons.size) { i ->
                    Pick(if (details.seasons.size == 1) "Episodes" else details.seasons[i].label, i == seasonIndex, { seasonIndex = i })
                }
                item { Pick("Details", seasonIndex == ABOUT, { seasonIndex = ABOUT }) }
            }
        }
        if (season != null) {
            if (earlier > 0) item(key = "earlier") {
                TextButton({ fromStart = true }, Modifier.padding(horizontal = 8.dp)) { Text("Show $earlier earlier episodes") }
            }
            items(episodes.drop(earlier), key = { it.videoId }) { ep ->
                val entry = resume?.takeIf { it.videoId == ep.videoId }
                EpisodeLine(
                    ep, entry, watched = ep.videoId in watched, downloaded = ep.videoId in downloaded, next = ep.videoId == target?.episode?.videoId,
                    runtime = details.runtime, onClick = { onEpisode(ep) }, onLongClick = { onToggleWatched(ep) },
                    onDownload = { (onChooseStream ?: onEpisode)(ep) },
                )
            }
            return@LazyColumn
        }

        val scores = listOfNotNull(imdb, extra.tmdbScore?.let { ScoreRating("TMDB", "$it%", 0xFF01B4E4) }) + ratings.filter { it.source != "IMDb" }
        if (scores.isNotEmpty()) item {
            LazyRow(
                Modifier.padding(top = 20.dp, bottom = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { items(scores.size) { i -> scores[i].let { RatingTile(it.source, it.value, Color(it.accent)) } } }
        }

        extra.tagline?.let { tagline ->
            item {
                Text(
                    tagline,
                    style = MaterialTheme.typography.titleMedium,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }

        // Credits lines.
        val creditLines = listOfNotNull(
            extra.directors.takeIf { it.isNotEmpty() }?.let { (if (it.size > 1) "Directors" else "Director") to it },
            extra.creators.takeIf { it.isNotEmpty() }?.let { "Created by" to it },
            extra.writers.takeIf { it.isNotEmpty() }?.let { (if (it.size > 1) "Writers" else "Writer") to it },
        )
        if (creditLines.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    creditLines.forEach { (label, names) -> LabelValue(label, names.take(3).joinToString()) }
                }
            }
        }

        if (extra.cast.isNotEmpty()) {
            item { SectionHeader("Cast") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(extra.cast.distinctBy { it.name + it.role }, key = { _, it -> it.name + it.role }) { i, it -> CastMember(it) }
                }
            }
        }

        if (extra.trailers.isNotEmpty()) {
            item { SectionHeader("Trailers & videos") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(extra.trailers.distinctBy { it.youtubeId }, key = { it.youtubeId }) { TrailerCard(it, onClick = { openTrailer(it) }) }
                }
            }
        }

        if (extra.collection.isNotEmpty()) {
            item { SectionHeader(extra.collectionName ?: "Collection") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(extra.collection.distinctBy { it.tmdbId }, key = { "c" + it.tmdbId }) { t -> PosterCard(t.preview(), onClick = { onRelated(t) }) }
                }
            }
        }

        if (extra.similar.isNotEmpty()) {
            item { SectionHeader("More like this") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(extra.similar.distinctBy { it.tmdbId }, key = { "s" + it.tmdbId }) { t -> PosterCard(t.preview(), onClick = { onRelated(t) }) }
                }
            }
        }

        if (extra.companies.isNotEmpty()) {
            item { SectionHeader("Production") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(extra.companies.distinctBy { it.name }, key = { it.name }) { CompanyCard(it) }
                }
            }
        }

        if (extra.facts.isNotEmpty() || extra.certification != null) {
            item { SectionHeader(if (details.movie != null) "Movie details" else "Show details") }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    (listOfNotNull(extra.certification?.let { "Rated" to it }) + extra.facts).forEach { (label, value) -> LabelValue(label, value) }
                }
            }
        }
    }
}

/** 1:02:03 or 23:41. */
internal fun formatClock(ms: Long): String {
    val t = ms / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
