package app.materialbox.server

import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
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
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTest {
    private val password = "correct horse battery"

    private suspend fun DefaultWebSocketSession.next(type: String, match: (JsonObject) -> Boolean = { true }): JsonObject =
        withTimeout(5_000) {
            while (true) {
                val f = incoming.receive() as? Frame.Text ?: continue
                val o = Json.parseToJsonElement(f.readText()).jsonObject
                if (o["t"]?.jsonPrimitive?.content == type && match(o)) return@withTimeout o
            }
            @Suppress("UNREACHABLE_CODE") error("unreachable")
        }

    @Test fun presenceRemoteMessagesAndWatchTogetherRooms() {
        val store = Store(File(Files.createTempDirectory("mblive").toFile(), "t.db"))
        testApplication {
            application { module(store, password) }
            val client = createClient {
                install(ContentNegotiation) { json() }
                install(WebSockets)
            }
            suspend fun login(name: String) = client.post("/api/login") {
                contentType(ContentType.Application.Json); setBody(LoginRequest(password, name))
            }.body<LoginResponse>()
            val phone = login("Pixel")
            val tv = login("onn TV")

            val p = client.webSocketSession("/api/live") { bearerAuth(phone.token) }
            p.send(Frame.Text("""{"t":"hello","kind":"phone"}"""))
            val t = client.webSocketSession("/api/live") { bearerAuth(tv.token) }
            t.send(Frame.Text("""{"t":"hello","kind":"tv"}"""))

            // The phone sees the TV come online.
            val presence = p.next("presence") { o -> o["devices"]!!.jsonArray.any { it.jsonObject["kind"]?.jsonPrimitive?.content == "tv" } }
            val tvEntry = presence["devices"]!!.jsonArray.map { it.jsonObject }.first { it["kind"]!!.jsonPrimitive.content == "tv" }
            assertEquals("onn TV", tvEntry["name"]!!.jsonPrimitive.content)
            val tvId = tvEntry["id"]!!.jsonPrimitive.content

            // What the TV plays shows up for the phone.
            t.send(Frame.Text("""{"t":"state","now":{"title":"Frieren","playing":true}}"""))
            p.next("presence") { o -> o["devices"]!!.jsonArray.any { it.jsonObject["now"].toString().contains("Frieren") } }

            // A remote command reaches the TV.
            p.send(Frame.Text("""{"t":"send","to":"$tvId","body":{"cmd":"pause"}}"""))
            val msg = t.next("msg")
            assertEquals("pause", msg["body"]!!.jsonObject["cmd"]!!.jsonPrimitive.content)

            // Watch Together: the phone makes a room, the TV joins with the code.
            p.send(Frame.Text("""{"t":"room.create"}"""))
            val room = p.next("room") { !it["code"].toString().contains("null") }
            val code = room["code"]!!.jsonPrimitive.content
            assertEquals(6, code.length)
            t.send(Frame.Text("""{"t":"room.join","code":"${code.lowercase()}"}"""))
            t.next("room") { it["members"]!!.jsonArray.size == 2 }
            p.next("room") { it["members"]!!.jsonArray.size == 2 }
            t.send(Frame.Text("""{"t":"room.send","body":{"op":"pause","pos":1234}}"""))
            val sync = p.next("room.msg")
            assertEquals("onn TV", sync["name"]!!.jsonPrimitive.content)
            assertEquals(1234, sync["body"]!!.jsonObject["pos"]!!.jsonPrimitive.content.toInt())

            // A wrong code is refused.
            t.send(Frame.Text("""{"t":"room.join","code":"ZZZZZZ"}"""))
            assertTrue(t.next("error")["message"]!!.jsonPrimitive.content.contains("code"))

            // Leaving shrinks the room; signing the TV out drops it entirely.
            t.send(Frame.Text("""{"t":"room.leave"}"""))
            p.next("room") { it["members"]!!.jsonArray.size == 1 }
            client.delete("/api/devices/$tvId") { bearerAuth(phone.token) }
            p.next("presence") { o -> o["devices"]!!.jsonArray.none { it.jsonObject["kind"]?.jsonPrimitive?.content == "tv" } }
            assertNull(null)
        }
        store.close()
    }
}
