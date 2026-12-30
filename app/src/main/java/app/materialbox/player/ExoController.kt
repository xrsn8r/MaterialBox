package app.materialbox.player

import kotlinx.coroutines.cancel
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.materialbox.data.ContentMapping
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import androidx.media3.datasource.HttpDataSource
import java.util.Locale

@OptIn(UnstableApi::class)
class ExoController(context: Context, http: OkHttpClient, request: PlaybackRequest) : VideoController {

    override val engineName = "ExoPlayer"
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var reconnecting = false
    /** Lost connections since it last played. */
    private var drops = 0

    val player: ExoPlayer
    private val renderers = ShiftedSubtitles(context)

    init {
        val dataSource = OkHttpDataSource.Factory(http).setDefaultRequestProperties(request.headers)
        player = ExoPlayer.Builder(context, renderers)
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
                // A dropped connection: try again from the same spot a few times before giving up.
                if (error.errorCode in DROPPED && drops < RETRY_MS.size) {
                    reconnecting = true
                    refresh()
                    scope.launch { delay(RETRY_MS[drops++]); reconnecting = false; player.prepare() }
                    return
                }
                _state.update { it.copy(error = describe(error)) }
            }
        })
        player.setMediaItem(item, request.startPositionMs)
        player.playWhenReady = true
        player.prepare()

        scope.launch {
            while (isActive) {
                refresh()
                // Position only moves while playing; state changes arrive through the listener.
                delay(if (player.isPlaying) 500 else 2_000)
            }
        }
    }

    private fun refresh() {
        if (player.isPlaying) drops = 0
        _state.update {
            it.copy(
                isPlaying = player.isPlaying,
                isBuffering = reconnecting || player.playbackState == Player.STATE_BUFFERING,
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

    override fun play() = player.play()

    override fun setSpeed(speed: Float) = player.setPlaybackSpeed(speed)

    // (The size is the view's business: see applySubtitleStyle.)
    override fun setSubtitleDelay(ms: Long) { renderers.delayMs = ms }

    override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    private fun trackType(type: TrackType) = if (type == TrackType.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT

    override fun tracks(type: TrackType): List<TrackInfo> {
        val disabled = type == TrackType.SUBTITLE &&
            C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes
        return player.currentTracks.groups.withIndex()
            .filter { (_, g) -> g.type == trackType(type) && g.isSupported }
            .flatMap { (gi, g) ->
                (0 until g.length).filter { g.isTrackSupported(it) }.map { ti ->
                    val format = g.getTrackFormat(ti)
                    TrackInfo(
                        id = "$gi:$ti",
                        label = (format.label ?: format.language?.let { languageName(it) } ?: "Track ${ti + 1}")
                            .let { if (format.label == null && format.selectionFlags and C.SELECTION_FLAG_FORCED != 0) "$it · Forced" else it },
                        language = format.language?.let { languageName(it) },
                        selected = !disabled && g.isTrackSelected(ti),
                    )
                }
            }
    }

    override fun selectTrack(type: TrackType, id: String?) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (id == null) {
            builder.setTrackTypeDisabled(trackType(type), true)
        } else {
            val (gi, ti) = id.split(":").map { it.toInt() }
            val group = player.currentTracks.groups.getOrNull(gi) ?: return
            builder.setTrackTypeDisabled(trackType(type), false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, ti))
        }
        player.trackSelectionParameters = builder.build()
    }

    private fun languageName(code: String): String =
        Locale.forLanguageTag(code).displayLanguage.ifBlank { code }

    override fun release() {
        scope.cancel()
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

    override fun frameRate(): Float? = player.videoFormat?.frameRate?.takeIf { it > 0f }

    override fun videoAspect(): Float? {
        val v = player.videoSize
        return if (v.width > 0 && v.height > 0) v.width * v.pixelWidthHeightRatio / v.height else null
    }

    private companion object {
        val DROPPED = setOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        val RETRY_MS = listOf(1_000L, 3_000L, 6_000L)
    }

    private fun describe(error: PlaybackException): String {
        val http = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Lost the connection to the stream."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "The stream link was refused${http?.let { " ($it)" } ?: ""}. It may have expired; choose the stream again for a fresh link."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
                "ExoPlayer can't read this file's format."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "This device can't decode this video with ExoPlayer."
            else -> error.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')
                .replaceFirstChar { it.uppercase() } + "."
        }
    }
}
