package app.materialbox.ui

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkColorsTest {
    @Test
    fun picksTheDominantColourfulHue() {
        // Mostly saturated red with some grey: the seed should be reddish.
        val pixels = IntArray(900) { if (it < 600) 0xFFD32F2F.toInt() else 0xFF808080.toInt() }
        val seed = ArtworkColors.seedFromPixels(pixels)
        assertNotNull(seed)
        val r = (seed!! shr 16) and 0xFF
        val b = seed and 0xFF
        assertTrue("expected a red seed, got ${Integer.toHexString(seed)}", r > b)
    }

    @Test
    fun greyOrTransparentImagesHaveNoSeed() {
        assertNull(ArtworkColors.seedFromPixels(IntArray(400) { 0xFF7F7F7F.toInt() }))
        assertNull(ArtworkColors.seedFromPixels(IntArray(400) { 0x00FF0000 }))
    }

    @Test
    fun schemeBuildsForDarkAndLight() {
        val dark = ArtworkColors.scheme(0xFFD32F2F.toInt(), dark = true)
        val light = ArtworkColors.scheme(0xFFD32F2F.toInt(), dark = false)
        assertTrue(dark.background != light.background)
    }
}
