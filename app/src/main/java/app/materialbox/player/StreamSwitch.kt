package app.materialbox.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.materialbox.AppContainer
import app.materialbox.data.StreamRepository
import app.materialbox.common.attempt
import app.materialbox.data.explain
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.StreamOption
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.UiState
import app.materialbox.ui.components.toUi
import app.materialbox.ui.screens.DetailsViewModel.StreamSheet
import kotlinx.coroutines.flow.first

/** Finds streams for an episode. Replaced in tests. */
typealias FindStreams = suspend (AppContainer, Details, EpisodeItem) -> StreamRepository.Result

internal val askAddons: FindStreams = { app, details, episode -> app.streams.streams(app.addons.addons.first(), details, episode) }

/** The other streams for what's playing, for when this one is broken. The addons are asked once, when the list is first opened. */
@Stable
class StreamSwitch(private val container: AppContainer, private val details: Details?, private val episode: EpisodeItem?, private val find: FindStreams) {
    var sheet by mutableStateOf<StreamSheet?>(null)
        private set
    val possible get() = details != null && episode != null

    /** Looks for them, unless that was done; [again] after it failed. [playing] is never suggested. */
    suspend fun load(playing: StreamOption?, again: Boolean = false) {
        if (details == null || episode == null) return
        if (sheet?.state is UiState.Ready && !again) return
        sheet = StreamSheet(episode, UiState.Loading)
        sheet = attempt { find(container, details, episode) }.fold(
            { found -> StreamSheet.of(episode, found, container.settings.streamPrefs.first(), container.settings.streamHabit.first(), besides = playing) },
            { StreamSheet(episode, explain(it, container.network.online.value, "streams for this").toUi()) },
        )
    }

    fun showAll() { sheet = sheet?.unfiltered() }
}

@Composable
internal fun rememberStreamSwitch(request: PlaybackRequest, details: Details?, find: FindStreams = askAddons): StreamSwitch {
    val container = LocalAppContainer.current
    return remember(request.videoId, details?.item?.id) {
        val episode = request.episode ?: details?.movie ?: details?.seasons?.firstNotNullOfOrNull { s -> s.episodes.firstOrNull { it.videoId == request.videoId } }
        StreamSwitch(container, details, episode, find)
    }
}

/** The same video from another file, going on where [positionMs] is (or where it was meant to start, if it never got going). */
internal fun PlaybackRequest.from(option: StreamOption, positionMs: Long) = copy(
    url = option.url!!, headers = option.headers, subtitles = option.subtitles, source = option,
    startPositionMs = positionMs.takeIf { it > 0 } ?: startPositionMs,
)

/** The same file. Its link can be a new one each time an addon is asked. */
internal fun StreamOption.isSameAs(other: StreamOption?) = other != null && addonName == other.addonName && label == other.label && detail == other.detail
