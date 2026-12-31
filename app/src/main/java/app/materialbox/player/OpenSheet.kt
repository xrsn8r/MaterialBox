@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.Downloads
import app.materialbox.data.PlayerEngine
import app.materialbox.data.StreamFacts
import app.materialbox.data.StreamHabit
import app.materialbox.data.episodeMarks
import app.materialbox.data.live.LiveDevice
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.StreamOption
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.WatchTogetherSheet
import app.materialbox.ui.components.EpisodeActionsSheet
import app.materialbox.ui.components.UiState
import app.materialbox.ui.playOn
import app.materialbox.ui.screens.DetailsViewModel
import app.materialbox.ui.screens.StreamPickerSheet
import kotlinx.coroutines.launch

/** The sheet that's open over the player, if any. */
@Composable
internal fun OpenSheet(
    ui: PlayerUi, controller: VideoController, request: PlaybackRequest, streams: StreamSwitch, sleep: SleepState, others: List<LiveDevice>,
    speed: Float, onSpeed: (Float) -> Unit, onTrack: (TrackType, TrackInfo?) -> Unit, onStream: (StreamOption) -> Unit, onEngine: (PlayerEngine) -> Unit, onExit: () -> Unit,
) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val inRoom = container.live.room.collectAsStateWithLifecycle().value != null
    when (ui.sheet) {
        Sheet.SUBTITLES -> TrackSheet("Subtitles", controller, TrackType.SUBTITLE, allowOff = true, onPicked = onTrack) { ui.sheet = null }
        Sheet.AUDIO -> TrackSheet("Audio language", controller, TrackType.AUDIO, allowOff = false, onPicked = onTrack) { ui.sheet = null }
        Sheet.SPEED -> SpeedSheet(speed, onPick = { onSpeed(it); ui.sheet = null }) { ui.sheet = null }
        Sheet.TOGETHER -> WatchTogetherSheet { ui.sheet = null }
        Sheet.PLAY_ON -> {
            val sendTo: (LiveDevice) -> Unit = { d ->
                val src = request.source
                val facts = src?.let { StreamFacts.of(it) }
                val hint = src?.takeIf { it.addonName != Downloads.SOURCE }?.let { StreamHabit(it.addonName, facts?.quality, facts?.source) }
                ui.sheet = null
                if (playOn(d, request.item, request.videoId, controller.state.value.positionMs, hint, container.live)) {
                    controller.pause()
                    RemoteSession.open(d.id, expand = true)
                    onExit()
                } else ui.toast = "Couldn't reach ${d.name}"
            }
            SwitchDeviceDialog(current = null, devices = others, onPhone = { ui.sheet = null }, onPick = sendTo, onDismiss = { ui.sheet = null })
        }
        Sheet.STREAMS -> {
            LaunchedEffect(streams) { streams.load(request.source) }
            StreamPickerSheet(
                streams.sheet ?: DetailsViewModel.StreamSheet(EpisodeItem(request.videoId, 0, 0, ""), UiState.Loading),
                title = "Switch stream", onDismiss = { ui.sheet = null }, onOpenSettings = onExit, onDownload = null, onChoose = onStream,
                onRetry = { scope.launch { streams.load(request.source, again = true) } }, onShowAll = streams::showAll, files = true, playing = request.source,
            )
        }
        Sheet.SLEEP -> SleepSheet(sleep.timer, sleep.leftMs, isShow = request.episode != null, onPick = { ui.toast = sleep.set(it); ui.sheet = null }) { ui.sheet = null }
        Sheet.ENGINE -> EngineSheet(controller.engine, onPick = { onEngine(it); ui.sheet = null }) { ui.sheet = null }
        Sheet.MORE -> MoreSheet(controller.engine, speed, sleep.leftMs, sleep.timer != null, inRoom, others.isNotEmpty(), streams.possible, onOpen = { ui.sheet = it }) { ui.sheet = null }
        null -> Unit
    }
}

/** Marks an episode, all up to it or its season watched, after a long press on it. */
@Composable
internal fun MarkEpisodeSheet(details: Details, episode: EpisodeItem, watched: Set<String>, onDismiss: () -> Unit) {
    val container = LocalAppContainer.current
    val season = details.seasons.firstOrNull { it.number == episode.season }?.episodes.orEmpty().sortedBy { it.number }
    EpisodeActionsSheet(
        title = Episodes.label(details, episode) + " · " + episode.title,
        about = episode.overview,
        marks = episodeMarks(episode, season, watched),
        onMark = { mark -> container.appScope.launch { container.progress.setWatched(details.item, mark.episodes, mark.watched) } },
        onDismiss = onDismiss,
    )
}
