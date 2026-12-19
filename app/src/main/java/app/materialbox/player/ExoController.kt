package app.materialbox.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.materialbox.data.ContentMapping
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@OptIn(UnstableApi::class)
class ExoController(context: Context, http: OkHttpClient, request: PlaybackRequest) : VideoController {

    override val engineName = "ExoPlayer"
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ticker: Job? = null

    val player: ExoPlayer

    init {
        val dataSource = OkHttpDataSource.Factory(http).setDefaultRequestProperties(request.headers)
        player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setHandleAudioBecomingNoisy(true)
            .build()

        val subtitles = request.subtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(subtitleMime(sub.url))
                .setLanguage(sub.language)
                .setLabel(sub.language)
                .build()
        }
        val item = MediaItem.Builder()
            .setUri(request.url)
            .apply { ContentMapping.mimeTypeFor(request.url)?.let { setMimeType(it) } }
            .setSubtitleConfigurations(subtitles)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
            override fun onPlaybackStateChanged(playbackState: Int) = refresh()
            override fun onPlayerError(error: PlaybackException) {
                _state.update { it.copy(error = error.errorCodeName + ": " + (error.message ?: "")) }
            }
        })
        player.setMediaItem(item, request.startPositionMs)
        player.playWhenReady = true
        player.prepare()

        ticker = scope.launch {
            while (isActive) {
                refresh()
                delay(500)
            }
        }
    }

    private fun refresh() {
        _state.update {
            it.copy(
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0),
                durationMs = player.duration.takeIf { d -> d != C.TIME_UNSET } ?: 0,
                ended = player.playbackState == Player.STATE_ENDED,
            )
        }
    }

    override fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    override fun pause() = player.pause()

    override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    override fun cycleSubtitles(): String = cycleTrack(C.TRACK_TYPE_TEXT, allowOff = true)

    override fun cycleAudio(): String = cycleTrack(C.TRACK_TYPE_AUDIO, allowOff = false)

    /** Steps through the available tracks of one type; text tracks also get an "Off" position. */
    private fun cycleTrack(type: Int, allowOff: Boolean): String {
        val groups = player.currentTracks.groups.filter { it.type == type && it.isSupported }
        val choices = groups.flatMap { g -> (0 until g.length).map { g to it } }
        if (choices.isEmpty()) return if (type == C.TRACK_TYPE_TEXT) "No subtitles" else "No other audio"

        val selected = choices.indexOfFirst { (g, i) -> g.isTrackSelected(i) }
        val next = if (allowOff) {
            // Positions: each track, then "off" (-1), then back to the first.
            if (selected == choices.lastIndex) -1 else selected + 1
        } else {
            (selected + 1) % choices.size
        }

        val builder = player.trackSelectionParameters.buildUpon()
        if (next == -1) {
            builder.setTrackTypeDisabled(type, true)
            player.trackSelectionParameters = builder.build()
            return "Subtitles off"
        }
        val (group, index) = choices[next]
        builder.setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
        player.trackSelectionParameters = builder.build()
        return label(group, index)
    }

    private fun label(group: Tracks.Group, index: Int): String {
        val format = group.getTrackFormat(index)
        return format.label ?: format.language ?: "Track ${index + 1}"
    }

    override fun release() {
        ticker?.cancel()
        player.release()
    }

    private fun subtitleMime(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            path.endsWith(".ass") || path.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            path.endsWith(".ttml") || path.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }
}
