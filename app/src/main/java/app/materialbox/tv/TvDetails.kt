package app.materialbox.tv

import app.materialbox.player.isSameAs
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.PageLight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.drawBehind
import app.materialbox.ui.ArtworkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.toShape
import app.materialbox.ui.PersonShape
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.data.StreamInfo
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.StreamOption
import app.materialbox.player.PlaybackPlanner
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.UiState
import app.materialbox.ui.screens.DetailsViewModel
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import app.materialbox.data.resolveRelated
import android.widget.Toast
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import app.materialbox.data.StreamRepository
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.Person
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

@Composable
private fun SeasonChip(label: String, selected: Boolean, onClick: () -> Unit) {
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
private fun EpisodeCard(details: Details, ep: EpisodeItem, isWatched: Boolean, progress: Float?, onClick: () -> Unit) {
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
private fun TvExtraSections(details: Details, extra: ExtraInfo, onRelated: (RelatedTitle) -> Unit) {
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
