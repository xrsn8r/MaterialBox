package app.materialbox.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.model.MediaItem
import app.materialbox.player.PlaybackHandoff
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.ProfilePickerAtLaunch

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
    }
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
    val contentFocus = remember { FocusRequester() }
    Row(Modifier.fillMaxSize()) {
        TvRail(tab, onTab)
        Box(Modifier.weight(1f).fillMaxHeight().focusRequester(contentFocus)) {
            when (tab) {
                TvTab.HOME -> TvHome(onOpen = onOpen, onPlay = onPlay)
                TvTab.SEARCH -> TvSearch(onOpen = onOpen)
                TvTab.LIBRARY -> TvLibrary(onOpen = onOpen)
                TvTab.SETTINGS -> TvSettings()
            }
        }
    }
    // From a tab other than Home, back returns Home before leaving the app.
    if (tab != TvTab.HOME) BackHandler { onTab(TvTab.HOME) }
}

/** Slim icon rail on the left; labels appear while it has focus. Moving focus onto an item switches to it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvRail(tab: TvTab, onTab: (TvTab) -> Unit) {
    var railFocused by remember { mutableStateOf(false) }
    val requesters = remember { TvTab.entries.associateWith { FocusRequester() } }
    Column(
        Modifier
            // Entering the rail lands on the current tab, not whichever icon is nearest.
            .focusRestorer(requesters.getValue(tab))
            .fillMaxHeight()
            .width(if (railFocused) 168.dp else 72.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .onFocusChanged { railFocused = it.hasFocus }
            .padding(vertical = TvTopMargin, horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        TvTab.entries.forEach { t ->
            var focused by remember { mutableStateOf(false) }
            val selected = t == tab
            val cs = MaterialTheme.colorScheme
            Row(
                Modifier
                    .focusRequester(requesters.getValue(t))
                    .tvFocus(CircleShape, scale = 1f, onFocus = { focused = it; if (it) onTab(t) }, onClick = { onTab(t) })
                    .background(
                        when {
                            focused -> cs.onSurface
                            selected -> cs.secondaryContainer
                            else -> cs.surfaceContainerLow
                        },
                        CircleShape,
                    )
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = when {
                    focused -> cs.surface
                    selected -> cs.onSecondaryContainer
                    else -> cs.onSurfaceVariant
                }
                Icon(t.icon, t.label, tint = tint, modifier = Modifier.size(24.dp))
                if (railFocused) Text(t.label, color = tint, modifier = Modifier.padding(start = 12.dp, end = 8.dp), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
