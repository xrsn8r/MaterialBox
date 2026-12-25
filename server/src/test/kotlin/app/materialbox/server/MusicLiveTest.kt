package app.materialbox.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicLiveTest {
    private val password = "correct horse battery"
    private val file = File(Files.createTempDirectory("mbmusic").toFile(), "t.db")
    private var clock = 1_000L

    private suspend fun DefaultClientWebSocketSession.next(type: String, match: (JsonObject) -> Boolean = { true }): JsonObject = withTimeout(5_000) {
        while (true) {
            val o = Json.parseToJsonElement((incoming.receive() as? Frame.Text ?: continue).readText()).jsonObject
            if (o.text("t") == type && match(o)) return@withTimeout o
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }
    private suspend fun DefaultClientWebSocketSession.say(text: String) = send(Frame.Text(text))
    private suspend fun DefaultClientWebSocketSession.ended() = withTimeout(5_000) { while (incoming.receiveCatching().isSuccess) Unit }
    private fun JsonObject.text(key: String) = this[key]?.takeIf { it != JsonNull }?.jsonPrimitive?.contentOrNull
    private fun JsonObject.names() = this["devices"]!!.jsonArray.map { it.jsonObject.text("name")!! }.toSet()

    private fun server(test: suspend (HttpClient, suspend (String) -> LoginResponse) -> Unit) {
        val store = Store(file)
        try {
            testApplication {
                application { module(store, password, music = MusicLive(store) { clock }) }
                val client = createClient { install(ContentNegotiation) { json() }; install(WebSockets) }
                test(client) { name -> client.post("/api/login") { contentType(ContentType.Application.Json); setBody(LoginRequest(password, name)) }.body() }
            }
        } finally { store.close() }
    }
    private suspend fun HttpClient.connect(who: LoginResponse, profile: String = who.profiles.first().id) = webSocketSession("/api/music/live?profile=$profile") { bearerAuth(who.token) }

    @Test fun oneQueueForAllDevices() = server { client, login ->
        val phone = login("Pixel"); val pc = login("PC"); val tablet = login("Tablet")
        val p = client.connect(phone); p.say("""{"t":"hello","kind":"phone"}""")
        assertNull(p.next("shared").text("state"))
        // Without a queue there's nothing for a state to be about.
        p.say("""{"t":"claim","state":"s0"}"""); assertNull(p.next("shared").text("state"))
        p.say("""{"t":"claim","state":"s1","queue":"q1"}""")

        val c = client.connect(pc); c.say("""{"t":"hello","kind":"desktop"}""")
        val all = c.next("shared")
        assertEquals(listOf(phone.deviceId, "s1", "q1"), listOf(all.text("host"), all.text("state"), all.text("queue")))
        assertEquals(setOf("Pixel", "PC"), p.next("devices") { o -> o["devices"]!!.jsonArray.any { it.jsonObject.text("kind") == "desktop" } }.names())

        // News from the host. The queue is only sent again when it changed.
        p.say("""{"t":"state","state":"s2"}""")
        c.next("shared").let { assertEquals("s2", it.text("state")); assertTrue("queue" !in it) }
        p.say("""{"t":"state","state":"s3","queue":"q2"}"""); assertEquals("q2", c.next("shared").text("queue"))

        // Others ask the host, and can't change anything behind its back.
        c.say("""{"t":"send","to":"${phone.deviceId}","body":"next please"}""")
        p.next("msg").let { assertEquals("next please", it.text("body")); assertEquals(pc.deviceId, it.text("from")) }
        c.say("""{"t":"send","to":"nobody","body":"x"}"""); assertEquals("nobody", c.next("gone").text("to"))
        for (t in listOf("state", "put")) { c.say("""{"t":"$t","state":"mine","queue":"mine"}"""); c.next("shared").let { assertEquals("s3", it.text("state")); assertEquals("q2", it.text("queue")) } }

        // Until one of them takes over. What the last host still had to say comes too late.
        c.say("""{"t":"claim","state":"s4"}""")
        p.next("shared").let { assertEquals(pc.deviceId, it.text("host")); assertEquals("s4", it.text("state")) }
        p.say("""{"t":"state","state":"late"}"""); assertEquals("s4", p.next("shared").text("state"))

        // Its host is gone, so anyone can go on with it from about where it was.
        clock += 5_000; c.close()
        p.next("devices") { it.names() == setOf("Pixel") }
        clock += 60_000
        val t = client.connect(tablet)
        t.next("shared").let { assertEquals("s4", it.text("state")); assertEquals("q2", it.text("queue")); assertEquals(5_000, it["age"]!!.jsonPrimitive.long) }
        t.say("""{"t":"put","state":"s5","queue":"q3"}""")
        p.next("shared").let { assertNull(it.text("host")); assertEquals("q3", it.text("queue")); assertEquals(0, it["age"]!!.jsonPrimitive.long) }
    }

    @Test fun itIsStillThereAfterARestart() {
        server { client, login ->
            val p = client.connect(login("Pixel")); p.say("""{"t":"claim","state":"s1","queue":"q1"}"""); p.say("""{"t":"beat","next":240}"""); p.next("beat")
        }
        clock += 1_000_000
        server { client, login ->
            val all = client.connect(login("PC")).next("shared")
            assertEquals("s1", all.text("state")); assertEquals("q1", all.text("queue")); assertEquals(0, all["age"]!!.jsonPrimitive.long)
        }
    }

    @Test fun profilesAndSignedOutDevicesAreKeptApart() = server { client, login ->
        val phone = login("Pixel"); val pc = login("PC"); val me = phone.profiles.first().id
        val other = client.post("/api/profiles") { bearerAuth(phone.token); contentType(ContentType.Application.Json); setBody(ProfileRequest("Guest")) }.body<Profile>().id
        val p = client.connect(phone); p.say("""{"t":"claim","state":"s1","queue":"q1"}""")
        val c = client.connect(pc, other)
        assertEquals(setOf("PC"), c.next("devices").names()); assertNull(c.next("shared").text("state"))
        c.close()
        client.connect(pc, "nobody").ended()

        // Back before the server noticed that the old connection was lost: only the new one counts.
        val again = client.connect(phone); assertEquals("s1", again.next("shared").text("state")); p.ended()
        again.say("""{"t":"state","state":"s2"}""")
        val c2 = client.connect(pc)
        assertEquals(setOf("Pixel", "PC"), c2.next("devices").names()); c2.next("shared") { it.text("state") == "s2" }

        client.delete("/api/music/$me") { bearerAuth(phone.token) }
        assertNull(c2.next("shared").text("state")); assertNull(again.next("shared") { it.text("state") == null }.text("state"))
        client.delete("/api/devices/${pc.deviceId}") { bearerAuth(phone.token) }
        c2.ended(); again.next("devices") { it.names() == setOf("Pixel") }
    }

    @Test fun longQueuesFitAndSilentDevicesAreLetGo() = server { client, login ->
        val phone = login("Pixel"); val pc = login("PC")
        val p = client.connect(phone); val c = client.connect(pc); c.next("shared")
        val long = "x".repeat(1_400_000)
        p.say("""{"t":"claim","state":"s1","queue":"$long"}"""); assertEquals(long, c.next("shared").text("queue"))
        p.say("""{"t":"state","state":"s2","queue":"${"y".repeat(1_500_100)}"}"""); assertEquals("s1", p.next("shared") { it.text("state") != null }.text("state"))
        // Beats keep a connection open and are answered.
        p.say("""{"t":"beat","next":1}"""); p.next("beat")
    }
}
