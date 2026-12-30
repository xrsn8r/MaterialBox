package app.materialbox.desktop

import app.materialbox.player.TrackMatcher
import app.materialbox.player.TrackType
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.CoroutineExceptionHandler
import app.materialbox.data.ANY_AGE
import app.materialbox.data.stremio.AddonCache
import app.materialbox.common.attempt
import kotlinx.coroutines.flow.takeWhile
import app.materialbox.data.CalendarRepository
import app.materialbox.data.ai.SuggestionsRepository
import app.materialbox.data.ai.OpenRouterClient
import app.materialbox.player.forPlayback
import app.materialbox.player.UpNextRules
import app.materialbox.player.StreamMatcher
import app.materialbox.player.SkipRules
import app.materialbox.player.Episodes
import app.materialbox.player.ProgressRecorder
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
import app.materialbox.data.StreamHabit
import app.materialbox.data.StreamRanking
import app.materialbox.desktop.ui.Accent
import app.materialbox.desktop.ui.schemeFor
import androidx.compose.ui.graphics.toArgb
import app.materialbox.data.ContentRepository
import app.materialbox.data.StreamRepository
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

/** Videos\MaterialBox in the user's folder. */
fun defaultDownloadDir() = File(System.getProperty("user.home"), "Videos${File.separator}MaterialBox")

class AppContainer(dir: File = dataDir()) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> System.err.println("Background work failed: ${e.stackTraceToString()}") })
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    val stremio = StremioClient(http, AddonCache(File(dir, "addon_cache")))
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
    val progress = ProgressRecorder(library, simkl)
    val mdblist = MdbListRepository(prefs, http)
    val suggestions = SuggestionsRepository(prefs, OpenRouterClient(http, stremio.json), content, library, dir, stremio.json, scope)
    val calendar = CalendarRepository(content, library)
    val downloads = DesktopDownloads(http, stremio.json, scope, dir) { settings.downloadDir.first().ifBlank { null }?.let(::File) ?: defaultDownloadDir() }
    val updates = DesktopUpdater(http, scope)
    val live = LiveClient(http, stremio.json, scope, "desktop") { sync.liveCredentials() }
    val liveDesktop = LiveDesktop(this, live).also { it.start() }

    /** A title's details from its addon, or (offline) as they were when an episode was downloaded. */
    suspend fun details(item: MediaItem, maxAge: Long = ANY_AGE): Result<Details> =
        attempt { content.details(item, maxAge) }.recoverCatching { downloads.details(item.id) ?: throw it }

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
    /** One video is opened at a time: two quick presses mustn't open two players. */
    private val opening = Mutex()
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
    fun hasNext() = current?.let { (d, e, _) -> Episodes.next(d, e) != null } == true
    fun hasPrev() = current?.let { (d, e, _) -> Episodes.previous(d, e) != null } == true
    fun currentItem() = current?.let { (d, e, _) -> d to e }

    private suspend fun info(details: Details, episode: EpisodeItem): PlayerInfo {
        val accent = Accent.entries.firstOrNull { it.name == c.settings.accent.first() } ?: Accent.VIOLET
        val hex = "%06X".format(schemeFor(accent.seed.toInt(), true).primary.toArgb() and 0xFFFFFF)
        val sub = if (details.movie != null) details.item.year.orEmpty()
            else listOfNotNull(Episodes.label(details, episode), episode.title.takeIf { it.isNotBlank() }).joinToString(" · ")
        return PlayerInfo(details.item.title, sub, Episodes.next(details, episode) != null, Episodes.previous(details, episode) != null, hex)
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
            val label = Episodes.label(details, episode)
            val anime = item.kind == MediaKind.ANIME
            val tracks = c.settings.showTracks(item.id).withDefaults(c.settings.defaultLanguages.first(), anime)
            val start = startMs ?: c.library.resumePosition(item.id, episode.videoId)
            val title = if (details.movie != null) item.title else "${item.title} · $label"
            val info = info(details, episode).copy(fullscreen = _fullscreen.value)
            val s = opening.withLock {
                current = Triple(details, episode, option)
                currentInfo = info
                _now.value = NowPlaying(item, episode, label, start)
                lastSaved = System.currentTimeMillis()

                // Already open: switch videos in the same window instead of closing and reopening it.
                val open = session?.takeIf { it.state.value.running }
                if (open != null) {
                    open.load(url, title, start, option.subtitles.map { it.url }, tracks, option.headers, info)
                    loadSkips(open, details, episode)
                    return@launch
                }
                val config = buildString {
                    // Settings → Subtitles first, so the account's own mpv.conf can still override it.
                    c.settings.subtitleStyle.first().mpvOptions().forEach { (k, v) -> append(k).append('=').append(v).append('\n') }
                    append(c.settings.mpvConfig.first()).append('\n')
                    append(MpvSession.headerConfig(option.headers))
                }
                val s = MpvSession(mpv, c.scope, onAction = { action ->
                    when (action) {
                        "fullscreen" -> setFullscreen(!_fullscreen.value)
                        else -> c.scope.launch { (if (action == "next") playNeighbour(+1) else playNeighbour(-1))?.let { _error.value = it } }
                    }
                }, onTrack = { type, track ->
                    // Kept for the next episode, as on the phone and TV.
                    current?.let { (d, _, _) -> c.settings.rememberTrack(d.item.id, type, TrackMatcher.choiceFor(track)) }
                })
                session = s
                VideoSurface.onKey = { k -> s.keypress(k) }
                VideoSurface.onInput = { cmd -> s.input(*cmd.toTypedArray()) }
                // Play inside the app window; if the video area can't be had, fall back to mpv's own window.
                _showPlayer.value = true
                val wid = withTimeoutOrNull(5_000) { VideoSurface.awaitHandle() }
                if (wid == null) _showPlayer.value = false
                attempt {
                    s.start(
                        url = url, title = title, startMs = start,
                        subtitles = option.subtitles.map { it.url to it.language },
                        tracks = tracks, extraConfig = config, fullscreen = true, info = info, wid = wid,
                    ) { end ->
                        c.scope.launch {
                            val played = current ?: return@launch
                            if (session === s) {
                                _showPlayer.value = false
                                setFullscreen(false)
                                // Before the next episode starts, which sets these again.
                                session = null; current = null; currentInfo = null
                            }
                            finish(played.first, played.second, played.third, end)
                        }
                    }
                }.onFailure {
                    session = null; current = null; currentInfo = null
                    _showPlayer.value = false
                    _now.value = null
                    _error.value = "mpv couldn't start. Check the mpv.exe chosen in Settings → Playback."
                    return@launch
                }
                s
            }
            loadSkips(s, details, episode)
            // Save progress every 15 seconds while it plays.
            s.state.takeWhile { it.running }.collect { st ->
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
        val target = (if (step > 0) Episodes.next(details, episode) else Episodes.previous(details, episode))
            ?: return if (step > 0) "This is the last episode" else "This is the first episode"
        session?.state?.value?.let { st -> if (st.durationMs > 0) save(details, episode, st.positionMs, st.durationMs) }
        return playLike(details, target, option)
    }

    /** Plays [target] with the stream most like [like] (same addon and resolution), within the stream filters. */
    private suspend fun playLike(details: Details, target: EpisodeItem, like: StreamOption): String? {
        // A downloaded copy plays from this computer.
        c.downloads.offline(details.item.id, target.videoId)?.let { play(details, target, it, startMs = 0); return null }
        val options = attempt { c.streams.streams(c.addons.addons.first(), details, target).options }.getOrNull()
            ?: return "Couldn't find streams for that episode"
        val pick = StreamMatcher.forEpisode(like, options, c.settings.streamPrefs.first())
            ?: return "No playable stream for that episode"
        play(details, target, pick, startMs = 0)
        return null
    }

    /** "Play here" from the phone: finds [item]'s episode, picks a stream and plays it. */
    suspend fun open(item: MediaItem, videoId: String, positionMs: Long, hint: StreamHabit?): String? {
        val details = attempt { c.content.detailsWith(item, videoId) }.recoverCatching { c.downloads.details(item.id) ?: throw it }.getOrNull() ?: return "Couldn't load ${item.title}"
        val episode = details.movie?.takeIf { it.videoId == videoId }
            ?: details.seasons.flatMap { it.episodes }.firstOrNull { it.videoId == videoId }
            ?: details.movie
            ?: return "Couldn't find that episode"
        c.downloads.offline(item.id, episode.videoId)?.let { play(details, episode, it, startMs = positionMs.coerceAtLeast(0)); return null }
        val addons = c.addons.addons.first()
        if (addons.isEmpty()) return "Add an addon on this computer first"
        val options = attempt { c.streams.streams(addons, details, episode).options }.getOrNull() ?: return "Couldn't find streams for ${item.title}"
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
            val segs = c.skips.forPlayback(mode, details.item, episode, isMovie = details.movie != null)
            if (segs.isEmpty() || session !== s) return@launch
            if (mode == SkipMode.AUTO) {
                val done = mutableSetOf<SkipSegment>()
                s.state.takeWhile { it.running }.collect { st ->
                    val seg = SkipRules.active(segs, st.positionMs, ignored = done) ?: return@collect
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

    private suspend fun finish(details: Details, episode: EpisodeItem, like: StreamOption, end: MpvState) {
        save(details, episode, end.positionMs, end.durationMs, end.ended)
        if (end.failed) {
            _now.value = null
            _error.value = if (end.durationMs > 0) "The stream broke off. Play it again to go on from here, or pick another stream."
                else "This stream couldn't be played. Pick another one."
            return
        }
        val done = end.ended || (end.durationMs > 0 && end.positionMs.toFloat() / end.durationMs >= LibraryRepository.WATCHED_AT)
        val next = if (done) Episodes.next(details, episode) else null
        _now.value = _now.value?.copy(finished = true, next = next)
        // Settings → Playback → Autoplay next episode: when an episode plays to the end, the next one starts.
        if (end.ended && UpNextRules.longEnough(end.durationMs) && next != null && c.settings.autoplayNext.first()) {
            c.scope.launch { playLike(details, next, like)?.let { _error.value = it } }
        }
        c.sync.requestSync(0)
    }

    private suspend fun save(details: Details, episode: EpisodeItem, pos: Long, dur: Long, ended: Boolean = false) {
        c.progress.save(details.item, episode.videoId, Episodes.label(details, episode), episode, details.movie != null, pos, dur, ended)
        c.sync.requestSync(2_000)
    }
}
