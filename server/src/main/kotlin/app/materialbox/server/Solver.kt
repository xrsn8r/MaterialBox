package app.materialbox.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.ConnectException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.channels.UnresolvedAddressException
import java.time.Duration

@Serializable data class SiteCookie(val name: String, val value: String, val domain: String? = null, val path: String? = null, val expires: Double? = null, val secure: Boolean = false, val httpOnly: Boolean = false)
/** What a site gave the browser that passed its check. It only counts together with that browser's name. */
@Serializable data class Solved(val userAgent: String, val cookies: List<SiteCookie>)
@Serializable data class SolveRequest(val url: String)

/**
 * Asks FlareSolverr, which can run next to this server (`solver` in docker-compose.yml), to pass a site's check for
 * humans. Only this server can reach it. It goes out by the same address as [Tunnel], so that's where its pass counts.
 */
class Solver(private val base: String?, private val tunnel: Tunnel = Tunnel()) {
    class NotRunning : IOException()
    @Serializable private data class Answer(val status: String? = null, val message: String? = null, val solution: Solution? = null)
    @Serializable private data class Solution(val userAgent: String? = null, val cookies: List<SiteCookie> = emptyList())

    private val http by lazy { HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3)).build() }
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    /** Each check takes a whole browser, so they go one by one. */
    private val turn = Mutex()

    suspend fun solve(url: String): Solved {
        val at = base?.ifBlank { null } ?: throw NotRunning()
        require(url.length <= 2_000) { "That address is too long" }
        val site = runCatching { URI.create(url) }.getOrNull()?.takeIf { it.scheme in setOf("http", "https") && it.host != null && it.userInfo == null }
        requireNotNull(site) { "That isn't a website" }
        tunnel.find(site.host, if (site.port > 0) site.port else if (site.scheme == "http") 80 else 443)
        val body = buildJsonObject { put("cmd", "request.get"); put("url", url); put("maxTimeout", 50_000); put("returnOnlyCookies", true) }.toString()
        val request = HttpRequest.newBuilder(URI.create("$at/v1")).header("Content-Type", "application/json").timeout(Duration.ofSeconds(60)).POST(HttpRequest.BodyPublishers.ofString(body)).build()
        val text = turn.withLock {
            withContext(Dispatchers.IO) {
                try { http.send(request, HttpResponse.BodyHandlers.ofString()).body() } catch (e: IOException) { throw if (e is ConnectException || e.cause is UnresolvedAddressException) NotRunning() else e }
            }
        }
        val answer = try { json.decodeFromString(Answer.serializer(), text) } catch (_: IllegalArgumentException) { throw IOException("The solver's answer made no sense") }
        val s = answer.solution
        if (answer.status != "ok" || s?.userAgent == null) throw IOException("The site didn't let the solver in")
        return Solved(s.userAgent, s.cookies)
    }
}
