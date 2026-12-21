package app.materialbox.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.materialbox.desktop.ui.App
import androidx.compose.ui.res.painterResource

fun main() {
    val container = AppContainer()
    application {
        Window(
            onCloseRequest = { container.player.stop(); exitApplication() },
            title = "MaterialBox",
            state = rememberWindowState(size = DpSize(1360.dp, 860.dp)),
            icon = painterResource("icon.png"),
        ) {
            window.minimumSize = java.awt.Dimension(960, 640)
            App(container)
        }
    }
}
