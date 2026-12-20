package app.materialbox.player

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Hosts the player's media session so Android shows the playback notification and lock-screen
 * controls. The player itself lives in the activity; this service only publishes it.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        service = this
        session?.let { addSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // App swiped away from recents: stop rather than keep playing invisibly.
        session?.player?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        service = null
        super.onDestroy()
    }

    companion object {
        private var session: MediaSession? = null
        private var service: PlaybackService? = null

        fun publish(context: Context, newSession: MediaSession) {
            session = newSession
            val running = service
            if (running != null) running.addSession(newSession)
            else runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
        }

        fun withdraw(context: Context, old: MediaSession) {
            service?.removeSession(old)
            old.release()
            if (session === old) {
                session = null
                runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
            }
        }
    }
}
