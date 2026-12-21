package app.materialbox.desktop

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
            App(container, chrome)
        }
    }
}
