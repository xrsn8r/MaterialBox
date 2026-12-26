package app.materialbox.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.ConnectException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.channels.UnresolvedAddressException
import java.time.Duration

/** An album's moving cover: the addresses of a square and a tall clip, and what the finder thinks it found. */
@Serializable data class MovingCover(val url: String? = null, @SerialName("url_tall") val tall: String? = null, val artist: String? = null, val album: String? = null)

/**
 * Asks the cover finder that can run next to this server (`covers` in docker-compose.yml). Only
 * this server can reach it, so nobody else can use it, and it needs no address of its own.
 */
class Covers(private val base: String?) {
    /** Whether there's a finder to ask is only known by trying. */
    class NotRunning : IOException()

    private val http by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build() }
    private val json = Json { ignoreUnknownKeys = true }

    /** Null when the album has none. */
    suspend fun find(artist: String, album: String): MovingCover? = withContext(Dispatchers.IO) {
        require(artist.isNotBlank() && album.isNotBlank()) { "Say which artist and album" }
        require(artist.length <= MOST && album.length <= MOST) { "That name is too long" }
        val at = base?.ifBlank { null } ?: throw NotRunning()
        fun part(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
        val request = HttpRequest.newBuilder(URI.create("$at/api/v1/artwork/search?artist=${part(artist)}&album=${part(album)}")).timeout(Duration.ofSeconds(25)).build()
        val answer = try { http.send(request, HttpResponse.BodyHandlers.ofString()) } catch (e: IOException) {
            throw if (e is ConnectException || e.cause is UnresolvedAddressException) NotRunning() else e
        }
        if (answer.statusCode() == 404) return@withContext null
        if (answer.statusCode() != 200) throw IOException("The cover finder answered ${answer.statusCode()}")
        val found = try { json.decodeFromString(MovingCover.serializer(), answer.body()) } catch (_: IllegalArgumentException) { throw IOException("The cover finder's answer made no sense") }
        found.copy(url = found.url?.takeIf(::trusted), tall = found.tall?.takeIf(::trusted)).takeIf { it.url != null || it.tall != null }
    }

    companion object {
        private const val MOST = 300
        /** Devices are only ever sent to Apple's own site for these clips. */
        fun trusted(url: String) = runCatching { URI.create(url) }.getOrNull()?.let { it.scheme == "https" && it.userInfo == null && it.port == -1 && it.host == "mvod.itunes.apple.com" } == true
    }
}
