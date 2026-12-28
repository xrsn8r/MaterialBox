package app.materialbox.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w400dp-h800dp-mdpi")
class PageSlidesTest {
    private val light = PageLight()
    @get:Rule val compose = createComposeRule()

    private lateinit var nav: NavHostController
    private lateinit var slides: PageSlides
    private val back = DirectNavigationEventInput()

    private fun open() {
        compose.setContent {
            val dispatcher = LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            androidx.compose.runtime.LaunchedEffect(Unit) { dispatcher.addInput(back) }
            nav = rememberNavController()
            slides = rememberPageSlides { if (it.destination.route == "home") 0 else -1 }
            MaterialTheme {
                NavHost(nav, "home", enterTransition = slides.enter, exitTransition = slides.exit, popEnterTransition = slides.popEnter, popExitTransition = slides.popExit,
                    predictivePopEnterTransition = slides.swipeEnter, predictivePopExitTransition = slides.swipeExit) {
                    composable("home") { Page(slides, light, tab = "home") { Box(Modifier.fillMaxSize().testTag("home")) } }
                    composable("details") { Page(slides, light) { Box(Modifier.fillMaxSize().testTag("details")) } }
                }
            }
        }
        compose.waitForIdle()
        assertEquals(1f, slides.navBarFraction(true), 0f)
        compose.runOnIdle { nav.navigate("details") }
        compose.waitForIdle()
        assertEquals(0f, slides.navBarFraction(false), 0f)
    }

    private fun left(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().left.value

    private fun swipe(edge: Int, progress: Float) {
        compose.runOnUiThread { back.backStarted(NavigationEvent(edge, 0f)) }
        compose.waitForIdle()
        val sign = if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1
        for (step in 1..5) {
            val p = progress * step / 5
            compose.runOnUiThread { back.backProgressed(NavigationEvent(edge, p)) }
            compose.waitForIdle()
            assertEquals("at $p", sign * 400f * p, left("details"), 4f)
        }
    }

    @Test fun pageFollowsASwipeFromTheRightEdgeToTheLeft() {
        open()
        swipe(NavigationEvent.EDGE_RIGHT, 0.5f)
        // Half way: the page is half off the left side, full size; Home is moving in from the right.
        assertEquals(-200f, left("details"), 12f)
        assertEquals(50f, left("home"), 6f)
        assertEquals(400f, compose.onNodeWithTag("details").getUnclippedBoundsInRoot().let { it.right - it.left }.value, 1f)
        assertEquals(0.5f, slides.navBarFraction(false), 0.05f)
        compose.runOnUiThread { back.backCompleted() }
        compose.waitForIdle()
        assertEquals(0f, left("home"), 0f)
        assertEquals("home", nav.currentDestination?.route)
        assertEquals(1f, slides.navBarFraction(true), 0f)
    }

    @Test fun pageFollowsASwipeFromTheLeftEdgeToTheRightAndSpringsBackWhenCancelled() {
        open()
        swipe(NavigationEvent.EDGE_LEFT, 0.25f)
        assertEquals(100f, left("details"), 12f)
        assertTrue(left("home") < 0f)
        compose.runOnUiThread { back.backCancelled() }
        compose.waitForIdle()
        assertEquals(0f, left("details"), 0f)
        assertEquals("details", nav.currentDestination?.route)
        assertEquals(0f, slides.navBarFraction(false), 0f)
    }

    @Test fun backButtonBringsTheNavBarInSmoothly() {
        open()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        val seen = mutableListOf<Float>()
        repeat(40) {
            seen += compose.runOnUiThread<Float> { slides.navBarFraction(nav.currentDestination?.route == "home") }
            compose.mainClock.advanceTimeByFrame()
        }
        assertEquals(seen.sorted(), seen)
        assertEquals(0f, seen.first(), 0f)
        assertEquals(1f, seen.last(), 0f)
    }

    @Test fun blurKeepsAFlatColourAndSoftensAnEdge() {
        val flat = IntArray(20 * 10) { 0xFF336699.toInt() }
        assertTrue(SoftArt.blur(flat, 20, 10, 3).all { it == 0xFF336699.toInt() })
        val edge = IntArray(20 * 10) { if (it % 20 < 10) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val row = SoftArt.blur(edge, 20, 10, 3).take(20).map { it and 0xFF }
        assertEquals(row.sorted(), row)
        assertTrue(row[9] in 60..200)
    }
}
