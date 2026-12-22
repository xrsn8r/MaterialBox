package app.materialbox.tv

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.model.MediaItem
import app.materialbox.player.PlaybackHandoff
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.ProfilePickerAtLaunch
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.player.PlaybackLauncher
import app.materialbox.ui.WhatsNewSheet
import app.materialbox.ui.screens.HomeViewModel
import kotlinx.coroutines.delay

enum class TvTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    SEARCH("Search", Icons.Rounded.Search),
    LIBRARY("Library", Icons.Rounded.VideoLibrary),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

/** Pages stacked above the tabs. Back pops them. */
sealed interface TvPage {
    data class Details(val item: MediaItem) : TvPage
    data class Player(val request: PlaybackRequest) : TvPage
}

@Composable
fun TvRoot() {
    val container = LocalAppContainer.current
    val sync by container.sync.state.collectAsStateWithLifecycle()
    val addons by container.addons.addons.collectAsStateWithLifecycle(initialValue = null)
    var tab by rememberSaveable { mutableStateOf(TvTab.HOME) }
    val stack = remember { mutableStateListOf<TvPage>() }
    var skippedWelcome by rememberSaveable { mutableStateOf(false) }

    val open: (MediaItem) -> Unit = { stack += TvPage.Details(it) }
    val play: (PlaybackRequest) -> Unit = { req ->
        PlaybackHandoff.current = req
        // One player at a time: a new one replaces any player already on the stack.
        stack.removeAll { it is TvPage.Player }
        stack += TvPage.Player(req)
    }
    // Play on TV and Watch Together start the player through this.
    DisposableEffect(Unit) {
        PlaybackLauncher.launch = play
        onDispose { PlaybackLauncher.launch = null }
    }
    val liveNoticeContext = LocalContext.current
    LaunchedEffect(Unit) {
        container.liveNotices.collect { Toast.makeText(liveNoticeContext, it, Toast.LENGTH_SHORT).show() }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val installed = addons ?: return@Surface
        when {
            !sync.signedIn && installed.isEmpty() && !skippedWelcome -> TvWelcome(onSkip = { skippedWelcome = true })
            else -> {
                val top = stack.lastOrNull()
                Box(Modifier.fillMaxSize()) {
                    // Tabs stay composed under a details page so their scroll and focus come back.
                    if (top !is TvPage.Player) {
                        TvTabs(tab, onTab = { tab = it }, onOpen = open, onPlay = play, visible = top == null)
                    }
                    stack.forEachIndexed { i, page ->
                        if (i == stack.lastIndex) {
                            when (page) {
                                is TvPage.Details -> TvDetails(page.item, onOpen = open, onPlay = play, onBack = { stack.removeAt(stack.lastIndex) })
                                is TvPage.Player -> TvPlayer(page.request, onExit = { stack.removeAll { it is TvPage.Player } })
                            }
                        }
                    }
                }
                if (stack.isNotEmpty()) BackHandler { stack.removeAt(stack.lastIndex) }
            }
        }
        ProfilePickerAtLaunch()
        WhatsNewSheet(container.updates)
    }
    LaunchedEffect(Unit) { container.updates.checkWhatsNew(app.materialbox.BuildConfig.VERSION_NAME) }
}

@Composable
private fun TvTabs(
    tab: TvTab,
    onTab: (TvTab) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    visible: Boolean,
) {
    if (!visible) return
    Box(Modifier.fillMaxSize()) {
        val container = LocalAppContainer.current
        val homeVm = viewModel { HomeViewModel(container) }
        val refreshScope = rememberCoroutineScope()
        var refreshing by remember { mutableStateOf(false) }
        val onRefresh = {
            if (!refreshing) refreshScope.launch {
                refreshing = true
                // Pull progress from other devices first (an episode started on the phone), then reload Home.
                runCatching { container.sync.syncNow() }
                homeVm.load(pullToRefresh = true)
                delay(800)
                refreshing = false
            }
            Unit
        }
        Box(Modifier.fillMaxSize().padding(start = TvRailWidth)) {
            when (tab) {
                TvTab.HOME -> TvHome(onOpen = onOpen, onPlay = onPlay)
                TvTab.SEARCH -> TvSearch(onOpen = onOpen)
                TvTab.LIBRARY -> TvLibrary(onOpen = onOpen)
                TvTab.SETTINGS -> TvSettings()
            }
        }
        TvSideRail(tab, onTab, refreshing = refreshing, onRefresh = onRefresh)
    }
    // From a tab other than Home, back returns Home before leaving the app.
    if (tab != TvTab.HOME) BackHandler { onTab(TvTab.HOME) }
}

/** Width of the collapsed side rail; pages start after it. */
internal val TvRailWidth = 76.dp

/**
 * Navigation rail down the left side (like Google TV's): icons only, and while it has focus it
 * widens over the page to show the labels. Moving up/down along it switches tabs; pressing Left
 * at the edge of a page comes back to the current tab, Right goes back into the page.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvSideRail(tab: TvTab, onTab: (TvTab) -> Unit, refreshing: Boolean, onRefresh: () -> Unit) {
    val requesters = remember { TvTab.entries.associateWith { FocusRequester() } }
    // Only pressing up/down along the rail switches tabs. Focus that lands here any other way
    // (for instance when a focused button disappears) must not pull you off the page.
    var stepping by remember { mutableStateOf(false) }
    var railFocused by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (railFocused) 220.dp else TvRailWidth, label = "rail")
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxHeight()
            .width(width)
            .background(
                Brush.horizontalGradient(
                    listOf(cs.surface.copy(alpha = if (railFocused) 0.97f else 0.9f), cs.surface.copy(alpha = if (railFocused) 0.9f else 0.6f))
                )
            )
            .onFocusChanged { railFocused = it.hasFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    stepping = ev.key == Key.DirectionUp || ev.key == Key.DirectionDown
                }
                false
            }
            .focusRestorer(requesters.getValue(tab))
            .focusGroup()
            .padding(horizontal = 14.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        TvTab.entries.forEach { t ->
            var focused by remember { mutableStateOf(false) }
            val selected = t == tab
            val tint = when {
                focused -> cs.surface
                selected -> cs.onSecondaryContainer
                else -> cs.onSurfaceVariant
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .focusRequester(requesters.getValue(t))
                    .tvFocus(CircleShape, scale = 1f, onFocus = { focused = it; if (it && stepping) { stepping = false; onTab(t) } }, onClick = { onTab(t) })
                    .background(
                        when {
                            focused -> cs.onSurface
                            selected -> cs.secondaryContainer
                            else -> Color.Transparent
                        },
                        CircleShape,
                    )
                    .padding(horizontal = 15.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(t.icon, t.label, tint = tint, modifier = Modifier.size(20.dp))
                if (railFocused) Text(t.label, color = tint, maxLines = 1, modifier = Modifier.padding(start = 14.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.height(16.dp))
        // Refresh: syncs with the account and reloads Home.
        var refreshFocused by remember { mutableStateOf(false) }
        Box(
            Modifier
                .padding(start = 5.dp)
                .size(40.dp)
                .tvFocus(CircleShape, scale = 1f, onFocus = { refreshFocused = it }, onClick = onRefresh)
                .background(if (refreshFocused) cs.onSurface else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val spin by rememberInfiniteTransition(label = "refresh").animateFloat(
                0f, 360f,
                infiniteRepeatable(tween(900, easing = LinearEasing)),
                label = "spin",
            )
            Icon(
                Icons.Rounded.Refresh, "Refresh",
                tint = if (refreshFocused) cs.surface else cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = if (refreshing) spin else 0f },
            )
        }
    }
}
