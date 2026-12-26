package app.materialbox.server

import com.sun.net.httpserver.HttpServer
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoversTest {
    private val apple = "https://mvod.itunes.apple.com/a/b.m3u8"

    @Test fun asksTheFinderForSignedInDevicesOnly() {
        val asked = ArrayList<String>()
        val finder = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/api/v1/artwork/search") { x ->
                asked += java.net.URLDecoder.decode(x.requestURI.rawQuery, Charsets.UTF_8)
                val (code, text) = when {
                    "Harbour" in x.requestURI.query -> 200 to """{"url":"$apple","url_tall":"https://example.com/x.m3u8","artist":"Ivy Lane","album":"Harbour & Co","isCached":true}"""
                    "Elsewhere" in x.requestURI.query -> 200 to """{"url":"http://10.0.0.1/x.m3u8"}"""
                    "Broken" in x.requestURI.query -> 500 to "no"
                    else -> 404 to """{"message":"No animated artwork found."}"""
                }
                x.sendResponseHeaders(code, text.length.toLong()); x.responseBody.use { it.write(text.toByteArray()) }
            }
            start()
        }
        val store = Store(File(Files.createTempDirectory("mbcovers").toFile(), "t.db"))
        try {
            testApplication {
                application { module(store, covers = Covers("http://127.0.0.1:${finder.address.port}")) }
                val client = createClient { install(ContentNegotiation) { json() } }
                val token = client.post("/api/recovery") { contentType(ContentType.Application.Json); setBody(RecoveryLogin(store.newServerCode(), "Phone")) }.body<LoginResponse>().token
                suspend fun ask(album: String, artist: String = "Ivy Lane", with: String? = token) = client.get("/api/music/cover") { parameter("artist", artist); parameter("album", album); with?.let { bearerAuth(it) } }
                assertEquals(401, ask("Harbour & Co", with = null).status.value); assertTrue(asked.isEmpty())
                val found = ask("Harbour & Co").body<MovingCover>()
                assertEquals(apple, found.url); assertNull(found.tall, "Only Apple's site is passed on"); assertEquals("Harbour & Co", found.album); assertEquals("artist=Ivy Lane&album=Harbour & Co", asked.single())
                assertEquals(404, ask("Nothing").status.value); assertEquals(404, ask("Elsewhere").status.value); assertEquals(502, ask("Broken").status.value)
                assertEquals(400, ask("").status.value); assertEquals(400, ask("x".repeat(400)).status.value)
            }
            finder.stop(0)
            // Not turned on, or turned off again.
            for (at in listOf(null, "http://127.0.0.1:${finder.address.port}", "http://covers.invalid:8080")) testApplication {
                application { module(store, covers = Covers(at)) }
                val client = createClient { install(ContentNegotiation) { json() } }
                val token = client.post("/api/recovery") { contentType(ContentType.Application.Json); setBody(RecoveryLogin(store.newServerCode(), "Phone")) }.body<LoginResponse>().token
                assertEquals(503, client.get("/api/music/cover") { parameter("artist", "a"); parameter("album", "b"); bearerAuth(token) }.status.value, "$at")
            }
        } finally { finder.stop(0); store.close() }
    }

    @Test fun onlySendsDevicesToApple() {
        assertTrue(Covers.trusted(apple))
        for (bad in listOf("http://mvod.itunes.apple.com/a", "https://mvod.itunes.apple.com.example.com/a", "https://x@mvod.itunes.apple.com/a", "https://mvod.itunes.apple.com:8443/a", "file:///etc/passwd", "nonsense")) assertFalse(Covers.trusted(bad), bad)
    }
}
