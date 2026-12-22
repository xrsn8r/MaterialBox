package app.materialbox.data

import androidx.test.core.app.ApplicationProvider
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.stremio.StremioClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ContinueWatchingTest {
    private val library = LibraryRepository(
        DataStorePrefStore(ApplicationProvider.getApplicationContext<android.content.Context>().dataStore), StremioClient(OkHttpClient()).json,
    )
    private val show = MediaItem(id = "tt9999001", type = "series", kind = MediaKind.SERIES, title = "Test Show")
    private fun entry(pos: Long) = WatchEntry(show, "tt9999001:1:2", "S1 · E2", pos, 1_000_000, System.currentTimeMillis())

    @Test
    fun removingHidesTheTitleUntilItIsWatchedAgain() = runBlocking {
        library.record(entry(100_000))
        assertTrue(library.history.first().any { it.item.id == show.id })

        library.removeFromContinue(show.id)
        assertFalse(library.history.first().any { it.item.id == show.id })
        assertTrue(show.id in library.continueHidden.first())

        // Watching again brings it back.
        library.record(entry(200_000))
        assertEquals(200_000L, library.history.first().first { it.item.id == show.id }.positionMs)
        assertFalse(show.id in library.continueHidden.first())
    }
}
