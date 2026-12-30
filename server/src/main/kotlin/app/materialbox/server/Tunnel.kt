package app.materialbox.server

import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Connections to websites on behalf of the account's devices, for MB Books' extensions: the network a phone is
 * on then only sees this server. One WebSocket carries one connection. The device first sends
 * `{"host": "...", "port": 443}`, gets `{}` or `{"error": "..."}` back, and from then on bytes go both ways.
 *
 * What goes through is almost always encrypted for the website itself. Nothing of it is written down.
 */
class Tunnel(private val reaches: (InetAddress) -> Boolean = ::isPublic, private val ports: Set<Int>? = setOf(80, 443, 8080, 8443), private val idleMs: Long = 120_000) {
    @Serializable private data class Wanted(val host: String, val port: Int)
    @Serializable private data class Said(val error: String? = null)

    private val json = Json { ignoreUnknownKeys = true }
    /** They spend their time waiting for the other side. */
    private val waiting = Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()
    private val open = ConcurrentHashMap<DefaultWebSocketServerSession, String>()

    /** Where [host] is, by an address of its own on the internet. Never this server's own network, whatever name it's given. */
    suspend fun find(host: String, port: Int): InetSocketAddress = withContext(waiting) {
        if (!NAME.matches(host)) throw IOException("That isn't a website")
        if (ports != null && port !in ports) throw IOException("Only websites can be reached")
        val all = try { InetAddress.getAllByName(host) } catch (_: UnknownHostException) { throw IOException("There's no site at that address") }
        // The extra browser for human checks goes out this way too, and a check only counts for one address.
        InetSocketAddress(all.sortedBy { it !is Inet4Address }.firstOrNull(reaches) ?: throw IOException("That address isn't on the internet"), port)
    }

    /** Runs one connection until either side closes it. */
    suspend fun serve(device: String, session: DefaultWebSocketServerSession) {
        open[session] = device
        val to = Socket()
        try {
            val first = withTimeoutOrNull(10_000) { session.incoming.receiveCatching().getOrNull() } as? Frame.Text ?: return
            val wanted = try { json.decodeFromString(Wanted.serializer(), first.readText()) } catch (_: IllegalArgumentException) { return }
            try {
                if (open.values.count { it == device } > MOST) throw IOException("Too many connections at once")
                val at = find(wanted.host, wanted.port)
                withContext(waiting) { to.tcpNoDelay = true; to.connect(at, 10_000) }
            } catch (e: IOException) {
                session.send(json.encodeToString(Said.serializer(), Said(e.message ?: "The site can't be reached"))); return
            }
            session.send(json.encodeToString(Said.serializer(), Said()))
            carry(session, to)
        } finally {
            open.remove(session)
            withContext(kotlinx.coroutines.NonCancellable + waiting) { runCatching { to.close() } }
            runCatching { session.close(CloseReason(CloseReason.Codes.NORMAL, "")) }
        }
    }

    private suspend fun carry(session: DefaultWebSocketServerSession, to: Socket) = coroutineScope {
        var last = System.nanoTime()
        val back = launch(waiting) {
            val room = ByteArray(16 * 1024)
            try { val from = to.getInputStream(); while (true) { val n = from.read(room); if (n < 0) break; last = System.nanoTime(); session.send(room.copyOf(n)) } } catch (_: IOException) { } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            session.close(CloseReason(CloseReason.Codes.NORMAL, ""))
        }
        val watch = launch { while ((System.nanoTime() - last) / 1_000_000 < idleMs) delay(idleMs / 4); session.close(CloseReason(CloseReason.Codes.GOING_AWAY, "")) ; withContext(waiting) { to.close() } }
        try {
            for (frame in session.incoming) if (frame is Frame.Binary) { last = System.nanoTime(); withContext(waiting) { to.getOutputStream().write(frame.readBytes()) } }
        } catch (_: IOException) { } finally { watch.cancel(); withContext(kotlinx.coroutines.NonCancellable + waiting) { runCatching { to.close() } }; back.cancel() }
    }

    /** Ends what a device that's signed out still has open. */
    suspend fun kick(device: String) { open.filterValues { it == device }.keys.forEach { it.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Signed out")) } }

    companion object {
        private const val MOST = 96
        private val NAME = Regex("[A-Za-z0-9._:-]{1,253}")

        /** Not a network inside something: this machine, its containers, a home, or whoever hosts it. */
        fun isPublic(a: InetAddress): Boolean {
            if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
            val b = a.address.map { it.toInt() and 0xff }
            if (a is Inet6Address) return when {
                b[0] and 0xfe == 0xfc -> false // Private ones
                b.take(12).all { it == 0 } -> false // Old ways to write an IPv4 address
                b[0] == 0x20 && b[1] == 0x02 -> false // Ways to reach an IPv4 address through IPv6
                b[0] == 0x20 && b[1] == 0x01 && b[2] == 0 && b[3] == 0 -> false
                b[0] == 0x00 && b[1] == 0x64 && b[2] == 0xff && b[3] == 0x9b -> false
                else -> b[0] and 0xe0 == 0x20
            }
            return when (b[0]) { 0, 10, 127 -> false; 100 -> b[1] !in 64..127; 192 -> !(b[1] == 0 && b[2] in listOf(0, 2)); 198 -> b[1] !in 18..19 && !(b[1] == 51 && b[2] == 100); 203 -> !(b[1] == 0 && b[2] == 113); else -> b[0] < 224 }
        }
    }
}
