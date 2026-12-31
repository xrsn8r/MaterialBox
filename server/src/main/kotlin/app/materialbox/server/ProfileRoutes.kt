package app.materialbox.server

import io.ktor.server.routing.Route
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.put
import io.ktor.server.routing.post
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Checks a locked profile's PIN, a few times a minute at most. */
internal fun Route.unlockRoute(access: Access) = with(access) {
    rateLimit(RateLimitName("pin")) {
        authenticate("device") {
            post("/profiles/{id}/unlock") {
                val id = call.parameters["id"]!!
                val pin = call.receive<PinCheck>().pin
                val hash = store.pinHash(id)
                if (hash == null || Pins.verify(pin, hash)) call.respond(HttpStatusCode.NoContent)
                else call.respond(HttpStatusCode.Forbidden, ApiError("Wrong PIN"))
            }
        }
    }
}

/** The profiles, and what the web page shows and changes of them. */
internal fun Route.profileRoutes(access: Access, music: MusicLive) = with(access) {
    // Null removes the PIN.
    post("/profiles/{id}/pin") {
        if (call.needsConfirming()) return@post
        val id = call.parameters["id"]!!
        val req = call.receive<PinChange>()
        if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@post }
        req.pin?.let { require(PIN.matches(it)) { "A PIN is 4 digits" } }
        store.setPinHash(id, req.pin?.let(Pins::hash))
        call.respond(store.profile(id)!!)
    }

    get("/profiles") { call.respond(store.profiles()) }
    post("/profiles") {
        val req = call.receive<ProfileRequest>()
        if (store.profiles().size >= MAX_PROFILES) {
            call.respond(HttpStatusCode.Conflict, ApiError("At most $MAX_PROFILES profiles"))
            return@post
        }
        call.respond(HttpStatusCode.Created, store.createProfile(req.name ?: "Profile", req.color ?: Store.DEFAULT_COLOR, req.avatar))
    }
    patch("/profiles/{id}") {
        val req = call.receive<ProfileRequest>()
        val p = store.updateProfile(call.parameters["id"]!!, req.name, req.color, req.avatar)
        if (p != null) call.respond(p) else call.respond(HttpStatusCode.NotFound, ApiError("No such profile"))
    }
    delete("/profiles/{id}") {
        val id = call.parameters["id"]!!
        if (store.deleteProfile(id)) { music.clear(id); call.respond(HttpStatusCode.NoContent) }
        else call.respond(HttpStatusCode.Conflict, ApiError("Can't delete that profile"))
    }

    get("/profiles/{id}/overview") {
        val id = call.parameters["id"]!!
        if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@get }
        call.respond(ProfileOverview(addonUrls(store, id), store.counts(id)))
    }
    put("/profiles/{id}/addons") {
        val id = call.parameters["id"]!!
        if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@put }
        val urls = call.receive<AddonList>().urls.map { it.trim() }.distinct()
        require(urls.size <= MAX_ADDONS) { "At most $MAX_ADDONS addons" }
        for (u in urls) require(u.length <= 2048 && (u.startsWith("https://") || u.startsWith("http://")) && u.endsWith("/manifest.json")) { "Not an addon manifest URL" }
        // Same shape the app syncs: a sorted JSON array under setting/addon_urls.
        store.put(id, "setting", ADDONS_KEY, JsonArray(urls.sorted().map { JsonPrimitive(it) }))
        call.respond(AddonList(addonUrls(store, id)))
    }

    get("/profiles/{id}/records") {
        val id = call.parameters["id"]!!
        val kind = call.request.queryParameters["kind"].orEmpty()
        require(kind in READABLE_KINDS) { "Unknown kind" }
        if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@get }
        call.respond(store.records(id, kind).map { RecordItem(it.key, it.value, it.updatedAt) })
    }
    delete("/profiles/{id}/records") {
        val id = call.parameters["id"]!!
        val kind = call.request.queryParameters["kind"].orEmpty()
        val key = call.request.queryParameters["key"].orEmpty()
        require(kind in REMOVABLE_KINDS && key.isNotEmpty() && key.length <= Limits.MAX_KEY) { "Can't remove that" }
        if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@delete }
        store.put(id, kind, key, null)
        call.respond(HttpStatusCode.NoContent)
    }
    put("/profiles/{id}/settings") {
        val id = call.parameters["id"]!!
        if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@put }
        val changes = call.receive<JsonObject>()
        for ((name, value) in changes) {
            val allowed = EDITABLE_SETTINGS[name] ?: throw IllegalArgumentException("Unknown setting $name")
            // null resets to the app's default.
            if (value !is JsonNull) require(allowed(value)) { "Bad value for $name" }
        }
        for ((name, value) in changes) store.put(id, "setting", name, value.takeUnless { it is JsonNull })
        call.respond(HttpStatusCode.NoContent)
    }
}

private const val MAX_PROFILES = 8
private const val MAX_ADDONS = 30
private val PIN = Regex("^[0-9]{4}$")
private val READABLE_KINDS = setOf("progress", "log", "watchlist", "setting")
private val REMOVABLE_KINDS = setOf("progress", "log", "watchlist", "watched", "hidden")

private fun oneOf(vararg options: String): (JsonElement) -> Boolean = { v -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content in options }
private val isBool: (JsonElement) -> Boolean = { v -> (v as? JsonPrimitive)?.booleanOrNull != null && !(v as JsonPrimitive).isString }

/** Profile settings the web page may change, with the values the app understands. */
private val EDITABLE_SETTINGS: Map<String, (JsonElement) -> Boolean> = mapOf(
    "theme_mode" to oneOf("SYSTEM", "LIGHT", "DARK"),
    "pure_black" to isBool,
    "autoplay_next" to isBool,
    "skip_mode" to oneOf("OFF", "BUTTON", "AUTO"),
    "ambient_mode" to isBool,
    "hero_trailers" to isBool,
    "player_anime" to oneOf("MPV", "EXOPLAYER"),
    "player_movie" to oneOf("MPV", "EXOPLAYER"),
    "player_series" to oneOf("MPV", "EXOPLAYER"),
)
private const val ADDONS_KEY = "addon_urls"

private fun addonUrls(store: Store, profile: String): List<String> =
    store.record(profile, "setting", ADDONS_KEY)?.takeUnless { it.deleted }?.value
        ?.let { runCatching { it.jsonArray.mapNotNull { e -> e.jsonPrimitive.contentOrNull } }.getOrNull() }.orEmpty()
