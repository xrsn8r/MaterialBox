package app.materialbox.data.sync

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * A real MaterialBox server to test with: MB_E2E_SERVER is its address and MB_E2E_TOKEN the token of a
 * device that signed in with a code from it (see server/sign-in-code.sh). Null without them.
 */
internal object RealServer {
    val url: String? = System.getenv("MB_E2E_SERVER")
    private val token = System.getenv("MB_E2E_TOKEN").orEmpty()

    fun post(path: String, body: String, by: String = token): String =
        OkHttpClient().newCall(Request.Builder().url(url + path).header("Authorization", "Bearer $by").post(body.toRequestBody("application/json".toMediaType())).build()).execute().use { it.body.string() }

    /** A code that signs one device in. */
    fun code(): String = field("code", post("/api/pair/offer", """{"direct":true}"""))
    /** Signs another device in, and gives its token. */
    fun device(name: String): String {
        val secret = field("secret", post("/api/pair/claim", """{"code":"${code()}","deviceName":"$name"}"""))
        return field("token", post("/api/pair/poll", """{"secret":"$secret"}"""))
    }
    private fun field(name: String, json: String) = checkNotNull(Regex("\"$name\":\"([^\"]+)").find(json)) { json }.groupValues[1]
}
