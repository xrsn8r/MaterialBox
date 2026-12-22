package app.materialbox.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.materialbox.MaterialBoxApp
import app.materialbox.data.RowStyle
import app.materialbox.data.ThemeMode
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.components.ContinueCard
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.screens.BrowsePage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.request.SuccessResult
import org.junit.Assert.assertEquals
import org.junit.Before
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
class BrowseUiTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<MaterialBoxApp>()

    /** Stands in for artwork: a gradient whose colours come from the address. */
    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Before fun fakeArtwork() {
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(app).components {
                add(coil3.intercept.Interceptor { chain ->
                    val h = (chain.request.data.hashCode() and 0xFFFF) % 360f
                    val bmp = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
                    fun c(d: Float) = androidx.compose.ui.graphics.Color.hsv((h + d) % 360, 0.6f, 0.75f).toArgb()
                    Canvas(bmp).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 320f, 320f, c(0f), c(70f), Shader.TileMode.CLAMP) })
                    SuccessResult(bmp.asImage(), chain.request, DataSource.MEMORY)
                })
            }.build()
        )
    }

    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val names = listOf("The Apothecary Diaries", "Frieren", "Dandadan", "Spy x Family", "Severance", "Shogun", "Arcane", "Vinland Saga", "Fallout", "Andor", "Silo", "Pluto")
    private val items = names.mapIndexed { i, n -> MediaItem("tt$i", "series", MediaKind.SERIES, n, poster = "p$n", background = "b$n", year = "2024", genres = listOf("Drama", "Fantasy")) }

    @Test fun homeRowsEachHaveTheirOwnLook() {
        var opened: String? = null
        var menu = false
        var played = false
        val entry = WatchEntry(items[0], "v", "S1 · E3", 600_000, 1_440_000, 1L)
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides app.container) {
                MaterialBoxTheme(ThemeMode.DARK) {
                    Surface {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ContinueCard(entry, onOpen = { opened = "card" }, onPlay = { played = true }, onLongClick = { menu = true })
                            MediaRow(HomeRow("Popular", items), { opened = it.id }, style = RowStyle.RANKED)
                            MediaRow(HomeRow("New this week", items), { opened = it.id }, style = RowStyle.SPOTLIGHT)
                            MediaRow(HomeRow("Dramas", items), { opened = it.id }, style = RowStyle.WIDE)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        shot("home-rows")
        compose.onNodeWithText("S1 · E3  ·  14 min left").performTouchInput { longClick() }
        assertEquals(true, menu)
        compose.onNodeWithContentDescription("Continue The Apothecary Diaries").performClick()
        assertEquals(true, played)
        compose.onNodeWithContentDescription("Frieren").performClick()
        assertEquals("tt1", opened)
    }

    @Test fun searchOpensAsABrowsePage() {
        var genre: String? = null
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                Surface {
                    Column(Modifier.statusBarsPadding()) {
                        BrowsePage(
                            listOf("frieren", "one piece"), HomeRow("Popular now", items.take(10)),
                            listOf("Action", "Comedy", "Drama", "Fantasy", "Horror", "Romance", "Science fiction", "Sports", "Mystery"),
                            80.dp, {}, {}, {}, { genre = it }, {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        shot("browse")
        compose.onNodeWithText("Comedy").performClick()
        assertEquals("Comedy", genre)
    }
}
