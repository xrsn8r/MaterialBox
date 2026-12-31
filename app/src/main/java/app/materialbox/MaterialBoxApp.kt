package app.materialbox

import app.materialbox.data.sync.offerCode
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.withTimeoutOrNull
import app.materialbox.common.FamilyMember
import app.materialbox.data.model.MediaItem
import app.materialbox.common.FamilyApp
import app.materialbox.common.FamilyAccount
import app.materialbox.common.Family
import app.materialbox.data.RetryPictures
import app.materialbox.data.stremio.AddonCache
import app.materialbox.common.attempt
import app.materialbox.player.ProgressRecorder
import app.materialbox.data.PhoneSettings
import kotlinx.coroutines.flow.first
import app.materialbox.BuildConfig
import app.materialbox.data.DetailsCache
import app.materialbox.data.NetworkMonitor
import app.materialbox.data.dataStore
import app.materialbox.data.DataStorePrefStore
import app.materialbox.data.sync.SyncManager
import app.materialbox.data.HomeCache
import app.materialbox.data.MdbListRepository
import app.materialbox.data.ai.OpenRouterClient
import app.materialbox.data.ai.SuggestionsRepository
import android.app.Application
import app.materialbox.data.AddonRepository
import app.materialbox.data.DownloadRepository
import app.materialbox.data.CalendarRepository
import app.materialbox.data.PlayerPrefs
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import app.materialbox.data.ContentRepository
import app.materialbox.data.LibraryRepository
import app.materialbox.data.StreamRepository
import app.materialbox.data.TmdbRepository
import app.materialbox.data.SkipTimesRepository
import app.materialbox.data.SimklRepository
import app.materialbox.data.AnimeMapping
import app.materialbox.data.stremio.StremioClient
import app.materialbox.update.UpdateController
import app.materialbox.update.Updater
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.materialbox.data.live.LiveClient
import app.materialbox.player.LiveOpener
import app.materialbox.player.PlaybackLauncher
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableSharedFlow

class MaterialBoxApp : Application(), SingletonImageLoader.Factory, FamilyMember {
    lateinit var container: AppContainer
        private set

    override val family: Family get() = container.family
    override suspend fun account(): FamilyAccount? {
        // Read from storage first when the app was only just started for this.
        val me = withTimeoutOrNull(2_000) { container.sync.state.first { it.signedIn && it.profileId != null } } ?: return null
        val profile = container.sync.cachedProfiles.first().firstOrNull { it.id == me.profileId } ?: return null
        return FamilyAccount(me.server ?: return null, profile.id, profile.name, profile.color, profile.avatar, profile.locked, aiKey() != null)
    }
    override suspend fun signInCode(): Pair<String, String> = container.sync.offerCode().let { it.server to it.code }
    override suspend fun aiKey(): String? = container.suggestions.key.first().ifBlank { null }
    override suspend fun taste(): List<String> {
        fun name(i: MediaItem) = i.title + (i.year?.let { " (${it.take(4)})" } ?: "")
        val library = container.library
        val seen = library.log.first().sortedByDescending { it.updatedAt }.distinctBy { it.item.id }
        return seen.take(40).map { "Watched: ${name(it.item)}" } + library.watchlist.first().take(20).map { "Wants to watch: ${name(it)}" }
    }

    // Installed here rather than in onCreate so crashes in library start-up code (content
    // providers such as androidx.startup run between the two) still reach the crash screen.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        CrashReporter.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.appScope.launch {
            // The first screen has the phone and its connection to itself for a moment.
            delay(2_000)
            container.updates.checkOnLaunch()
            // Pick up addon config changes (e.g. a re-configured debrid URL).
            attempt { container.addons.refresh() }.onFailure { it.printStackTrace() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.http.newBuilder().addInterceptor(RetryPictures()).build() })) }
            .crossfade(true)
            .build()
}

/** Manual dependency container; small enough that a DI framework isn't worth it yet. */
class AppContainer(app: Application) {
    /** Work that outlives a screen. Something failing in here is written to the log; it's no reason to close the app. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("MaterialBox", "Background work failed", e) })

    val http: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(File(app.cacheDir, "http"), 50L * 1024 * 1024))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val stremio = StremioClient(http, AddonCache(File(app.cacheDir, "addons")))
    // What the first screen can do without is made once it's asked for, so the app opens sooner.
    /** Everything saved in preferences goes through this one store, as on Windows. */
    private val prefs = DataStorePrefStore(app.dataStore)
    val addons = AddonRepository(prefs, stremio)
    val content = ContentRepository(stremio, addons)
    val homeCache = HomeCache(app, stremio.json)
    val detailsCache by lazy { DetailsCache(app, stremio.json) }
    val network = NetworkMonitor(app)
    val sync = SyncManager(
        prefs, app.filesDir,
        deviceName = { "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}".trim() },
        http, stremio.json, appScope, onAddonsChanged = { addons.syncManifests() },
    )
    val isTv: Boolean = app.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    /** Live link to the account's other devices: the remote, Play on TV, Watch Together. */
    val live = LiveClient(http, stremio.json, appScope, if (isTv) "tv" else "phone") { sync.liveCredentials() }
    val streams by lazy { StreamRepository(stremio) }
    val settings = PhoneSettings(prefs)
    val library = LibraryRepository(prefs, stremio.json)
    val mdblist by lazy { MdbListRepository(prefs, http) }
    val anime by lazy { AnimeMapping(http) }
    val tmdb by lazy { TmdbRepository(prefs, http, anime) }
    val simkl by lazy { SimklRepository(prefs, http, anime, BuildConfig.SIMKL_CLIENT_ID) }
    val progress by lazy { ProgressRecorder(library, simkl) }
    val skips by lazy { SkipTimesRepository(http, anime) { settings.animeSkipClientId.first() } }
    val suggestions by lazy { SuggestionsRepository(prefs, OpenRouterClient(http, stremio.json), content, library, app.filesDir, stremio.json, appScope) }
    val calendar by lazy { CalendarRepository(content, library) }
    val downloads by lazy { DownloadRepository(app) }
    /** Kept loaded so players can read it synchronously when they start. */
    val playerPrefs = settings.playerPrefs.stateIn(appScope, SharingStarted.Eagerly, PlayerPrefs())
    val updates = UpdateController(app, Updater(app, http), appScope)
    /** MB Music, on the same phone. */
    val family = Family(app, FamilyApp.BOX)

    /** Short messages from the live features ("Playing on this TV", errors) for a snackbar or toast. */
    val liveNotices = MutableSharedFlow<String>(extraBufferCapacity = 4)

    init {
        // "Play on TV" (or on this phone) from another device.
        appScope.launch {
            live.commands.collect { (_, c) ->
                if (c.cmd != "open" || c.item == null || c.videoId == null) return@collect
                liveNotices.tryEmit("Opening ${c.item.title}…")
                val err = LiveOpener.open(this@AppContainer, c.item, c.videoId, c.positionMs ?: 0, c.hint, fromRoom = false)
                if (err != null) liveNotices.tryEmit(err)
            }
        }
        // Watch Together: with no player open (just joined a room), start what the room is watching.
        appScope.launch {
            live.roomMessages.collect { (_, name, m) ->
                if (m.op != "open" || m.item == null || m.videoId == null) return@collect
                if (PlaybackLauncher.activePlayers > 0) return@collect
                liveNotices.tryEmit("Joining $name: ${m.item.title}")
                val err = LiveOpener.open(this@AppContainer, m.item, m.videoId, m.positionMs, null, fromRoom = true)
                if (err != null) liveNotices.tryEmit(err)
            }
        }
        live.errors.let { errs -> appScope.launch { errs.collect { liveNotices.tryEmit(it) } } }
    }
}
