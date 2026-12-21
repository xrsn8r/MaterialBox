package app.materialbox.ui

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import app.materialbox.update.cleanNotes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-notnight-xxhdpi")
class WhatsNewTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun releaseNotesRenderHeadingsAndWrappedBullets() {
        val notes = cleanNotes(
            """
            ### Reliability pass

            - Errors explain themselves
              with Try again everywhere.
            - The screen only stays awake while playing.

            **Full Changelog**: https://github.com/x/y/compare/v1...v2
            """.trimIndent()
        )
        assertEquals(false, notes.contains("Full Changelog"))
        compose.setContent { ReleaseNotes(notes) }
        compose.onNodeWithText("Reliability pass").assertIsDisplayed()
        compose.onNodeWithText("Errors explain themselves with Try again everywhere.").assertIsDisplayed()
        compose.onNodeWithText("The screen only stays awake while playing.").assertIsDisplayed()
    }

    @Test
    fun updateBannerOffersUpdateAndNotes() {
        var updated = false; var dismissed = false; var notes = false
        val info = app.materialbox.update.UpdateInfo("0.22.0", 22000, "### Hi", "u", "a.apk", 36_000_000, null, "p")
        compose.setContent {
            MaterialBoxTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Color.DarkGray)) {
                    UpdateBannerCard(info, null, { dismissed = true }, { notes = true }, { updated = true })
                }
            }
        }
        compose.onNodeWithText("Update available").assertIsDisplayed()
        compose.onNodeWithText("MaterialBox 0.22.0 · 34 MB").assertIsDisplayed()
        shot("update-banner")
        compose.onNodeWithText("What's new").performClick()
        compose.onNodeWithText("Update").performClick()
        compose.onNodeWithContentDescription("Dismiss update").performClick()
        assertEquals(true, updated && dismissed && notes)
    }

    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
