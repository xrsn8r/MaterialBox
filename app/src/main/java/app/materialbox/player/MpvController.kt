package app.materialbox.player

import android.os.Build
import android.content.Context
import android.util.Base64
import android.view.Surface
import app.materialbox.data.PlayerPrefs
import app.materialbox.data.SubEdge
import app.materialbox.data.SubtitleStyle
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * mpv via libmpv. Used for anime by default: better ASS subtitle rendering,
 * broader codec support and mpv's high-quality scalers.
 */
class MpvController(
    context: Context,
    private val request: PlaybackRequest,
    private val prefs: PlayerPrefs = PlayerPrefs(),
    /** TV boxes: weak GPU and memory, so use mpv's cheapest rendering path. */
    private val lowPower: Boolean = false,
) : VideoController, DrawsOnSurface {

    override val engineName = "mpv"
    private val _state = MutableStateFlow(PlaybackState(positionMs = request.startPositionMs))
    override val state: StateFlow<PlaybackState> = _state

    // libmpv only copes with one player at a time. When a new player replaces an old one (next episode,
    // "Play on TV" while something plays), Compose builds the new one before the old one is disposed,
    // so stop the old one first or mpv fails to start and playback drops to ExoPlayer.
    // With one that won't stop, the caller goes on with ExoPlayer.
    init {
        current?.release()
        check(leaving?.awaitEnd(2_000) != false) { "The last mpv is still closing" }
    }

    private val mpv: MPVLib = MPVLib.create(context.applicationContext)
        ?: throw IllegalStateException("mpv failed to start on this device")
    /** Everything mpv is told or asked, in order. Its answers can take seconds. */
    private val thread = OwnThread("mpv")
    private val released get() = thread.finished

    init { current = this }
    @Volatile private var fileLoaded = false

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String, value: Double) {
            when (property) {
                // mpv reports this every frame; the UI only needs a few updates a second, and each
                // update redraws the player. Seeks (big jumps) still come through at once.
                "time-pos" -> {
                    val ms = (value * 1000).toLong()
                    val last = _state.value.positionMs
                    if (abs(ms - last) >= POSITION_STEP_MS) _state.update { it.copy(positionMs = ms) }
                }
                "duration" -> _state.update { it.copy(durationMs = (value * 1000).toLong()) }
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            when (property) {
                "pause" -> _state.update { it.copy(isPlaying = !value) }
                "paused-for-cache" -> _state.update { it.copy(isBuffering = value) }
                // Goes back to false when the end is rewound from.
                "eof-reached" -> _state.update { if (value) it.copy(ended = true, isPlaying = false) else it.copy(ended = false) }
            }
        }

        override fun event(eventId: Int) {
            if (released) return
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                    fileLoaded = true
                    _state.update { it.copy(isBuffering = false) }
                    thread.tell { addSubtitles(); matchFrameRate() }
                }
                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> _state.update { it.copy(isBuffering = false) }
            }
        }

        override fun eventEndFile(reason: Int, error: Int) {
            if (error == 0) return
            val message = if (fileLoaded) "Lost the connection to the stream."
            else "mpv couldn't open this stream. The link may have expired, or the connection dropped."
            _state.update { it.copy(error = message, isBuffering = false) }
        }
    }

    init {
        with(mpv) {
            // Video output: GPU renderer on Android's surface with hardware decoding.
            setOptionString("vo", "gpu")
            setOptionString("gpu-context", "android")
            setOptionString("opengl-es", "yes")
            if (lowPower) {
                // Zero-copy decoding straight into a GPU texture; falls back to copying when the
                // device or mpv build can't. Copying 4K frames through the CPU is what stalls weak boxes.
                setOptionString("hwdec", "mediacodec,mediacodec-copy")
                // The cheapest scalers and no extra passes: the onn-class GPUs can't keep up otherwise.
                for ((k, v) in listOf(
                    "scale" to "bilinear", "dscale" to "bilinear", "cscale" to "bilinear",
                    "dither-depth" to "no", "correct-downscaling" to "no", "linear-downscaling" to "no",
                    "sigmoid-upscaling" to "no", "deband" to "no", "interpolation" to "no",
                    "video-sync" to "audio", "hdr-compute-peak" to "no",
                )) setOptionString(k, v)
            } else {
                setOptionString("hwdec", "mediacodec-copy")
            }
            setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
            setOptionString("ao", "audiotrack,opensles")
            // Streaming: generous cache for flaky debrid/CDN links.
            setOptionString("cache", "yes")
            setOptionString("demuxer-max-bytes", "${(if (lowPower) 32 else 64) * 1024 * 1024}")
            setOptionString("demuxer-max-back-bytes", "${(if (lowPower) 8 else 32) * 1024 * 1024}")
            setOptionString("tls-verify", "yes")
            caBundle(context)?.let { setOptionString("tls-ca-file", it.absolutePath) }
            // Anime: keep styled (ASS) subtitles as authored and prefer Japanese audio when present.
            setOptionString("sub-ass-override", "no")
            setOptionString("alang", "jpn,ja,eng,en")
            setOptionString("slang", "eng,en")
            setOptionString("keep-open", "yes")
            setOptionString("force-window", "no")
            if (request.headers.isNotEmpty()) {
                // mpv separates fields with commas, so escape any inside values.
                setOptionString(
                    "http-header-fields",
                    request.headers.entries.joinToString(",") { (k, v) -> "$k: ${v.replace(",", "\\,")}" }
                )
            }
            if (request.startPositionMs > 0) {
                setOptionString("start", "${request.startPositionMs / 1000.0}")
            }
            applySubtitleStyle(prefs.subtitleStyle)
            // On TV the size also applies to styled anime subtitles, which are most of them.
            if (lowPower && prefs.subtitleStyle.sizePercent != 100) setOptionString("sub-ass-override", "scale")
            // The user's own mpv.conf (Settings → Players) loads at init and wins over the defaults above.
            // Skipped on TV: it's tuned for the phone, and options like deband or fancy scalers stall a TV box.
            if (prefs.mpvConfig.isNotBlank() && !lowPower) {
                val dir = File(context.filesDir, "mpv").apply { mkdirs() }
                File(dir, "mpv.conf").writeText(prefs.mpvConfig)
                setOptionString("config-dir", dir.absolutePath)
                setOptionString("config", "yes")
            }
            init()
            addObserver(observer)
            observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        }
    }

    private var started = false

    /** Plain-text subtitles only: sub-ass-override=no leaves styled anime subtitles as authored. */
    private fun MPVLib.applySubtitleStyle(style: SubtitleStyle) {
        fun hex(argb: Long) = "#%08X".format(argb)
        setOptionString("sub-scale", "${style.sizePercent / 100.0}")
        setOptionString("sub-color", hex(style.color.argb))
        setOptionString("sub-margin-y", "${(style.bottomPercent * 7.2).toInt()}") // mpv's scale: 720 units tall
        when (style.edge) {
            SubEdge.OUTLINE -> { setOptionString("sub-border-size", "3"); setOptionString("sub-shadow-offset", "0") }
            SubEdge.SHADOW -> { setOptionString("sub-border-size", "0"); setOptionString("sub-shadow-offset", "2") }
            SubEdge.NONE -> { setOptionString("sub-border-size", "0"); setOptionString("sub-shadow-offset", "0") }
            SubEdge.BOX -> {
                setOptionString("sub-border-style", "opaque-box")
                setOptionString("sub-border-size", "2")
                setOptionString("sub-border-color", "#B3000000")
                setOptionString("sub-back-color", "#B3000000")
            }
        }
    }

    /** Where mpv draws right now, so the screen can be told the video's frame rate. */
    private var surface: Surface? = null

    private fun fps() = mpv.getPropertyDouble("container-fps")?.toFloat()?.takeIf { it > 0f }
    override fun frameRate(): Float? = thread.ask { fps() }

    private fun matchFrameRate() {
        val target = surface?.takeIf { it.isValid } ?: return
        val fps = fps() ?: return
        if (Build.VERSION.SDK_INT >= 30) runCatching { target.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
    }

    override fun attachSurface(surface: Surface) = thread.tell {
        // Gone again before mpv got to it.
        if (!surface.isValid) return@tell
        this.surface = surface
        mpv.attachSurface(surface)
        if (fileLoaded) matchFrameRate()
        mpv.setOptionString("force-window", "yes")
        mpv.setPropertyString("vo", "gpu")
        if (!started) {
            started = true
            mpv.command(arrayOf("loadfile", request.url))
        }
    }

    override fun surfaceSizeChanged(width: Int, height: Int) = thread.tell { mpv.setPropertyString("android-surface-size", "${width}x$height") }

    /** The surface goes away once this returns, so mpv gets a moment to let go of it. */
    override fun detachSurface() {
        if (released) { thread.awaitEnd(1_000); return }
        thread.tellAndWait(1_000) {
            // mpv needs vo=null while it has no surface to draw on (e.g. app backgrounded).
            mpv.setPropertyString("vo", "null")
            mpv.setOptionString("force-window", "no")
            mpv.detachSurface()
            surface = null
        }
    }

    private fun addSubtitles() {
        for (sub in request.subtitles) {
            mpv.command(arrayOf("sub-add", sub.url, "auto", sub.language, sub.language))
        }
    }

    override fun togglePlay() = thread.tell { mpv.setPropertyBoolean("pause", !(mpv.getPropertyBoolean("pause") ?: false)) }
    override fun pause() = thread.tell { mpv.setPropertyBoolean("pause", true) }
    override fun play() = thread.tell { mpv.setPropertyBoolean("pause", false) }
    override fun setSpeed(speed: Float) = thread.tell { mpv.setPropertyDouble("speed", speed.toDouble()) }
    override fun setSubtitleDelay(ms: Long) = thread.tell { mpv.setPropertyDouble("sub-delay", ms / 1000.0) }

    override fun setSubtitleSize(percent: Int) = thread.tell {
        mpv.setPropertyString("sub-ass-override", if (percent == 100) "no" else "scale")
        mpv.setPropertyDouble("sub-scale", percent / 100.0)
    }

    override fun seekTo(positionMs: Long) = thread.tell { mpv.command(arrayOf("seek", "${positionMs / 1000.0}", "absolute")) }

    /** What [tracks] last said, for when mpv is too busy to answer. */
    private val known = ConcurrentHashMap<TrackType, List<TrackInfo>>()
    override fun tracks(type: TrackType): List<TrackInfo> {
        thread.ask { trackList(type).also { known[type] = it } }
        return known[type].orEmpty()
    }

    private fun trackList(type: TrackType): List<TrackInfo> {
        val wanted = if (type == TrackType.AUDIO) "audio" else "sub"
        val count = mpv.getPropertyInt("track-list/count") ?: 0
        return (0 until count).mapNotNull { i ->
            if (mpv.getPropertyString("track-list/$i/type") != wanted) return@mapNotNull null
            val id = mpv.getPropertyString("track-list/$i/id") ?: return@mapNotNull null
            val lang = mpv.getPropertyString("track-list/$i/lang")
            val title = mpv.getPropertyString("track-list/$i/title")
            val langName = lang?.let { Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
            TrackInfo(
                id = id,
                label = listOfNotNull(title, langName).distinct().joinToString(" · ").ifBlank { "Track $id" },
                language = langName,
                selected = mpv.getPropertyBoolean("track-list/$i/selected") == true,
            )
        }
    }

    override fun selectTrack(type: TrackType, id: String?) = thread.tell { mpv.setPropertyString(if (type == TrackType.AUDIO) "aid" else "sid", id ?: "no") }

    override fun release() {
        if (released) return
        if (current === this) current = null
        leaving = thread
        thread.finish { mpv.removeObserver(observer); mpv.destroy() }
    }

    private companion object {
        /** The mpv player that is alive right now, if any. */
        @Volatile var current: MpvController? = null
        /** The thread of the last one that was closed. */
        @Volatile var leaving: OwnThread? = null

        /** Writes Android's trusted CA certificates to a PEM file mpv/ffmpeg can read. */
        @Synchronized
        fun caBundle(context: Context): File? {
            val file = File(context.filesDir, "cacert.pem")
            if (file.exists() && file.length() > 0 &&
                System.currentTimeMillis() - file.lastModified() < 7L * 24 * 60 * 60 * 1000
            ) return file
            return runCatching {
                val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
                val pem = buildString {
                    for (alias in store.aliases()) {
                        val cert = store.getCertificate(alias) as? X509Certificate ?: continue
                        append("-----BEGIN CERTIFICATE-----\n")
                        append(Base64.encodeToString(cert.encoded, Base64.DEFAULT))
                        append("-----END CERTIFICATE-----\n")
                    }
                }
                file.writeText(pem)
                file
            }.getOrNull()
        }
    }

    override fun videoAspect(): Float? = thread.ask { mpv.getPropertyDouble("video-params/aspect")?.toFloat()?.takeIf { it > 0f } }
}

/** How far playback moves before the reported position updates (mpv reports every frame). */
private const val POSITION_STEP_MS = 250L
