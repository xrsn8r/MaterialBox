package app.materialbox.player

import android.app.Application
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class PlaybackServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var made = 0
    private fun session() = MediaSession.Builder(app, ExoPlayer.Builder(app).build()).setId("s${made++}").build()

    @Test fun anotherEpisodeKeepsTheService() {
        val first = session(); PlaybackService.publish(app, first)
        assertNotNull("It starts", shadowOf(app).nextStartedService)
        val service = Robolectric.buildService(PlaybackService::class.java).create()
        assertTrue(service.get().isSessionAdded(first))

        val second = session()
        PlaybackService.withdraw(app, first); PlaybackService.publish(app, second)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull("It wasn't stopped in between", shadowOf(app).nextStoppedService)
        assertEquals(listOf(second), service.get().sessions)

        PlaybackService.withdraw(app, second); shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("It stops with the player", shadowOf(app).nextStoppedService)

        // A service on its way out gets nothing more, and doesn't get in the way of the next.
        while (shadowOf(app).nextStartedService != null) Unit
        val third = session(); PlaybackService.publish(app, third)
        assertFalse(service.get().isSessionAdded(third))
        assertNotNull("A new one starts", shadowOf(app).nextStartedService)
        val next = Robolectric.buildService(PlaybackService::class.java).create()
        service.destroy()
        val fourth = session(); PlaybackService.withdraw(app, third); PlaybackService.publish(app, fourth)
        assertEquals(listOf(fourth), next.get().sessions)
        PlaybackService.withdraw(app, fourth); shadowOf(Looper.getMainLooper()).idle(); next.destroy()
    }
}
