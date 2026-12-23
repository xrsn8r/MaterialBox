package app.materialbox.player

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.materialbox.data.ThemeMode
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Season
import app.materialbox.ui.MaterialBoxTheme
import org.junit.Assert.assertEquals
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
class WatchViewTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A bright scene: curtains, a sofa and a pink corner. */
    private val frame = Bitmap.createBitmap(48, 27, Bitmap.Config.ARGB_8888).also { b ->
        for (y in 0 until 27) for (x in 0 until 48) b.setPixel(x, y, when {
            x < 14 -> 0xFFB08A6E.toInt()
            y > 17 -> 0xFF8E9A5B.toInt()
            x > 36 -> 0xFFD05FA8.toInt()
            else -> 0xFF6E86C8.toInt()
        })
    }.let { GlowBlender().add(it)!! }.asImageBitmap()

    private fun page(mode: ThemeMode, onSave: () -> Unit = {}, onEpisode: (EpisodeItem) -> Unit = {}) {
        val item = MediaItem("tt1", "series", MediaKind.ANIME, "Oshi no Ko")
        val episodes = (1..11).map { EpisodeItem("tt1:1:$it", 1, it, if (it == 1) "Mother and Children" else "Episode title $it", null, null, null) }
        val details = Details(
            item, "series", "A small-town doctor gets sucked into the ruthless world of show business. ".repeat(6), "https://example.com/b.jpg", null,
            "2023", "27min", listOf("Drama", "Animation"), "8.3", listOf(Season(1, "Season 1", episodes)), null,
        )
        compose.setContent {
            MaterialBoxTheme(mode, pureBlack = true) {
                Surface(Modifier.fillMaxSize()) {
                    Box {
                        Box(Modifier.fillMaxWidth().height(52.dp).background(Color.Black))
                        WatchGlow(frame, 52.dp + 231.dp, visible = 1f)
                        Image(frame, null, Modifier.padding(top = 52.dp).fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.FillBounds)
                        WatchContent(
                            item, WatchData(details, (2..6).map { MediaItem("tt$it", "series", MediaKind.ANIME, "Suggestion $it") }),
                            actions = listOf(
                                WatchAction(Icons.Rounded.BookmarkAdd, "Watchlist", onClick = onSave),
                                WatchAction(Icons.Rounded.Download, "Download") {},
                                WatchAction(Icons.Rounded.CheckCircle, "Watched", true) {},
                            ),
                            currentVideoId = "tt1:1:1", loadingVideoId = null, progress = EpisodeProgress(),
                            onPlayEpisode = onEpisode, onOpen = {}, modifier = Modifier.padding(top = 52.dp + 231.dp),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun episodesStayPutWhileThePageScrolls() {
        page(ThemeMode.DARK)
        shot("watch-dark")
        val before = compose.onNodeWithText("Episodes").fetchSemanticsNode().positionInRoot
        compose.onNode(hasScrollToKeyAction() and hasAnyDescendant(hasText("Drama"))).performTouchInput { swipeUp() }
        compose.waitForIdle()
        shot("watch-scrolled")
        assertEquals(before, compose.onNodeWithText("Episodes").fetchSemanticsNode().positionInRoot)
        compose.onNodeWithText("Mother and Children").assertIsDisplayed()
    }

    @Test fun buttonsAndEpisodesWork() {
        var saved = 0
        var played: EpisodeItem? = null
        page(ThemeMode.LIGHT, onSave = { saved++ }, onEpisode = { played = it })
        shot("watch-light")
        compose.onNodeWithText("Watchlist").performClick()
        assertEquals(1, saved)
        compose.onNodeWithText("Episodes").performClick()
        compose.waitForIdle()
        shot("watch-open")
        compose.onNodeWithText("2. Episode title 2").performClick()
        assertEquals(2, played?.number)
    }
}
