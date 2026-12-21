package app.materialbox.desktop

import app.materialbox.data.ContentRepository
import app.materialbox.data.StreamRepository
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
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
    val addons = AddonStore(prefs, stremio)
    val content = ContentRepository(stremio, addons)
    val tmdb = TmdbArt(prefs, http)
    val streams = StreamRepository(stremio)
    val library = LibraryStore(prefs, stremio.json)
    val settings = SettingsStore(prefs, stremio.json)
    val sync = SyncManager(prefs, dir, deviceName = ::deviceName, http, stremio.json, scope, onAddonsChanged = { addons.syncManifests() })
    val player = PlaybackController(this)
    val updates = DesktopUpdater(http, scope)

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

    fun clearError() { _error.value = null }
    fun dismiss() { if (session?.state?.value?.running != true) _now.value = null }
    fun stop() { session?.stop() }

    fun play(details: Details, episode: EpisodeItem, option: StreamOption) {
        val url = option.url ?: return
        c.scope.launch {
            val mpv = MpvLocator.find(c.settings.mpvPath.first())
            if (mpv == null) {
                _error.value = "mpv wasn't found. Choose mpv.exe in Settings → Playback."
                return@launch
            }
            session?.stop()
            val item = details.item
            val label = label(details, episode)
            val anime = item.kind == MediaKind.ANIME
            val tracks = c.settings.showTracks(item.id).withDefaults(c.settings.defaultLanguages.first(), anime)
            val start = c.library.resumePosition(item.id, episode.videoId)
            val title = if (details.movie != null) item.title else "${item.title} · $label"
            val headers = option.headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
            val config = buildString {
                append(c.settings.mpvConfig.first())
                if (headers.isNotBlank()) append("\nhttp-header-fields=\"").append(headers.replace("\"", "")).append("\"\n")
            }
            val s = MpvSession(mpv, c.scope)
            session = s
            _now.value = NowPlaying(item, episode, label, start)
            lastSaved = System.currentTimeMillis()
            s.start(
                url = url, title = title, startMs = start,
                subtitles = option.subtitles.map { it.url to it.language },
                tracks = tracks, extraConfig = config, fullscreen = true,
            ) { end -> c.scope.launch { finish(details, episode, end) } }
            // Save progress every 15 seconds while it plays.
            s.state.collect { st ->
                if (!st.running) return@collect
                _now.value = _now.value?.copy(positionMs = st.positionMs, durationMs = st.durationMs)
                if (st.durationMs > 0 && System.currentTimeMillis() - lastSaved > 15_000) {
                    lastSaved = System.currentTimeMillis()
                    save(details, episode, st.positionMs, st.durationMs)
                }
            }
        }
    }

    private suspend fun finish(details: Details, episode: EpisodeItem, end: MpvState) {
        if (end.durationMs > 0) {
            val pos = if (end.ended) end.durationMs else end.positionMs
            save(details, episode, pos, end.durationMs)
        }
        val done = end.ended || (end.durationMs > 0 && end.positionMs.toFloat() / end.durationMs >= LibraryStore.WATCHED_AT)
        _now.value = _now.value?.copy(finished = true, next = if (done) nextEpisode(details, episode) else null)
        c.sync.requestSync(0)
    }

    private suspend fun save(details: Details, episode: EpisodeItem, pos: Long, dur: Long) {
        c.library.record(WatchEntry(details.item, episode.videoId, label(details, episode), pos, dur, System.currentTimeMillis()))
        c.sync.requestSync(2_000)
    }

    companion object {
        fun label(details: Details, ep: EpisodeItem): String =
            if (details.movie != null) "Movie" else if (ep.season > 0) "S${ep.season} · E${ep.number}" else "E${ep.number}"

        fun nextEpisode(details: Details, ep: EpisodeItem): EpisodeItem? {
            val all = details.seasons.flatMap { it.episodes }
            val i = all.indexOfFirst { it.videoId == ep.videoId }
            return if (i >= 0) all.getOrNull(i + 1) else null
        }
    }
}
