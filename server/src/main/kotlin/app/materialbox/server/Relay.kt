package app.materialbox.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.InputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Passes a stream through to the web player, for sites that don't let browsers read their files.
 * Only used once the viewer has agreed, since every byte then goes in and out of this server.
 * Signed-in devices only, and never to addresses on this machine or its private network.
 */
class Relay(private val allowPrivate: Boolean = false) {
    private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(15)).build()

    suspend fun serve(call: ApplicationCall) {
        val url = call.request.headers["X-Relay-Url"].orEmpty()
        val extra = call.request.headers["X-Relay-Headers"]?.let {
            runCatching { Json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), it) }.getOrNull()
        }.orEmpty().filterKeys { it.lowercase() in PASSED }
        val range = call.request.headers[HttpHeaders.Range]?.takeIf { RANGE.matches(it) }
        val res = try {
            withContext(Dispatchers.IO) { open(url, extra, range) }
        } catch (e: IllegalArgumentException) {
            return call.respond(HttpStatusCode.BadRequest, ApiError(e.message ?: "Bad address"))
        } catch (_: IOException) {
            return call.respond(HttpStatusCode.BadGateway, ApiError("Couldn't reach the file's site"))
        }
        val body = res.body()
        // Where the link led, so the page needn't have it looked up again for every piece.
        call.response.header("X-Relay-Final", res.uri().toASCIIString())
        call.response.header("X-Relay-Status", res.statusCode().toString())
        res.headers().firstValue(HttpHeaders.RetryAfter).ifPresent { call.response.header(HttpHeaders.RetryAfter, it) }
        // 401 would sign the page out.
        if (res.statusCode() !in 200..299) {
            body.close()
            return call.respond(
                if (res.statusCode() == 416) HttpStatusCode.RequestedRangeNotSatisfiable else HttpStatusCode.BadGateway,
                ApiError("The file's site answered with error ${res.statusCode()}"),
            )
        }
        for (name in listOf(HttpHeaders.ContentRange, HttpHeaders.AcceptRanges)) res.headers().firstValue(name).ifPresent { call.response.header(name, it) }
        call.response.header(HttpHeaders.CacheControl, "no-store")
        val length = res.headers().firstValueAsLong(HttpHeaders.ContentLength).let { if (it.isPresent) it.asLong else null }
        // Always as plain data, so nothing fetched this way can run as a page here. This may be
        // written after the call returns, so it closes the source itself.
        call.respondBytesWriter(ContentType.Application.OctetStream, HttpStatusCode.fromValue(res.statusCode()), length) {
            body.use {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = withContext(Dispatchers.IO) { it.read(buffer) }
                    if (n < 0) break
                    writeFully(buffer, 0, n)
                }
            }
        }
    }

    private fun open(url: String, extra: Map<String, String>, range: String?): HttpResponse<InputStream> {
        var at = URI.create(url)
        repeat(6) {
            require((at.scheme == "https" || at.scheme == "http") && at.host != null && at.userInfo == null) { "Not a web address" }
            require(allowPrivate || InetAddress.getAllByName(at.host).all(::isPublic)) { "That address isn't on the internet" }
            val req = HttpRequest.newBuilder(at).timeout(Duration.ofSeconds(30)).apply {
                extra.forEach { (k, v) -> header(k, v) }
                range?.let { header("Range", it) }
            }.build()
            val res = http.send(req, HttpResponse.BodyHandlers.ofInputStream())
            val next = res.headers().firstValue("Location")
            if (res.statusCode() !in REDIRECTS || next.isEmpty) return res
            res.body().close()
            at = at.resolve(next.get())
        }
        throw IOException("Too many redirects")
    }

    companion object {
        private val PASSED = setOf("referer", "origin", "user-agent", "cookie", "authorization", "accept", "accept-language")
        private val RANGE = Regex("bytes=\\d+-\\d*")
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)

        fun isPublic(a: InetAddress): Boolean {
            if (a.isLoopbackAddress || a.isAnyLocalAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
            val b = a.address.map { it.toInt() and 0xff }
            if (a is Inet6Address) return b[0] and 0xfe != 0xfc && !(b[0] == 0x00 && b[1] == 0x64) && b.take(2) != listOf(0x20, 0x02) && b.take(12).any { it != 0 }
            return !(b[0] == 0 || (b[0] == 100 && b[1] in 64..127) || (b[0] == 192 && b[1] == 0 && b[2] == 0) || (b[0] == 198 && b[1] in 18..19) || b[0] >= 240)
        }
    }
}
