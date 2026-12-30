package app.materialbox.server

import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TunnelTest {
    private fun server(tunnel: Tunnel, solver: Solver = Solver(null), test: suspend (HttpClient, LoginResponse, Store) -> Unit) {
        val store = Store(File(Files.createTempDirectory("mbtunnel").toFile(), "t.db"))
        try {
            testApplication {
                application { module(store, tunnel = tunnel, solver = solver) }
                val client = createClient { install(ContentNegotiation) { json() }; install(WebSockets) }
                test(client, client.post("/api/recovery") { contentType(ContentType.Application.Json); setBody(RecoveryLogin(store.newServerCode(), "Phone")) }.body(), store)
            }
        } finally { store.close() }
    }
    private suspend fun HttpClient.tunnel(token: String?) = webSocketSession("/api/books/tunnel") { token?.let { bearerAuth(it) } }
    private suspend fun DefaultClientWebSocketSession.ask(host: String, port: Int): String { send(Frame.Text("""{"host":"$host","port":$port}""")); return withTimeout(5_000) { (incoming.receive() as Frame.Text).readText() } }
    private suspend fun DefaultClientWebSocketSession.read(n: Int): ByteArray { var got = ByteArray(0); withTimeout(10_000) { while (got.size < n) got += (incoming.receive() as Frame.Binary).readBytes() }; return got }
    private suspend fun DefaultClientWebSocketSession.ended() = withTimeout(5_000) { while (incoming.receiveCatching().isSuccess) Unit }

    /** Sends everything back, until it reads "bye". */
    private fun echo() = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).also { s ->
        thread(isDaemon = true) { runCatching { while (true) { val c = s.accept(); thread(isDaemon = true) { runCatching { c.use { val b = ByteArray(9_000); while (true) { val n = c.getInputStream().read(b); if (n < 0) break; if (String(b, 0, n) == "bye") break; c.getOutputStream().write(b, 0, n) } } } } } } }
    }

    @Test fun carriesBytesBothWays() = echo().use { site ->
        server(Tunnel({ true }, null)) { client, who, _ ->
            val s = client.tunnel(who.token); assertEquals("{}", s.ask("localhost", site.localPort))
            val much = ByteArray(700_000) { (it * 31).toByte() }
            for (part in much.toList().chunked(50_000)) s.send(Frame.Binary(true, part.toByteArray()))
            assertContentEquals(much, s.read(much.size))
            s.send(Frame.Binary(true, "bye".toByteArray())); s.ended()
        }
    }

    @Test fun onlyForDevicesThatAreSignedIn() = echo().use { site ->
        server(Tunnel({ true }, null)) { client, who, store ->
            assertFails { client.tunnel(null).ask("localhost", site.localPort) }; assertFails { client.tunnel("wrong").ask("localhost", site.localPort) }
            val s = client.tunnel(who.token); assertEquals("{}", s.ask("localhost", site.localPort))
            client.post("/api/logout") { bearerAuth(who.token) }.let { assertTrue(it.status.value < 300, "${it.status}") }
            s.ended()
        }
    }

    @Test fun quietConnectionsEnd() = echo().use { site ->
        server(Tunnel({ true }, null, idleMs = 400)) { client, who, _ -> val s = client.tunnel(who.token); assertEquals("{}", s.ask("localhost", site.localPort)); s.ended() }
    }

    @Test fun neverReachesAnotherNetworkThanTheInternet() = echo().use { site ->
        server(Tunnel(ports = null)) { client, who, _ ->
            for (host in listOf("localhost", "127.0.0.1", "0.0.0.0", "::1", "::ffff:127.0.0.1", "10.0.0.1", "169.254.169.254", "2130706433")) client.tunnel(who.token).let { s -> assertTrue("error" in s.ask(host, site.localPort), host); s.ended() }
            client.tunnel(who.token).let { s -> assertTrue("error" in s.ask("a b", 443)); s.ended() }
        }
        server(Tunnel({ true })) { client, who, _ -> assertTrue("Only websites" in client.tunnel(who.token).ask("localhost", site.localPort)) }
        for (a in listOf("192.168.1.1", "172.18.0.2", "100.100.1.1", "192.0.2.1", "198.18.0.1", "224.0.0.1", "255.255.255.255", "fd00::1", "fe80::1", "::", "64:ff9b::7f00:1", "2002:7f00:1::", "ff02::1")) assertFalse(Tunnel.isPublic(InetAddress.getByName(a)), a)
        for (a in listOf("1.1.1.1", "172.15.0.1", "192.0.1.1", "2606:4700::1111")) assertTrue(Tunnel.isPublic(InetAddress.getByName(a)), a)
    }

    @Test fun asksFlareSolverr() {
        val asked = ArrayList<String>(); var answer = """{"status":"ok","message":"Challenge solved!","solution":{"url":"https://a.example/","status":200,"cookies":[{"name":"cf_clearance","value":"x.y","domain":".a.example","path":"/","expires":1900000000.5,"httpOnly":true,"secure":true,"sameSite":"None"}],"userAgent":"Browser/1"}}"""
        val flare = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/v1") { x -> asked += x.requestBody.readBytes().decodeToString(); val b = answer.toByteArray(); x.sendResponseHeaders(if ("error" in answer) 500 else 200, b.size.toLong()); x.responseBody.use { it.write(b) } }; start()
        }
        val open = Tunnel({ true })
        try {
            server(open, Solver("http://127.0.0.1:${flare.address.port}", open)) { client, who, _ ->
                suspend fun solve(url: String, token: String? = who.token) = client.post("/api/books/solve") { contentType(ContentType.Application.Json); setBody(SolveRequest(url)); token?.let { bearerAuth(it) } }
                assertEquals(401, solve("https://localhost/", null).status.value); assertTrue(asked.isEmpty())
                val s = solve("https://localhost/x?q=1").body<Solved>()
                assertEquals("Browser/1", s.userAgent); s.cookies.single().let { assertEquals(listOf("cf_clearance", "x.y", ".a.example"), listOf(it.name, it.value, it.domain)); assertTrue(it.httpOnly && it.secure) }
                assertTrue("request.get" in asked.single() && "https://localhost/x?q=1" in asked.single() && "\"returnOnlyCookies\":true" in asked.single())
                for (bad in listOf("file:///etc/passwd", "nonsense", "https://me@localhost/")) assertEquals(400, solve(bad).status.value, bad)
                answer = """{"status":"error","message":"Error solving the challenge"}"""; assertEquals(502, solve("https://localhost/").status.value)
            }
            asked.clear()
            server(Tunnel(), Solver("http://127.0.0.1:${flare.address.port}")) { client, who, _ -> assertEquals(502, client.post("/api/books/solve") { contentType(ContentType.Application.Json); setBody(SolveRequest("http://127.0.0.1/")); bearerAuth(who.token) }.status.value); assertTrue(asked.isEmpty()) }
        } finally { flare.stop(0) }
        server(open, Solver("http://127.0.0.1:${flare.address.port}", open)) { client, who, _ -> client.post("/api/books/solve") { contentType(ContentType.Application.Json); setBody(SolveRequest("https://localhost/")); bearerAuth(who.token) }.let { assertEquals(503, it.status.value); assertTrue("FlareSolverr" in it.bodyAsText()) } }
    }
}
