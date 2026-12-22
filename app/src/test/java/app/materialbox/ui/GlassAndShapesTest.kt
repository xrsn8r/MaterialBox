package app.materialbox.ui

import android.graphics.Bitmap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.materialbox.data.StreamRepository
import app.materialbox.data.ThemeMode
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.Person
import app.materialbox.data.model.StreamOption
import app.materialbox.ui.components.UiState
import app.materialbox.ui.screens.CastMember
import app.materialbox.ui.screens.DetailsViewModel
import app.materialbox.ui.screens.StreamPickerSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class GlassAndShapesTest {
    @get:Rule val compose = createComposeRule()

    private fun save(name: String, bmp: Bitmap) {
        val dir = System.getenv("MB_SHOTS") ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun bestStreamComesFirstAndCanBePicked() {
        fun option(name: String, q: Int) = StreamOption("AIOStreams", name, "$q p · HEVC · 1.4 GB", "https://x.test/$name", null, emptyMap(), emptyList(), q)
        val options = listOf(option("Show.S01E03.2160p.WEB", 2160), option("Show.S01E03.1080p.BluRay", 1080), option("Show.S01E03.720p.WEB", 720))
        var chosen: StreamOption? = null
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                StreamPickerSheet(
                    DetailsViewModel.StreamSheet(EpisodeItem("v", 1, 3, "Pilot"), UiState.Ready(StreamRepository.Result(options, emptyList())), best = options[1]),
                    title = "S1 · E3 · Pilot", onDismiss = {}, onOpenSettings = {}, onDownload = {}, onChoose = { chosen = it },
                )
            }
        }
        compose.waitForIdle()
        save("streams", compose.onNode(isDialog()).captureToImage().asAndroidBitmap())
        compose.onNodeWithText("Other streams").assertIsDisplayed()
        compose.onNodeWithText("Best match").performClick()
        assertEquals(options[1], chosen)
    }

    @Test fun shapesMorphWhileHeldAndCastComesInShapes() {
        val press = MutableInteractionSource()
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                Surface {
                    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Ana Lee", "Bo Kim", "Cy Roe", "Di Fox").forEachIndexed { i, n -> CastMember(Person(n, "Role"), i) }
                        }
                        Box(Modifier.size(160.dp).background(MaterialTheme.colorScheme.primary, rememberMorphShape(press, MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf)))
                    }
                }
            }
        }
        compose.waitForIdle()
        val rest = compose.onRoot().captureToImage().asAndroidBitmap()
        compose.runOnIdle { press.tryEmit(PressInteraction.Press(Offset.Zero)) }
        compose.waitForIdle()
        val held = compose.onRoot().captureToImage().asAndroidBitmap()
        save("shapes-rest", rest); save("shapes-held", held)
        assertFalse(rest.sameAs(held))
    }

    @Test fun coloursReachTheNewArtworkInAFewSteps() {
        val seen = mutableListOf<androidx.compose.ui.graphics.Color>()
        val seed = androidx.compose.runtime.mutableStateOf<Int?>(null)
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                ArtworkTheme(seed.value) {
                    val c = MaterialTheme.colorScheme.primary
                    LaunchedEffect(c) { seen += c }
                }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { seed.value = 0xFFB3261E.toInt() }
        repeat(20) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(50) }
        compose.waitForIdle()
        val want = ArtworkColors.scheme(0xFFB3261E.toInt(), true).primary
        assertEquals("$seen", want, seen.last())
        assertTrue("${seen.size} steps", seen.size in 3..10)
    }
}
