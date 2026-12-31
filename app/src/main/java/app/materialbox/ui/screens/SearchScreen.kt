package app.materialbox.ui.screens

import app.materialbox.common.clearGlass
import app.materialbox.common.LiquidDockMargin
import app.materialbox.common.LiquidDockBar
import app.materialbox.common.NoTitle
import app.materialbox.ui.LocalDockField
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import app.materialbox.ui.components.rememberTmdbArt
import app.materialbox.ui.components.RoundButton
import app.materialbox.ui.components.Pick
import app.materialbox.ui.components.MainButton
import app.materialbox.ui.glowColour
import app.materialbox.ui.glassTint
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.LitBy
import app.materialbox.player.PlayerSession
import app.materialbox.data.setWatchlisted
import app.materialbox.common.attempt
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import app.materialbox.data.ai.Pick as AiPick
import app.materialbox.ui.components.ScreenTitle
import kotlinx.coroutines.flow.map
import app.materialbox.data.HomeLayout
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.SearchOff
import app.materialbox.ui.components.EmptyState
import app.materialbox.ui.components.PosterRowsPlaceholder
import kotlinx.coroutines.flow.combine
import app.materialbox.ui.components.ErrorBox
import app.materialbox.ui.components.toUi
import app.materialbox.data.explain
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Mic
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.widget.Toast
import android.speech.RecognizerIntent
import android.content.Intent
import android.content.ActivityNotFoundException
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.Row
import app.materialbox.data.model.MediaKind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.AppContainer
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.components.UiState
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class SearchViewModel(private val container: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")
    private val retries = MutableStateFlow(0)
    fun retry() { retries.value++ }
    val kindFilter = MutableStateFlow<MediaKind?>(null)
    val genreFilter = MutableStateFlow<String?>(null)
    val recent: StateFlow<List<String>> = container.settings.recentSearches
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Keeps the current query in recent searches (on the search key, or when a result is opened). */
    fun commit() {
        val q = query.value
        viewModelScope.launch { container.settings.addRecentSearch(q) }
    }

    fun forget(q: String) { viewModelScope.launch { container.settings.removeRecentSearch(q) } }
    fun clearRecent() { viewModelScope.launch { container.settings.clearRecentSearches() } }
    private val _results = MutableStateFlow<UiState<List<HomeRow>>?>(null)
    val results: StateFlow<UiState<List<HomeRow>>?> = _results

    /** Genres the installed addons can be browsed by, and the one being looked at. */
    val genres: StateFlow<List<String>> = container.addons.addons.map { container.content.genres(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val browseGenre = MutableStateFlow<String?>(null)

    /** Whether questions can be put to the user's AI model, and the answer to the last one. */
    val canAsk: StateFlow<Boolean> = container.suggestions.ready.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    private val _answer = MutableStateFlow<UiState<List<AiPick>>?>(null)
    val answer: StateFlow<UiState<List<AiPick>>?> = _answer
    private var asking: Job? = null

    fun ask() {
        val question = query.value.trim()
        commit()
        asking?.cancel()
        _answer.value = UiState.Loading
        asking = viewModelScope.launch {
            _answer.value = try {
                UiState.Ready(container.suggestions.ask(question))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(container.suggestions.reason(e), "Couldn't get suggestions")
            }
        }
    }

    fun closeAnswer() { asking?.cancel(); _answer.value = null }
    private val _browse = MutableStateFlow<UiState<List<HomeRow>>?>(null)
    val browse: StateFlow<UiState<List<HomeRow>>?> = _browse

    /** What's popular, from the rows Home already loaded (nothing is fetched for this). */
    val trending: StateFlow<HomeRow?> = container.addons.addons.map { list ->
        val rows = container.homeCache.read(list.map { it.manifestUrl }).orEmpty()
        rows.firstOrNull(HomeLayout::isChart)?.let { it.copy(title = "Popular now", items = it.items.take(HomeLayout.TOP)) }
            ?: rows.firstOrNull()?.let { it.copy(items = it.items.take(HomeLayout.TOP - 1)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A poster for each genre, from the same rows. */
    val genrePosters: StateFlow<Map<String, String>> = container.addons.addons.map { list ->
        SearchFilters.genrePosters(container.homeCache.read(list.map { it.manifestUrl }).orEmpty().flatMap { it.items })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        viewModelScope.launch {
            combine(browseGenre, retries) { g, _ -> g }.collectLatest { g ->
                _browse.value = null
                if (g == null) return@collectLatest
                _browse.value = UiState.Loading
                _browse.value = attempt { container.content.browse(g) }.fold(
                    { UiState.Ready(it) },
                    { explain(it, container.network.online.value, "$g titles").toUi() },
                )
            }
        }
        @OptIn(FlowPreview::class)
        viewModelScope.launch {
            combine(query.debounce(400).distinctUntilChanged(), retries) { q, _ -> q }.collectLatest { q ->
                val text = q.trim()
                if (text.length < 2) {
                    _results.value = null
                    return@collectLatest
                }
                kindFilter.value = null
                genreFilter.value = null
                _results.value = UiState.Loading
                _results.value = attempt { container.content.search(text) }.fold(
                    { UiState.Ready(it) },
                    { explain(it, container.network.online.value, "search results").toUi() },
                )
            }
        }
    }
}

@Composable
fun SearchScreen(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val vm = viewModel { SearchViewModel(container) }
    LaunchedEffect(SearchOnOpen.text) { SearchOnOpen.text?.let { vm.closeAnswer(); vm.query.value = it; SearchOnOpen.text = null } }
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val kind by vm.kindFilter.collectAsStateWithLifecycle()
    val genre by vm.genreFilter.collectAsStateWithLifecycle()
    val trending by vm.trending.collectAsStateWithLifecycle()
    val genres by vm.genres.collectAsStateWithLifecycle()
    val browseGenre by vm.browseGenre.collectAsStateWithLifecycle()
    val browse by vm.browse.collectAsStateWithLifecycle()
    val canAsk by vm.canAsk.collectAsStateWithLifecycle()
    val answer by vm.answer.collectAsStateWithLifecycle()
    val posters by vm.genrePosters.collectAsStateWithLifecycle()
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle(emptyList())
    val open: (MediaItem) -> Unit = { vm.commit(); onOpen(it) }
    val context = LocalContext.current
    // Voice search through Android's speech recogniser (Google on a Pixel); no microphone permission
    // needed, the recogniser asks for its own.
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            vm.closeAnswer()
            vm.query.value = spoken
            vm.commit()
        }
    }
    val startVoice = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Search anime, movies and series")
        try { voice.launch(intent) } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "Voice search isn't available on this phone", Toast.LENGTH_SHORT).show()
        }
    }

    val browsing = browseGenre?.takeIf { results == null }
    val found = (results as? UiState.Ready)?.data?.takeIf { answer == null }
    val rows = remember(found, kind, genre) { found?.let { SearchFilters.apply(it, kind, genre) }.orEmpty() }
    // The best match takes the page, and its colour.
    val best = remember(rows, query) { SearchFilters.best(rows, query) }
    val light = LocalPageLight.current
    val before = remember { light?.item }
    LitBy(best ?: before)
    if (found == null && answer == null && browsing != null) BackHandler { vm.browseGenre.value = null }

    // The field sits where your thumb is: above the navigation, or above the keyboard while you type.
    val lift = contentPadding.calculateBottomPadding() - 14.dp + if (PlayerSession.active && !PlayerSession.covering) 76.dp else 0.dp
    val dock = LocalDockField.current
    val bottom = lift + (if (dock == null) FIELD else 0.dp) + 16.dp
    val hint = if (canAsk) "Titles, or what you're in the mood for" else "Anime, films and shows"
    val field: @Composable () -> Unit = { SearchField(query, hint, onChange = { vm.closeAnswer(); vm.query.value = it }, onDone = vm::commit, onVoice = startVoice, clear = dock != null) }
    // In the Liquid glass style the bar at the bottom opens into it.
    if (dock != null) { SideEffect { dock.field = field }; DisposableEffect(dock) { onDispose { dock.field = null } } }
    Box(Modifier.fillMaxSize()) {
        when {
            answer != null -> Column(Modifier.statusBarsPadding()) {
                BackHandler { vm.closeAnswer() }
                ScreenTitle("Suggestions", Modifier.padding(horizontal = 16.dp), onBack = vm::closeAnswer)
                AnswerPage(answer!!, bottom, onRetry = vm::ask, onOpen = onOpen)
            }
            found != null && found.isNotEmpty() -> { NoTitle(); Found(
                best, rows, SearchFilters.kinds(found), SearchFilters.genres(found.flatMap { it.items }, kind), kind, genre, bottom,
                saved = watchlist.any { it.id == best?.id },
                onKind = { vm.kindFilter.value = it; vm.genreFilter.value = null }, onGenre = { vm.genreFilter.value = it },
                onSave = { item, on -> container.appScope.launch { container.setWatchlisted(item, on) } },
                onPlay = { PlayOnOpen.ask(it); open(it) }, onOpen = open,
            ) }
            results == null && browsing == null && (recent.isNotEmpty() || trending != null || genres.isNotEmpty()) -> BrowsePage(
                recent, trending, genres, posters, bottom,
                onPick = { vm.query.value = it }, onForget = vm::forget, onClear = vm::clearRecent, onGenre = { vm.browseGenre.value = it }, onOpen = onOpen,
            )
            else -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                ScreenTitle(browsing ?: "Search", Modifier.padding(horizontal = 16.dp), onBack = browsing?.let { { vm.browseGenre.value = null } })
                when (val r = results) {
                    null -> if (browsing != null) GenrePage(browsing, browse, bottom, onRetry = vm::retry, onOpen = onOpen)
                    else Hint("Search the catalogs of your addons.")
                    UiState.Loading -> PosterRowsPlaceholder(Modifier.padding(top = 8.dp), rows = 2)
                    is UiState.Error -> ErrorBox(r, onRetry = vm::retry)
                    is UiState.Ready -> EmptyState(Icons.Rounded.SearchOff, "No results", "Nothing in your addons' catalogs matches \"${query.trim()}\". Try a different spelling or a shorter name.")
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets(bottom = lift).union(WindowInsets.ime.add(WindowInsets(bottom = if (dock == null) 12.dp else 12.dp + LiquidDockBar + LiquidDockMargin)))).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (canAsk && answer == null && query.trim().length >= 3) Row(
                (if (dock != null) Modifier.clearGlass().clip(CircleShape) else Modifier.clip(CircleShape).background(light?.tones?.lit ?: glassTint())).clickable(role = Role.Button, onClick = vm::ask).padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp), tint = glowColour())
                Text("Ask AI about “${query.trim()}”", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (dock == null) field()
        }
    }
}

private val FIELD = 58.dp

@Composable
private fun SearchField(query: String, hint: String, onChange: (String) -> Unit, onDone: () -> Unit, onVoice: () -> Unit, /** On glass that's there already. */ clear: Boolean = false) {
    val solid by animateColorAsState(LocalPageLight.current?.tones?.lit ?: MaterialTheme.colorScheme.surfaceContainerHigh, label = "field")
    val ground = if (clear) Color.Transparent else solid
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.padding(start = 6.dp)) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Clear") }
            else IconButton(onClick = onVoice) { Icon(Icons.Rounded.Mic, "Voice search") }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone(); keyboard?.hide() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = ground, unfocusedContainerColor = ground,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.fillMaxWidth().height(if (clear) LiquidDockBar else FIELD),
    )
}

/** What a search found: the best match as a page of its own, everything else under it. */
@Composable
internal fun Found(
    best: MediaItem?,
    rows: List<HomeRow>,
    kinds: List<MediaKind>,
    genres: List<String>,
    kind: MediaKind?,
    genre: String?,
    bottom: Dp,
    saved: Boolean,
    onKind: (MediaKind?) -> Unit,
    onGenre: (String?) -> Unit,
    onSave: (MediaItem, Boolean) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onOpen: (MediaItem) -> Unit,
) {
    val rest = remember(rows, best) { rows.map { r -> r.copy(items = r.items.filter { it.id != best?.id }) }.filter { it.items.isNotEmpty() } }
    val list = rememberLazyListState()
    LaunchedEffect(best?.id) { list.scrollToItem(0) }
    LazyColumn(state = list, contentPadding = PaddingValues(bottom = bottom), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (best != null) item(key = "best") {
            val art = rememberTmdbArt(best)
            Column {
                TitleTop(
                    best, best.background ?: art?.backdrop ?: best.poster, best.logo ?: art?.logo, lit = listOf("Best match"),
                    facts = listOfNotNull(best.year, best.runtime, best.rating?.let { "IMDb $it" }), about = best.description,
                )
                Row(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MainButton("Play", { onPlay(best) }, icon = Icons.Rounded.PlayArrow)
                    RoundButton(
                        if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, if (saved) "Remove from watchlist" else "Add to watchlist",
                        { onSave(best, !saved) }, on = saved,
                    )
                    RoundButton(Icons.Rounded.Info, "Open ${best.title}", { onOpen(best) })
                }
            }
        } else item(key = "none") { Text("Nothing matches these filters.", Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 24.dp), style = MaterialTheme.typography.bodyLarge) }
        if (kinds.size > 1 || genres.size > 1) item(key = "filters") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Pick("All", kind == null && genre == null, { onKind(null) }) }
                if (kinds.size > 1) items(kinds, key = { it.name }) { k -> Pick(SearchFilters.kindLabel(k), kind == k, { onKind(if (kind == k) null else k) }) }
                items(genres, key = { "g:$it" }) { g -> Pick(g, genre == g, { onGenre(if (genre == g) null else g) }) }
            }
        }
        items(rest, key = { it.key + it.title }) { row -> MediaRow(if (rest.size == 1) row.copy(title = "Also found") else row, onOpen) }
    }
}

/** What the model came up with for a question, best match first. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AnswerPage(state: UiState<List<AiPick>>, bottom: Dp, onRetry: () -> Unit, onOpen: (MediaItem) -> Unit) = when (state) {
    UiState.Loading -> Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        LoadingIndicator(Modifier.size(56.dp))
        Text("Finding titles that fit. This can take a minute.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    is UiState.Error -> ErrorBox(state, onRetry)
    is UiState.Ready -> if (state.data.isEmpty()) {
        EmptyState(Icons.Rounded.SearchOff, "Nothing to show", "Your addons don't have the titles the model suggested. Try describing it another way.")
    } else LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(state.data, key = { it.item.id }) { PickCard(it, onClick = { onOpen(it.item) }) }
    }
}

/** Client-side filters over search results. Pure; unit-tested. */
object SearchFilters {
    fun kindLabel(kind: MediaKind) = when (kind) {
        MediaKind.MOVIE -> "Films"
        MediaKind.SERIES -> "Shows"
        MediaKind.ANIME -> "Anime"
    }

    fun kinds(rows: List<HomeRow>) = MediaKind.entries.filter { k -> rows.any { r -> r.items.any { it.kind == k } } }

    /** The result that fits [query] best: its exact name, then one that starts with it, then the first. */
    fun best(rows: List<HomeRow>, query: String): MediaItem? {
        val all = rows.flatMap { it.items }
        val q = query.trim()
        return all.firstOrNull { it.title.equals(q, true) } ?: all.firstOrNull { it.title.startsWith(q, true) } ?: all.firstOrNull()
    }

    /** A poster for each genre, each title used once where there are enough. */
    fun genrePosters(items: List<MediaItem>): Map<String, String> {
        val used = mutableSetOf<String>()
        val withPoster = items.filter { it.poster != null }.distinctBy { it.id }
        return withPoster.flatMap { it.genres }.distinct().associateWith { g ->
            val of = withPoster.filter { g in it.genres }
            (of.firstOrNull { it.id !in used } ?: of.first()).also { used += it.id }.poster!!
        }
    }

    /** Genres in the results (of the chosen type), most common first. */
    fun genres(items: List<MediaItem>, kind: MediaKind?): List<String> =
        items.filter { kind == null || it.kind == kind }
            .distinctBy { it.id }
            .flatMap { it.genres }
            .filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key }
            .take(16)

    fun apply(rows: List<HomeRow>, kind: MediaKind?, genre: String?): List<HomeRow> =
        rows.map { row -> row.copy(items = row.items.filter { (kind == null || it.kind == kind) && (genre == null || genre in it.genres) }) }
            .filter { it.items.isNotEmpty() }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Lets something outside the page search for a title there. */
object SearchOnOpen { var text by mutableStateOf<String?>(null) }
