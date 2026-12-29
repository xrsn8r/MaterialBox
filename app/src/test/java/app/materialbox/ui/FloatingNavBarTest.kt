package app.materialbox.ui

import app.materialbox.common.NavBarItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import dev.chrisbanes.haze.rememberHazeState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-night-xxhdpi")
class FloatingNavBarTest {
    @get:Rule val compose = createComposeRule()

    private val items = listOf(
        NavBarItem("Home", Icons.Outlined.Home, Icons.Outlined.Home),
        NavBarItem("Search", Icons.Outlined.Search, Icons.Outlined.Search),
        NavBarItem("Library", Icons.Outlined.VideoLibrary, Icons.Outlined.VideoLibrary),
        NavBarItem("Settings", Icons.Outlined.Settings, Icons.Outlined.Settings),
    )
    private var selected by mutableIntStateOf(0)
    private var compact by androidx.compose.runtime.mutableStateOf(false)

    private fun setUp() {
        compose.setContent {
            MaterialBoxTheme {
                FloatingNavBar(
                    items = items,
                    selectedIndex = selected,
                    onSelect = { selected = it },
                    hazeState = rememberHazeState(),
                    compact = compact,
                    onExpand = { compact = false },
                    lastIndex = 2,
                )
            }
        }
    }

    /** Swipes horizontally across the pill, from one tab's centre to another's. */
    private fun swipe(from: String, to: String) {
        val start = compose.onNodeWithContentDescription(from).fetchSemanticsNode().boundsInRoot.center
        val end = compose.onNodeWithContentDescription(to).fetchSemanticsNode().boundsInRoot.center
        compose.onNodeWithContentDescription("Home").performTouchInput {
            // Coordinates relative to the Home tab's node.
            val origin = compose.onNodeWithContentDescription("Home").fetchSemanticsNode().boundsInRoot.topLeft
            swipe(start - origin, end - origin, durationMillis = 300)
        }
        compose.waitForIdle()
    }

    @Test
    fun swipingSelectsTheTabUnderTheFinger() {
        setUp()
        swipe("Home", "Settings")
        assertEquals(3, selected)
        swipe("Settings", "Library")
        assertEquals(2, selected)
    }

    @Test
    fun swipingBackToTheFirstTabWorks() {
        // Regression: the gesture kept the selection from first composition, so this did nothing.
        setUp()
        swipe("Home", "Settings")
        assertEquals(3, selected)
        swipe("Settings", "Home")
        assertEquals(0, selected)
    }

    @Test
    fun tapsStillWork() {
        setUp()
        compose.onNodeWithContentDescription("Library").performClick()
        compose.waitForIdle()
        assertEquals(2, selected)
    }

    /** It showed a second search button there. */
    @Test fun compactBarOnSearchLeadsBackToTheLastTab() {
        setUp()
        selected = 1
        compact = true
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Search").assertExists() // fails if there are two
        compose.onNodeWithContentDescription("Show tabs").assertDoesNotExist()
        System.getenv("MB_SHOTS")?.let { dir ->
            java.io.File(dir, "nav-search.png").outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        compose.onNodeWithContentDescription("Library").performClick()
        compose.waitForIdle()
        assertEquals(2, selected)
    }

    @Test fun compactBarShowsOneTabButtonThatExpandsIt() {
        setUp()
        compose.waitForIdle()
        compact = true
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Show tabs").assertExists()
        compose.onNodeWithContentDescription("Search").assertExists()
        compose.onNodeWithContentDescription("Show tabs").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(false, compact)
        compose.onNodeWithContentDescription("Show tabs").assertDoesNotExist()
        compose.onNodeWithContentDescription("Library").assertExists()
    }
}
