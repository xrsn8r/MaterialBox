package app.materialbox.tv

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.materialbox.MaterialBoxApp
import app.materialbox.data.PlayerEngine
import app.materialbox.data.ThemeMode
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.MaterialBoxTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The TV app on a 1080p TV (960 × 540 dp at xhdpi, like the onn 4K's interface). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tv(content: @androidx.compose.runtime.Composable () -> Unit) {
        val container = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { content() }
            }
        }
    }

    private fun item(i: Int) = MediaItem("tt$i", "series", MediaKind.SERIES, "Show $i", year = "2024", genres = listOf("Drama", "Comedy"),
        description = "A long description of show $i that runs on for a while to see how the hero wraps text on a television.")

    @Test fun tvActivityLaunches() {
        val controller = Robolectric.buildActivity(TvActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(controller.get().isFinishing)
        controller.pause().stop().destroy()
    }

    @Test fun firstLaunchAsksToSignIn() {
        tv { TvRoot() }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Welcome to MaterialBox").assertExists() }.isSuccess }
        compose.onNodeWithText("Sign in").assertExists()
        shot("tv-welcome")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun rowsMoveFocusWithTheDpad() {
        val items = (1..8).map(::item)
        tv {
            Box(Modifier.fillMaxSize()) {
                TvBackdrop(null)
                Column {
                    Spacer(Modifier.height(150.dp))
                    TvRow("Continue watching", items.take(3), key = { it.id }) { m ->
                        TvContinueCard(WatchEntry(m, m.id, "S1 · E3", 600_000, 1_400_000, 0), onFocus = {}, onClick = {})
                    }
                    Spacer(Modifier.height(20.dp))
                    TvRow("Popular shows", items, key = { it.id }) { m -> TvPosterCard(m, onFocus = {}, onClick = {}) }
                }
            }
        }
        compose.onNodeWithText("Show 4").requestFocus()
        compose.onNodeWithText("Show 4").assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Show 5").assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithText("Show 4").assertIsFocused()
        shot("tv-rows")
    }

    @Test fun playerControlsRender() {
        val request = PlaybackRequest(item(1), "tt1:1:3", "S1 · E3", "Show 1", "https://example.invalid/v.mkv", emptyMap(), emptyList(), PlayerEngine.EXOPLAYER, 0)
        tv {
            Box(Modifier.fillMaxSize()) {
                val focus = remember { FocusRequester() }
                Controls(request, 754_000, 1_420_000, playing = true, engine = PlayerEngine.EXOPLAYER, hasNext = true,
                    playFocus = focus, onToggle = {}, onSeekBy = {}, onTracks = {}, onNext = {}, onSwitchEngine = {})
            }
        }
        compose.onNodeWithText("Subtitles").assertExists()
        compose.onNodeWithText("Next episode").assertExists()
        shot("tv-player")
    }
}
