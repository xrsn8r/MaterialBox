package app.materialbox

import app.materialbox.data.AppStyle
import app.materialbox.data.ai.TitleMatch
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import app.materialbox.common.Family
import androidx.compose.runtime.remember
import app.materialbox.common.SheetBackdrop
import app.materialbox.common.LocalSheetBackdrop
import android.content.Intent
import android.os.Bundle
import app.materialbox.ui.LocalDarkTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.AppRoot
import app.materialbox.ui.MaterialBoxTheme
import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import app.materialbox.data.model.MediaItem
import app.materialbox.tv.TvActivity
import app.materialbox.widget.ContinueWatchingWidget

class MainActivity : ComponentActivity() {

    /** stremio:// link waiting for the user to confirm installing it. */
    private val pendingAddon = mutableStateOf<String?>(null)
    private val pendingOpen = mutableStateOf<MediaItem?>(null)
    private val pendingSearch = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(0, 0))
        super.onCreate(savedInstanceState)
        // Last run crashed: show the report (copyable, no adb needed) instead of the app.
        if (CrashReporter.pending(this) != null) {
            startActivity(Intent(this, CrashActivity::class.java))
            finish()
            return
        }
        // On a TV, always use the TV interface, however the app was opened (e.g. Downloader's
        // "Open" button or the Apps list start this activity, not the TV launcher entry).
        if (isTelevision()) {
            startActivity(Intent(this, TvActivity::class.java))
            finish()
            return
        }
        handleIntent(intent)
        val container = (application as MaterialBoxApp).container
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container, LocalSheetBackdrop provides remember { SheetBackdrop() }) {
                // Wait for the saved Light/Dark/System choice (a few ms) so the app never flashes the wrong mode.
                val mode by container.settings.themeMode.collectAsStateWithLifecycle(initialValue = null)
                val pureBlack by container.settings.pureBlack.collectAsStateWithLifecycle(initialValue = null)
                val style by container.settings.appStyle.collectAsStateWithLifecycle(initialValue = null)
                val current = mode ?: return@CompositionLocalProvider
                val black = pureBlack ?: return@CompositionLocalProvider
                val glass = (style ?: return@CompositionLocalProvider) == AppStyle.GLASS
                MaterialBoxTheme(current, pureBlack = black, glass = glass) {
                    // Status and navigation bar icons follow the app's mode, not the system's.
                    val dark = LocalDarkTheme.current
                    LaunchedEffect(dark) {
                        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                        else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    }
                    AppRoot(
                        pendingAddon = pendingAddon.value,
                        onPendingAddonHandled = { pendingAddon.value = null },
                        pendingOpen = pendingOpen.value,
                        onPendingOpenHandled = { pendingOpen.value = null },
                        pendingSearch = pendingSearch.value,
                        onPendingSearchHandled = { pendingSearch.value = null },
                    )
                }
            }
        }
    }

    private fun isTelevision(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION ||
            (getSystemService(UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    override fun onStart() {
        super.onStart()
        // Online for the remote and Watch Together only while the app is on screen (or playing).
        (application as MaterialBoxApp).container.live.retain("foreground")
    }

    override fun onStop() {
        super.onStop()
        (application as MaterialBoxApp).container.live.release("foreground")
        // Send any progress still waiting to sync before the app goes quiet in the background.
        (application as MaterialBoxApp).container.sync.flush()
    }

    override fun onResume() {
        super.onResume()
        (application as MaterialBoxApp).container.updates.onResume()
        (application as MaterialBoxApp).container.updates.checkOnLaunch(minGapMs = 30 * 60_000L)
        // Fetch what other devices changed while the app was away.
        (application as MaterialBoxApp).container.sync.requestSync()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** A film or show MB Music has the soundtrack of: its page when it's known which one it is, or else a search for it. */
    private fun openFromMusic(intent: Intent) {
        val container = (application as MaterialBoxApp).container
        Family.text(intent, Family.ITEM, 20_000)?.let { raw -> runCatching { container.stremio.json.decodeFromString(MediaItem.serializer(), raw) }.getOrNull() }?.let { pendingOpen.value = it; return }
        val title = Family.text(intent, Family.TITLE) ?: return
        lifecycleScope.launch {
            val name = TitleMatch.normalize(title)
            val mine = container.library.known().filter { TitleMatch.normalize(it.title) == name }.distinctBy { it.id }
            if (mine.size == 1) pendingOpen.value = mine.single() else pendingSearch.value = title
        }
    }

    private fun handleIntent(intent: Intent?) {
        // From the Continue watching widget: open that title's page.
        intent?.getStringExtra(ContinueWatchingWidget.EXTRA_OPEN_ITEM)?.let { raw ->
            runCatching { (application as MaterialBoxApp).container.stremio.json.decodeFromString(MediaItem.serializer(), raw) }
                .getOrNull()?.let { pendingOpen.value = it }
            intent.removeExtra(ContinueWatchingWidget.EXTRA_OPEN_ITEM)
            return
        }
        if (intent?.action == Family.OPEN) { openFromMusic(intent); return }
        val data = intent?.data ?: return
        if (data.scheme.equals("stremio", ignoreCase = true)) pendingAddon.value = data.toString()
    }
}
