package app.materialbox.server

import com.sun.net.httpserver.HttpServer
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchTest {

    /** Runs with a file site on this machine: /file answers ranges, /hop redirects to it, /gone is 404. */
    private fun withSite(allowPrivate: Boolean, block: suspend (io.ktor.client.HttpClient, String, String) -> Unit) {
        val dir = Files.createTempDirectory("mb").toFile()
        val store = Store(File(dir, "t.db"))
        val site = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                when (x.requestURI.path) {
                    "/hop" -> { x.responseHeaders.add("Location", "/file"); x.sendResponseHeaders(302, -1) }
                    "/file" -> {
                        val out = "0123456789".substring(2, 5).toByteArray()
                        x.responseHeaders.add("Content-Range", "bytes 2-4/10")
                        x.responseHeaders.add("Content-Type", "text/html")
                        x.responseHeaders.add("X-Got", x.requestHeaders.getFirst("Referer").orEmpty())
                        assertNull(x.requestHeaders.getFirst("X-Secret"))
                        assertNull(x.requestHeaders.getFirst("Authorization"))
                        x.sendResponseHeaders(if (x.requestHeaders.getFirst("Range") == "bytes=2-4") 206 else 200, out.size.toLong())
                        x.responseBody.write(out)
                    }
                    else -> x.sendResponseHeaders(404, -1)
                }
                x.close()
            }
            start()
        }
        try {
            testApplication {
                application { module(store, relay = Relay(allowPrivate)) }
                val client = createClient { install(ContentNegotiation) { json() } }
                val token = client.post("/api/recovery") { contentType(ContentType.Application.Json); setBody(RecoveryLogin(store.newServerCode(), "t")) }.body<LoginResponse>().token
                block(client, token, "http://127.0.0.1:${site.address.port}")
            }
        } finally { site.stop(0); store.close(); dir.deleteRecursively() }
    }

    /** Every icon the pages and the installed web app ask for is there. */
    @Test fun theIconsArePartOfThePages() = withSite(false) { client, _, _ ->
        val asked = listOf("/", "/watch/", "/watch/app.webmanifest").flatMap { page ->
            Regex("\"([^\"]*icon[^\"]*\\.(?:png|svg)[^\"]*)\"").findAll(client.get(page).bodyAsText()).map { (if (page == "/") "/" else "/watch/") + it.groupValues[1] }
        }
        assertEquals(10, asked.size)
        (asked + "/favicon.ico").forEach { assertEquals(200, client.get(it.replace("/watch/../", "/")).status.value, it) }
    }

    @Test fun webAppHasItsOwnRulesAndTheManagePageStaysStrict() = withSite(false) { client, _, _ ->
        val page = client.get("/watch/")
        assertTrue(page.bodyAsText().contains("main.js"))
        val csp = page.headers["Content-Security-Policy"]!!
        assertTrue("media-src 'self' https: blob:" in csp && "'wasm-unsafe-eval'" in csp)
        assertFalse("unsafe-inline" in csp)
        assertFalse("wasm" in client.get("/").headers["Content-Security-Policy"]!!)
        assertEquals("no-cache", client.get("/watch/main.js").headers["Cache-Control"])
        val library = client.get("/watch/lib/1.66.5/mediabunny.js")
        assertTrue("immutable" in library.headers["Cache-Control"]!!)
        assertTrue("javascript" in library.headers["Content-Type"]!!)
        assertTrue("main.js" in client.get("/watch").bodyAsText())
    }

    @Test fun relayPassesRangesAndOnlyTheExpectedHeaders() = withSite(true) { client, token, site ->
        val res = client.get("/api/relay") {
            bearerAuth(token); header("X-Relay-Url", "$site/hop"); header("Range", "bytes=2-4")
            header("X-Relay-Headers", """{"Referer":"https://a.example/","X-Secret":"no"}""")
        }
        assertEquals(HttpStatusCode.PartialContent, res.status)
        assertEquals("234", res.bodyAsText())
        assertEquals("bytes 2-4/10", res.headers["Content-Range"])
        assertEquals("$site/file", res.headers["X-Relay-Final"])
        // Never served as a page from this server's own address.
        assertEquals("application/octet-stream", res.headers["Content-Type"])
        val gone = client.get("/api/relay") { bearerAuth(token); header("X-Relay-Url", "$site/gone") }
        assertEquals(HttpStatusCode.BadGateway, gone.status)
        assertEquals("404", gone.headers["X-Relay-Status"])
    }

    @Test fun relayNeedsSignInAndStaysOffThePrivateNetwork() = withSite(false) { client, token, site ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/relay") { header("X-Relay-Url", "$site/file") }.status)
        for (bad in listOf("$site/file", "http://localhost:8080/", "http://[::1]/", "file:///etc/passwd", "http://user:pw@example.com/", "nonsense", "")) {
            assertEquals(HttpStatusCode.BadRequest, client.get("/api/relay") { bearerAuth(token); header("X-Relay-Url", bad) }.status, bad)
        }
        for (ip in listOf("10.0.0.1", "172.17.0.2", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "fd00::1", "fe80::1", "::ffff:10.0.0.1", "64:ff9b::a00:1")) {
            assertFalse(Relay.isPublic(InetAddress.getByName(ip)), ip)
        }
        for (ip in listOf("1.1.1.1", "2606:4700:4700::1111")) assertTrue(Relay.isPublic(InetAddress.getByName(ip)), ip)
    }
}
