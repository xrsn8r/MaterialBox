package app.materialbox.ui

import app.materialbox.common.pureBlack
import app.materialbox.common.standardDark
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.materialbox.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "notnight")
class ThemeModeTest {
    @get:Rule val compose = createComposeRule()

    private fun render(mode: ThemeMode): Pair<Boolean, Float> {
        var dark = false
        var bg = 0f
        compose.setContent {
            MaterialBoxTheme(mode) {
                dark = LocalDarkTheme.current
                bg = MaterialTheme.colorScheme.background.luminance()
            }
        }
        compose.waitForIdle()
        return dark to bg
    }

    @Test
    fun darkModeOverridesALightSystem() {
        val (dark, bg) = render(ThemeMode.DARK)
        assertTrue(dark)
        assertTrue("background should be dark, luminance $bg", bg < 0.2f)
    }

    @Test
    fun lightModeIsLight() {
        val (dark, bg) = render(ThemeMode.LIGHT)
        assertEquals(false, dark)
        assertTrue("background should be light, luminance $bg", bg > 0.5f)
    }

    @Test
    fun systemFollowsTheDevice() {
        // The test device is in light mode ("notnight").
        assertEquals(false, render(ThemeMode.SYSTEM).first)
    }

    private fun background(mode: ThemeMode, pureBlack: Boolean): androidx.compose.ui.graphics.Color {
        var bg = androidx.compose.ui.graphics.Color.Unspecified
        compose.setContent { MaterialBoxTheme(mode, pureBlack = pureBlack) { bg = MaterialTheme.colorScheme.background } }
        compose.waitForIdle()
        return bg
    }

    @Test
    fun pureBlackMakesDarkModeBlack() {
        assertEquals(androidx.compose.ui.graphics.Color.Black, background(ThemeMode.DARK, pureBlack = true))
    }

    @Test
    fun pureBlackLeavesLightModeAlone() {
        assertTrue(background(ThemeMode.LIGHT, pureBlack = true).luminance() > 0.5f)
    }

    @Test
    fun normalDarkIsNotPureBlack() {
        val bg = background(ThemeMode.DARK, pureBlack = false)
        assertTrue("normal dark should be dark grey, not black: $bg", bg != androidx.compose.ui.graphics.Color.Black && bg.luminance() in 0.002f..0.05f)
    }

    @Test
    fun standardDarkLiftsANearBlackSystemScheme() {
        val nearBlack = androidx.compose.material3.darkColorScheme(background = androidx.compose.ui.graphics.Color.Black, surface = androidx.compose.ui.graphics.Color.Black)
        val fixed = nearBlack.standardDark()
        assertTrue(fixed.background.luminance() > 0.002f)
        assertTrue(fixed.surfaceContainerHigh.luminance() > fixed.background.luminance())
    }
}
