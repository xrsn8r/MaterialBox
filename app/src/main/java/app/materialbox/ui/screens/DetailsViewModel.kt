package app.materialbox.ui.screens

import app.materialbox.player.isSameAs
import app.materialbox.data.StreamPrefs
import app.materialbox.data.StreamHabit
import app.materialbox.data.PAGE_AGE
import app.materialbox.data.ANY_AGE
import app.materialbox.data.attempt
import app.materialbox.player.Episodes
import androidx.compose.material.icons.automirrored.rounded.List
import app.materialbox.data.StreamRanking
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.drop
import app.materialbox.ui.components.toUi
import app.materialbox.data.explain
import app.materialbox.data.EpisodeMark
import app.materialbox.data.model.ScoreRating
import app.materialbox.data.setWatchlisted
import app.materialbox.data.DownloadRecord
import app.materialbox.data.Downloads
import android.net.Uri
import app.materialbox.data.model.ExtraInfo
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.materialbox.AppContainer
import app.materialbox.data.StreamRepository
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.StreamOption
import app.materialbox.player.PlaybackPlanner
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.components.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow

class DetailsViewModel(private val container: AppContainer, val initial: MediaItem) : ViewModel() {
    private val _details = MutableStateFlow<UiState<Details>>(UiState.Loading)
    val details: StateFlow<UiState<Details>> = _details

    /** Streams for the episode whose picker is open; null when the picker is closed. */
    val streams = MutableStateFlow<StreamSheet?>(null)

    val resume: StateFlow<WatchEntry?> = container.library.history
        .map { list -> list.firstOrNull { it.item.id == initial.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Video IDs of this title marked watched. */
    val watched: StateFlow<Set<String>> = container.library.watched
        .map { all -> all.filter { it.startsWith(initial.id + "|") }.map { it.substringAfter('|') }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val onWatchlist: StateFlow<Boolean> = container.library.watchlist.map { list -> list.any { it.id == initial.id } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun toggleWatchlist(item: MediaItem) {
        val add = !onWatchlist.value
        container.appScope.launch { container.setWatchlisted(item, add) }
    }

    fun markEpisodes(details: Details, mark: EpisodeMark) {
        container.appScope.launch { container.progress.setWatched(details.item, mark.episodes, mark.watched) }
    }

    /** TMDB extras (credits, studios, trailers…); null until loaded or without a TMDB key. */
    val tmdb = MutableStateFlow<ExtraInfo?>(null)
    val ratings = MutableStateFlow<List<ScoreRating>>(emptyList())

    data class StreamSheet(
        val episode: EpisodeItem,
        val state: UiState<StreamRepository.Result>,
        val noAddons: Boolean = false,
        /** Every stream, when the filters hid some (for "Show all"). */
        val all: List<StreamOption>? = null,
        val hidden: Int = 0,
        /** One-tap play is looking for a stream; the sheet only opens if it can't pick one. */
        val auto: Boolean = false,
        /** One-tap play found nothing within the filters. */
        val noMatch: Boolean = false,
        /** What one-tap play would choose, shown at the top of the list. */
        val best: StreamOption? = null,
    ) {
        /** Every stream, also those the filters hid. */
        fun unfiltered(): StreamSheet {
            val result = (state as? UiState.Ready)?.data
            return if (all == null || result == null) this else copy(state = UiState.Ready(result.copy(options = all)), all = null, hidden = 0, noMatch = false)
        }

        companion object {
            /** What was [found], filtered and sorted as set, with a suggestion other than [besides]. */
            fun of(episode: EpisodeItem, found: StreamRepository.Result, prefs: StreamPrefs, habit: StreamHabit?, auto: Boolean = false, besides: StreamOption? = null): StreamSheet {
                val shown = StreamRanking.apply(found.options, prefs)
                val hidden = found.options.size - shown.size
                return StreamSheet(
                    episode, UiState.Ready(found.copy(options = shown)), all = found.options.takeIf { hidden > 0 }, hidden = hidden, noMatch = auto,
                    best = StreamRanking.pick(shown.filterNot { it.isSameAs(besides) }, prefs, habit),
                )
            }
        }
    }

    /** A stream one-tap play picked; the screen starts it. */
    val autoPlay = MutableSharedFlow<Pair<EpisodeItem, StreamOption>>(extraBufferCapacity = 1)

    /** Start position chosen in the resume prompt: null resumes as usual, 0 starts over. */
    var startOverride: Long? = null

    /** The saved spot in [episode], when it's worth asking whether to resume. */
    suspend fun resumePoint(details: Details, episode: EpisodeItem): Long? {
        if (!container.settings.askResume.first()) return null
        val e = container.library.history.first()
            .firstOrNull { it.item.id == details.item.id && it.videoId == episode.videoId } ?: return null
        if (e.positionMs < 30_000 || e.durationMs <= 0 || e.positionMs > e.durationMs * 0.92) return null
        return e.positionMs
    }

    fun showAllStreams() {
        streams.value = streams.value?.unfiltered()
    }

    fun rememberChoice(option: StreamOption) {
        viewModelScope.launch { container.settings.rememberStreamChoice(option) }
    }

    /** True while the page shows the saved copy because the addon couldn't be reached. */
    val savedCopy = MutableStateFlow(false)

    init {
        load()
        // Refresh a saved copy or a failed load once the connection comes back.
        viewModelScope.launch {
            container.network.online.drop(1).filter { it }.collect {
                if (savedCopy.value || _details.value is UiState.Error) load()
            }
        }
        viewModelScope.launch { tmdb.value = container.tmdb.info(initial) }
        viewModelScope.launch { ratings.value = container.mdblist.ratings(initial) }
    }

    /** True while the user's own refresh is running. */
    val refreshing = MutableStateFlow(false)

    /** Shows what's saved at once, then checks the addon for new episodes. */
    fun load() {
        viewModelScope.launch {
            if (_details.value !is UiState.Ready) _details.value = UiState.Loading
            attempt { container.content.details(initial, ANY_AGE) }.onSuccess { if (_details.value !is UiState.Ready) _details.value = UiState.Ready(it) }
            update(PAGE_AGE)
        }
    }

    /** Asks the addon again now, however recent the page is. */
    fun refresh() {
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch { try { update(0) } finally { refreshing.value = false } }
    }

    private suspend fun update(maxAge: Long) {
        attempt { container.content.details(initial, maxAge) }
            .onSuccess {
                _details.value = UiState.Ready(it)
                savedCopy.value = false
                container.detailsCache.write(it)
            }
            .onFailure { e ->
                val saved = (_details.value as? UiState.Ready)?.data ?: container.detailsCache.read(initial.id)
                if (saved != null) {
                    _details.value = UiState.Ready(saved)
                    savedCopy.value = !container.network.online.value
                } else {
                    _details.value = explain(e, container.network.online.value, "this title").toUi()
                }
            }
    }

    val downloads: StateFlow<List<DownloadRecord>> = container.downloads.records
        .map { all -> all.filter { it.item.id == initial.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun download(details: Details, episode: EpisodeItem, option: StreamOption, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val label = Episodes.label(details, episode)
            val title = if (details.movie == null) episode.title else null
            attempt { container.downloads.enqueue(details.item, episode.videoId, label, title, option) }
                .onSuccess { onResult("Downloading ${if (details.movie == null) label else details.item.title}") }
                .onFailure { onResult(it.message ?: "Couldn't start the download") }
        }
    }

    /** The downloaded copy of an episode as a stream option, if it has finished. */
    private fun offlineOption(details: Details, episode: EpisodeItem): StreamOption? {
        val (record, file) = container.downloads.completedFile(downloads.value, details.item.id, episode.videoId) ?: return null
        return Downloads.asStream(record, Uri.fromFile(file).toString())
    }

    fun openStreams(details: Details, episode: EpisodeItem, auto: Boolean = false) {
        viewModelScope.launch {
            val addons = container.addons.addons.first()
            val offline = offlineOption(details, episode)
            if (offline != null && auto) {
                autoPlay.tryEmit(episode to offline)
                return@launch
            }
            if (offline != null) {
                // Offer the download straight away; online streams follow if the addons answer.
                streams.value = StreamSheet(episode, UiState.Ready(StreamRepository.Result(listOf(offline), emptyList())))
                val online = attempt { container.streams.streams(addons, details, episode) }.getOrNull()
                if (streams.value?.episode == episode && online != null) {
                    streams.value = StreamSheet(episode, UiState.Ready(online.copy(options = listOf(offline) + online.options)), best = offline)
                }
                return@launch
            }
            if (addons.isEmpty()) {
                streams.value = StreamSheet(episode, UiState.Ready(StreamRepository.Result(emptyList(), emptyList())), noAddons = true)
                return@launch
            }
            streams.value = StreamSheet(episode, UiState.Loading, auto = auto)
            val result = attempt { container.streams.streams(addons, details, episode) }
            // Ignore the result if the user closed or switched the sheet meanwhile.
            if (streams.value?.episode != episode) return@launch
            val found = result.getOrElse {
                streams.value = StreamSheet(episode, explain(it, container.network.online.value, "streams for this").toUi())
                return@launch
            }
            val prefs = container.settings.streamPrefs.first()
            if (auto) {
                val pick = StreamRanking.pick(found.options, prefs, container.settings.streamHabit.first())
                if (pick != null) {
                    streams.value = null
                    autoPlay.tryEmit(episode to pick)
                    return@launch
                }
            }
            streams.value = StreamSheet.of(episode, found, prefs, container.settings.streamHabit.first(), auto)
        }
    }

    fun closeStreams() { streams.value = null }

    suspend fun prepare(details: Details, episode: EpisodeItem, option: StreamOption): PlaybackRequest {
        val request = PlaybackPlanner.request(container, details, episode, option)
        val start = startOverride
        startOverride = null
        return if (start != null) request.copy(startPositionMs = start) else request
    }

}

/** The episode after the furthest one watched (specials aside), or the first episode if none are watched. */
internal fun nextUnwatched(details: Details, watched: Set<String>): EpisodeItem? {
    val ordered = details.seasons.filter { it.number > 0 }.sortedBy { it.number }.flatMap { s -> s.episodes.sortedBy { it.number } }
    val last = ordered.indexOfLast { it.videoId in watched }
    return ordered.getOrNull(last + 1) ?: ordered.firstOrNull().takeIf { last < 0 }
}
