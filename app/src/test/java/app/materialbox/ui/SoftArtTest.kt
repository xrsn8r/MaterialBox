package app.materialbox.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftArtTest {
    @Test fun blurKeepsAFlatColourAndSoftensAnEdge() {
        val flat = IntArray(20 * 10) { 0xFF336699.toInt() }
        assertTrue(SoftArt.blur(flat, 20, 10, 3).all { it == 0xFF336699.toInt() })
        val edge = IntArray(20 * 10) { if (it % 20 < 10) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val row = SoftArt.blur(edge, 20, 10, 3).take(20).map { it and 0xFF }
        assertEquals(row.sorted(), row)
        assertTrue(row[9] in 60..200)
    }
}
