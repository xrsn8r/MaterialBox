package app.materialbox.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A model on OpenRouter, with what's needed to ask it properly and say what it costs. */
@Serializable
data class AiModel(
    val id: String,
    val name: String,
    /** US dollars per token; null when it depends on where the request ends up. */
    val promptPrice: Double? = null,
    val completionPrice: Double? = null,
    /** Can be held to an exact answer format. */
    val structured: Boolean = false,
    val lowEffort: Boolean = false,
    val limitsTokens: Boolean = false,
    /** The longest answer it can give, in tokens (0 when unlisted); null for a model saved before 1.17.0. */
    val maxAnswer: Int? = null,
    /** Can answer without thinking first. */
    val canSkipThinking: Boolean = false,
) {
    val free: Boolean get() = promptPrice == 0.0 && completionPrice == 0.0
    /** "Latest" aliases move to each maker's newest version by themselves. */
    val latest: Boolean get() = id.startsWith("~")

    /** Rough dollars for one set of suggestions. */
    val estimate: Double? get() {
        return (promptPrice ?: return null) * TYPICAL_PROMPT + (completionPrice ?: return null) * TYPICAL_ANSWER
    }

    val priceLabel: String get() {
        val cents = (estimate ?: return "Price varies") * 100
        return when {
            free -> "Free"
            cents < 1 -> "Under 1¢ per refresh"
            else -> "About ${Math.round(cents)}¢ per refresh"
        }
    }
}

private const val TYPICAL_PROMPT = 3_000
private const val TYPICAL_ANSWER = 4_000

/** Something OpenRouter refused, in words that say what to do about it. */
open class AiException(message: String) : IOException(message)

/** The answer was cut off or never came: thinking counts towards the limit, and can use it all. */
class OutOfRoomException(val cost: Double?) : AiException("The model used up its answer length before finishing. Try again, or choose another model.")

data class AiAnswer(val text: String, val cost: Double?)

/** The parts of OpenRouter's API the suggestions use. */
class OpenRouterClient(http: OkHttpClient, private val json: Json) {
    // Models can think for a while before anything comes back.
    private val http = http.newBuilder().readTimeout(3, TimeUnit.MINUTES).cache(null).build()

    /** Throws [AiException] if the key isn't accepted. Free, and uses no model. */
    suspend fun checkKey(key: String) {
        send(request("key", key).build())
    }

    /** Every model that can answer in text (no key needed). */
    suspend fun models(): List<AiModel> = OpenRouterParser.models(json.parseToJsonElement(send(request("models").build())))

    /** If thinking leaves no room for the answer, asks once more without it. */
    suspend fun ask(key: String, model: AiModel, system: String, user: String, schema: JsonObject): AiAnswer = try {
        askOnce(key, model, system, user, schema, think = true)
    } catch (e: OutOfRoomException) {
        if (!model.canSkipThinking) throw e
        val second = askOnce(key, model, system, user, schema, think = false)
        second.copy(cost = if (e.cost == null && second.cost == null) null else (e.cost ?: 0.0) + (second.cost ?: 0.0))
    }

    private suspend fun askOnce(key: String, model: AiModel, system: String, user: String, schema: JsonObject, think: Boolean): AiAnswer {
        val body = OpenRouterParser.body(model, system, user, schema, think).toString().toRequestBody("application/json".toMediaType())
        val raw = send(request("chat/completions", key).post(body).build())
        return OpenRouterParser.answer(json.parseToJsonElement(raw))
    }

    private fun request(path: String, key: String? = null) = Request.Builder().url("https://openrouter.ai/api/v1/$path")
        .apply { if (key != null) header("Authorization", "Bearer $key") }

    private suspend fun send(request: Request): String = withContext(Dispatchers.IO) {
        http.newCall(request).await().use { res ->
            val text = res.body.string()
            if (!res.isSuccessful) {
                val message = runCatching { OpenRouterParser.errorMessage(json.parseToJsonElement(text)) }.getOrNull()
                throw AiException(OpenRouterParser.explain(res.code, message))
            }
            text
        }
    }

    /** Leaving the screen stops the request too. */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, r, _ -> r.close() }
        })
    }
}

/** Reading and writing OpenRouter's JSON. Pure; unit-tested. */
object OpenRouterParser {
    /** Includes the model's thinking. The answer itself is around 3,000. */
    private const val MAX_TOKENS = 16_000

    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.arr() = this as? JsonArray
    private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull

    fun models(root: JsonElement): List<AiModel> = root.obj()?.get("data").arr().orEmpty().mapNotNull { el ->
        val m = el.obj() ?: return@mapNotNull null
        val id = m["id"].text() ?: return@mapNotNull null
        // Batch versions answer hours later.
        if (id.endsWith(":batch")) return@mapNotNull null
        fun modes(name: String) = m["architecture"].obj()?.get(name).arr()?.mapNotNull { it.text() }
        if (modes("output_modalities")?.contains("text") == false || modes("input_modalities")?.contains("text") == false) return@mapNotNull null
        // Picture models; the routers list pictures too, but pick a text model for text.
        if (modes("output_modalities")?.contains("image") == true && !id.startsWith("openrouter/")) return@mapNotNull null
        val takes = m["supported_parameters"].arr().orEmpty().mapNotNull { it.text() }
        fun price(name: String) = m["pricing"].obj()?.get(name).text()?.toDoubleOrNull()?.takeIf { it >= 0 }
        val efforts = m["reasoning"].obj()?.get("supported_efforts").arr()?.mapNotNull { it.text() }
        AiModel(
            id = id,
            name = m["name"].text() ?: id,
            promptPrice = price("prompt"),
            completionPrice = price("completion"),
            structured = "structured_outputs" in takes,
            lowEffort = "reasoning" in takes && efforts?.contains("low") == true,
            limitsTokens = "max_tokens" in takes,
            maxAnswer = (m["top_provider"].obj()?.get("max_completion_tokens") as? JsonPrimitive)?.intOrNull ?: 0,
            canSkipThinking = "reasoning" in takes && efforts?.contains("none") == true,
        )
    }

    fun body(model: AiModel, system: String, user: String, schema: JsonObject, think: Boolean = true): JsonObject = buildJsonObject {
        put("model", model.id)
        putJsonArray("messages") {
            addJsonObject { put("role", "system"); put("content", system) }
            addJsonObject { put("role", "user"); put("content", user) }
        }
        if (model.limitsTokens) put("max_tokens", when (val most = model.maxAnswer) { null -> 8_000; 0 -> MAX_TOKENS; else -> most.coerceAtMost(MAX_TOKENS) })
        // Suggestions don't need long (and costly) deliberation.
        if (!think) putJsonObject("reasoning") { put("effort", "none") }
        else if (model.lowEffort) putJsonObject("reasoning") { put("effort", "low"); put("exclude", true) }
        if (model.structured) {
            putJsonObject("response_format") {
                put("type", "json_schema")
                putJsonObject("json_schema") { put("name", "suggestions"); put("strict", true); put("schema", schema) }
            }
            putJsonObject("provider") { put("require_parameters", true) }
        }
    }

    fun answer(root: JsonElement): AiAnswer {
        val choice = root.obj()?.get("choices").arr()?.firstOrNull().obj()
        // Errors while answering arrive inside a successful response.
        (root.obj()?.get("error").obj() ?: choice?.get("error").obj())?.let { e ->
            throw AiException(explain((e["code"] as? JsonPrimitive)?.intOrNull ?: 0, e["message"].text()))
        }
        val cost = (root.obj()?.get("usage").obj()?.get("cost") as? JsonPrimitive)?.doubleOrNull
        val text = choice?.get("message").obj()?.get("content").text()?.takeIf { it.isNotBlank() }
        if (text == null || choice?.get("finish_reason").text() == "length") throw OutOfRoomException(cost)
        return AiAnswer(text, cost)
    }

    fun errorMessage(root: JsonElement): String? = root.obj()?.get("error").obj()?.get("message").text()

    fun explain(code: Int, message: String?): String = when (code) {
        401 -> "OpenRouter didn't accept this key. Check it, or create a new one."
        402 -> "Your OpenRouter account or key is out of credit."
        404 -> "This model isn't available to your OpenRouter account right now. Choose another, or check your privacy settings on OpenRouter."
        429 -> "This model is busy or you've reached its limit. Try again in a while, or choose another."
        408, in 500..599 -> "The model isn't responding right now. Try again in a while."
        else -> "OpenRouter: ${message?.take(160) ?: "error $code"}"
    }
}

/** Each maker's newest models first, then free ones, then everything; or whatever matches the search. */
fun modelSections(models: List<AiModel>, query: String): List<Pair<String, List<AiModel>>> {
    val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    if (words.isNotEmpty()) {
        val found = models.filter { m -> words.all { it in m.name.lowercase() || it in m.id.lowercase() } }
        return if (found.isEmpty()) emptyList() else listOf("Results" to found)
    }
    val (free, paid) = models.partition { it.free }
    val (latest, rest) = paid.partition { it.latest && ':' !in it.id && it.estimate != null }
    return listOf(
        "Newest from each maker, cheapest first" to latest.sortedBy { it.estimate },
        "Free, with daily limits" to free.sortedBy { it.name.lowercase() },
        "All models" to rest.sortedBy { it.name.lowercase() },
    ).filter { it.second.isNotEmpty() }
}

fun costLabel(dollars: Double): String =
    if (dollars < 0.001) "under 0.1¢" else "%.1f¢".format(dollars * 100)
