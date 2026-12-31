package app.materialbox.player

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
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
        service = null
        stopSelf()
    }

    override fun onDestroy() {
        // The next one may be on its way already.
        if (service === this) service = null
        super.onDestroy()
    }

    companion object {
        private var session: MediaSession? = null
        private var service: PlaybackService? = null
        private val main = Handler(Looper.getMainLooper())

        fun publish(context: Context, newSession: MediaSession) {
            session = newSession
            val running = service
            if (running != null) running.addSession(newSession)
            else runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
        }

        /**
         * Another episode or stream takes over within the same moment, in the service that's there. So that only stops
         * once nothing did: a service that was told to stop can't be handed anything, and Android ends an app whose
         * new one then has nothing to show.
         */
        fun withdraw(context: Context, old: MediaSession) {
            service?.removeSession(old)
            old.release()
            if (session !== old) return
            session = null
            val app = context.applicationContext
            main.post {
                if (session != null) return@post
                service = null
                runCatching { app.stopService(Intent(app, PlaybackService::class.java)) }
            }
        }
    }
}
