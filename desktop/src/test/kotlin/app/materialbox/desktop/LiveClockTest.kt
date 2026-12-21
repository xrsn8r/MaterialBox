package app.materialbox.desktop

import app.materialbox.data.live.LiveClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The remote's clock must not depend on the TV's clock being right. */
class LiveClockTest {
    private fun presence(atMs: Long, playing: Boolean, pos: Long) = """
        {"t":"presence","devices":[{"id":"tv1","name":"TV","kind":"tv","now":{
          "item":{"id":"kitsu:1","type":"series","kind":"ANIME","title":"Show"},"videoId":"kitsu:1:1","episodeLabel":"E1",
          "positionMs":$pos,"durationMs":1000000,"playing":$playing,"atMs":$atMs}}]}
    """.trimIndent()

    @Test fun aTvWhoseClockIsOffDoesNotPushTheRemoteAhead() {
        val live = LiveClient(OkHttpClient(), Json { ignoreUnknownKeys = true }, CoroutineScope(Dispatchers.Unconfined), "phone") { null }
        // The TV's clock is 5 seconds behind this phone's.
        val tvAt = System.currentTimeMillis() - 5_000
        live.handle(presence(tvAt, playing = true, pos = 60_000))
        val now = live.devices.value.single().now!!
        val shown = now.positionAt(System.currentTimeMillis())
        assertTrue(abs(shown - 60_000) < 500, "shown $shown")

        // The same update repeated later keeps its first arrival time, so the clock keeps moving.
        Thread.sleep(300)
        live.handle(presence(tvAt, playing = true, pos = 60_000))
        assertEquals(now.atMs, live.devices.value.single().now!!.atMs)

        // Paused: shows exactly where the TV is.
        live.handle(presence(tvAt + 2_000, playing = false, pos = 62_000))
        assertEquals(62_000, live.devices.value.single().now!!.positionAt(System.currentTimeMillis() + 10_000))
    }
}
