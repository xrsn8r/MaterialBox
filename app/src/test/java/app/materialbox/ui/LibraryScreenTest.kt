package app.materialbox.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.materialbox.MaterialBoxApp
import app.materialbox.data.ThemeMode
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.screens.LibraryScreen
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun libraryShowsStatsTabsAndContinueCards() {
        val container = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container
        runBlocking {
            val show = MediaItem("tt9100001", "series", MediaKind.ANIME, "Oshi no Ko")
            container.library.record(WatchEntry(show, "tt9100001:1:1", "S1 · E1", 400_000, 1_400_000, System.currentTimeMillis()))
            (1..5).forEach { i -> container.library.setWatchlisted(MediaItem("tt92$i", "series", MediaKind.SERIES, "Saved show $i"), true) }
        }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                MaterialBoxTheme(ThemeMode.LIGHT, pureBlack = false) {
                    Surface { LibraryScreen(PaddingValues(), onOpen = {}, onPlay = {}) }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("1 in progress · 5 saved").assertIsDisplayed()
        compose.onNodeWithText("Oshi no Ko").assertIsDisplayed()
        compose.onNodeWithContentDescription("Continue Oshi no Ko").assertIsDisplayed()
        shot("library-saved")
        compose.onNodeWithContentDescription("History").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("History").assertIsDisplayed()
        shot("library-history")
    }
}
