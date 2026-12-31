package app.materialbox.player

import app.materialbox.ui.LocalAppContainer
import app.materialbox.MaterialBoxApp
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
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
    }.asImageBitmap()

    /** A real picture, where there is one, shows what the lenses do. */
    private val scene by lazy { System.getenv("MB_FRAME")?.let { android.graphics.BitmapFactory.decodeFile(it) }?.asImageBitmap() ?: frame }

    private val episodes = (1..11).map { EpisodeItem("tt1:1:$it", 1, it, if (it == 1) "The First Morning" else "Episode title $it", null, null, null) }
    private val item = MediaItem("tt1", "series", MediaKind.ANIME, "Saltwind")
    private val details = Details(item, "series", null, null, null, "2023", "27min", emptyList(), null, listOf(Season(1, "Season 1", episodes)), null)

    private fun player(glass: Boolean = false, over: @Composable BoxScope.() -> Unit) {
        val container = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = true, glass = glass) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        Image(scene, null, Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(16f / 9f), contentScale = ContentScale.FillBounds)
                        over()
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun theTitleAndEpisodeButtonsWork() = buttons(false)
    @Test fun theTitleAndEpisodeButtonsWorkInGlass() = buttons(true)

    private fun buttons(glass: Boolean) {
        var titles = 0; var lists = 0; var small = 0; var next = 0; var opened: Sheet? = null
        player(glass) {
            Controls(
                "Saltwind", "The First Morning", "S1 · E1", { Text("Saltwind", color = Color.White, style = MaterialTheme.typography.headlineSmall) },
                PlaybackState(isPlaying = true, positionMs = 400_000, durationMs = 1_500_000), Color(0xFF8FE3C0), moreOn = false,
                onMinimise = { small++ }, onTitle = { titles++ }, onEpisodes = { lists++ }, onNext = { next++ }, findingNext = false, onTogglePlay = {}, onSeek = {}, onSeekBy = {}, onOpen = { opened = it },
                live = remember { mutableStateOf(LivePicture(scene, android.graphics.Rect(((923 - 411 * 16f / 9) * 1.5f).toInt(), 0, ((923 + 411 * 16f / 9) * 1.5f).toInt(), 1233))) },
            )
        }
        shot(if (glass) "player-controls-glass" else "player-controls")
        compose.onNodeWithContentDescription("Saltwind").performClick()
        compose.onNodeWithContentDescription("Episodes").performClick()
        compose.onNodeWithContentDescription("Minimise").performClick()
        compose.onNodeWithContentDescription("Next episode").performClick()
        assertEquals(listOf(1, 1, 1, 1), listOf(titles, lists, small, next))
        compose.onNodeWithContentDescription("More").performClick()
        assertEquals(Sheet.MORE, opened)
    }

    @Test fun theUpNextCardIsGlass() {
        var plays = 0; var cancels = 0
        player {
            Box(Modifier.align(Alignment.CenterEnd).padding(24.dp)) { UpNextCard(remember { mutableStateOf(frame) }, episodes[1], "S1 · E2", loading = false, failed = false, countdown = 6, onPlay = { plays++ }, onDismiss = { cancels++ }) }
        }
        shot("player-upnext")
        compose.onNodeWithText("Play in 6").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1 to 1, plays to cancels)
    }

    @Test fun anEpisodePlaysFromTheList() {
        var played: EpisodeItem? = null
        var closed = false
        player {
            Box(Modifier.fillMaxSize().background(Color(0xFF10201C)))
            Box(Modifier.padding(start = 28.dp).align(Alignment.CenterStart).size(554.dp, 312.dp).clip(RoundedCornerShape(24.dp))) {
                Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                SmallControls(PlaybackState(isPlaying = true, positionMs = 400_000, durationMs = 1_500_000), Color(0xFF8FE3C0), 1f, {}, {}) { closed = true }
            }
            EpisodeList(details, "tt1:1:1", null, EpisodeProgress(setOf("tt1:1:3"), mapOf("tt1:1:4" to 0.4f)), Color(0xFF1E3A32), { played = it }, {}, Modifier.padding(start = 602.dp, top = 28.dp, end = 28.dp).fillMaxSize())
        }
        shot("player-episodes")
        compose.onNodeWithText("Episode title 2").performClick()
        assertEquals(2, played?.number)
        compose.onNodeWithText("40% watched").assertExists()
    }
}
