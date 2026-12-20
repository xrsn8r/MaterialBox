package app.materialbox.player

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GlowBlenderTest {
    private fun solid(c: Int) = Bitmap.createBitmap(IntArray(4 * 3) { c }, 4, 3, Bitmap.Config.ARGB_8888)
    private fun red(b: Bitmap) = Color.red(b.getPixel(1, 1))

    @Test fun ignoresALoneBlackSnapshotButFollowsARealFade() {
        val blender = GlowBlender(weight = 0.5f)
        assertEquals(200, red(blender.add(solid(Color.rgb(200, 0, 0)))!!))
        // A single black frame (swap glitch) changes nothing.
        assertNull(blender.add(solid(Color.BLACK)))
        assertEquals(200, red(blender.add(solid(Color.rgb(200, 0, 0)))!!))
        // A fade to black that persists is followed, gradually.
        repeat(4) { assertNull(blender.add(solid(Color.BLACK))) }
        val first = red(blender.add(solid(Color.BLACK))!!)
        assertEquals(100, first)
    }

    @Test fun colourChangesBlendInsteadOfJumping() {
        val blender = GlowBlender(weight = 0.2f)
        blender.add(solid(Color.rgb(0, 0, 250)))
        val next = blender.add(solid(Color.rgb(250, 0, 0)))!!
        assertEquals(50, red(next))
        assertTrue(Color.blue(next.getPixel(0, 0)) == 200)
    }
}
