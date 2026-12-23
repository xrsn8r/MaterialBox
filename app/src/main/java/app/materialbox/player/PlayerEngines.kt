package app.materialbox.player

import android.content.Context
import app.materialbox.AppContainer
import app.materialbox.data.PlayerEngine

/** Starts the engine [request] asks for. If mpv can't start on this device, ExoPlayer plays it instead. */
fun startEngine(
    context: Context,
    container: AppContainer,
    request: PlaybackRequest,
    lowPower: Boolean = false,
    onFallback: () -> Unit,
): VideoController {
    if (request.engine == PlayerEngine.MPV) {
        runCatching { MpvController(context, request, container.playerPrefs.value, lowPower) }
            .onSuccess { return it }
            .onFailure { onFallback() }
    }
    return ExoController(context, container.http, request)
}

/** The engine actually running. */
val VideoController.engine get() = if (this is MpvController) PlayerEngine.MPV else PlayerEngine.EXOPLAYER
