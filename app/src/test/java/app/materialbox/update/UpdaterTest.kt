package app.materialbox.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdaterTest {

    @Test
    fun versionCodeMatchesBuildScriptFormula() {
        assertEquals(100, Updater.versionCode("v0.1.0"))
        assertEquals(10203, Updater.versionCode("v1.2.3"))
        assertEquals(200, Updater.versionCode("v0.2.0-beta1"))
        assertEquals(10000, Updater.versionCode("1"))
        assertNull(Updater.versionCode("nightly"))
    }

    @Test
    fun checksumLookupReadsSha256sumOutput() {
        val sums = """
            3f2a9c0d  MaterialBox-0.2.0.apk
            aa11bb22 *Other.apk
        """.trimIndent()
        assertEquals("3f2a9c0d", Updater.expectedChecksum(sums, "MaterialBox-0.2.0.apk"))
        assertEquals("aa11bb22", Updater.expectedChecksum(sums, "Other.apk"))
        assertNull(Updater.expectedChecksum(sums, "Missing.apk"))
    }
}
