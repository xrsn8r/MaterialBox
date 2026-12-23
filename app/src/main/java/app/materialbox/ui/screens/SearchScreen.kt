package app.materialbox.ui.screens

import app.materialbox.data.attempt
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import app.materialbox.data.ai.Pick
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
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
    private val _answer = MutableStateFlow<UiState<List<Pick>>?>(null)
    val answer: StateFlow<UiState<List<Pick>>?> = _answer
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
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTitle(
            browsing ?: "Search",
            Modifier.padding(horizontal = 16.dp),
            onBack = browsing?.let { { vm.browseGenre.value = null } },
        )
        TextField(
            value = query,
            onValueChange = { vm.closeAnswer(); vm.query.value = it },
            placeholder = { Text(if (canAsk) "Titles, or what you're in the mood for" else "Anime, movies and series", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { vm.closeAnswer(); vm.query.value = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                } else {
                    IconButton(onClick = startVoice) { Icon(Icons.Rounded.Mic, "Voice search") }
                }
            },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.commit() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        )
        if (canAsk && answer == null && query.trim().length >= 3) NoteCard(
            "Ask AI", "“${query.trim()}”", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), onClick = vm::ask,
        )
        answer?.let {
            BackHandler { vm.closeAnswer() }
            AnswerPage(it, contentPadding.calculateBottomPadding(), onRetry = vm::ask, onOpen = onOpen)
            return@Column
        }
        when (val r = results) {
            null -> {
                if (browsing != null) {
                    BackHandler { vm.browseGenre.value = null }
                    GenrePage(browsing, browse, contentPadding.calculateBottomPadding(), onRetry = vm::retry, onOpen = onOpen)
                } else if (recent.isEmpty() && trending == null && genres.isEmpty()) {
                    Hint("Search the catalogs of your addons.")
                } else BrowsePage(
                    recent, trending, genres,
                    bottom = contentPadding.calculateBottomPadding(),
                    onPick = { vm.query.value = it },
                    onForget = vm::forget,
                    onClear = vm::clearRecent,
                    onGenre = { vm.browseGenre.value = it },
                    onOpen = onOpen,
                )
            }
            UiState.Loading -> PosterRowsPlaceholder(Modifier.padding(top = 8.dp), rows = 2)
            is UiState.Error -> ErrorBox(r, onRetry = vm::retry)
            is UiState.Ready -> if (r.data.isEmpty()) {
                EmptyState(Icons.Rounded.SearchOff, "No results", "Nothing in your addons' catalogs matches \"${query.trim()}\". Try a different spelling or a shorter name.")
            } else {
                val all = r.data.flatMap { it.items }
                val kinds = MediaKind.entries.filter { k -> all.any { it.kind == k } }
                val found = SearchFilters.genres(all, kind)
                val rows = SearchFilters.apply(r.data, kind, genre)
                if (kinds.size > 1) {
                    FilterRow {
                        FilterChip(shape = CircleShape, selected = kind == null, onClick = { vm.kindFilter.value = null; vm.genreFilter.value = null }, label = { Text("All") })
                        kinds.forEach { k ->
                            FilterChip(
                                shape = CircleShape,
                                selected = kind == k,
                                onClick = { vm.kindFilter.value = if (kind == k) null else k; vm.genreFilter.value = null },
                                label = { Text(SearchFilters.kindLabel(k)) },
                            )
                        }
                    }
                }
                if (found.size > 1) {
                    FilterRow {
                        found.forEach { g ->
                            FilterChip(
                                shape = CircleShape,
                                selected = genre == g,
                                onClick = { vm.genreFilter.value = if (genre == g) null else g },
                                label = { Text(g) },
                            )
                        }
                    }
                }
                if (rows.isEmpty()) {
                    Hint("Nothing matches these filters.")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(rows, key = { it.title }) { row -> MediaRow(row, open) }
                    }
                }
            }
        }
    }
}

/** What the model came up with for a question, best match first. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AnswerPage(state: UiState<List<Pick>>, bottom: Dp, onRetry: () -> Unit, onOpen: (MediaItem) -> Unit) = when (state) {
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

@Composable
private fun FilterRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Client-side filters over search results. Pure; unit-tested. */
object SearchFilters {
    fun kindLabel(kind: MediaKind) = when (kind) {
        MediaKind.MOVIE -> "Movies"
        MediaKind.SERIES -> "Series"
        MediaKind.ANIME -> "Anime"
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
