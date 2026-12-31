package app.materialbox.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import app.materialbox.common.LiquidDockGap
import app.materialbox.common.LiquidDockMargin
import app.materialbox.common.LiquidDockBar
import app.materialbox.common.LiquidDock
import app.materialbox.common.liquidSource
import app.materialbox.common.rememberLiquidSource
import app.materialbox.common.LocalLiquidApp
import app.materialbox.common.LiquidSource
import app.materialbox.common.GlassPage
import app.materialbox.common.LiquidArea
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.common.NavBarControlHeight
import app.materialbox.common.NavBarItem
import app.materialbox.common.SlidingPage
import app.materialbox.common.rememberPageSlides
import app.materialbox.common.sheetBackdrop
import kotlinx.coroutines.delay
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.rounded.Search
import app.materialbox.ui.screens.ForYouScreen
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import app.materialbox.player.RemotePlayerOverlay
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import app.materialbox.player.PlayerSession
import app.materialbox.ui.screens.SettingsCategory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.update.UpdateState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.player.PlayerScreen
import app.materialbox.ui.screens.DetailsScreen
import app.materialbox.ui.screens.HomeScreen
import app.materialbox.ui.screens.LibraryScreen
import app.materialbox.ui.screens.SearchOnOpen
import app.materialbox.ui.screens.SearchScreen
import app.materialbox.ui.screens.SettingsScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass
import app.materialbox.player.PlaybackHandoff
import app.materialbox.player.PlaybackLauncher

@Serializable object HomeRoute
@Serializable object SearchRoute
@Serializable object LibraryRoute
@Serializable object SettingsRoute
@Serializable data class SettingsCategoryRoute(val id: String)

/** Details carries the catalog item so the screen can render its header before the network answers. */
@Serializable
data class DetailsRoute(
    val id: String,
    val type: String,
    val kind: MediaKind,
    val title: String,
    val poster: String? = null,
    val background: String? = null,
) {
    fun toItem() = MediaItem(id = id, type = type, kind = kind, title = title, poster = poster, background = background)

    companion object {
        fun of(item: MediaItem) = DetailsRoute(item.id, item.type, item.kind, item.title, item.poster, item.background)
    }
}

@Serializable data object ForYouRoute

private data class TopLevel(val route: Any, val routeClass: KClass<*>, val item: NavBarItem)

/** Tabs in the floating pill, Search at [SEARCH_TAB]. */
private val pillTabs = listOf(
    TopLevel(HomeRoute, HomeRoute::class, NavBarItem("Home", Icons.Outlined.Home, Icons.Rounded.Home)),
    TopLevel(SearchRoute, SearchRoute::class, NavBarItem("Search", Icons.Rounded.Search, Icons.Rounded.Search)),
    TopLevel(LibraryRoute, LibraryRoute::class, NavBarItem("Library", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary)),
    TopLevel(SettingsRoute, SettingsRoute::class, NavBarItem("Settings", Icons.Outlined.Settings, Icons.Rounded.Settings)),
)

/** The whole app, in the colour of the title it's on. */
@Composable
fun AppRoot(
    pendingAddon: String?,
    onPendingAddonHandled: () -> Unit,
    pendingOpen: MediaItem? = null,
    onPendingOpenHandled: () -> Unit = {},
    pendingSearch: String? = null,
    onPendingSearchHandled: () -> Unit = {},
) {
    val light = remember { PageLight() }
    FollowTitle(light)
    // Buttons and menus follow once you rest on a title: they'd all be redrawn for each one you swipe past.
    var seed by remember { mutableStateOf(light.seed) }
    LaunchedEffect(light.seed) {
        if (seed != null) delay(THEME_SETTLE_MS)
        seed = light.seed
    }
    CompositionLocalProvider(LocalPageLight provides light) {
        ArtworkTheme(seed) { AppContent(light, pendingAddon, onPendingAddonHandled, pendingOpen, onPendingOpenHandled, pendingSearch, onPendingSearchHandled) }
    }
}

private const val THEME_SETTLE_MS = 600L

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppContent(
    light: PageLight,
    pendingAddon: String?,
    onPendingAddonHandled: () -> Unit,
    pendingOpen: MediaItem?,
    onPendingOpenHandled: () -> Unit,
    pendingSearch: String?,
    onPendingSearchHandled: () -> Unit,
) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val tabIndex = pillTabs.indexOfFirst { destination?.hasRoute(it.routeClass) == true }
    val showBar = tabIndex >= 0
    val snackbar = remember { SnackbarHostState() }
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val hazeState = rememberHazeState()
    val glass = LocalLiquidGlass.current; val pages = rememberLiquidSource(); val dock = remember { DockField() }

    // Screens scroll under the floating bar; this keeps their last items reachable.
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val padding = PaddingValues(bottom = navInset + (if (glass) LiquidDockBar + LiquidDockMargin + 20.dp else NavBarControlHeight + 32.dp))
    // Apple Music style: scrolling down shrinks the tabs to one button, and a mini-player moves
    // into the same row; scrolling up (or tapping that button) brings the tabs back.
    var navCompact by remember { mutableStateOf(false) }
    var lastTab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(tabIndex) {
        navCompact = false
        if (tabIndex >= 0 && tabIndex != SEARCH_TAB) lastTab = tabIndex
    }
    val compactScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -6f) navCompact = true
                else if (available.y > 6f) navCompact = false
                return Offset.Zero
            }
        }
    }
    // On Search the glass bar is a field to type in.
    val compactNow = navCompact && showBar && !(glass && tabIndex == SEARCH_TAB)
    val miniBottom = if (glass) navInset + LiquidDockMargin + (if (showBar && !compactNow) LiquidDockBar + LiquidDockGap else 0.dp) else when {
        compactNow -> navInset + 12.dp
        showBar -> navInset + NavBarControlHeight + 24.dp
        else -> navInset + 12.dp
    }
    val miniSide = when {
        glass -> if (compactNow) LiquidDockMargin + LiquidDockBar + LiquidDockGap else LiquidDockMargin
        compactNow -> NavBarCompactInset
        else -> 12.dp
    }

    val openDetails: (MediaItem) -> Unit = { nav.navigate(DetailsRoute.of(it)) { launchSingleTop = true } }
    // Standard tab behavior: keep each tab's state, don't stack tabs.
    fun openTab(route: Any) = nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    // "Add an addon" prompts go straight to the Addons page.
    val openAddonSettings: () -> Unit = {
        openTab(SettingsRoute)
        nav.navigate(SettingsCategoryRoute(SettingsCategory.ADDONS.name))
    }

    val slides = rememberPageSlides { entry ->
        pillTabs.indexOfFirst { entry.destination.hasRoute(it.routeClass) }
    }

    // Surface sets the default text colour; without it text outside cards would be black.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    CompositionLocalProvider(LocalLiquidApp provides pages.takeIf { glass }, LocalDockField provides dock.takeIf { glass }) { Box(Modifier.fillMaxSize().nestedScroll(compactScroll)) {
        NavHost(
            nav,
            startDestination = HomeRoute,
            // Only the pages: the player's video can't be blurred live.
            modifier = Modifier.fillMaxSize().then(if (glass) Modifier.liquidSource(pages) else Modifier.sheetBackdrop().hazeSource(hazeState)),
            enterTransition = slides.enter,
            exitTransition = slides.exit,
            popEnterTransition = slides.popEnter,
            popExitTransition = slides.popExit,
            predictivePopEnterTransition = slides.swipeEnter,
            predictivePopExitTransition = slides.swipeExit,
        ) {
            composable<HomeRoute> {
                SlidingPage(slides, Modifier.lit(light), tab = "home") { LiquidArea { HomeScreen(contentPadding = padding, onOpen = openDetails, onOpenSettings = openAddonSettings, onForYou = { nav.navigate(ForYouRoute) { launchSingleTop = true } }) } }
            }
            composable<SearchRoute> { SlidingPage(slides, Modifier.lit(light), tab = "search") { GlassPage { SearchScreen(contentPadding = padding, onOpen = openDetails) } } }
            composable<LibraryRoute> { SlidingPage(slides, Modifier.lit(light), tab = "library") { GlassPage { LibraryScreen(contentPadding = padding, onOpen = openDetails, onPlay = { PlayerSession.open() }) } } }
            composable<SettingsRoute> {
                SlidingPage(slides, Modifier.lit(light), tab = "settings") { GlassPage { SettingsScreen(contentPadding = padding, onOpenCategory = { nav.navigate(SettingsCategoryRoute(it.name)) }) } }
            }
            composable<SettingsCategoryRoute> { entry ->
                val category = runCatching { SettingsCategory.valueOf(entry.toRoute<SettingsCategoryRoute>().id) }.getOrNull()
                SlidingPage(slides, Modifier.lit(light)) { GlassPage { SettingsScreen(contentPadding = padding, category = category, onBack = { nav.popBackStack() }) } }
            }
            composable<ForYouRoute> { SlidingPage(slides, Modifier.lit(light)) { GlassPage { ForYouScreen(PaddingValues(bottom = navInset), onOpen = openDetails, onBack = { nav.popBackStack() }) } } }
            composable<DetailsRoute> { entry ->
                SlidingPage(slides, Modifier.lit(light)) {
                    DetailsScreen(
                        initial = entry.toRoute<DetailsRoute>().toItem(),
                        onBack = { nav.popBackStack() },
                        onPlay = { PlayerSession.open() },
                        onOpenSettings = openAddonSettings,
                        onOpen = openDetails,
                    )
                }
            }
        }

        // Soft scrim behind the status bar on the main tabs. Details has its own dark top gradient.
        if (!glass || tabIndex == 0) StatusBarScrim(Modifier.align(Alignment.TopCenter).graphicsLayer { alpha = slides.navBarFraction(showBar) })

        // The bar rises and sinks with the tab page it belongs to, so it follows a back swipe too.
        val barShown by remember(showBar) { derivedStateOf { slides.navBarFraction(showBar) > 0f } }
        val place = Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = (1f - slides.navBarFraction(showBar)) * size.height }
        if (barShown && glass) GlassBar(tabIndex, lastTab, pages, compactNow, dock, navInset, { openTab(pillTabs[it].route) }, { navCompact = false }, place)
        else if (barShown) FloatingNavBar(
            items = pillTabs.map { it.item },
            selectedIndex = tabIndex,
            onSelect = { openTab(pillTabs[it].route) },
            tint = light.tones.lit,
            hazeState = hazeState,
            compact = compactNow,
            onExpand = { navCompact = false },
            lastIndex = lastTab,
            modifier = place,
        )

        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(
                bottom = (if (showBar) padding.calculateBottomPadding() else navInset) +
                    // Clear of the mini-player when it's showing.
                    if (PlayerSession.active && !PlayerSession.covering) 88.dp else 0.dp,
            ),
        )

        // The player sits above everything, so it can shrink to a mini-player while you browse.
        // A new title starts a fresh player (the old one saves its progress and stops).
        if (PlayerSession.active) {
            key(PlayerSession.generation) {
                PlayerScreen(
                    onExit = { PlayerSession.close() },
                    onOpen = openDetails,
                    miniBottom = miniBottom,
                    miniSide = miniSide,
                    appHaze = hazeState,
                    appGlass = pages.takeIf { glass },
                )
            }
        }

        // Controlling another device (Play on TV): the remote page, or its bar above the navigation.
        RemotePlayerOverlay(miniBottom = miniBottom, miniSide = miniSide, hazeState = hazeState, appGlass = pages.takeIf { glass })

        // New version found: a banner slides down from the top (hidden while the player fills the screen).
        UpdateBanner(container.updates, visible = !(PlayerSession.active && PlayerSession.covering), modifier = Modifier.align(Alignment.TopCenter))

        ProfilePickerAtLaunch()
    } }
    }

    val updateState by container.updates.state.collectAsStateWithLifecycle()
    UpdateDialog(updateState, container.updates)
    WhatsNewSheet(container.updates)
    LaunchedEffect(Unit) { container.updates.checkWhatsNew(app.materialbox.BuildConfig.VERSION_NAME) }
    LaunchedEffect(updateState) {
        (updateState as? UpdateState.Failed)?.let { snackbar.showSnackbar(it.message) }
    }
    // Play on this phone (from another device) and Watch Together open the player through this.
    DisposableEffect(Unit) {
        PlaybackLauncher.launch = { req ->
            PlaybackHandoff.current = req
            PlayerSession.open()
        }
        onDispose { PlaybackLauncher.launch = null }
    }
    LaunchedEffect(Unit) { container.liveNotices.collect { snackbar.showSnackbar(it) } }

    LaunchedEffect(pendingOpen) {
        val item = pendingOpen ?: return@LaunchedEffect
        nav.navigate(DetailsRoute.of(item)) { launchSingleTop = true }
        onPendingOpenHandled()
    }

    LaunchedEffect(pendingSearch) {
        SearchOnOpen.text = pendingSearch ?: return@LaunchedEffect
        openTab(SearchRoute)
        onPendingSearchHandled()
    }
    if (!container.isTv) OfferAccount()

    if (pendingAddon != null) {
        AlertDialog(
            onDismissRequest = onPendingAddonHandled,
            title = { Text("Install Stremio addon?") },
            text = {
                Text(
                    "${pendingAddon.removePrefix("stremio://")}\n\n" +
                        "Addons are run by third parties. Only install addons you trust."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val url = pendingAddon
                    onPendingAddonHandled()
                    scope.launch {
                        val msg = runCatching { "Installed ${container.addons.add(url)}" }
                            .getOrElse { "Couldn't install addon: ${it.message}" }
                        snackbar.showSnackbar(msg)
                    }
                }) { Text("Install") }
            },
            dismissButton = { TextButton(onClick = onPendingAddonHandled) { Text("Cancel") } },
        )
    }
}

/** Search puts its field here, for the glass bar to open into. Null in the Material style. */
@Stable
internal class DockField { var field by mutableStateOf<(@Composable () -> Unit)?>(null) }
internal val LocalDockField = staticCompositionLocalOf<DockField?> { null }

/** The bar of the Liquid glass style: Search has a button of its own beside the other tabs. It rises with the keyboard. */
@Composable
private fun GlassBar(tab: Int, last: Int, pages: LiquidSource, folded: Boolean, search: DockField, inset: Dp, onOpen: (Int) -> Unit, onUnfold: () -> Unit, modifier: Modifier) {
    val focus = LocalFocusManager.current
    val searching = tab == SEARCH_TAB
    val keys = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val tabs = pillTabs.indices.filter { it != SEARCH_TAB }
    // While it's sinking there is no tab: it keeps the one it had.
    val at = tabs.indexOf(if (tab < 0 || searching) last else tab).coerceAtLeast(0)
    LiquidDock(
        tabs.map { pillTabs[it].item }, at, { focus.clearFocus(); onOpen(tabs[it]) }, pages, folded, searching, onUnfold, { onOpen(SEARCH_TAB) },
        modifier.padding(start = LiquidDockMargin, end = LiquidDockMargin, bottom = maxOf(inset, if (searching) keys else 0.dp) + LiquidDockMargin),
        field = { search.field?.invoke() }, player = null,
    )
}

/**
 * A soft scrim behind the status bar: no blur, just a gradient that's strongest under the clock and
 * icons and fades to nothing [FadeBelowStatusBar] below them, so the icons stay readable on bright
 * artwork without a visible band. Dark in dark mode (white icons), light in light mode (dark icons).
 */
@Composable
private fun StatusBarScrim(modifier: Modifier = Modifier) {
    val dark = LocalDarkTheme.current
    val tint = if (dark) Color.Black else Color.White
    val top = if (dark) 0.56f else 0.6f
    val barHeight = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    val total = barHeight + FadeBelowStatusBar
    val bar = (barHeight / total).coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(total).background(
            Brush.verticalGradient(
                0f to tint.copy(alpha = top),
                bar * 0.6f to tint.copy(alpha = top * 0.9f),
                bar to tint.copy(alpha = top * 0.6f),
                bar + (1f - bar) * 0.5f to tint.copy(alpha = top * 0.2f),
                1f to Color.Transparent,
            )
        )
    )
}

/** How far below the status bar the scrim fades out (roughly a thumb's width). */
private val FadeBelowStatusBar = 56.dp
