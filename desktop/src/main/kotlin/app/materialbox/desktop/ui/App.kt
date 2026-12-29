package app.materialbox.desktop.ui

import app.materialbox.common.LocalWindowChrome
import app.materialbox.common.ResizeEdges
import app.materialbox.common.WindowButtons
import app.materialbox.common.WindowChrome
import app.materialbox.common.pureBlack
import app.materialbox.common.windowDrag
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.onClick
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.text.style.TextOverflow
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.PageLight
import app.materialbox.ui.veil
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import app.materialbox.common.attempt
import app.materialbox.data.ThemeMode
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
    /** Closes what's open over the page, such as the list of streams. */
    var over by mutableStateOf<(() -> Unit)?>(null)
    /** How far the page is scrolled over its picture, 0 to 1. */
    var scrolled by mutableStateOf<() -> Float>({ 0f })
    fun back(): Boolean = when {
        over != null -> { over?.invoke(); over = null; true }
        stack.isNotEmpty() -> { stack.removeAt(stack.lastIndex); true }
        forYou -> { forYou = false; true }
        else -> false
    }
    fun go(t: Tab) { over = null; stack.clear(); forYou = false; tab = t }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Main() {
    val c = LocalContainer.current
    val nav = remember { Nav() }
    val now by c.player.now.collectAsState()
    val playError by c.player.error.collectAsState()
    val liveNotice by c.liveDesktop.notice.collectAsState()
    LaunchedEffect(liveNotice) { if (liveNotice != null) { delay(5_000); c.liveDesktop.clearNotice() } }
    val light = remember { PageLight() }
    val page = Triple(nav.stack.lastOrNull(), nav.forYou, nav.tab)
    val focus = remember { FocusRequester() }
    // Esc needs the keyboard to be somewhere on the page.
    var lost by remember { mutableStateOf(false) }
    LaunchedEffect(page, nav.over != null, lost) { if (page.first != null || page.third != Tab.SEARCH) runCatching { focus.requestFocus() } }
    CompositionLocalProvider(LocalPageLight provides light) { Box(
        Modifier.fillMaxSize().onFocusChanged { lost = !it.hasFocus }.focusRequester(focus).onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) nav.back() else false
        }.focusable().onClick(matcher = PointerMatcher.mouse(PointerButton.Back)) { nav.back() },
    ) {
        val onTitle = page.first != null
        val height by animateFloatAsState(if (onTitle) 0.9f else 0.74f)
        PageBackdrop(light, art = onTitle || !nav.forYou && nav.tab == Tab.HOME, height) { if (onTitle) nav.scrolled() else 0f }
        Box(Modifier.width(RailWidth).fillMaxHeight().windowDrag(LocalWindowChrome.current))
        Box(Modifier.fillMaxSize().padding(start = RailWidth)) {
            Box(Modifier.fillMaxSize()) {
                AnimatedContent(page, transitionSpec = { fadeIn() togetherWith fadeOut() }) { (top, forYou, tab) ->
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
        // The top of the window moves it, on every page.
        Box(Modifier.fillMaxWidth().height(40.dp).windowDrag(LocalWindowChrome.current))
        SideRail(nav, Modifier.align(Alignment.CenterStart))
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
    } }
}

/** Space at the top of pages, below the window's caption buttons. */
val TopBarHeight = 48.dp

/**
 * The tabs, a refresh button and the profile in a pill tinted by the page, as on TV. It opens over the page
 * with their names while the mouse is on it.
 */
@Composable
internal fun SideRail(nav: Nav, modifier: Modifier = Modifier) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val account by c.sync.state.collectAsState()
    val profiles by c.sync.cachedProfiles.collectAsState(emptyList())
    val light = LocalPageLight.current
    val cs = MaterialTheme.colorScheme
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var opened by remember { mutableStateOf(false) }
    // Not when the mouse only crosses it.
    LaunchedEffect(hovered) { if (hovered) delay(160); opened = hovered }
    val width by animateDpAsState(if (opened) 208.dp else RailWidth)
    val open by animateFloatAsState(if (opened) 1f else 0f)
    Column(
        modifier.width(width).padding(horizontal = 14.dp)
            .drawBehind { drawRoundRect((light?.now?.lit ?: cs.surfaceContainer).copy(alpha = 0.6f + 0.4f * open), cornerRadius = CornerRadius(28.dp.toPx())) }
            .hoverable(hover).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Tab.entries.forEach { t ->
            RailItem(t.label, opened, nav.tab == t, { nav.go(t) }) { tint -> Icon(t.icon, if (opened) null else t.label, Modifier.size(22.dp), tint = tint) }
        }
        val busy = account.syncing || HomeState.loading
        RailItem(if (busy) "Refreshing…" else "Refresh", opened, false, {
            scope.launch { if (account.signedIn) attempt { c.sync.syncNow() }; HomeState.asked++ }
        }, enabled = !busy) { tint -> Icon(Icons.Rounded.Refresh, if (opened) null else "Refresh", Modifier.size(20.dp), tint = tint.copy(alpha = if (busy) 0.4f else 0.8f)) }
        profiles.firstOrNull { it.id == account.profileId }?.let { p ->
            RailItem(p.name, opened, false, { ProfileSwitcher.open = true }, action = "Switch profile") { Avatar(p, 30.dp) }
        }
    }
}

@Composable
private fun RailItem(label: String, open: Boolean, selected: Boolean, onClick: () -> Unit, action: String? = null, enabled: Boolean = true, icon: @Composable (Color) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val on = interaction.isOn() && enabled
    val tint = when { on -> cs.surface; selected -> cs.onSurface; else -> cs.onSurface.copy(alpha = 0.72f) }
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(CircleShape)
            .background(when { on -> cs.onSurface; selected -> veil(0.18f); else -> Color.Transparent })
            .clickable(interaction, null, enabled, onClickLabel = action, role = Role.Tab, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(44.dp), Alignment.Center) { icon(tint) }
        if (open) Text(label, Modifier.padding(start = 6.dp, end = 12.dp), color = tint, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NowPlayingBar(now: NowPlaying, nav: Nav) {
    val c = LocalContainer.current
    val light = LocalPageLight.current
    Surface(
        Modifier.padding(20.dp).widthIn(max = 760.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge, color = light?.tones?.lit ?: MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, shadowElevation = 8.dp,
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
                    now.next != null -> PageButton("Next: E${now.next.number}", Icons.Rounded.PlayArrow, primary = true) { c.player.dismiss(); nav.open(now.item); NextEpisodeRequest.value = now.next.videoId }
                    !now.finished -> IconButton(onClick = { c.player.stop() }) { Icon(Icons.Rounded.Stop, "Stop") }
                }
                if (now.finished) IconButton(onClick = { c.player.dismiss() }) { Icon(Icons.Rounded.Close, "Close") }
            }
            if (!now.finished && now.durationMs > 0) {
                ProgressLine(now.positionMs.toFloat() / now.durationMs, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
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

