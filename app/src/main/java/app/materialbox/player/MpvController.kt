package app.materialbox.player

import android.content.Context
import android.util.Base64
import android.view.Surface
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate

/**
 * mpv via libmpv. Used for anime by default: better ASS subtitle rendering,
 * broader codec support and mpv's high-quality scalers.
 */
class MpvController(context: Context, private val request: PlaybackRequest) : VideoController {

    override val engineName = "mpv"
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state

    private val mpv: MPVLib = MPVLib.create(context.applicationContext)
        ?: throw IllegalStateException("mpv failed to start on this device")
    private var released = false
    private var fileLoaded = false

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String, value: Double) {
            when (property) {
                "time-pos" -> _state.update { it.copy(positionMs = (value * 1000).toLong()) }
                "duration" -> _state.update { it.copy(durationMs = (value * 1000).toLong()) }
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            when (property) {
                "pause" -> _state.update { it.copy(isPlaying = !value) }
                "paused-for-cache" -> _state.update { it.copy(isBuffering = value) }
                "eof-reached" -> if (value) _state.update { it.copy(ended = true, isPlaying = false) }
            }
        }

        override fun event(eventId: Int) {
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                    fileLoaded = true
                    _state.update { it.copy(isBuffering = false) }
                    addSubtitles()
                }
                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> _state.update { it.copy(isBuffering = false) }
            }
        }

        override fun eventEndFile(reason: Int, error: Int) {
            if (error != 0 && !fileLoaded) {
                _state.update { it.copy(error = "mpv could not open this stream (error $error)") }
            }
        }
    }

    init {
        with(mpv) {
            // Video output: GPU renderer on Android's surface with hardware decoding.
            setOptionString("vo", "gpu")
            setOptionString("gpu-context", "android")
            setOptionString("opengl-es", "yes")
            setOptionString("hwdec", "mediacodec-copy")
            setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
            setOptionString("ao", "audiotrack,opensles")
            // Streaming: generous cache for flaky debrid/CDN links.
            setOptionString("cache", "yes")
            setOptionString("demuxer-max-bytes", "${64 * 1024 * 1024}")
            setOptionString("demuxer-max-back-bytes", "${32 * 1024 * 1024}")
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

    fun attachSurface(surface: Surface) {
        if (released) return
        mpv.attachSurface(surface)
        mpv.setOptionString("force-window", "yes")
        mpv.setPropertyString("vo", "gpu")
        if (!started) {
            started = true
            mpv.command(arrayOf("loadfile", request.url))
        }
    }

    fun surfaceSizeChanged(width: Int, height: Int) {
        if (!released) mpv.setPropertyString("android-surface-size", "${width}x$height")
    }

    fun detachSurface() {
        if (released) return
        // mpv needs vo=null while it has no surface to draw on (e.g. app backgrounded).
        mpv.setPropertyString("vo", "null")
        mpv.setOptionString("force-window", "no")
        mpv.detachSurface()
    }

    private fun addSubtitles() {
        for (sub in request.subtitles) {
            mpv.command(arrayOf("sub-add", sub.url, "auto", sub.language, sub.language))
        }
    }

    override fun togglePlay() {
        val paused = mpv.getPropertyBoolean("pause") ?: false
        mpv.setPropertyBoolean("pause", !paused)
    }

    override fun pause() {
        if (!released) mpv.setPropertyBoolean("pause", true)
    }

    override fun seekTo(positionMs: Long) {
        mpv.command(arrayOf("seek", "${positionMs / 1000.0}", "absolute"))
    }

    override fun cycleSubtitles(): String {
        mpv.command(arrayOf("cycle", "sub"))
        val sid = mpv.getPropertyString("sid")
        if (sid == null || sid == "no") return "Subtitles off"
        return trackLabel("sub")
    }

    override fun cycleAudio(): String {
        mpv.command(arrayOf("cycle", "audio"))
        return trackLabel("audio")
    }

    private fun trackLabel(type: String): String {
        val title = mpv.getPropertyString("current-tracks/$type/title")
        val lang = mpv.getPropertyString("current-tracks/$type/lang")
        return listOfNotNull(title, lang).joinToString(" · ").ifBlank { "Track ${mpv.getPropertyString(if (type == "sub") "sid" else "aid")}" }
    }

    override fun release() {
        if (released) return
        released = true
        mpv.removeObserver(observer)
        mpv.destroy()
    }

    private companion object {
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
}
