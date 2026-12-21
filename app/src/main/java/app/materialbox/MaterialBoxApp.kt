package app.materialbox

import app.materialbox.data.DetailsCache
import app.materialbox.data.NetworkMonitor
import app.materialbox.data.dataStore
import app.materialbox.data.DataStorePrefStore
import app.materialbox.data.sync.SyncManager
import app.materialbox.data.HomeCache
import app.materialbox.data.MdbListRepository
import android.app.Application
import app.materialbox.data.AddonRepository
import app.materialbox.data.DownloadRepository
import app.materialbox.data.CalendarRepository
import app.materialbox.data.PlayerPrefs
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import app.materialbox.data.ContentRepository
import app.materialbox.data.LibraryRepository
import app.materialbox.data.SettingsRepository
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
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class MaterialBoxApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    // Installed here rather than in onCreate so crashes in library start-up code (content
    // providers such as androidx.startup run between the two) still reach the crash screen.
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        CrashReporter.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Pick up addon config changes (e.g. a re-configured debrid URL) without blocking startup.
        container.appScope.launch { runCatching { container.addons.refresh() }.onFailure { it.printStackTrace() } }
        container.updates.checkOnLaunch()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.http })) }
            .crossfade(true)
            .build()
}

/** Manual dependency container; small enough that a DI framework isn't worth it yet. */
class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val http: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(File(app.cacheDir, "http"), 50L * 1024 * 1024))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val stremio = StremioClient(http)
    val addons = AddonRepository(app, stremio)
    val content = ContentRepository(stremio, addons)
    val homeCache = HomeCache(app, stremio.json)
    val detailsCache = DetailsCache(app, stremio.json)
    val network = NetworkMonitor(app)
    val sync = SyncManager(
        DataStorePrefStore(app.dataStore), app.filesDir,
        deviceName = { "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}".trim() },
        http, stremio.json, appScope, onAddonsChanged = { addons.syncManifests() },
    )
    val streams = StreamRepository(stremio)
    val settings = SettingsRepository(app)
    val library = LibraryRepository(app, stremio)
    val tmdb = TmdbRepository(app, http)
    val mdblist = MdbListRepository(app, http)
    val anime = AnimeMapping(http)
    val simkl = SimklRepository(app, http, anime)
    val skips = SkipTimesRepository(http, anime, settings)
    val calendar = CalendarRepository(content, library)
    val downloads = DownloadRepository(app)
    /** Kept loaded so players can read it synchronously when they start. */
    val playerPrefs = settings.playerPrefs.stateIn(appScope, SharingStarted.Eagerly, PlayerPrefs())
    val updates = UpdateController(app, Updater(app, http), appScope)
}
