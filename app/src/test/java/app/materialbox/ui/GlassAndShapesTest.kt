package app.materialbox.ui

import app.materialbox.common.LocalSheetBackdrop
import app.materialbox.common.SheetBackdrop
import app.materialbox.common.pureBlack
import app.materialbox.common.sheetBackdrop
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.isRoot
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItem
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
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
import app.materialbox.player.onScreen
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class GlassAndShapesTest {
    @get:Rule val compose = createComposeRule()

    private fun save(name: String, bmp: Bitmap) {
        val dir = System.getenv("MB_SHOTS") ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Live blur can't read video, and draws stray lines over it, so menus there show a blurred still, where it lies. */
    @Test fun menusOverVideoShowAStillOfIt() {
        val copy = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888).apply { setPixel(0, 0, android.graphics.Color.RED); setPixel(1, 0, android.graphics.Color.BLUE) }
        // The picture fills the middle half of the screen's width.
        val screen = onScreen(copy, android.graphics.Rect(100, 0, 300, 800), 400, 800)
        assertEquals(android.graphics.Color.BLACK, screen.getPixel(2, 30)); assertEquals(android.graphics.Color.BLACK, screen.getPixel(61, 30))
        assertEquals(android.graphics.Color.RED, screen.getPixel(18, 30)); assertEquals(android.graphics.Color.BLUE, screen.getPixel(46, 30))
        val backdrop = SheetBackdrop(); val still = mutableStateOf(screen.asImageBitmap())
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                CompositionLocalProvider(LocalSheetBackdrop provides backdrop, LocalStill provides still) {
                    GlassSheet({}, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) { Box(Modifier.size(411.dp, 300.dp)) }
                }
            }
        }
        compose.waitForIdle()
        assertEquals("Nothing is blurred live", 0, backdrop.sheets)
        val shot = compose.onNode(isDialog()).captureToImage().asAndroidBitmap(); save("still-sheet", shot)
        val y = shot.height - 200
        val left = Color(shot.getPixel(shot.width * 3 / 8, y)); val right = Color(shot.getPixel(shot.width * 5 / 8, y))
        assertTrue("$left $right", left.red > left.blue + 0.1f && right.blue > right.red + 0.1f)
    }

    /** The player's list: every file, the one that's playing marked, another one suggested. An addon that says FHD still fills the dial. */
    @Test fun switchingStreamsStartsWithTheList() {
        fun option(label: String, title: String) = StreamOption("AIOStreams", label, "\uD83C\uDFAC $title\nBluRay HEVC AAC 1.4 GB", "https://x.test/$title", null, emptyMap(), emptyList(), app.materialbox.data.ContentMapping.parseQuality(label))
        val options = listOf(option("FHD", "Saltwind E16"), option("FHD", "Saltwind S01 E16"), option("HD", "Saltwind Small"))
        val sheet = DetailsViewModel.StreamSheet.of(EpisodeItem("v", 1, 16, "Low tide"), StreamRepository.Result(options, emptyList()), app.materialbox.data.StreamPrefs(), null, besides = options[0])
        assertEquals(options[1], sheet.best)
        assertEquals(listOf("720p", "1080p"), app.materialbox.data.QualityDial.of(options).map { it.name })
        var chosen: StreamOption? = null
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                StreamPickerSheet(sheet, title = "Switch stream", onDismiss = {}, onOpenSettings = {}, onDownload = null, onChoose = { chosen = it }, playing = options[0].copy(url = "https://x.test/older-link"), files = true)
            }
        }
        compose.waitForIdle(); save("switch-stream", compose.onNode(isDialog()).captureToImage().asAndroidBitmap())
        compose.onNodeWithText("Playing now").assertIsDisplayed(); compose.onNodeWithText("Best match").assertIsDisplayed()
        compose.onNodeWithText("Saltwind Small").performClick(); assertEquals(options[2], chosen)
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
        // It starts on what one-tap play would choose.
        compose.onNodeWithText("Play").performClick()
        assertEquals(options[1], chosen)
        compose.onNodeWithText("Data", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Play").performClick()
        assertEquals(options[2], chosen)
        compose.onNodeWithText("All 3 files").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Other streams").assertIsDisplayed()
        compose.onNodeWithText("Best match").performClick()
        assertEquals(options[1], chosen)
    }

    /** The app behind a sheet shows through it, blurred, and the text is the theme's own colour. */
    @Test fun glassSheetsBlurOnlyWhatsBehindThemAndStayReadable() {
        var text = Color.Unspecified
        var wanted = Color.Unspecified
        var secondary = Color.Unspecified
        var tint = Color.Unspecified
        val backdrop = SheetBackdrop()
        // MB_BACKDROP: a screenshot to put behind the sheet, for checking the look by eye.
        val picture = System.getenv("MB_BACKDROP")?.let { android.graphics.BitmapFactory.decodeFile(it).asImageBitmap() }
        val show = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalSheetBackdrop provides backdrop) {
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                    wanted = MaterialTheme.colorScheme.onSurface
                    secondary = MaterialTheme.colorScheme.onSurfaceVariant
                    tint = MaterialTheme.colorScheme.surfaceContainerHighest
                    Box(Modifier.fillMaxSize().sheetBackdrop()) {
                        if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Box(Modifier.fillMaxSize().background(Color.White))
                    }
                    if (show.value) GlassSheet(onDismissRequest = {}) {
                        text = LocalContentColor.current
                        Text("Subtitles", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
                        listOf("Off", "English / Full / ASS", "English / Signs & Songs").forEach {
                            ListItem(
                                headlineContent = { Text(it) }, supportingContent = { Text("English") },
                                leadingContent = { RadioButton(it == "Off", null) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        assertEquals(wanted, text)
        assertEquals(1, backdrop.sheets)
        // Tests only draw a window when it's captured, and the glass needs the app behind it drawn first.
        compose.onAllNodes(isRoot())[0].captureToImage()
        compose.waitForIdle()
        val sheet = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        save("glass-sheet", sheet)
        if (picture == null) {
            // White artwork is the hardest case: it has to show through, but never drown out the small text.
            val c = Color(sheet.getPixel(sheet.width - 60, sheet.height - 200))
            val contrast = (secondary.luminance() + 0.05f) / (c.luminance() + 0.05f)
            assertTrue("the white behind should lighten the glass: $c", c.luminance() > tint.luminance() * 1.3f)
            assertTrue("small text contrast is $contrast", contrast >= 4.5f)
        }
        compose.runOnIdle { show.value = false }
        compose.waitForIdle()
        assertEquals("nothing is captured once it's closed", 0, backdrop.sheets)
    }

    @Test fun shapesMorphWhileHeld() {
        val press = MutableInteractionSource()
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                Surface {
                    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Ana Lee", "Bo Kim", "Cy Roe", "Di Fox").forEach { CastMember(Person(it, "Role")) }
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
