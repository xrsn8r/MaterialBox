package app.materialbox.desktop.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import app.materialbox.data.attempt
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.foundation.Image
import app.materialbox.data.ThemeMode
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRail
import app.materialbox.desktop.VideoSurface
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.MediaItem
import app.materialbox.desktop.AppContainer
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import app.materialbox.desktop.NowPlaying
import coil3.compose.setSingletonImageLoaderFactory
import coil3.size.Precision
import kotlinx.coroutines.delay

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home), SEARCH("Search", Icons.Rounded.Search),
    LIBRARY("Library", Icons.Rounded.VideoLibrary), SETTINGS("Settings", Icons.Rounded.Settings),
}

/** Navigation: a tab, with details pages stacked on top (Esc or Back goes back). */
class Nav {
    var tab by mutableStateOf(Tab.HOME)
    var libraryTab by mutableStateOf(LibraryTab.TITLES)
    val stack = mutableStateListOf<MediaItem>()
    fun open(item: MediaItem) { stack += item }
    /** The page with every suggestion and its reason, opened from Home. */
    var forYou by mutableStateOf(false)
    fun back(): Boolean = when {
        stack.isNotEmpty() -> { stack.removeAt(stack.lastIndex); true }
        forYou -> { forYou = false; true }
        else -> false
    }
    fun go(t: Tab) { stack.clear(); forYou = false; tab = t }
}

@Composable
fun App(container: AppContainer, chrome: WindowChrome? = null) {
    // Exact sizes: never stretch a small cached copy (a Continue watching card's) into a big spot
    // like the Home banner, which made artwork look pixelated.
    setSingletonImageLoaderFactory { ctx ->
        coil3.ImageLoader.Builder(ctx).precision(Precision.EXACT).build()
    }
    val mode by container.settings.themeMode.collectAsState(ThemeMode.SYSTEM)
    val pureBlack by container.settings.pureBlack.collectAsState(false)
    val accentName by container.settings.accent.collectAsState("VIOLET")
    val accent = Accent.entries.firstOrNull { it.name == accentName } ?: Accent.VIOLET
    CompositionLocalProvider(LocalContainer provides container, LocalWindowChrome provides chrome) {
        MaterialBoxTheme(mode, pureBlack, accent) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize()) {
                    Root()
                    if (chrome != null) {
                        WindowButtons(chrome, Modifier.align(Alignment.TopEnd))
                        ResizeEdges(chrome)
                        // A hairline edge so the frameless window stands out from what's behind it.
                        if (!chrome.maximized) Box(Modifier.fillMaxSize().border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)))
                    }
                }
            }
        }
    }
}

@Composable
private fun Root() {
    val c = LocalContainer.current
    val account by c.sync.state.collectAsState()
    val addons by c.addons.addons.collectAsState(null)
    var skippedWelcome by remember { mutableStateOf(false) }
    var pickedProfile by remember { mutableStateOf(false) }
    val profiles by c.sync.cachedProfiles.collectAsState(emptyList())
    val ask by c.sync.askAtLaunch.collectAsState(true)

    LaunchedEffect(Unit) {
        c.updates.check(quiet = true)
        if (c.sync.state.value.signedIn) attempt { c.sync.syncNow() }
    }

    when {
        addons == null -> Unit
        !account.signedIn && addons!!.isEmpty() && !skippedWelcome -> DragStrip { Welcome(onSkip = { skippedWelcome = true }) }
        account.signedIn && profiles.isNotEmpty() && (ProfileSwitcher.open || !pickedProfile && ask && (profiles.size > 1 || profiles.any { it.id == account.profileId && it.locked })) ->
            DragStrip { ProfilePicker(profiles, current = account.profileId) { pickedProfile = true; ProfileSwitcher.open = false } }
        else -> Main()
    }
}

/** Full-screen pages without the top bar still need somewhere to grab the window. */
@Composable
private fun DragStrip(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        Box(Modifier.fillMaxWidth().height(40.dp).windowDrag(LocalWindowChrome.current))
    }
}

@Composable
internal fun Main() {
    val c = LocalContainer.current
    val nav = remember { Nav() }
    val now by c.player.now.collectAsState()
    val playError by c.player.error.collectAsState()
    val liveNotice by c.liveDesktop.notice.collectAsState()
    LaunchedEffect(liveNotice) { if (liveNotice != null) { delay(5_000); c.liveDesktop.clearNotice() } }
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) nav.back() else false
        },
    ) {
        Row(Modifier.fillMaxSize()) {
            SideRail(nav)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AnimatedContent(Triple(nav.stack.lastOrNull(), nav.forYou, nav.tab), transitionSpec = { fadeIn() togetherWith fadeOut() }) { (top, forYou, tab) ->
                    if (top != null) DetailsScreen(top, nav)
                    else if (forYou) ForYouScreen(nav)
                    else when (tab) {
                        Tab.HOME -> HomeScreen(nav)
                        Tab.SEARCH -> SearchScreen(nav)
                        Tab.LIBRARY -> LibraryScreen(nav)
                        Tab.SETTINGS -> SettingsScreen()
                    }
                }
            }
        }
        AnimatedVisibility(now != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            now?.let { NowPlayingBar(it, nav) }
        }
        // The player: mpv draws the video and its controls into this area of the app window.
        val showPlayer by c.player.showPlayer.collectAsState()
        if (showPlayer) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                SwingPanel(
                    factory = { VideoSurface.newCanvas() },
                    modifier = Modifier.fillMaxSize(),
                    background = Color.Black,
                )
            }
        }
        if (playError == null) liveNotice?.let { msg ->
            Surface(Modifier.align(Alignment.BottomCenter).padding(24.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.inverseSurface) {
                Text(msg, color = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
            }
        }
        playError?.let { msg ->
            Surface(Modifier.align(Alignment.BottomCenter).padding(24.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.inverseSurface) {
                Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(msg, color = MaterialTheme.colorScheme.inverseOnSurface)
                    TextButton(onClick = { c.player.clearError(); if (msg.contains("Settings")) nav.go(Tab.SETTINGS) }) { Text("OK", color = MaterialTheme.colorScheme.inversePrimary) }
                }
            }
        }
    }
}

@Composable
private fun rememberAppIcon() = remember {
    BitmapPainter(object {}.javaClass.getResourceAsStream("/icon.png")!!.use { org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap() }, filterQuality = FilterQuality.High)
}

/** Space at the top of pages, below the window's caption buttons. */
val TopBarHeight = 48.dp

/** Navigation down the left side: the tabs, then the profile and sync at the bottom. */
@Composable
private fun SideRail(nav: Nav) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val account by c.sync.state.collectAsState()
    NavigationRail(
        Modifier.fillMaxHeight().windowDrag(LocalWindowChrome.current),
        containerColor = MaterialTheme.colorScheme.background,
        header = {
            Spacer(Modifier.height(20.dp))
            Image(rememberAppIcon(), "MaterialBox", Modifier.size(44.dp))
            Spacer(Modifier.height(20.dp))
        },
    ) {
        Tab.entries.forEach { t ->
            NavigationRailItem(
                selected = nav.tab == t,
                onClick = { nav.go(t) },
                icon = { Icon(t.icon, null) },
                label = { Text(t.label) },
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        if (account.signedIn) {
            IconButton(onClick = { scope.launch { attempt { c.sync.syncNow() } } }, enabled = !account.syncing) {
                Icon(Icons.Rounded.Refresh, "Sync now")
            }
        }
        val profiles by c.sync.cachedProfiles.collectAsState(emptyList())
        profiles.firstOrNull { it.id == account.profileId }?.let { p ->
            Box(Modifier.clip(CircleShape).clickable(onClickLabel = "Switch profile", role = Role.Button) { ProfileSwitcher.open = true }) { Avatar(p, 40.dp) }
            Text(p.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 4.dp).widthIn(max = 72.dp))
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun NowPlayingBar(now: NowPlaying, nav: Nav) {
    val c = LocalContainer.current
    Surface(
        Modifier.padding(20.dp).widthIn(max = 760.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp,
    ) {
        Column {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(now.item.background ?: now.item.poster, null, Modifier.size(width = 96.dp, height = 54.dp).clip(MaterialTheme.shapes.medium),
                    filterQuality = FilterQuality.High, contentScale = ContentScale.Crop)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(now.item.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    val status = when {
                        now.next != null -> "Finished ${now.label}"
                        now.finished -> "Stopped at ${time(now.positionMs)}"
                        else -> "${now.label} · playing · ${time(now.positionMs)}${if (now.durationMs > 0) " / ${time(now.durationMs)}" else ""}"
                    }
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                when {
                    now.next != null -> Button(onClick = { c.player.dismiss(); nav.open(now.item); NextEpisodeRequest.value = now.next.videoId }) {
                        Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Next: E${now.next.number}")
                    }
                    !now.finished -> IconButton(onClick = { c.player.stop() }) { Icon(Icons.Rounded.Stop, "Stop") }
                }
                if (now.finished) IconButton(onClick = { c.player.dismiss() }) { Icon(Icons.Rounded.Close, "Close") }
            }
            if (!now.finished && now.durationMs > 0) {
                LinearProgressIndicator(progress = { (now.positionMs.toFloat() / now.durationMs).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(3.dp), drawStopIndicator = {}, gapSize = 0.dp)
            }
        }
    }
}

/** Set by "Next episode": the details page opens that episode's streams. */
val NextEpisodeRequest = mutableStateOf<String?>(null)

fun time(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

