package app.materialbox.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.materialbox.MaterialBoxApp
import app.materialbox.data.ThemeMode
import app.materialbox.tv.TvPasskeyDialog
import app.materialbox.ui.screens.OfferCodeDialog
import app.materialbox.ui.screens.SignInForm
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetSocketAddress

/** Asking to switch to a passkey, and signing in without the password. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-notnight-xxhdpi")
class PasskeyUiTest {
    @get:Rule val compose = createComposeRule()
    private val opened = mutableListOf<String>()

    private fun show(theme: ThemeMode = ThemeMode.DARK, content: @androidx.compose.runtime.Composable () -> Unit) {
        val container = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container
        val browser = object : UriHandler { override fun openUri(uri: String) { opened += uri } }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container, LocalUriHandler provides browser) {
                MaterialBoxTheme(theme) { Surface(Modifier.fillMaxSize()) { content() } }
            }
        }
    }

    private fun shot(name: String, node: SemanticsNodeInteraction) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = node.captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun rootWith(text: String) = compose.onNode(isRoot() and hasAnyDescendant(hasText(text)))

    @Test fun theSheetAsks() {
        var later = 0; var setUp = 0
        show { Box(Modifier.padding(top = 24.dp)) { PasskeyPitch({ later++ }, { setUp++ }) } }
        shot("passkey-sheet", compose.onRoot())
        compose.onNodeWithText("Later").performClick()
        compose.onNodeWithText("Set it up").performClick()
        assertEquals(1 to 1, later to setUp)
    }

    /** Signed in a while ago: the server wants the password before the phone's passkey is added. */
    @Test fun addsAPasskeyAfterConfirming() {
        val done = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/api/") { ex ->
                val body = ex.requestBody.readBytes().decodeToString()
                val (status, text) = when (ex.requestURI.path) {
                    "/api/login" -> 200 to """{"token":"t","deviceId":"d","profiles":[{"id":"a","name":"Alex","color":1}]}"""
                    "/api/auth" -> 200 to """{"passkeys":false,"password":true}"""
                    "/api/passkeys/add/start" -> if ("confirmed" in done) 200 to """{"id":"x","publicKey":{"challenge":"c"}}""" else 428 to """{"error":"Confirm it's you first"}"""
                    "/api/confirm" -> if ("right password" in body) { done += "confirmed"; 204 to "" } else 403 to """{"error":"That password isn't right"}"""
                    "/api/passkeys/add/finish" -> { done += body; 204 to "" }
                    else -> 200 to """{"seq":0,"changes":[],"more":false}"""
                }
                ex.sendResponseHeaders(status, if (status == 204) -1 else text.toByteArray().size.toLong())
                ex.responseBody.use { if (status != 204) it.write(text.toByteArray()) }
            }
            start()
        }
        val sync = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container.sync
        try {
            runBlocking { sync.signIn("http://127.0.0.1:${server.address.port}", "x") }
            val device = object : PasskeyDevice {
                override suspend fun create(options: String) = """{"made":$options}"""
                override suspend fun get(options: String) = error("not asked")
            }
            lateinit var setup: PasskeySetup
            var password by mutableStateOf("")
            // The dialog's contents without the dialog: a text field in one never settles in this test environment.
            show {
                CompositionLocalProvider(LocalPasskeyDevice provides device) {
                    setup = rememberPasskeySetup()
                    setup.confirming?.let { ConfirmFields(setup, it, password) { p -> password = p } } ?: PasskeySetupDialogs(setup)
                }
            }
            fun wait(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
            compose.runOnIdle { setup.start() }
            wait("Enter the account password")
            compose.onNodeWithText("Account password").performTextInput("wrong")
            compose.runOnIdle { setup.confirm(password) }
            wait("That password isn't right")
            compose.onNodeWithText("Account password").performTextReplacement("right password")
            compose.runOnIdle { setup.confirm(password) }
            wait("Passkey added")
            assertTrue(done.last(), """"credential":{"made":{"challenge":"c"}}""" in done.last())
            assertEquals(true, sync.hasPasskey.value)
            compose.onNodeWithText("Get codes").performClick()
            assertTrue(opened.single().endsWith("/#security"))
        } finally { runBlocking { sync.signOut() }; server.stop(0) }
    }

    /** The phone's code for a computer: shown, replaced when it expires, and gone once it was typed. */
    @Test fun showsACodeForAComputer() {
        var offers = 0; var typed = false
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/api/") { ex ->
                val (status, text) = when (ex.requestURI.path) {
                    "/api/login" -> 200 to """{"token":"t","deviceId":"d","profiles":[{"id":"a","name":"Alex","color":1}]}"""
                    "/api/pair/offer" -> { offers++; 200 to """{"code":"${if (offers == 1) "ABCD-EFGH" else "JKMN-PQRS"}","secret":"s$offers","expiresInSeconds":300,"intervalSeconds":1}""" }
                    "/api/pair/offered" -> if (typed) 200 to """{"deviceName":"Desk PC"}""" else if (offers == 1) 410 to "{}" else 202 to "{}"
                    else -> 200 to """{"seq":0,"changes":[],"more":false}"""
                }
                ex.sendResponseHeaders(status, text.toByteArray().size.toLong()); ex.responseBody.use { it.write(text.toByteArray()) }
            }
            start()
        }
        val sync = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container.sync
        try {
            runBlocking { sync.signIn("http://127.0.0.1:${server.address.port}", "x") }
            var signedIn = 0
            show { OfferCodeDialog({}, { signedIn++ }, {}) }
            fun wait(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
            wait("JKMN-PQRS")
            shot("offer-code", rootWith("JKMN-PQRS"))
            typed = true
            wait("Desk PC now has")
            assertEquals(1, signedIn)
            compose.onNodeWithText("Done").assertIsDisplayed()
        } finally { runBlocking { sync.signOut() }; server.stop(0) }
    }

    @Test fun signsInWithACodeUnlessThePasswordIsChosen() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            fun answer(path: String, status: Int, text: String) = createContext(path) { ex ->
                ex.sendResponseHeaders(status, text.toByteArray().size.toLong()); ex.responseBody.use { it.write(text.toByteArray()) }
            }
            answer("/api/pair/start", 200, """{"code":"ABCD-EFGH","secret":"s","expiresInSeconds":600,"intervalSeconds":30}""")
            answer("/api/login", 403, """{"error":"The password is turned off."}""")
            start()
        }
        try {
            val url = "http://127.0.0.1:${server.address.port}"
            show { Box(Modifier.padding(24.dp)) { SignInForm {} } }
            compose.onNodeWithText("Server address").performTextReplacement("")
            compose.onNodeWithText("Use a code").assertIsNotEnabled()
            shot("signin", compose.onRoot())
            compose.onNodeWithText("Server address").performTextReplacement(url)
            compose.onNodeWithText("Use the password").performClick()
            compose.onNodeWithText("Password").performTextInput("whatever12345")
            compose.onNodeWithText("Sign in").performClick()
            // Turned off on the server: says so and goes back to the code.
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("The password is turned off.")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Use a code").performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("ABCD-EFGH")).fetchSemanticsNodes().isNotEmpty() }
            shot("signin-code", rootWith("ABCD-EFGH"))
            compose.onNodeWithText("Copy code and open the page").performClick()
            assertEquals(listOf("$url/#pair"), opened)
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Use a code").assertIsDisplayed()
        } finally { server.stop(0) }
    }

    @Test @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun theTvSaysWhereToGo() {
        var closed = false
        show { TvPasskeyDialog("https://sync.example.com") { closed = true } }
        compose.onNodeWithText("sync.example.com").assertIsDisplayed()
        
        compose.onNodeWithText("Got it").performClick()
        assertTrue(closed)
    }
}
