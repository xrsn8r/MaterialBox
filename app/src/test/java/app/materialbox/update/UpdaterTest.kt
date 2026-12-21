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

    private val assets = listOf(
        "MaterialBox-0.18.4.apk", "SHA256SUMS.txt",
        "MaterialBox-0.18.4.arm64-v8a.apk", "MaterialBox-0.18.4.armeabi-v7a.apk",
    )

    @Test
    fun phonesGetTheArm64Apk() {
        assertEquals("MaterialBox-0.18.4.arm64-v8a.apk", Updater.pickApk(assets, listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
    }

    @Test
    fun thirtyTwoBitTvBoxesGetTheArmv7Apk() {
        assertEquals("MaterialBox-0.18.4.armeabi-v7a.apk", Updater.pickApk(assets, listOf("armeabi-v7a", "armeabi")))
    }

    @Test
    fun otherDevicesAndOldReleasesFallBackToTheUniversalApk() {
        assertEquals("MaterialBox-0.18.4.apk", Updater.pickApk(assets, listOf("x86_64")))
        assertEquals("MaterialBox-0.18.3.apk", Updater.pickApk(listOf("MaterialBox-0.18.3.apk", "SHA256SUMS.txt"), listOf("arm64-v8a")))
    }

    @Test
    fun theUniversalApkSortsFirstForOlderUpdaters() {
        assertEquals("MaterialBox-0.18.4.apk", assets.filter { it.endsWith(".apk") }.sorted().first())
    }
}
