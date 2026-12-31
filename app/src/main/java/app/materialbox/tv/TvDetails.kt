package app.materialbox.tv

import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.PageLight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import app.materialbox.ui.ArtworkTheme
import app.materialbox.player.Episodes
import androidx.compose.ui.focus.onFocusChanged
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.player.PlaybackPlanner
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.UiState
import app.materialbox.ui.screens.DetailsViewModel
import kotlinx.coroutines.launch
import app.materialbox.data.resolveRelated
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import app.materialbox.data.model.RelatedTitle
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.components.rememberTmdbArt

@Composable
fun TvDetails(item: MediaItem, onOpen: (MediaItem) -> Unit, onPlay: (PlaybackRequest) -> Unit, onBack: () -> Unit) {
    val light = LocalPageLight.current ?: remember { PageLight() }
    LaunchedEffect(item.id) { light.item = item }
    CompositionLocalProvider(LocalPageLight provides light) {
        ArtworkTheme(light.seed) { DetailsPage(item, light, onOpen, onPlay, onBack) }
    }
}

@Composable
private fun DetailsPage(item: MediaItem, light: PageLight, onOpen: (MediaItem) -> Unit, onPlay: (PlaybackRequest) -> Unit, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val vm = viewModel(key = "tv-" + item.id) { DetailsViewModel(container, item) }
    val state by vm.details.collectAsStateWithLifecycle()
    val streams by vm.streams.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        // What's below the first screen is read over a darker picture.
        TvBackdrop(light, height = 0.9f, dim = { scroll.value / 800f * 0.35f })
        when (val s = state) {
            is UiState.Loading -> TvMessage("Loading…")
            is UiState.Error -> TvMessage("Couldn't load this title", s.message)
            is UiState.Ready -> DetailsBody(
                s.data, vm, light, scroll,
                onPickEpisode = { vm.openStreams(s.data, it) },
                onRelated = { title ->
                    scope.launch {
                        val found = resolveRelated(container.tmdb, container.content, title)
                        if (found != null) onOpen(found)
                        else Toast.makeText(context, "Couldn't find ${title.title} in your addons", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
        streams?.let { sheet ->
            val details = (state as? UiState.Ready)?.data ?: return@let
            BackHandler { vm.closeStreams() }
            StreamPanel(
                details = details,
                episode = sheet.episode,
                state = sheet.state,
                noAddons = sheet.noAddons,
                onPick = { option ->
                    scope.launch {
                        val request = PlaybackPlanner.request(container, details, sheet.episode, option)
                        vm.closeStreams()
                        onPlay(request)
                    }
                },
            )
        }
    }
    BackHandler(enabled = streams == null, onBack = onBack)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DetailsBody(
    details: Details,
    vm: DetailsViewModel,
    light: PageLight,
    scroll: ScrollState,
    onPickEpisode: (EpisodeItem) -> Unit,
    onRelated: (RelatedTitle) -> Unit,
) {
    val tmdb by vm.tmdb.collectAsStateWithLifecycle()
    val ratings by vm.ratings.collectAsStateWithLifecycle()
    val extra = tmdb?.orElse(details.extra) ?: details.extra
    val resume by vm.resume.collectAsStateWithLifecycle()
    val watched by vm.watched.collectAsStateWithLifecycle()
    val onWatchlist by vm.onWatchlist.collectAsStateWithLifecycle()
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }

    val seasons = remember(details) { details.seasons.sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number } }
    // What Play does: resume, else the next episode after a finished one, else the first unwatched.
    val target: Pair<EpisodeItem, String>? = remember(details, resume, watched) {
        details.movie?.let { movie ->
            val r = resume?.takeIf { it.videoId == movie.videoId && it.progress > 0f && it.progress <= 0.95f }
            return@remember movie to (if (r != null) "Resume" else "Play")
        }
        val all = seasons.filter { it.number > 0 }.ifEmpty { seasons }.flatMap { it.episodes.sortedBy { e -> e.number } }
        val r = resume
        val current = r?.let { e -> all.firstOrNull { it.videoId == e.videoId } }
        when {
            current != null && r.progress < 0.95f -> current to "Resume · ${Episodes.label(details, current)}"
            current != null -> Episodes.next(details, current)?.let { it to "Play · ${Episodes.label(details, it)}" }
            else -> (all.firstOrNull { it.videoId !in watched } ?: all.firstOrNull())?.let { it to "Play · ${Episodes.label(details, it)}" }
        }
    }
    // Kept when a refresh brings new episodes.
    var seasonIndex by remember(details.item.id) {
        mutableIntStateOf(seasons.indexOfFirst { s -> s.episodes.any { it.videoId == target?.first?.videoId } }.coerceAtLeast(0))
    }

    LaunchedEffect(details) { light.item = details.item.copy(background = details.background ?: details.item.background) }
    val scrollScope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(top = TvTopMargin + 4.dp, bottom = 40.dp),
    ) {
      // The title, buttons and episodes form the first screen: while focus is anywhere in it the
      // page stays at the top, so the logo and artwork never scroll away.
      Column(Modifier.onFocusChanged { if (it.hasFocus && scroll.value > 0) scrollScope.launch { scroll.animateScrollTo(0) } }) {
        Column(Modifier.padding(start = TvSideMargin).width(480.dp)) {
            val art = rememberTmdbArt(details.item)
            TitleLogo(
                details.item, details.logo ?: details.item.logo ?: art?.logo,
                maxHeight = 96.dp,
                textStyle = MaterialTheme.typography.displaySmall,
                textAlign = TextAlign.Start,
                alignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth(0.8f),
            )
            Spacer(Modifier.height(10.dp))
            val meta = listOfNotNull(details.year, details.runtime, details.rating?.let { "★ $it" }, details.genres.take(3).joinToString(" · ").ifBlank { null })
            Text(meta.joinToString("  •  "), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
            val scores = buildList {
                extra.certification?.let { add(it) }
                extra.tmdbScore?.let { add("TMDB $it%") }
                ratings.forEach { add("${it.source} ${it.value}") }
            }
            if (scores.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(scores.joinToString("   "), style = MaterialTheme.typography.labelLarge)
            }
            (details.description ?: extra.overview)?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (target != null) {
                    TvButton(target.second, Icons.Rounded.PlayArrow, primary = true, modifier = Modifier.focusRequester(playFocus)) {
                        onPickEpisode(target.first)
                    }
                }
                TvButton(
                    if (onWatchlist) "On watchlist" else "Watchlist",
                    if (onWatchlist) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    modifier = if (target == null) Modifier.focusRequester(playFocus) else Modifier,
                ) { vm.toggleWatchlist(details.item) }
                if (details.movie == null) {
                    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
                    TvButton(if (refreshing) "Refreshing…" else "Refresh", Icons.Rounded.Refresh) { vm.refresh() }
                }
            }
        }

        if (details.movie == null && seasons.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            if (seasons.size > 1) {
                LazyRow(
                    Modifier.focusRestorer(),
                    contentPadding = PaddingValues(horizontal = TvSideMargin, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(seasons.size) { i ->
                        SeasonChip(seasons[i].label, selected = i == seasonIndex) { seasonIndex = i }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            val season = seasons.getOrNull(seasonIndex)
            if (season != null) {
                val listState = rememberLazyListState()
                LaunchedEffect(season.number) {
                    val i = season.episodes.indexOfFirst { it.videoId == target?.first?.videoId }
                    if (i > 0) listState.scrollToItem(i)
                }
                LazyRow(
                    Modifier.focusRestorer(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = TvSideMargin, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(season.episodes.sortedBy { it.number }, key = { it.videoId }) { ep ->
                        val progress = resume?.takeIf { it.videoId == ep.videoId }?.progress
                        EpisodeCard(details, ep, isWatched = ep.videoId in watched, progress = progress) { onPickEpisode(ep) }
                    }
                }
            }
        }
      }
        TvExtraSections(details, extra, onRelated)
    }
}
