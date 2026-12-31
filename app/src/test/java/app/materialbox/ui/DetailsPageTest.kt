package app.materialbox.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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
import app.materialbox.data.model.*
import app.materialbox.ui.screens.DetailsContent
import app.materialbox.ui.screens.DetailsHeader
import app.materialbox.ui.screens.playTarget
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.runBlocking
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
class DetailsPageTest {
    @get:Rule val compose = createComposeRule()

    private val show = MediaItem("tt1", "series", MediaKind.ANIME, "The Apothecary Diaries", genres = listOf("Anime", "Drama", "Mystery"))
    private fun ep(s: Int, n: Int) = EpisodeItem("tt1:$s:$n", s, n, "Episode title $n", overview = "Maomao is sold to the inner palace and does her best to go unnoticed.")
    private val details = Details(
        item = show, streamType = "series", background = null, logo = null, year = "2023", runtime = "24 min", genres = show.genres, rating = "8.8", movie = null, seasons = (1..2).map { s -> Season(s, "Season $s", (1..12).map { ep(s, it) }) },
        description = "Maomao, a young woman trained in the art of herbal medicine, is forced to work as a lowly servant in the inner palace.",
    )
    private val resume = WatchEntry(show, "tt1:1:3", "S1 · E3", 600_000, 1_440_000, 1L)

    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun resumeShowsWhatsLeft() {
        val target = playTarget(details, resume, emptySet())!!
        assertEquals("tt1:1:3", target.episode.videoId)
        assertEquals("14 min left", target.left)
        assertEquals("Play", playTarget(details, null, emptySet())!!.shortLabel)
    }

    @Test fun headerGrowsATitleAndPlayButtonOnceTheArtworkScrollsAway() {
        val container = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container
        val list = LazyListState()
        var played: String? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                MaterialBoxTheme(ThemeMode.DARK) {
                    ArtworkTheme(0xFF8A3FA0.toInt()) {
                        val haze = rememberHazeState()
                        Surface {
                            Box(Modifier.fillMaxSize()) {
                                Box(Modifier.fillMaxSize().hazeSource(haze)) {
                                    DetailsContent(
                                        details, list, ExtraInfo(facts = (1..14).map { "Fact $it" to "Value" }, certification = "TV-14", tmdbScore = 87), null, null, resume, setOf("tt1:1:1", "tt1:1:2"), setOf("tt1:1:4"),
                                        onWatchlist = true, onToggleWatchlist = {}, ratings = listOf(ScoreRating("IMDb", "8.8", 0xFFF5C518), ScoreRating("MyAnimeList", "8.9", 0xFF2E51A2)),
                                        onRelated = {}, onToggleWatched = {}, onEpisode = {}, onChooseStream = {}, onPlayOnTv = {},
                                    )
                                }
                                DetailsHeader(show.title, list, androidx.compose.ui.Modifier, playTarget(details, resume, emptySet()), onBack = {}, onPlay = { played = it.videoId })
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithText("Resume").assertDoesNotExist()
        shot("details-top")
        runBlocking { compose.runOnUiThread { list.requestScrollToItem(2) } }
        compose.waitForIdle()
        shot("details-scrolled")
        compose.onNodeWithText("Resume").performClick()
        assertEquals("tt1:1:3", played)
    }
}
