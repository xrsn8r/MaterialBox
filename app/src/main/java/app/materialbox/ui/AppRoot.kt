package app.materialbox.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.update.UpdateState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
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

@Serializable object HomeRoute
@Serializable object SearchRoute
@Serializable object LibraryRoute
@Serializable object SettingsRoute
@Serializable object PlayerRoute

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

private data class TopLevel(
    val route: Any,
    val routeClass: KClass<*>,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val topLevels = listOf(
    TopLevel(HomeRoute, HomeRoute::class, "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    TopLevel(SearchRoute, SearchRoute::class, "Search", Icons.Outlined.Search, Icons.Rounded.Search),
    TopLevel(LibraryRoute, LibraryRoute::class, "Library", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary),
    TopLevel(SettingsRoute, SettingsRoute::class, "Settings", Icons.Outlined.Settings, Icons.Rounded.Settings),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppRoot(pendingAddon: String?, onPendingAddonHandled: () -> Unit) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val showBar = topLevels.any { top -> destination?.hasRoute(top.routeClass) == true }
    val snackbar = remember { SnackbarHostState() }
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()

    val openDetails: (MediaItem) -> Unit = { nav.navigate(DetailsRoute.of(it)) { launchSingleTop = true } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            AnimatedVisibility(showBar, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                ShortNavigationBar {
                    topLevels.forEach { top ->
                        val selected = destination?.hasRoute(top.routeClass) == true
                        ShortNavigationBarItem(
                            selected = selected,
                            onClick = {
                                // Standard tab behavior: keep each tab's state, don't stack tabs.
                                nav.navigate(top.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(if (selected) top.selectedIcon else top.icon, contentDescription = null) },
                            label = { Text(top.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = HomeRoute) {
            composable<HomeRoute> {
                HomeScreen(
                    contentPadding = padding,
                    onOpen = openDetails,
                    onOpenSettings = {
                        nav.navigate(SettingsRoute) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable<SearchRoute> { SearchScreen(contentPadding = padding, onOpen = openDetails) }
            composable<LibraryRoute> { LibraryScreen(contentPadding = padding, onOpen = openDetails) }
            composable<SettingsRoute> { SettingsScreen(contentPadding = padding) }
            composable<DetailsRoute> { entry ->
                DetailsScreen(
                    initial = entry.toRoute<DetailsRoute>().toItem(),
                    onBack = { nav.popBackStack() },
                    onPlay = { nav.navigate(PlayerRoute) { launchSingleTop = true } },
                    onOpenSettings = { nav.navigate(SettingsRoute) { launchSingleTop = true } },
                )
            }
            composable<PlayerRoute> { PlayerScreen(onExit = { nav.popBackStack() }) }
        }
    }

    val updateState by container.updates.state.collectAsStateWithLifecycle()
    UpdateDialog(updateState, container.updates)
    LaunchedEffect(updateState) {
        (updateState as? UpdateState.Failed)?.let { snackbar.showSnackbar(it.message) }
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
