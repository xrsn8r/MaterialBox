package app.materialbox.data.sync

import androidx.test.core.app.ApplicationProvider
import app.materialbox.MaterialBoxApp
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Against a real server: set MB_E2E_SERVER (e.g. http://127.0.0.1:18081) and MB_E2E_PASSWORD. Skipped otherwise. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SyncE2ETest {
    @Test fun phoneAndServerStayInStep() = runBlocking {
        val server = System.getenv("MB_E2E_SERVER")
        assumeTrue(server != null)
        val password = System.getenv("MB_E2E_PASSWORD")!!
        val c = (ApplicationProvider.getApplicationContext<MaterialBoxApp>()).container
        val show = MediaItem(id = "tvdb:1", type = "series", kind = MediaKind.ANIME, title = "Test Show")
        c.library.record(WatchEntry(show, "tvdb:1:1:3", "S1 · E3", 60_000, 1_400_000, System.currentTimeMillis()))
        c.library.setWatched(show.id, "tvdb:1:1:2", true)
        c.settings.setThemeMode(app.materialbox.data.ThemeMode.DARK)

        val profiles = c.sync.signIn(server, password)
        assertEquals(1, profiles.size)
        c.sync.syncNow()

        // Another device (plain HTTP here) sees the phone's library…
        val http = OkHttpClient()
        val jsonType = "application/json".toMediaType()
        fun post(path: String, token: String?, body: String) = http.newCall(
            Request.Builder().url(server + path).post(body.toRequestBody(jsonType))
                .apply { token?.let { header("Authorization", "Bearer $it") } }.build()
        ).execute().use { it.body.string() }
        val login = post("/api/login", null, """{"password":"$password","deviceName":"TV"}""")
        val token = Regex("\"token\":\"([^\"]+)").find(login)!!.groupValues[1]
        val profile = profiles.single().id
        val pulled = post("/api/sync", token, """{"profile":"$profile","since":0,"changes":[]}""")
        assertTrue(pulled, pulled.contains("tvdb:1|tvdb:1:1:2") && pulled.contains("\"progress\"") && pulled.contains("theme_mode"))

        // …and the phone picks up what the other device changed.
        val now = System.currentTimeMillis() + 1_000
        post("/api/sync", token, """{"profile":"$profile","since":0,"changes":[
            {"kind":"watched","key":"tvdb:1|tvdb:1:1:3","value":true,"updatedAt":$now},
            {"kind":"watched","key":"tvdb:1|tvdb:1:1:2","updatedAt":$now,"deleted":true},
            {"kind":"setting","key":"theme_mode","value":"LIGHT","updatedAt":$now}]}""")
        c.sync.syncNow()
        assertEquals(setOf("tvdb:1|tvdb:1:1:3"), c.library.watched.first())
        assertEquals(app.materialbox.data.ThemeMode.LIGHT, c.settings.themeMode.first())
        assertEquals(1, c.library.history.first().size)

        // Nothing left to send: a second sync pushes nothing new.
        val before = post("/api/sync", token, """{"profile":"$profile","since":0,"changes":[]}""")
        c.sync.syncNow()
        val after = post("/api/sync", token, """{"profile":"$profile","since":0,"changes":[]}""")
        assertEquals(Regex("\"seq\":(\\d+)").find(before)!!.value, Regex("\"seq\":(\\d+)").find(after)!!.value)
    }

    /** A TV shows a code; the signed-in phone approves it; the TV ends up signed in. */
    @Test fun codeSignInIsApprovedByASignedInDevice() = runBlocking {
        val server = System.getenv("MB_E2E_SERVER")
        assumeTrue(server != null)
        val password = System.getenv("MB_E2E_PASSWORD")!!
        val c = (ApplicationProvider.getApplicationContext<MaterialBoxApp>()).container
        c.sync.signIn(server, password)

        val code = c.sync.startCodeSignIn(server)
        assertTrue(code.code, Regex("[A-Z2-9]{4}-[A-Z2-9]{4}").matches(code.code))
        assertEquals(null, c.sync.pollCodeSignIn(code))
        assertTrue(c.sync.lookupDeviceCode(code.code.lowercase()).isNotBlank())
        c.sync.approveDeviceCode(code.code)
        assertTrue(c.sync.pollCodeSignIn(code)!!.isNotEmpty())
        assertTrue(c.sync.state.value.signedIn)
        // Used once: asking again says it's gone.
        val again = runCatching { c.sync.pollCodeSignIn(code) }
        assertEquals(SyncManager.CODE_EXPIRED, again.exceptionOrNull()?.message)
    }
}
