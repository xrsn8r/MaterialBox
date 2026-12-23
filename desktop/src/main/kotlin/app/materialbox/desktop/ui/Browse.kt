package app.materialbox.desktop.ui

import app.materialbox.data.attempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import app.materialbox.desktop.AppContainer
import app.materialbox.data.TmdbArt
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.Crossfade
import app.materialbox.data.model.MediaItem
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.NoAddonsException
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaKind
import kotlinx.coroutines.launch
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import app.materialbox.data.arrangeByOrder
import app.materialbox.data.featuredItems
import coil3.compose.AsyncImage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay

/** Home rows survive switching tabs; reloaded by the refresh button or after a sync. */
internal object HomeState {
    var rows by mutableStateOf<List<HomeRow>?>(null)
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    /** The banner's title, kept so coming back to Home doesn't start over. */
    var heroId by mutableStateOf<String?>(null)
}

@Composable
fun HomeScreen(nav: Nav) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val history by c.library.history.collectAsState(emptyList())
    val hidden by c.library.continueHidden.collectAsState(emptySet())
    val addons by c.addons.addons.collectAsState(emptyList())
    fun load() {
        if (HomeState.loading) return
        HomeState.loading = true
        scope.launch {
            attempt { c.content.home() }
                .onSuccess { HomeState.rows = it; HomeState.error = null }
                .onFailure { HomeState.error = if (it is NoAddonsException) "NO_ADDONS" else it.message ?: "Couldn't load your catalogs" }
            HomeState.loading = false
        }
    }
    LaunchedEffect(addons.map { it.manifestUrl }) { if (addons.isNotEmpty() || HomeState.rows == null) load() }

    val cont = history.filter { it.progress <= 0.95f && it.item.id !in hidden }.take(20)
    val rowOrder by c.settings.rowOrder.collectAsState(emptyList())
    // Null until read, so Home doesn't open on a banner or row you've turned off and then switch.
    val hiddenRows by c.settings.rowsHidden.collectAsState(null)
    val hiddenHeroes by c.settings.heroHidden.collectAsState(null)
    val rowsHidden = hiddenRows ?: return
    val heroHidden = hiddenHeroes ?: return
    val allRows = HomeState.rows.orEmpty()
    // Settings → Home screen: row order and hidden rows; the banner takes from its own chosen catalogs.
    val rows = arrangeByOrder(allRows, rowOrder) { it.key }.filter { it.key !in rowsHidden }
    val featured = featuredItems(allRows.filter { it.key !in heroHidden })

    // For the haze behind "Who's watching?" next time.
    val artwork = featured.firstNotNullOfOrNull { it.background }
    LaunchedEffect(artwork) { artwork?.let { c.settings.setHomeArtwork(it) } }

    val aiReady by c.suggestions.ready.collectAsState(false)
    val aiOnHome by c.suggestions.onHome.collectAsState(false)
    val aiSaved by c.suggestions.saved.collectAsState()
    val aiStatus by c.suggestions.status.collectAsState()
    // Once Home has settled (and a sync has had time to finish), see whether new suggestions are due.
    if (aiReady && aiOnHome) LaunchedEffect(Unit) { delay(8_000); c.suggestions.refreshIfDue() }

    when {
        HomeState.error == "NO_ADDONS" -> Empty("Add an addon to get started", "MaterialBox shows catalogs, details and streams from your Stremio addons, such as AIOStreams. Add one in Settings, or sign in to your server to bring your addons across.") {
            Button(onClick = { nav.go(Tab.SETTINGS) }) { Text("Open Settings") }
        }
        allRows.isEmpty() && HomeState.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        allRows.isEmpty() && HomeState.error != null -> Empty("Couldn't load Home", HomeState.error!!) { Button(onClick = ::load) { Text("Try again") } }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = if (featured.isEmpty()) TopBarHeight else 0.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(32.dp)) {
            if (featured.isNotEmpty()) item(key = "hero") { HeroCarousel(featured, onOpen = { nav.open(it) }) }
            if (cont.isNotEmpty()) item(key = "continue") {
                ScrollRow("Continue watching", cont, key = { it.item.id }) { e ->
                    ProgressCard(e.item.title, e.episodeLabel, e.item.background ?: e.item.poster, e.progress, onClick = { nav.open(e.item) }) {
                        IconButton(onClick = { scope.launch { c.library.removeFromContinue(e.item.id) } }) {
                            Icon(Icons.Rounded.Close, "Remove from Continue watching", tint = Color.White)
                        }
                    }
                }
            }
            if (aiReady && aiOnHome) suggestionRows(aiSaved, aiStatus, nav::open) { nav.forYou = true }
            items(rows, key = { it.key }) { row ->
                ScrollRow(row.title, row.items, key = { it.id }) { PosterCard(it) { nav.open(it) } }
            }
        }
    }
}

/**
 * Home's banner: cross-fades to the next title every 7 seconds, back to the first after the last.
 * Waits while the mouse is over the title, while the player is open or while the window is minimised.
 */
@Composable
internal fun HeroCarousel(items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
    val index = items.indexOfFirst { it.id == HomeState.heroId }.coerceAtLeast(0)
    fun show(i: Int) { HomeState.heroId = items[i.mod(items.size)].id }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val minimised = LocalWindowChrome.current?.state?.isMinimized == true
    val playerOpen by LocalContainer.current.player.showPlayer.collectAsState()
    LaunchedEffect(items, index, hovered, minimised, playerOpen) {
        if (items.size < 2 || hovered || minimised || playerOpen) return@LaunchedEffect
        delay(7_000)
        show(index + 1)
    }
    Box(Modifier.fillMaxWidth().height(540.dp)) {
        // Each title is its own page, so artwork, logo and text always change together.
        Crossfade(items[index], animationSpec = tween(700), label = "hero") { h ->
            Box(Modifier.fillMaxSize()) {
                val art = rememberTmdbArt(h)
                Backdrop(art?.backdrop ?: h.background, 540.dp)
                Column(
                    Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 24.dp).widthIn(max = 620.dp).hoverable(hover),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HeroTitle(h)
                    listOfNotNull(h.year, h.genres.take(3).joinToString(" · ").ifBlank { null }, h.rating?.let { "★ $it" }).joinToString("   ").takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    h.description?.let { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge) }
                    Button(onClick = { onOpen(h) }) { Icon(Icons.Rounded.Info, null); Spacer(Modifier.width(8.dp)); Text("View details") }
                }
            }
        }
        if (items.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { show(index - 1) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous title") }
            items.forEachIndexed { i, item ->
                val width by animateDpAsState(if (i == index) 24.dp else 8.dp, label = "dot")
                Box(Modifier.clip(CircleShape).clickable(onClickLabel = item.title) { show(i) }.padding(horizontal = 3.dp, vertical = 8.dp)) {
                    Box(Modifier.height(8.dp).width(width).background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (i == index) 1f else 0.35f), CircleShape))
                }
            }
            IconButton(onClick = { show(index + 1) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next title") }
        }
    }
}

@Composable
fun Empty(title: String, body: String, action: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            action()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(nav: Nav) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf(SearchState.query) }
    var kind by remember { mutableStateOf<MediaKind?>(null) }
    val recent by c.settings.recentSearches.collectAsState(emptyList())
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val canAsk by c.suggestions.ready.collectAsState(false)
    fun search(q: String) {
        val text = q.trim(); if (text.isEmpty()) return
        SearchState.closeAnswer()
        query = text; SearchState.query = text; SearchState.loading = true
        scope.launch {
            c.settings.addRecentSearch(text)
            attempt { c.content.search(text) }
                .onSuccess { SearchState.results = it.flatMap { r -> r.items }.distinctBy { i -> i.id }; SearchState.error = null }
                .onFailure { SearchState.error = it.message }
            SearchState.loading = false
        }
    }
    Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = TopBarHeight)) {
        ScreenTitle("Search")
        SearchField(
            query, { query = it; SearchState.closeAnswer() },
            if (canAsk) "Titles, or what you're in the mood for" else "Anime, movies and series",
            Modifier.widthIn(max = 640.dp).fillMaxWidth().focusRequester(focus).onEnter { search(query) },
        )
        if (canAsk && SearchState.answer == null && query.trim().length >= 3) NoteCard(
            "Ask AI", "“${query.trim()}”", Modifier.padding(top = 12.dp).widthIn(max = 640.dp),
        ) { SearchState.ask(c, query.trim()) }
        Spacer(Modifier.height(16.dp))
        SearchState.answer?.let {
            AnswerPage(it, onRetry = { SearchState.ask(c, query.trim()) }, onOpen = nav::open)
            return@Column
        }
        val results = SearchState.results
        if (results == null || query.isBlank()) {
            if (recent.isNotEmpty()) {
                Text("Recent searches", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recent.forEach { Pill(false, it) { search(it) } }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(null to "All", MediaKind.MOVIE to "Movies", MediaKind.SERIES to "Series", MediaKind.ANIME to "Anime").forEach { (k, label) ->
                    Pill(kind == k, label) { kind = k }
                }
            }
            Spacer(Modifier.height(16.dp))
            when {
                SearchState.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                SearchState.error != null -> Text(SearchState.error!!, color = MaterialTheme.colorScheme.error)
                else -> {
                    val shown = results.filter { kind == null || it.kind == kind }
                    if (shown.isEmpty()) Text("Nothing found for “$query”.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyVerticalGrid(GridCells.Adaptive(200.dp), contentPadding = PaddingValues(bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        items(shown, key = { it.id }) { PosterCard(it) { nav.open(it) } }
                    }
                }
            }
        }
    }
}

private object SearchState {
    var query = ""
    var results by mutableStateOf<List<MediaItem>?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    /** The AI's picks for a question; null while showing normal results. */
    var answer by mutableStateOf<Answer?>(null)
    private var asking: Job? = null

    fun ask(c: AppContainer, question: String) {
        query = question
        asking?.cancel()
        answer = Answer.Loading
        asking = c.scope.launch {
            c.settings.addRecentSearch(question)
            answer = try { Answer.Ready(c.suggestions.ask(question)) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { Answer.Failed(c.suggestions.reason(e)) }
        }
    }

    fun closeAnswer() { asking?.cancel(); answer = null }
}

fun Modifier.onEnter(action: () -> Unit) = onPreviewKeyEvent { e ->
    if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { action(); true } else false
}

@Composable
fun LibraryScreen(nav: Nav) {
    Column(Modifier.fillMaxSize().padding(top = TopBarHeight)) {
        ScreenTitle("Library", Modifier.padding(horizontal = PageMargin))
        Row(Modifier.padding(horizontal = PageMargin).padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryTab.entries.forEach { t -> Pill(nav.libraryTab == t, t.label) { nav.libraryTab = t } }
        }
        Box(Modifier.weight(1f)) {
            when (nav.libraryTab) {
                LibraryTab.TITLES -> LibraryTitles(nav)
                LibraryTab.HISTORY -> HistoryTab(nav)
                LibraryTab.CALENDAR -> CalendarTab(nav)
                LibraryTab.DOWNLOADS -> DownloadsTab(nav)
            }
        }
    }
}

@Composable
private fun LibraryTitles(nav: Nav) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val history by c.library.history.collectAsState(emptyList())
    val hidden by c.library.continueHidden.collectAsState(emptySet())
    val watchlist by c.library.watchlist.collectAsState(emptyList())
    val log by c.library.log.collectAsState(emptyList())
    val cont = history.filter { it.progress <= 0.95f && it.item.id !in hidden }
    if (cont.isEmpty() && watchlist.isEmpty() && log.isEmpty()) {
        Empty("Your library is empty", "Titles you start watching and ones you save to your watchlist show up here, and sync with your other devices.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (cont.isNotEmpty()) item {
            ScrollRow("Continue watching", cont, key = { it.item.id }) { e ->
                ProgressCard(e.item.title, e.episodeLabel, e.item.background ?: e.item.poster, e.progress, onClick = { nav.open(e.item) }) {
                    IconButton(onClick = { scope.launch { c.library.removeFromContinue(e.item.id) } }) {
                        Icon(Icons.Rounded.Close, "Remove", tint = Color.White)
                    }
                }
            }
        }
        if (watchlist.isNotEmpty()) item { ScrollRow("Watchlist", watchlist, key = { it.id }) { PosterCard(it) { nav.open(it) } } }
        if (log.isNotEmpty()) item {
            val recent = log.distinctBy { it.item.id }.take(30)
            ScrollRow("Recently watched", recent, key = { it.item.id }) { e -> PosterCard(e.item, subtitle = e.episodeLabel) { nav.open(e.item) } }
        }
    }
}



/** Logos the addon gives on a title's details page, kept so the banner doesn't fetch them twice. */
private val heroLogos = ConcurrentHashMap<String, String>()

/**
 * The banner's title as the show's stylised logo, like the details page. Catalog entries rarely
 * carry the logo, so it comes from the addon's details for the title (fetched once); plain text
 * shows until then, or if there is no logo.
 */
@Composable
private fun HeroTitle(item: MediaItem) {
    val logo = rememberHeroLogo(item)
    var failed by remember(logo) { mutableStateOf(false) }
    val url = logo
    if (url != null && !failed) {
        AsyncImage(
            url, item.title,
            Modifier.heightIn(max = 130.dp).widthIn(max = 480.dp),
            filterQuality = FilterQuality.High, contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            onError = { failed = true },
        )
    } else {
        Text(item.title, style = MaterialTheme.typography.displaySmall, maxLines = 2)
    }
}


@Composable
internal fun rememberHeroLogo(item: MediaItem): String? {
    val c = LocalContainer.current
    // produceState keeps its old value when its key changes, so start afresh for each title.
    return androidx.compose.runtime.key(item.id) {
        val logo by produceState(item.logo ?: heroLogos[item.id], item.id) {
            if (value == null) {
                (attempt { c.content.details(item).logo }.getOrNull() ?: c.tmdb.art(item)?.logo)
                    ?.let { heroLogos[item.id] = it; value = it }
            }
        }
        logo
    }
}

/** TMDB's full-size artwork for a title (null until loaded, or without a TMDB key). */
@Composable
fun rememberTmdbArt(item: MediaItem): TmdbArt? {
    val c = LocalContainer.current
    return androidx.compose.runtime.key(item.id) {
        val art by produceState<TmdbArt?>(null, item.id) { value = c.tmdb.art(item) }
        art
    }
}
