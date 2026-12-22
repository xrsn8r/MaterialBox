@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.only
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaSession
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Notification, lock-screen and headphone controls through a media session. */
@Composable
internal fun PlayerMediaSession(activity: ComponentActivity, controller: VideoController, request: PlaybackRequest, speed: Float) {
    val context = LocalContext.current
    val currentSpeed by rememberUpdatedState(speed)
    val sessionPlayer = remember(controller) {
        SessionPlayer(
            controller,
            MediaMetadata.Builder()
                .setTitle(request.title)
                .setArtist(request.episodeLabel.ifBlank { null })
                .setArtworkUri((request.item.background ?: request.item.poster)?.let { Uri.parse(it) })
                .build(),
        )
    }
    DisposableEffect(sessionPlayer) {
        val launch = PendingIntent.getActivity(
            context, 0,
            Intent(context, activity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val session = runCatching {
            MediaSession.Builder(context, sessionPlayer)
                .setId("materialbox-${System.nanoTime()}")
                .setSessionActivity(launch)
                .build()
        }.getOrNull()
        session?.let { PlaybackService.publish(context, it) }
        onDispose {
            session?.let { PlaybackService.withdraw(context, it) }
            sessionPlayer.release()
        }
    }
    LaunchedEffect(sessionPlayer) {
        var last: PlaybackState? = null
        var lastAt = 0L
        controller.state.collect { s ->
            val prev = last
            val now = System.currentTimeMillis()
            // Position is read live; only tell the session about changes it can't predict.
            val jumped = prev != null && abs(s.positionMs - (prev.positionMs + if (prev.isPlaying) ((now - lastAt) * currentSpeed).toLong() else 0L)) > 2_000
            if (prev == null || jumped || prev.isPlaying != s.isPlaying || prev.isBuffering != s.isBuffering ||
                prev.ended != s.ended || prev.durationMs != s.durationMs || prev.error != s.error
            ) sessionPlayer.refresh()
            last = s
            lastAt = now
        }
    }
}
