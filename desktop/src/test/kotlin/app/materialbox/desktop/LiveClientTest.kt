package app.materialbox.desktop

import app.materialbox.data.live.LiveClient
import app.materialbox.data.live.LiveStatus
import app.materialbox.data.live.NowPlaying
import app.materialbox.data.live.RemoteCommand
import app.materialbox.data.live.RoomMessage
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Phone and TV live clients against a real server. Runs only when MB_LIVE_SERVER (e.g.
 * http://localhost:18090) and MB_LIVE_PASSWORD point at one.
 */
class LiveClientTest {
    private val server = System.getenv("MB_LIVE_SERVER")
    private val password = System.getenv("MB_LIVE_PASSWORD")
    private val http = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    private fun login(name: String): String {
        val body = """{"password":"$password","deviceName":"$name"}""".toRequestBody("application/json".toMediaType())
        val res = http.newCall(Request.Builder().url("$server/api/login").post(body).build()).execute()
        return Regex("\"token\":\"([^\"]+)\"").find(res.body.string())!!.groupValues[1]
    }

    @Test fun remotePlayOnAndWatchTogether() {
        if (server == null || password == null) return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val phoneToken = login("Pixel test")
        val tvToken = login("onn test")
        val phone = LiveClient(http, json, scope, "phone") { server to phoneToken }
        val tv = LiveClient(http, json, scope, "tv") { server to tvToken }
        val frieren = MediaItem("kitsu:46474", "anime", MediaKind.ANIME, "Frieren")
        runBlocking {
            withTimeout(20_000) {
                phone.retain("test"); tv.retain("test")
                phone.status.first { it == LiveStatus.ONLINE }
                tv.status.first { it == LiveStatus.ONLINE }

                // The phone sees the TV, and what it's playing.
                val tvDevice = phone.devices.first { list -> list.any { it.isTv && !it.self } }.first { it.isTv }
                assertEquals("onn test", tvDevice.name)
                tv.publish(NowPlaying(frieren, "kitsu:46474:5", "Episode 5", 60_000, 1_440_000, true, System.currentTimeMillis(), "Skip opening", true))
                val seen = phone.devices.first { list -> list.any { it.isTv && it.now != null } }.first { it.isTv }.now!!
                assertEquals("Episode 5", seen.episodeLabel)
                assertEquals("Skip opening", seen.skipLabel)

                // Remote control and Play on TV reach the TV.
                phone.send(tvDevice.id, RemoteCommand("seekBy", deltaMs = 10_000))
                assertEquals(10_000L, tv.commands.first().command.deltaMs)
                phone.send(tvDevice.id, RemoteCommand("open", positionMs = 5_000, item = frieren, videoId = "kitsu:46474:6"))
                val open = tv.commands.first { it.command.cmd == "open" }.command
                assertEquals("Frieren", open.item!!.title)

                // Watch Together: the TV starts a room, the phone joins with the code, a pause travels.
                tv.createRoom()
                val code = tv.room.first { it != null }!!.code
                phone.joinRoom(code.lowercase())
                phone.room.first { it?.members?.size == 2 }
                tv.room.first { it?.members?.size == 2 }
                tv.sendRoom(RoomMessage("pause", positionMs = 61_000, playing = false, sentAt = 1, videoId = "kitsu:46474:5"))
                val msg = phone.roomMessages.first()
                assertEquals("onn test", msg.name)
                assertEquals(61_000L, msg.message.positionMs)

                // Releasing the TV's connection takes it offline for the phone.
                tv.release("test")
                phone.devices.first { list -> list.none { it.isTv } }
            }
        }
        phone.release("test")
        scope.cancel()
    }
}
