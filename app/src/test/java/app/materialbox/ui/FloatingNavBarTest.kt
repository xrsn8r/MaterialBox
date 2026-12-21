package app.materialbox.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import dev.chrisbanes.haze.rememberHazeState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FloatingNavBarTest {
    @get:Rule val compose = createComposeRule()

    private val items = listOf(
        NavBarItem("Home", Icons.Outlined.Home, Icons.Outlined.Home),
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
                    searchSelected = false,
                    onSearch = {},
                    hazeState = rememberHazeState(),
                    compact = compact,
                    onExpand = { compact = false },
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
        assertEquals(2, selected)
        swipe("Settings", "Library")
        assertEquals(1, selected)
    }

    @Test
    fun swipingBackToTheFirstTabWorks() {
        // Regression: the gesture kept the selection from first composition, so this did nothing.
        setUp()
        swipe("Home", "Settings")
        assertEquals(2, selected)
        swipe("Settings", "Home")
        assertEquals(0, selected)
    }

    @Test
    fun tapsStillWork() {
        setUp()
        compose.onNodeWithContentDescription("Library").performClick()
        compose.waitForIdle()
        assertEquals(1, selected)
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
