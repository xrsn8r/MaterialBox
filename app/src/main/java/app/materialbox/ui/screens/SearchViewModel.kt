package app.materialbox.ui.screens

import androidx.compose.runtime.setValue
import app.materialbox.common.attempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import app.materialbox.data.ai.Pick as AiPick
import kotlinx.coroutines.flow.map
import app.materialbox.data.HomeLayout
import kotlinx.coroutines.flow.combine
import app.materialbox.ui.components.toUi
import app.materialbox.data.explain
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import app.materialbox.data.model.MediaKind
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.materialbox.AppContainer
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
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
