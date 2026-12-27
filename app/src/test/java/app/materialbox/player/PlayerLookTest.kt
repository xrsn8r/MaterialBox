package app.materialbox.player

import app.materialbox.ui.LocalAppContainer
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.HazeState
import app.materialbox.data.PlayerEngine
import app.materialbox.MaterialBoxApp
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.Alignment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxScope
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Image
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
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
@Config(sdk = [36], qualifiers = "w923dp-h411dp-land-xxhdpi")
class PlayerLookTest {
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

    private val episodes = (1..11).map { EpisodeItem("tt1:1:$it", 1, it, if (it == 1) "The First Morning" else "Episode title $it", null, null, null) }
    private val item = MediaItem("tt1", "series", MediaKind.ANIME, "Saltwind")
    private val details = Details(item, "series", null, null, null, "2023", "27min", emptyList(), null, listOf(Season(1, "Season 1", episodes)), null)

    private fun player(over: @Composable BoxScope.(HazeState) -> Unit) {
        val container = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                    val haze = rememberHazeState()
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        Image(frame, null, Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(16f / 9f).hazeSource(haze), contentScale = ContentScale.FillBounds)
                        over(haze)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun theTitleAndEpisodeButtonsWork() {
        var titles = 0; var lists = 0; var small = 0; var next = 0
        player { haze ->
            Controls(
                "Saltwind", "S1 · E1", PlayerEngine.MPV, PlaybackState(isPlaying = true, positionMs = 400_000, durationMs = 1_500_000), 1f, false, haze,
                onMinimise = { small++ }, onTitle = { titles++ }, onEpisodes = { lists++ }, onNext = { next++ }, findingNext = false, onTogglePlay = {}, onSeek = {}, onSeekBy = {}, onOpen = {},
            )
        }
        shot("player-controls")
        compose.onNodeWithText("Saltwind").performClick()
        compose.onNodeWithContentDescription("Episodes").performClick()
        compose.onNodeWithContentDescription("Minimise").performClick()
        compose.onNodeWithContentDescription("Next episode").performClick()
        assertEquals(listOf(1, 1, 1, 1), listOf(titles, lists, small, next))
    }

    @Test fun theUpNextCardIsGlass() {
        var plays = 0; var cancels = 0
        player { haze ->
            Box(Modifier.align(Alignment.CenterEnd).padding(24.dp)) { UpNextCard(haze, episodes[1], "S1 · E2", loading = false, failed = false, countdown = 6, onPlay = { plays++ }, onDismiss = { cancels++ }) }
        }
        shot("player-upnext")
        compose.onNodeWithText("Play in 6").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1 to 1, plays to cancels)
    }

    @Test fun anEpisodePlaysFromTheList() {
        var played: EpisodeItem? = null
        player { EpisodeOverlayPanel(details, "tt1:1:1", null, EpisodeProgress(), { played = it }, modifier = Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha = 0.8f)).padding(vertical = 16.dp)) }
        shot("player-episodes")
        compose.onNodeWithText("2. Episode title 2").performClick()
        assertEquals(2, played?.number)
    }
}
