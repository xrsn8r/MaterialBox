package app.materialbox.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import app.materialbox.player.RemotePlayerOverlay
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import app.materialbox.player.PlayerSession
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import app.materialbox.ui.screens.SettingsCategory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import app.materialbox.ui.screens.SearchScreen
import app.materialbox.ui.screens.SettingsScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass
import androidx.navigation.NavBackStackEntry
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

private data class TopLevel(val route: Any, val routeClass: KClass<*>, val item: NavBarItem)

/** Tabs in the floating pill; Search is the round button beside it. */
private val pillTabs = listOf(
    TopLevel(HomeRoute, HomeRoute::class, NavBarItem("Home", Icons.Outlined.Home, Icons.Rounded.Home)),
    TopLevel(LibraryRoute, LibraryRoute::class, NavBarItem("Library", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary)),
    TopLevel(SettingsRoute, SettingsRoute::class, NavBarItem("Settings", Icons.Outlined.Settings, Icons.Rounded.Settings)),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AppRoot(
    pendingAddon: String?,
    onPendingAddonHandled: () -> Unit,
    pendingOpen: MediaItem? = null,
    onPendingOpenHandled: () -> Unit = {},
) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val onSearch = destination?.hasRoute(SearchRoute::class) == true
    val tabIndex = pillTabs.indexOfFirst { destination?.hasRoute(it.routeClass) == true }
    val showBar = onSearch || tabIndex >= 0
    val snackbar = remember { SnackbarHostState() }
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val hazeState = rememberHazeState()

    // Screens scroll under the floating bar; this keeps their last items reachable.
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val padding = PaddingValues(bottom = navInset + NavBarControlHeight + 32.dp)
    // Apple Music style: scrolling down shrinks the tabs to one button, and a mini-player moves
    // into the same row; scrolling up (or tapping that button) brings the tabs back.
    var navCompact by remember { mutableStateOf(false) }
    LaunchedEffect(tabIndex, onSearch) { navCompact = false }
    val compactScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -6f) navCompact = true
                else if (available.y > 6f) navCompact = false
                return Offset.Zero
            }
        }
    }
    val compactNow = navCompact && showBar
    val miniBottom = when {
        compactNow -> navInset + 12.dp
        showBar -> navInset + NavBarControlHeight + 24.dp
        else -> navInset + 12.dp
    }
    val miniSide = if (compactNow) NavBarCompactInset else 12.dp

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

    // Home takes its colours from the hero artwork; other screens keep the wallpaper theme.
    var homeSeed by remember { mutableStateOf<Int?>(null) }
    val onHome = destination?.hasRoute(HomeRoute::class) == true

    // The wallpaper colours, before Home's hero re-themes things: the remote starts from these.
    val appScheme = MaterialTheme.colorScheme
    ArtworkTheme(if (onHome) homeSeed else null) {
    // Surface sets the default text colour; without it text outside cards would be black.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Box(Modifier.fillMaxSize().nestedScroll(compactScroll)) {
        SharedTransitionLayout(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalSharedScope provides this) {
        NavHost(
            nav,
            startDestination = HomeRoute,
            modifier = Modifier.fillMaxSize().hazeSource(hazeState),
            // Predictive back: the pop transitions follow the back swipe. The page being left stays
            // opaque and shrinks into a rounded card with your finger (fading only at the very end),
            // while the previous page settles into place underneath it.
            // Opening a title from its poster is a container transform instead: the details page
            // itself grows from the poster (and shrinks back into it), so the page-level motion is
            // switched off and the screen underneath stays put.
            enterTransition = {
                if (opensFromPoster(targetState)) fadeIn(tween(SHARED_MS))
                else fadeIn(tween(220, delayMillis = 60)) + scaleIn(tween(280), initialScale = 0.96f)
            },
            exitTransition = {
                if (opensFromPoster(targetState)) ExitTransition.KeepUntilTransitionsFinished
                else fadeOut(tween(140, delayMillis = 140))
            },
            popEnterTransition = {
                if (opensFromPoster(initialState)) EnterTransition.None
                else scaleIn(tween(200), initialScale = 0.95f)
            },
            popExitTransition = {
                if (opensFromPoster(initialState)) fadeOut(tween(SHARED_MS))
                else scaleOut(tween(200), targetScale = 0.9f) + fadeOut(tween(110, delayMillis = 90))
            },
        ) {
            composable<HomeRoute> {
                Page {
                    HomeScreen(
                        contentPadding = padding,
                        onOpen = openDetails,
                        onOpenSettings = openAddonSettings,
                        onThemeSeed = { homeSeed = it },
                    )
                }
            }
            composable<SearchRoute> { Page { SearchScreen(contentPadding = padding, onOpen = openDetails) } }
            composable<LibraryRoute> { Page { LibraryScreen(contentPadding = padding, onOpen = openDetails, onPlay = { PlayerSession.open() }) } }
            composable<SettingsRoute> {
                Page { SettingsScreen(contentPadding = padding, onOpenCategory = { nav.navigate(SettingsCategoryRoute(it.name)) }) }
            }
            composable<SettingsCategoryRoute> { entry ->
                val category = runCatching { SettingsCategory.valueOf(entry.toRoute<SettingsCategoryRoute>().id) }.getOrNull()
                Page { SettingsScreen(contentPadding = padding, category = category, onBack = { nav.popBackStack() }) }
            }
            composable<DetailsRoute> { entry ->
                // Transparent while it's a container transform, so only the shared page moves.
                Page(opaque = !opensFromPoster(entry)) {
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
        }
        }

        // Soft scrim behind the status bar on the main tabs. Details has its own dark top gradient.
        if (showBar) {
            StatusBarScrim(Modifier.align(Alignment.TopCenter))
        }

        AnimatedVisibility(
            showBar,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            FloatingNavBar(
                items = pillTabs.map { it.item },
                selectedIndex = tabIndex,
                onSelect = { openTab(pillTabs[it].route) },
                searchSelected = onSearch,
                onSearch = { openTab(SearchRoute) },
                hazeState = hazeState,
                compact = compactNow,
                onExpand = { navCompact = false },
            )
        }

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
                )
            }
        }

        // Controlling another device (Play on TV): the remote page, or its bar above the navigation.
        // Not tied to Home's rotating hero colours: the remote takes the playing show's colours.
        MaterialTheme(colorScheme = appScheme) { RemotePlayerOverlay(miniBottom = miniBottom, miniSide = miniSide, hazeState = hazeState) }

        // New version found: a banner slides down from the top (hidden while the player fills the screen).
        UpdateBanner(container.updates, visible = !(PlayerSession.active && PlayerSession.covering), modifier = Modifier.align(Alignment.TopCenter))

        ProfilePickerAtLaunch()
    }
    }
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

/**
 * A soft scrim behind the status bar: no blur, just a gradient that's strongest under the clock and
 * icons and fades to nothing [FadeBelowStatusBar] below them, so the icons stay readable on bright
 * artwork without a visible band. Dark in dark mode (white icons), light in light mode (dark icons).
 */
@Composable
private fun StatusBarScrim(modifier: Modifier = Modifier) {
    val dark = LocalDarkTheme.current
    val tint = if (dark) Color.Black else Color.White
    val top = if (dark) 0.42f else 0.6f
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

/**
 * One NavHost destination: an opaque page so the screen behind never shows through mid-transition,
 * with corners that round off as it shrinks during a predictive back swipe.
 */
@Composable
private fun AnimatedContentScope.Page(opaque: Boolean = true, content: @Composable () -> Unit) {
    val corner by transition.animateDp(label = "pageCorner") { if (it == EnterExitState.Visible) 0.dp else 32.dp }
    Box(
        Modifier
            .fillMaxSize()
            .then(if (opaque) Modifier.clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.background) else Modifier),
    ) { CompositionLocalProvider(LocalNavScope provides this@Page) { content() } }
}

/** True when this details page was opened by tapping its poster (so it animates as a shared element). */
private fun opensFromPoster(entry: NavBackStackEntry): Boolean =
    SharedOrigin.token != null && entry.destination.hasRoute(DetailsRoute::class) &&
        runCatching { entry.toRoute<DetailsRoute>().id }.getOrNull() == SharedOrigin.itemId
