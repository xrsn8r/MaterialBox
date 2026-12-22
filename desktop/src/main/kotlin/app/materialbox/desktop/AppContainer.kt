package app.materialbox.desktop

import app.materialbox.data.TmdbRepository
import app.materialbox.data.LibraryRepository
import app.materialbox.data.AddonRepository
import app.materialbox.data.MdbListRepository
import app.materialbox.data.SimklRepository
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.coroutines.Job
import app.materialbox.data.SkipMode
import app.materialbox.data.SkipSegment
import app.materialbox.data.SkipTimesRepository
import app.materialbox.data.AnimeMapping
import kotlinx.coroutines.withTimeoutOrNull
import app.materialbox.data.live.LiveClient
import app.materialbox.data.StreamFacts
import app.materialbox.data.StreamHabit
import app.materialbox.data.StreamRanking
import app.materialbox.desktop.ui.Accent
import app.materialbox.desktop.ui.schemeFor
import androidx.compose.ui.graphics.toArgb
import app.materialbox.data.ContentRepository
import app.materialbox.data.StreamRepository
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import app.materialbox.data.mpvOptions
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.sync.SyncManager
import app.materialbox.player.withDefaults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Where the desktop app keeps its files: %APPDATA%\MaterialBox on Windows, ~/.materialbox elsewhere. */
fun dataDir(): File {
    val appData = System.getenv("APPDATA")
    return (if (appData != null) File(appData, "MaterialBox") else File(System.getProperty("user.home"), ".materialbox")).apply { mkdirs() }
}

class AppContainer(dir: File = dataDir()) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    val stremio = StremioClient(http)
    val prefs = JsonPrefStore(File(dir, "prefs.json"))
    val addons = AddonRepository(prefs, stremio)
    val content = ContentRepository(stremio, addons)
    val streams = StreamRepository(stremio)
    val library = LibraryRepository(prefs, stremio.json)
    val settings = DesktopSettings(prefs)
    val sync = SyncManager(prefs, dir, deviceName = ::deviceName, http, stremio.json, scope, onAddonsChanged = { addons.syncManifests() })
    val player = PlaybackController(this)
    val anime = AnimeMapping(http)
    val tmdb = TmdbRepository(prefs, http, anime, backdropSize = "original")
    val skips = SkipTimesRepository(http, anime) { settings.animeSkipClientId.first() }
    /** Simkl is a tracker only: watched episodes and watchlist additions are sent, nothing is read back. */
    val simkl = SimklRepository(prefs, http, anime, BuildInfo.SIMKL_CLIENT_ID)
    val mdblist = MdbListRepository(prefs, http)
    val updates = DesktopUpdater(http, scope)
    val live = LiveClient(http, stremio.json, scope, "desktop") { sync.liveCredentials() }
    val liveDesktop = LiveDesktop(this, live).also { it.start() }

    private fun deviceName(): String {
        val host = runCatching { InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() && it != "localhost" }
        val os = if (MpvLocator.isWindows) "Windows" else System.getProperty("os.name")
        return listOfNotNull(host, os).joinToString(" · ").ifBlank { "Computer" }
    }
}

/** What's playing, for the "Playing in mpv" card in the app window. */
data class NowPlaying(
    val item: MediaItem,
    val episode: EpisodeItem,
    val label: String,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** Set when mpv closed at the end of an episode that has a next one. */
    val next: EpisodeItem? = null,
    val finished: Boolean = false,
)

/** Starts mpv for a stream and keeps the library (and the server) up to date while it plays. */
class PlaybackController(private val c: AppContainer) {
    private val _now = MutableStateFlow<NowPlaying?>(null)
    val now: StateFlow<NowPlaying?> = _now
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private var session: MpvSession? = null
    private var lastSaved = 0L
    /** What's in the player right now. */
    private var current: Triple<Details, EpisodeItem, StreamOption>? = null
    private var currentInfo: PlayerInfo? = null
    private val _showPlayer = MutableStateFlow(false)
    /** The player fills the app window (mpv draws into [VideoSurface]). */
    val showPlayer: StateFlow<Boolean> = _showPlayer
    private val _fullscreen = MutableStateFlow(false)
    /** The app window should be full screen (toggled from the player's controls). */
    val fullscreen: StateFlow<Boolean> = _fullscreen

    fun setFullscreen(on: Boolean) {
        _fullscreen.value = on
        currentInfo = currentInfo?.copy(fullscreen = on)?.also { session?.updateInfo(it) }
    }

    fun clearError() { _error.value = null }
    fun dismiss() { if (session?.state?.value?.running != true) _now.value = null }
    fun stop() { session?.stop() }
    val playing: Boolean get() = session?.state?.value?.running == true
    val mpvState: StateFlow<MpvState>? get() = session?.state
    fun togglePause() { session?.togglePause() }
    fun setPaused(p: Boolean) { session?.setPaused(p) }
    fun seekTo(ms: Long) { session?.seekTo(ms) }
    fun seekBy(ms: Long) { session?.seekBy(ms) }
    fun hasNext() = current?.let { (d, e, _) -> nextEpisode(d, e) != null } == true
    fun hasPrev() = current?.let { (d, e, _) -> previousEpisode(d, e) != null } == true
    fun currentItem() = current?.let { (d, e, _) -> d to e }

    private suspend fun info(details: Details, episode: EpisodeItem): PlayerInfo {
        val accent = Accent.entries.firstOrNull { it.name == c.settings.accent.first() } ?: Accent.VIOLET
        val hex = "%06X".format(schemeFor(accent.seed.toInt(), true).primary.toArgb() and 0xFFFFFF)
        val sub = if (details.movie != null) details.item.year.orEmpty()
            else listOfNotNull(label(details, episode), episode.title.takeIf { it.isNotBlank() }).joinToString(" · ")
        return PlayerInfo(details.item.title, sub, nextEpisode(details, episode) != null, previousEpisode(details, episode) != null, hex)
    }

    /** Plays [episode]; [startMs] overrides where it resumes (from a remote "Play here"). */
    fun play(details: Details, episode: EpisodeItem, option: StreamOption, startMs: Long? = null) {
        val url = option.url ?: return
        c.scope.launch {
            val mpv = MpvLocator.find(c.settings.mpvPath.first())
            if (mpv == null) {
                _error.value = "mpv wasn't found. Choose mpv.exe in Settings → Playback."
                return@launch
            }
            val item = details.item
            val label = label(details, episode)
            val anime = item.kind == MediaKind.ANIME
            val tracks = c.settings.showTracks(item.id).withDefaults(c.settings.defaultLanguages.first(), anime)
            val start = startMs ?: c.library.resumePosition(item.id, episode.videoId)
            val title = if (details.movie != null) item.title else "${item.title} · $label"
            val headers = option.headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
            val info = info(details, episode).copy(fullscreen = _fullscreen.value)
            current = Triple(details, episode, option)
            currentInfo = info
            _now.value = NowPlaying(item, episode, label, start)
            lastSaved = System.currentTimeMillis()

            // Already open: switch videos in the same window instead of closing and reopening it.
            val open = session?.takeIf { it.state.value.running }
            if (open != null) {
                open.load(url, title, start, option.subtitles.map { it.url }, tracks, headers.replace("\"", ""), info)
                loadSkips(open, details, episode)
                return@launch
            }
            val config = buildString {
                // Settings → Subtitles first, so the account's own mpv.conf can still override it.
                c.settings.subtitleStyle.first().mpvOptions().forEach { (k, v) -> append(k).append('=').append(v).append('\n') }
                append(c.settings.mpvConfig.first())
                if (headers.isNotBlank()) append("\nhttp-header-fields=\"").append(headers.replace("\"", "")).append("\"\n")
            }
            val s = MpvSession(mpv, c.scope) { action ->
                when (action) {
                    "fullscreen" -> setFullscreen(!_fullscreen.value)
                    else -> c.scope.launch { if (action == "next") playNeighbour(+1) else playNeighbour(-1) }
                }
            }
            session = s
            VideoSurface.onKey = { k -> s.keypress(k) }
            VideoSurface.onInput = { cmd -> s.input(*cmd.toTypedArray()) }
            // Play inside the app window; if the video area can't be had, fall back to mpv's own window.
            _showPlayer.value = true
            val wid = withTimeoutOrNull(5_000) { VideoSurface.awaitHandle() }
            if (wid == null) _showPlayer.value = false
            s.start(
                url = url, title = title, startMs = start,
                subtitles = option.subtitles.map { it.url to it.language },
                tracks = tracks, extraConfig = config, fullscreen = true, info = info, wid = wid,
            ) { end ->
                c.scope.launch {
                    if (session === s) {
                        _showPlayer.value = false
                        setFullscreen(false)
                    }
                    val (d, e, _) = current ?: return@launch
                    finish(d, e, end)
                    if (session === s) { session = null; current = null; currentInfo = null }
                }
            }
            loadSkips(s, details, episode)
            // Save progress every 15 seconds while it plays.
            s.state.collect { st ->
                if (!st.running) return@collect
                val (d, e, _) = current ?: return@collect
                _now.value = _now.value?.copy(positionMs = st.positionMs, durationMs = st.durationMs)
                if (st.durationMs > 0 && System.currentTimeMillis() - lastSaved > 15_000) {
                    lastSaved = System.currentTimeMillis()
                    save(d, e, st.positionMs, st.durationMs)
                }
            }
        }
    }

    /** Next (+1) or previous (-1) episode, with a stream like the one playing. */
    suspend fun playNeighbour(step: Int): String? {
        val (details, episode, option) = current ?: return "Nothing is playing"
        val target = (if (step > 0) nextEpisode(details, episode) else previousEpisode(details, episode))
            ?: return if (step > 0) "This is the last episode" else "This is the first episode"
        session?.state?.value?.let { st -> if (st.durationMs > 0) save(details, episode, st.positionMs, st.durationMs) }
        return playLike(details, target, option)
    }

    /** Plays [target] with the stream most like [like] (same addon and resolution), within the stream filters. */
    private suspend fun playLike(details: Details, target: EpisodeItem, like: StreamOption): String? {
        val options = runCatching { c.streams.streams(c.addons.addons.first(), details, target).options }.getOrNull()
            ?: return "Couldn't find streams for that episode"
        val facts = StreamFacts.of(like)
        val pick = StreamRanking.pick(options, c.settings.streamPrefs.first(), StreamHabit(like.addonName, facts.quality, facts.source))
            ?: return "No playable stream for that episode"
        play(details, target, pick, startMs = 0)
        return null
    }

    /** "Play here" from the phone: finds [item]'s episode, picks a stream and plays it. */
    suspend fun open(item: MediaItem, videoId: String, positionMs: Long, hint: StreamHabit?): String? {
        val details = runCatching { c.content.details(item) }.getOrNull() ?: return "Couldn't load ${item.title}"
        val episode = details.movie?.takeIf { it.videoId == videoId }
            ?: details.seasons.flatMap { it.episodes }.firstOrNull { it.videoId == videoId }
            ?: details.movie
            ?: return "Couldn't find that episode"
        val addons = c.addons.addons.first()
        if (addons.isEmpty()) return "Add an addon on this computer first"
        val options = runCatching { c.streams.streams(addons, details, episode).options }.getOrNull() ?: return "Couldn't find streams for ${item.title}"
        val pick = StreamRanking.pick(options, c.settings.streamPrefs.first(), hint) ?: return "No playable stream for ${item.title}"
        play(details, episode, pick, startMs = positionMs.coerceAtLeast(0))
        return null
    }

    private var skipJob: Job? = null

    /**
     * Anime skip times (anime-skip.com, then AniSkip) for Settings → Playback → Skip intros:
     * a Skip button in the controls, or skipped automatically.
     */
    private fun loadSkips(s: MpvSession, details: Details, episode: EpisodeItem) {
        skipJob?.cancel()
        s.setSegments("[]")
        skipJob = c.scope.launch {
            val mode = c.settings.skipMode.first()
            if (mode == SkipMode.OFF || details.item.kind != MediaKind.ANIME || details.movie != null) return@launch
            val segs = runCatching { c.skips.segments(details.item.id, details.item.title, episode.season, episode.number) }.getOrDefault(emptyList())
            if (segs.isEmpty() || session !== s) return@launch
            if (mode == SkipMode.AUTO) {
                val done = mutableSetOf<SkipSegment>()
                s.state.collect { st ->
                    if (!st.running) return@collect
                    val seg = segs.firstOrNull { it !in done && st.positionMs >= it.startMs && st.positionMs < it.endMs - 1_000 } ?: return@collect
                    done += seg
                    s.seekTo(seg.endMs)
                }
            } else {
                s.setSegments(JsonArray(segs.map { seg ->
                    JsonObject(mapOf("start" to JsonPrimitive(seg.startMs / 1000.0), "end" to JsonPrimitive(seg.endMs / 1000.0), "label" to JsonPrimitive(seg.kind.label)))
                }).toString())
            }
        }
    }

    private suspend fun finish(details: Details, episode: EpisodeItem, end: MpvState) {
        if (end.durationMs > 0) {
            val pos = if (end.ended) end.durationMs else end.positionMs
            save(details, episode, pos, end.durationMs)
        }
        val done = end.ended || (end.durationMs > 0 && end.positionMs.toFloat() / end.durationMs >= LibraryRepository.WATCHED_AT)
        val next = if (done) nextEpisode(details, episode) else null
        _now.value = _now.value?.copy(finished = true, next = next)
        // Settings → Playback → Autoplay next episode: when an episode plays to the end, the next one starts.
        val like = current?.third
        if (end.ended && next != null && like != null && c.settings.autoplayNext.first()) {
            c.scope.launch { playLike(details, next, like)?.let { _error.value = it } }
        }
        c.sync.requestSync(0)
    }

    private suspend fun save(details: Details, episode: EpisodeItem, pos: Long, dur: Long) {
        // First time past the watched mark: tell Simkl (no-op when not signed in).
        if (c.library.record(WatchEntry(details.item, episode.videoId, label(details, episode), pos, dur, System.currentTimeMillis()))) {
            runCatching { c.simkl.markWatched(details.item, episode.season, episode.number, isMovie = details.movie != null) }
        }
        c.sync.requestSync(2_000)
    }

    companion object {
        fun label(details: Details, ep: EpisodeItem): String =
            if (details.movie != null) "Movie" else if (ep.season > 0) "S${ep.season} · E${ep.number}" else "E${ep.number}"

        fun nextEpisode(details: Details, ep: EpisodeItem): EpisodeItem? = neighbour(details, ep, +1)
        fun previousEpisode(details: Details, ep: EpisodeItem): EpisodeItem? = neighbour(details, ep, -1)

        private fun neighbour(details: Details, ep: EpisodeItem, step: Int): EpisodeItem? {
            if (details.movie != null) return null
            val all = details.seasons.filter { (it.number == 0) == (ep.season == 0) }.sortedBy { it.number }
                .flatMap { s -> s.episodes.sortedBy { it.number } }
            val i = all.indexOfFirst { it.videoId == ep.videoId }
            return if (i >= 0) all.getOrNull(i + step) else null
        }
    }
}
