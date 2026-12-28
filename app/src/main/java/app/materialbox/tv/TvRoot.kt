package app.materialbox.tv

import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.PageLight
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import app.materialbox.data.attempt
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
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
fun TvRoot(light: PageLight = remember { PageLight() }) {
    val container = LocalAppContainer.current
    val sync by container.sync.state.collectAsStateWithLifecycle()
    val addons by container.addons.addons.collectAsStateWithLifecycle(initialValue = null)
    var tab by rememberSaveable { mutableStateOf(TvTab.HOME) }
    val stack = remember { mutableStateListOf<TvPage>() }
    val place = remember { TvPlace() }
    val saved = rememberSaveableStateHolder()
    LaunchedEffect(stack.isEmpty()) { if (stack.isNotEmpty()) place.comeBack() }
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
                    if (top !is TvPage.Player) {
                        CompositionLocalProvider(LocalPageLight provides light, LocalTvPlace provides place) {
                            // Closing a title comes back to the same rows; another tab starts at its top.
                            if (top == null) TvTabs(tab, saved, onTab = { if (it != tab) { saved.removeState(tab); tab = it } }, onOpen = open, onPlay = play)
                        }
                    }
                    stack.forEachIndexed { i, page ->
                        if (i == stack.lastIndex) {
                            when (page) {
                                is TvPage.Details -> CompositionLocalProvider(LocalPageLight provides light) { TvDetails(page.item, onOpen = open, onPlay = play, onBack = { stack.removeAt(stack.lastIndex) }) }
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
    saved: SaveableStateHolder,
    onTab: (TvTab) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
) {
    val place = LocalTvPlace.current
    place?.Settle()
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { place?.settled(); false }) {
        val container = LocalAppContainer.current
        val homeVm = viewModel { HomeViewModel(container) }
        val refreshScope = rememberCoroutineScope()
        var refreshing by remember { mutableStateOf(false) }
        val onRefresh = {
            if (!refreshing) refreshScope.launch {
                refreshing = true
                // Pull progress from other devices first (an episode started on the phone), then reload Home.
                attempt { container.sync.syncNow() }
                homeVm.load(pullToRefresh = true)
                delay(800)
                refreshing = false
            }
            Unit
        }
        LocalPageLight.current?.let { TvBackdrop(it, art = tab == TvTab.HOME) }
        Box(Modifier.fillMaxSize().padding(start = TvRailWidth)) {
            saved.SaveableStateProvider(tab) {
                when (tab) {
                    TvTab.HOME -> TvHome(onOpen = onOpen, onPlay = onPlay)
                    TvTab.SEARCH -> TvSearch(onOpen = onOpen)
                    TvTab.LIBRARY -> TvLibrary(onOpen = onOpen)
                    TvTab.SETTINGS -> TvSettings()
                }
            }
        }
        TvSideRail(tab, onTab, refreshing = refreshing, onRefresh = onRefresh)
    }
    TvPasskeyNotice()
    // From a tab other than Home, back returns Home before leaving the app.
    if (tab != TvTab.HOME) BackHandler { onTab(TvTab.HOME) }
}

/** Width of the collapsed side rail; pages start after it. */
internal val TvRailWidth = 76.dp

/**
 * Navigation down the left side: a floating pill of icons in the page's colour, and while it has focus it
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
    var hasFocus by remember { mutableStateOf(false) }
    // Android puts focus here for a moment when the app starts; the bar only opens when you go to it.
    val railFocused = hasFocus && LocalTvPlace.current?.settling != true
    val width by animateDpAsState(if (railFocused) 220.dp else TvRailWidth, label = "rail")
    val open by animateFloatAsState(if (railFocused) 1f else 0f, label = "open")
    val light = LocalPageLight.current
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxHeight().width(width), contentAlignment = Alignment.CenterStart) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp)
            // Lets the page through until it's open over it.
            .drawBehind {
                val tint = light?.now?.lit ?: cs.surfaceContainer
                drawRoundRect(tint.copy(alpha = 0.6f + 0.4f * open), cornerRadius = CornerRadius(26.dp.toPx()))
            }
            .onFocusChanged { hasFocus = it.hasFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    stepping = ev.key == Key.DirectionUp || ev.key == Key.DirectionDown
                }
                false
            }
            .focusRestorer(requesters.getValue(tab))
            .focusGroup()
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TvTab.entries.forEach { t ->
            var focused by remember { mutableStateOf(false) }
            val selected = t == tab
            val tint = when {
                focused -> cs.surface
                selected -> cs.onSurface
                else -> cs.onSurface.copy(alpha = 0.72f)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .focusRequester(requesters.getValue(t))
                    .tvFocus(CircleShape, scale = 1f, onFocus = { focused = it; if (it && stepping) { stepping = false; onTab(t) } }, onClick = { onTab(t) })
                    .background(
                        when {
                            focused -> cs.onSurface
                            selected -> Color.White.copy(alpha = 0.18f)
                            else -> Color.Transparent
                        },
                        CircleShape,
                    )
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(t.icon, t.label, tint = tint, modifier = Modifier.size(20.dp))
                if (railFocused) Text(t.label, color = tint, maxLines = 1, modifier = Modifier.padding(start = 14.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        // Refresh: syncs with the account and reloads Home.
        var refreshFocused by remember { mutableStateOf(false) }
        Box(
            Modifier
                .size(40.dp)
                .tvFocus(CircleShape, scale = 1f, onFocus = { refreshFocused = it }, onClick = onRefresh)
                .background(if (refreshFocused) cs.onSurface else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // Only while refreshing: an endless animation keeps the box drawing even when nothing moves.
            val spin = if (refreshing) rememberInfiniteTransition(label = "refresh").animateFloat(
                0f, 360f,
                infiniteRepeatable(tween(900, easing = LinearEasing)),
                label = "spin",
            ) else null
            Icon(
                Icons.Rounded.Refresh, "Refresh",
                tint = if (refreshFocused) cs.surface else cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = spin?.value ?: 0f },
            )
        }
    }
    }
}
