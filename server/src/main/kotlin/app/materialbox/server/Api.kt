package app.materialbox.server

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.principal
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.put
import io.ktor.server.http.content.staticResources
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.response.header
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest
import kotlin.time.Duration.Companion.minutes

@Serializable data class LoginRequest(val password: String, val deviceName: String = "Device")
@Serializable data class LoginResponse(val token: String, val deviceId: String, val profiles: List<Profile>)
@Serializable data class ProfileRequest(val name: String? = null, val color: Long? = null)
@Serializable data class SyncRequest(val profile: String, val since: Long = 0, val changes: List<SyncRecord> = emptyList())
@Serializable data class SyncResponse(val seq: Long, val changes: List<SyncRecord>, val more: Boolean)
@Serializable data class Health(val ok: Boolean, val version: String)
@Serializable data class ApiError(val error: String)
@Serializable data class AddonList(val urls: List<String>)
@Serializable data class ProfileOverview(val addons: List<String>, val counts: Map<String, Int>)

const val SERVER_VERSION = "1.1.0"

/** Limits that keep one bad request from filling the disk. */
object Limits {
    const val MAX_CHANGES = 1_000
    const val MAX_KIND = 40
    const val MAX_KEY = 512
    const val MAX_VALUE_CHARS = 64 * 1024
}

/**
 * The HTTP API. Everything except /api/health and /api/login needs `Authorization: Bearer <token>`,
 * where the token comes from signing in with the account password.
 */
fun Application.module(store: Store, password: String) {
    // Compare hashes so the check takes the same time whatever was typed.
    val passwordHash = sha256(password)
    val jsonFormat = Json { ignoreUnknownKeys = true; explicitNulls = false }

    install(ContentNegotiation) { json(jsonFormat) }
    install(StatusPages) {
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ApiError("Bad request")) }
        exception<IllegalArgumentException> { call, e -> call.respond(HttpStatusCode.BadRequest, ApiError(e.message ?: "Bad request")) }
    }
    install(RateLimit) {
        // Password guesses: 5 a minute per address.
        register(RateLimitName("login")) {
            rateLimiter(limit = 5, refillPeriod = 1.minutes)
            requestKey { call -> call.request.origin.remoteAddress }
        }
    }
    // The web page (src/main/resources/web) only talks to this server and fetches addon manifests.
    install(createApplicationPlugin("SecurityHeaders") {
        onCall { call ->
            call.response.header("X-Content-Type-Options", "nosniff")
            call.response.header("Referrer-Policy", "no-referrer")
            call.response.header("X-Frame-Options", "DENY")
            call.response.header(
                "Content-Security-Policy",
                "default-src 'self'; connect-src 'self' https:; img-src 'self' https: data:; " +
                    "style-src 'self'; script-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
            )
        }
    })
    install(Authentication) {
        bearer("device") {
            authenticate { cred -> store.deviceForToken(cred.token)?.let { UserIdPrincipal(it.id) } }
        }
    }

    routing {
        staticResources("/", "web")
        route("/api") {
            get("/health") { call.respond(Health(true, SERVER_VERSION)) }

            rateLimit(RateLimitName("login")) {
                post("/login") {
                    val req = call.receive<LoginRequest>()
                    if (!MessageDigest.isEqual(sha256(req.password), passwordHash)) {
                        call.respond(HttpStatusCode.Unauthorized, ApiError("Wrong password"))
                        return@post
                    }
                    val (device, token) = store.addDevice(req.deviceName.ifBlank { "Device" })
                    call.respond(LoginResponse(token, device.id, store.profiles()))
                }
            }

            authenticate("device") {
                post("/logout") {
                    store.removeDevice(call.deviceId())
                    call.respond(HttpStatusCode.NoContent)
                }

                get("/devices") {
                    val me = call.deviceId()
                    call.respond(store.devices().map { it.copy(current = it.id == me) })
                }
                delete("/devices/{id}") {
                    if (store.removeDevice(call.parameters["id"]!!)) call.respond(HttpStatusCode.NoContent)
                    else call.respond(HttpStatusCode.NotFound, ApiError("No such device"))
                }

                get("/profiles") { call.respond(store.profiles()) }
                post("/profiles") {
                    val req = call.receive<ProfileRequest>()
                    if (store.profiles().size >= MAX_PROFILES) {
                        call.respond(HttpStatusCode.Conflict, ApiError("At most $MAX_PROFILES profiles"))
                        return@post
                    }
                    call.respond(HttpStatusCode.Created, store.createProfile(req.name ?: "Profile", req.color ?: Store.DEFAULT_COLOR))
                }
                patch("/profiles/{id}") {
                    val req = call.receive<ProfileRequest>()
                    val p = store.updateProfile(call.parameters["id"]!!, req.name, req.color)
                    if (p != null) call.respond(p) else call.respond(HttpStatusCode.NotFound, ApiError("No such profile"))
                }
                delete("/profiles/{id}") {
                    if (store.deleteProfile(call.parameters["id"]!!)) call.respond(HttpStatusCode.NoContent)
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

                post("/sync") {
                    val req = call.receive<SyncRequest>()
                    if (req.profile != ACCOUNT_SCOPE && store.profile(req.profile) == null) {
                        call.respond(HttpStatusCode.NotFound, ApiError("No such profile"))
                        return@post
                    }
                    validate(req, jsonFormat)
                    val result = store.sync(req.profile, req.since, req.changes)
                    call.respond(SyncResponse(result.seq, result.changes, result.more))
                }
            }
        }
    }
}

private const val MAX_PROFILES = 8
private const val MAX_ADDONS = 30
private const val ADDONS_KEY = "addon_urls"

private fun addonUrls(store: Store, profile: String): List<String> =
    store.record(profile, "setting", ADDONS_KEY)?.takeUnless { it.deleted }?.value
        ?.let { runCatching { it.jsonArray.mapNotNull { e -> e.jsonPrimitive.contentOrNull } }.getOrNull() }.orEmpty()

private fun io.ktor.server.application.ApplicationCall.deviceId(): String = principal<UserIdPrincipal>()!!.name

private fun validate(req: SyncRequest, json: Json) {
    require(req.since >= 0) { "since must be 0 or more" }
    require(req.changes.size <= Limits.MAX_CHANGES) { "At most ${Limits.MAX_CHANGES} changes per request" }
    for (c in req.changes) {
        require(c.kind.isNotEmpty() && c.kind.length <= Limits.MAX_KIND) { "Bad kind" }
        require(c.key.isNotEmpty() && c.key.length <= Limits.MAX_KEY) { "Bad key" }
        require(c.updatedAt > 0) { "Bad updatedAt" }
        c.value?.let { v ->
            require(json.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), v).length <= Limits.MAX_VALUE_CHARS) { "Value too large" }
        }
    }
}

private fun sha256(s: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
