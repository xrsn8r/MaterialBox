package app.materialbox.desktop

import androidx.compose.ui.window.WindowPlacement
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.materialbox.desktop.ui.App
import app.materialbox.desktop.ui.WindowChrome
import androidx.compose.ui.res.painterResource

fun main() {
    val container = AppContainer()
    application {
        val state = rememberWindowState(size = DpSize(1360.dp, 860.dp))
        val close = { container.player.stop(); exitApplication() }
        Window(
            onCloseRequest = close,
            title = "MaterialBox",
            state = state,
            icon = painterResource("icon.png"),
            // No system frame: the app's own top bar is the title bar (see ui/WindowChrome.kt).
            undecorated = true,
        ) {
            window.minimumSize = java.awt.Dimension(960, 640)
            val chrome = androidx.compose.runtime.remember(window, state) { WindowChrome(window, state, close) }
            // The player's full-screen button fills the screen with the app window.
            val fs by container.player.fullscreen.collectAsState()
            val before = remember { mutableStateOf(WindowPlacement.Floating) }
            LaunchedEffect(fs) {
                if (fs) { if (state.placement != WindowPlacement.Fullscreen) before.value = state.placement; state.placement = WindowPlacement.Fullscreen }
                else if (state.placement == WindowPlacement.Fullscreen) state.placement = before.value
            }
            App(container, chrome)
        }
    }
}
