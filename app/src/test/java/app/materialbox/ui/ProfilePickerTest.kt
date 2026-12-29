package app.materialbox.ui

import app.materialbox.common.pureBlack
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.materialbox.data.ThemeMode
import app.materialbox.data.sync.SyncManager.PinResult
import app.materialbox.data.sync.SyncProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-notnight-xxhdpi")
class ProfilePickerTest {
    @get:Rule val compose = createComposeRule()

    private val profiles = listOf(
        SyncProfile("a", "Alex", 0xFF0B8A6B, avatar = "bunny"),
        SyncProfile("b", "Kids", 0xFFC2410C, locked = true, avatar = "ninja"),
    )

    /** Saves a screenshot when MB_SHOTS names a folder (for checking the design by eye). */
    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Choosing a character and colour, then saving, passes on exactly what was picked. */
    @Test fun aProfileGetsACharacter() {
        val saved = mutableListOf<Triple<String, Long, String?>>()
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                        app.materialbox.ui.screens.ProfileEditor(SyncProfile("a", "Alex", 0xFF6B45E0), busy = false, error = null) { n, c, a -> saved += Triple(n, c, a) }
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("First letter").assertIsSelected()
        compose.onNodeWithContentDescription("Fox").performClick()
        compose.onNodeWithContentDescription("Fox").assertIsSelected()
        compose.onNodeWithContentDescription("Colour 4").performClick()
        compose.waitForIdle()
        shot("profile-editor")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithContentDescription("First letter").performClick()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf(Triple("Alex", 0xFF2563EB, "fox"), Triple("Alex", 0xFF2563EB, null)), saved)
    }

    @Test fun lockedProfilesShowALock() {
        var picked: SyncProfile? = null
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    ProfileBackground(profiles)
                    ProfileGrid(profiles, currentId = "a", switching = null) { picked = it }
                }
            }
        }
        compose.onNodeWithContentDescription("Kids, locked").performClick()
        assertEquals("b", picked?.id)
        shot("picker-dark")
    }

    @Test fun pinPadChecksFourDigitsAndShowsWrongPin() {
        val tried = mutableListOf<String>()
        var unlocked = false
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    ProfileBackground(listOf(profiles[1]))
                    PinEntry(profile = profiles[1], isCurrent = false, check = { pin ->
                        tried += pin
                        if (pin == "1234") PinResult.OK else PinResult.WRONG
                    }, onUnlocked = { unlocked = true }, onCancel = {})
                }
            }
        }
        for (d in "9999") compose.onNodeWithText(d.toString()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Wrong PIN").assertExists()
        compose.onNodeWithText("Kids").assertExists()
        shot("pin-wrong")
        for (d in "12") compose.onNodeWithText(d.toString()).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("2 of 4 digits entered").assertExists()
        shot("pin-typing")
        for (d in "34") compose.onNodeWithText(d.toString()).performClick()
        compose.waitForIdle()
        assertEquals(listOf("9999", "1234"), tried)
        assertTrue(unlocked)
    }

    @Test fun pinPageOnADarkScreen() {
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    ProfileBackground(listOf(profiles[0]))
                    PinEntry(profile = profiles[0], isCurrent = true, check = { PinResult.WRONG }, onUnlocked = {}, onCancel = {})
                }
            }
        }
        for (d in "123") compose.onNodeWithText(d.toString()).performClick()
        compose.waitForIdle()
        for (k in listOf("1", "0", "Choose another profile")) compose.onNodeWithText(k).assertIsDisplayed()
        shot("pin-dark")
    }

    /** The phone's page: no other page for the PIN, and swiping to someone without one leads straight in. */
    @Test fun onePersonAtATime() {
        var opened: String? = null
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    ProfilePager(profiles, "b", null, biometric = false, check = { _, pin -> if (pin == "1234") PinResult.OK else PinResult.WRONG }) { opened = it.name }
                }
            }
        }
        compose.waitForIdle(); shot("person-locked")
        for (d in "9999") compose.onNodeWithText(d.toString()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Wrong PIN").assertExists()
        for (d in "1234") compose.onNodeWithText(d.toString()).performClick()
        compose.waitForIdle()
        assertEquals("Kids", opened)
        compose.onNodeWithContentDescription("Alex").performClick()
        compose.waitForIdle(); shot("person-open")
        compose.onNodeWithText("Start watching").performClick()
        assertEquals("Alex", opened)
    }

    @Test fun eightProfilesAllFitAndCanBePicked() {
        val many = listOf("Alex", "Kids", "Sam", "Robin", "Charlie", "Guest", "Grandma", "Living room")
            .mapIndexed { i, n -> SyncProfile("$i", n, listOf(0xFF3B82F6, 0xFF0E9F6E, 0xFFC2410C, 0xFFA855F7)[i % 4], locked = i % 3 == 1) }
        var picked: String? = null
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    ProfileBackground(many)
                    ProfileGrid(many, currentId = "0", switching = null) { picked = it.name }
                }
            }
        }
        compose.waitForIdle()
        shot("picker-many")
        many.forEach { compose.onNodeWithContentDescription(it.name + if (it.locked) ", locked" else "").assertIsDisplayed() }
        compose.onNodeWithContentDescription("Living room, locked").performClick()
        assertEquals("Living room", picked)
    }
}
