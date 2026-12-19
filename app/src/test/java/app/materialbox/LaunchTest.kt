package app.materialbox

import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Smoke tests: the app starts, and a previous crash is shown instead of the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LaunchTest {
    @Test
    fun mainActivityLaunches() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(controller.get().isFinishing)
        controller.pause().stop().destroy()
    }

    @Test
    fun previousCrashOpensReportScreen() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        File(app.filesDir, "last_crash.txt").writeText("java.lang.RuntimeException: boom")

        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertTrue(main.isFinishing)
        val next: Intent = shadowOf(main).nextStartedActivity
        assertEquals(CrashActivity::class.java.name, next.component?.className)

        val crash = Robolectric.buildActivity(CrashActivity::class.java, next).setup().get()
        assertFalse(crash.isFinishing)
    }
}
