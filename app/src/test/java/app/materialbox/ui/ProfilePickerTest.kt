package app.materialbox.ui

import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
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

    /** A face from a show brings its own colour, so there are none to choose. The original pictures stay. */
    @Test fun aProfileGetsAFaceFromAShow() {
        val saved = mutableListOf<String?>()
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK, glass = true) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                        app.materialbox.ui.screens.ProfileEditor(SyncProfile("a", "Alex", 0xFF6B45E0, avatar = "fox"), busy = false, error = null) { _, _, a -> saved += a }
                    }
                }
            }
        }
        for (p in app.materialbox.common.ProfilePortraits.all) compose.onNodeWithContentDescription("${p.name}, ${p.from}").assertExists()
        for (c in app.materialbox.common.ProfileCharacters.all) compose.onNodeWithContentDescription(c.name).assertExists()
        compose.onNodeWithContentDescription("Colour 4").assertExists()
        compose.onNodeWithContentDescription("Rem, Re:Zero").performClick()
        compose.onNodeWithContentDescription("Colour 4").assertDoesNotExist()
        faces(); shot("profile-editor-glass")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithContentDescription("Fox").performClick()
        compose.onNodeWithContentDescription("Colour 4").assertExists()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf("rem", "fox"), saved)
    }

    /** Waits for pictures from MB_FACES, for looking at the design. */
    private fun faces() { repeat(25) { Thread.sleep(20); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); compose.waitForIdle() } }

    @org.junit.Before fun pictures() {
        val dir = System.getenv("MB_FACES")
        coil3.SingletonImageLoader.setUnsafe(coil3.ImageLoader.Builder(androidx.test.core.app.ApplicationProvider.getApplicationContext()).components {
            add(coil3.intercept.Interceptor { chain ->
                val url = chain.request.data.toString(); val id = app.materialbox.common.ProfilePortraits.all.firstOrNull { it.url == url }?.id
                val file = File(dir ?: "none", "$id.jpg")
                if (file.exists()) chain.withRequest(chain.request.newBuilder().data(file).build()).proceed() else coil3.request.ErrorResult(null, chain.request, java.io.IOException("offline"))
            })
        }.build())
    }

    @org.junit.After fun usualPictures() = coil3.SingletonImageLoader.reset()

    private val everyone = listOf(
        SyncProfile("a", "Alex", 0xFF0B8A6B, avatar = "frieren"), SyncProfile("b", "Robin", 0xFFC2410C, locked = true, avatar = "walter"),
        SyncProfile("c", "Sam", 0xFF2563EB, avatar = "ai"), SyncProfile("d", "Kids", 0xFFC2410C, avatar = "fox"),
        SyncProfile("e", "Grandma", 0xFFBE185D), SyncProfile("f", "Guest", 0xFF7C6F00, avatar = "steve"),
    )

    private fun pairs(n: Int, name: String) {
        var people by mutableStateOf(everyone.take(n)); val picked = mutableListOf<String>()
        compose.setContent { MaterialBoxTheme(ThemeMode.DARK, glass = true) { CompositionLocalProvider(LocalContentColor provides Color.White) { GlassProfiles(people, null) { picked += it.id } } } }
        faces(); shot(name)
        compose.onNodeWithContentDescription("Robin, locked").performClick()
        compose.onNodeWithContentDescription("Alex").performClick()
        // The last of many is reached by scrolling.
        val last = everyone[n - 1]; compose.onNodeWithContentDescription(last.name + if (last.locked) ", locked" else "").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("b", "a", last.id), picked)
    }
    @Test fun glassPairs() = pairs(4, "glass-pairs")
    @Test fun glassForTwo() = pairs(2, "glass-pairs-2")
    @Test fun glassForMany() = pairs(6, "glass-pairs-6")
    @Test @Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi") fun glassOnASmallPhone() = pairs(5, "glass-pairs-small")
    @Test @Config(sdk = [36], qualifiers = "w914dp-h411dp-land-xhdpi") fun glassOnItsSide() = pairs(4, "glass-pairs-land")

    private fun glassPin(name: String) {
        val tried = mutableListOf<String>()
        compose.setContent { MaterialBoxTheme(ThemeMode.DARK, glass = true) { CompositionLocalProvider(LocalContentColor provides Color.White) {
            PinEntry(everyone[1], isCurrent = false, check = { tried += it; PinResult.WRONG }, onUnlocked = {}, onCancel = {})
        } } }
        for (d in "12") compose.onNodeWithText(d.toString()).performClick()
        faces(); compose.onNodeWithContentDescription("2 of 4 digits entered").assertExists(); shot(name)
        for (k in listOf("1", "0", "Choose another profile", "Robin")) compose.onNodeWithText(k).assertIsDisplayed()
        for (d in "34") compose.onNodeWithText(d.toString()).performClick()
        compose.waitForIdle(); assertEquals(listOf("1234"), tried); compose.onNodeWithText("Wrong PIN").assertExists()
    }
    @Test fun glassPinPage() = glassPin("glass-pin")
    @Test @Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi") fun glassPinOnASmallPhone() = glassPin("glass-pin-small")
    @Test @Config(sdk = [36], qualifiers = "w914dp-h411dp-land-xhdpi") fun glassPinOnItsSide() = glassPin("glass-pin-land")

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
