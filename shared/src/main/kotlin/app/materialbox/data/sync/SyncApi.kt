package app.materialbox.data.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

@Serializable data class SyncProfile(
    val id: String, val name: String, val color: Long, val createdAt: Long = 0, val locked: Boolean = false,
    /** The character on its picture (`ProfileCharacters`), or null for its first letter. */
    val avatar: String? = null,
)
@Serializable internal data class PinBody(val pin: String)
@Serializable data class SyncDevice(val id: String, val name: String, val createdAt: Long, val lastSeen: Long, val current: Boolean = false)
@Serializable internal data class LoginBody(val password: String, val deviceName: String)
/** Which ways to sign in the server offers. */
@Serializable data class SignInWays(val passkeys: Boolean, val password: Boolean)
@Serializable internal data class PasskeyStart(val id: String, val publicKey: JsonObject)
@Serializable internal data class PasskeyLoginBody(val id: String, val credential: JsonObject, val deviceName: String, val web: Boolean)
@Serializable internal data class PasskeyConfirmBody(val id: String, val credential: JsonObject)
@Serializable internal data class PasskeyAddBody(val id: String, val credential: JsonObject, val name: String)
@Serializable internal data class ConfirmBody(val password: String)
@Serializable internal data class PairStartBody(val deviceName: String)
@Serializable internal data class PairCodeReply(val code: String, val secret: String, val expiresInSeconds: Long, val intervalSeconds: Int)
@Serializable internal data class PairOfferBody(val direct: Boolean)
@Serializable internal data class PairClaimBody(val code: String, val deviceName: String)
@Serializable internal data class PairSecretBody(val secret: String)
@Serializable internal data class PairCodeBody(val code: String)
@Serializable internal data class PairInfoReply(val deviceName: String)

/** A code this device is showing: to be approved on a signed-in device, or typed on a new one. */
data class SignInCode(val server: String, val code: String, val secret: String, val expiresAt: Long, val intervalMs: Long)

@Serializable internal data class LoginReply(val token: String, val deviceId: String, val profiles: List<SyncProfile>)
@Serializable internal data class SyncBody(val profile: String, val since: Long, val changes: List<SyncRecord>)
@Serializable internal data class SyncReply(val seq: Long, val changes: List<SyncRecord>, val more: Boolean)
@Serializable internal data class ProfileBody(val name: String? = null, val color: Long? = null, val avatar: String? = null)
@Serializable internal data class ErrorReply(val error: String)

/** The server refused, with its HTTP status in [code] when it gave one. */
class SyncException(message: String, val code: Int = 0) : IOException(message)

/** Requests to the sync server's API (server/README.md). */
internal class SyncApi(private val http: OkHttpClient, private val json: Json) {
    fun <T> body(serializer: SerializationStrategy<T>, value: T): String = json.encodeToString(serializer, value)

    /** An answer that isn't what was asked for comes from something else, such as a hotel's Wi-Fi sign-in page. */
    fun <T> read(serializer: DeserializationStrategy<T>, text: String): T = try {
        json.decodeFromString(serializer, text)
    } catch (_: IllegalArgumentException) {
        throw SyncException(NOT_A_SERVER)
    }

    /** The status and text of any answer. */
    suspend fun raw(method: String, url: String, token: String? = null, body: String? = null): Pair<Int, String> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .method(method, body?.toRequestBody(JSON) ?: if (method == "POST") "".toRequestBody(JSON) else null)
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .build()
        http.newCall(request).execute().use { it.code to it.body.string() }
    }

    /** The text of a successful answer; anything else throws a [SyncException]. */
    suspend fun call(method: String, url: String, token: String? = null, body: String? = null): String {
        val (status, text) = raw(method, url, token, body)
        if (status == 401 && token != null) throw SyncException(SyncManager.UNAUTHORIZED, 401)
        if (status !in 200..299) throw failure(status, text)
        return text
    }

    fun failure(status: Int, text: String): SyncException {
        val said = runCatching { json.decodeFromString(ErrorReply.serializer(), text).error }.getOrNull()
        return SyncException(said ?: "Server error $status", status)
    }

    companion object {
        const val NOT_A_SERVER = "That isn't a MaterialBox server, or something on this network got in the way."
        private val JSON = "application/json".toMediaType()
    }
}
