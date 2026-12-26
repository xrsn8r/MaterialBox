package app.materialbox.server

import kotlin.time.Duration.Companion.seconds
import io.ktor.server.websocket.webSocket
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.WebSockets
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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.request.path
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import io.ktor.server.application.ApplicationCall
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

@Serializable data class LoginRequest(val password: String, val deviceName: String = "Device", val web: Boolean = false)
@Serializable data class LoginResponse(val token: String, val deviceId: String, val profiles: List<Profile>, /** What the approving device passed on, sealed for this one. */ val box: String? = null)
@Serializable data class ProfileRequest(val name: String? = null, val color: Long? = null, val avatar: String? = null)
@Serializable data class SyncRequest(val profile: String, val since: Long = 0, val changes: List<SyncRecord> = emptyList())
@Serializable data class SyncResponse(val seq: Long, val changes: List<SyncRecord>, val more: Boolean)
@Serializable data class Health(val ok: Boolean, val version: String)
@Serializable data class ApiError(val error: String)
@Serializable data class AddonList(val urls: List<String>)
@Serializable data class RecordItem(val key: String, val value: JsonElement?, val updatedAt: Long)
@Serializable data class PinChange(val pin: String? = null)
@Serializable data class PinCheck(val pin: String)
@Serializable data class PasswordChange(val current: String, val new: String, val signOutOthers: Boolean = true)
@Serializable data class PairStart(val deviceName: String = "Device", val web: Boolean = false, val key: String? = null)
@Serializable data class PairCode(val code: String, val secret: String, val expiresInSeconds: Long, val intervalSeconds: Int)
@Serializable data class PairOffer(val direct: Boolean = true)
@Serializable data class PairClaim(val code: String, val deviceName: String = "Device", val key: String? = null)
@Serializable data class PairPoll(val secret: String)
@Serializable data class PairApprove(val code: String, val box: String? = null)
@Serializable data class PairInfo(val deviceName: String, val key: String? = null)
@Serializable data class ProfileOverview(val addons: List<String>, val counts: Map<String, Int>)

/** What the sign-in pages and apps need to know before anyone has signed in. */
@Serializable data class SignInWays(val passkeys: Boolean, val password: Boolean)
/** A passkey attempt: what to hand the browser, and the id to finish with. */
@Serializable data class PasskeyStart(val id: String, val publicKey: JsonObject)
@Serializable data class PasskeyFinish(val id: String, val credential: JsonObject, val deviceName: String = "Web browser", val name: String = "", val web: Boolean = true)
@Serializable data class PasskeyName(val name: String)
@Serializable data class PasskeyInfo(val id: String, val name: String, val createdAt: Long, val lastUsed: Long)
@Serializable data class Security(val passkeys: List<PasskeyInfo>, val recoveryCodes: Int, val password: Boolean, val confirmed: Boolean)
@Serializable data class RecoveryLogin(val code: String, val deviceName: String = "Web browser")
@Serializable data class RecoveryCodeList(val codes: List<String>)
@Serializable data class ConfirmPassword(val password: String)

const val SERVER_VERSION = "1.16.0"

/** Limits that keep one bad request from filling the disk. */
object Limits {
    const val MAX_CHANGES = 1_000
    const val MAX_KIND = 40
    const val MAX_KEY = 512
    const val MAX_VALUE_CHARS = 64 * 1024
    /** The key and the sealed secret two devices exchange while pairing. */
    const val MAX_HANDOVER = 1_000
}

/**
 * The HTTP API. Everything except /api/health and the ways of signing in needs
 * `Authorization: Bearer <token>`, where the token comes from signing in with a passkey, a recovery
 * code, a code shown or approved on another device or (until it's turned off) the account password.
 *
 * What could take over the account or empty it (backups, PINs, passkeys, approving devices from a
 * browser) also needs a fresh confirmation: signing in or answering /api/confirm within
 * [CONFIRMED_MS], or the answer is 428.
 */
fun Application.module(store: Store, password: String, pairing: Pairing = Pairing(), live: Live = Live(store), music: MusicLive = MusicLive(store), relay: Relay = Relay(), domain: String? = null) {
    val passkeys = Passkeys(store, domain)
    val confirmed = ConcurrentHashMap<String, Long>()
    // Compare hashes so the check takes the same time whatever was typed. A password changed on the
    // web page (stored hashed in the database) replaces the one in .env.
    val envHash = sha256(password)
    fun passwordOk(input: String): Boolean =
        !store.passwordOff && (store.meta(PASSWORD_META)?.let { Passwords.verify(input, it) } ?: MessageDigest.isEqual(sha256(input), envHash))

    /** Signs a new device in. Whoever just proved who they are doesn't have to do it again right away. */
    fun signIn(deviceName: String, web: Boolean, confirm: Boolean): LoginResponse {
        val (device, token) = store.addDevice(deviceName, web)
        if (confirm) confirmed[device.id] = System.currentTimeMillis()
        return LoginResponse(token, device.id, store.profiles())
    }
    fun isConfirmed(device: String) = System.currentTimeMillis() - (confirmed[device] ?: 0) < CONFIRMED_MS
    suspend fun ApplicationCall.needsConfirming(): Boolean {
        confirmed.values.removeIf { System.currentTimeMillis() - it > CONFIRMED_MS }
        if (isConfirmed(deviceId())) return false
        respond(PRECONDITION_REQUIRED, ApiError("Confirm it's you first"))
        return true
    }
    /** Ends every live connection of a device that's signed out. */
    suspend fun kick(device: String) { pairing.withdraw(device); live.kick(device); music.kick(device) }
    val jsonFormat = Json { ignoreUnknownKeys = true; explicitNulls = false }

    install(ContentNegotiation) { json(jsonFormat) }
    install(WebSockets) {
        pingPeriod = 30.seconds
        timeout = 75.seconds
        maxFrameSize = 128 * 1024L
    }
    install(StatusPages) {
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ApiError("Bad request")) }
        exception<IllegalArgumentException> { call, e -> call.respond(HttpStatusCode.BadRequest, ApiError(e.message ?: "Bad request")) }
    }
    install(RateLimit) {
        // Password and recovery code guesses: 5 a minute per visitor.
        register(RateLimitName("login")) {
            rateLimiter(limit = 5, refillPeriod = 1.minutes)
            requestKey { call -> call.visitor() }
        }
        // Asking for sign-in codes, checking on one, and passkeys: generous, since a waiting TV checks every few seconds.
        register(RateLimitName("pair")) {
            rateLimiter(limit = 40, refillPeriod = 1.minutes)
            requestKey { call -> call.visitor() }
        }
        // Codes typed from another device's screen: 10 a minute per visitor.
        register(RateLimitName("claim")) {
            rateLimiter(limit = 10, refillPeriod = 1.minutes)
            requestKey { call -> call.visitor() }
        }
        // Profile PIN guesses: 10 a minute per visitor.
        register(RateLimitName("pin")) {
            rateLimiter(limit = 10, refillPeriod = 1.minutes)
            requestKey { call -> call.visitor() }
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
                    // The player: streams, and the decoder for Dolby sound (WebAssembly in a worker).
                    (if (call.request.path().startsWith("/watch")) "media-src 'self' https: blob:; worker-src blob:; script-src 'self' 'wasm-unsafe-eval'; " else "script-src 'self'; ") +
                    "style-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
            )
            // Pages are checked for updates every time; the player's library has its version in its path.
            if (!call.request.path().startsWith("/api")) {
                call.response.header("Cache-Control", if (call.request.path().startsWith("/watch/lib/")) "public, max-age=31536000, immutable" else "no-cache")
            }
        }
    })
    install(Authentication) {
        bearer("device") {
            authenticate { cred -> store.deviceForToken(cred.token)?.let { UserIdPrincipal(it.id) } }
        }
    }

    routing {
        staticResources("/", "web")
        // The page's files are relative to it.
        get("/watch") { call.respondRedirect("/watch/") }
        get("/.well-known/assetlinks.json") { call.respondText(AndroidApp.assetLinks, ContentType.Application.Json) }
        route("/api") {
            get("/health") { call.respond(Health(true, SERVER_VERSION)) }
            get("/auth") { call.respond(SignInWays(store.passkeys().isNotEmpty(), !store.passwordOff)) }

            rateLimit(RateLimitName("pair")) {
                post("/pair/start") {
                    val p = call.receive<PairStart>().let {
                        require((it.key?.length ?: 0) <= Limits.MAX_HANDOVER) { "That key is too long" }
                        pairing.start(it.deviceName, it.web, it.key)
                    }
                    call.respond(PairCode(Pairing.display(p.code), p.secret, Pairing.TTL_MS / 1000, 3))
                }
                post("/pair/poll") {
                    when (val r = pairing.poll(call.receive<PairPoll>().secret)) {
                        Pairing.Poll.Waiting -> call.respond(HttpStatusCode.Accepted, ApiError("Waiting for approval"))
                        Pairing.Poll.Gone -> call.respond(HttpStatusCode.Gone, ApiError("This code has expired"))
                        is Pairing.Poll.Approved -> call.respond(r.login)
                    }
                }
                post("/passkeys/login/start") {
                    val (id, options) = passkeys.startSignIn()
                    call.respond(PasskeyStart(id, options))
                }
                post("/passkeys/login/finish") {
                    val req = call.receive<PasskeyFinish>()
                    passkeys.finishSignIn(req.id, req.credential)
                    call.respond(signIn(req.deviceName, web = req.web, confirm = true))
                }
                authenticate("device") {
                    // A code for this device to show, which signs in whoever types it on a new one.
                    post("/pair/offer") {
                        if (store.isWeb(call.deviceId()) && call.needsConfirming()) return@post
                        val o = pairing.offer(call.deviceId(), call.receive<PairOffer>().direct)
                        call.respond(PairCode(Pairing.display(o.code), o.secret, Pairing.OFFER_MS / 1000, 2))
                    }
                    post("/pair/offered") {
                        val o = pairing.offered(call.receive<PairPoll>().secret, call.deviceId())
                        val taker = o?.taker
                        if (o == null) call.respond(HttpStatusCode.Gone, ApiError("This code has expired"))
                        else if (taker == null) call.respond(HttpStatusCode.Accepted, ApiError("Waiting for the code to be typed"))
                        else call.respond(PairInfo(taker.deviceName, taker.key))
                    }
                    post("/confirm/passkey") {
                        val req = call.receive<PasskeyFinish>()
                        passkeys.finishSignIn(req.id, req.credential)
                        confirmed[call.deviceId()] = System.currentTimeMillis()
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
            }
            rateLimit(RateLimitName("claim")) {
                post("/pair/claim") {
                    val req = call.receive<PairClaim>()
                    require((req.key?.length ?: 0) <= Limits.MAX_HANDOVER) { "That key is too long" }
                    val p = pairing.claim(req.code, req.deviceName, web = false, req.key) { signIn(it.deviceName, it.web, confirm = false) }
                    if (p == null) call.respond(HttpStatusCode.BadRequest, ApiError("That code is wrong or has expired"))
                    else call.respond(PairCode(Pairing.display(p.code), p.secret, Pairing.TTL_MS / 1000, 1))
                }
            }
            rateLimit(RateLimitName("pin")) {
                authenticate("device") {
                    // Look a code up first so the approving screen can say which device it is.
                    post("/pair/lookup") {
                        val p = pairing.find(call.receive<PairApprove>().code)
                        if (p == null) call.respond(HttpStatusCode.NotFound, ApiError("No device is waiting with that code"))
                        else call.respond(PairInfo(p.deviceName, p.key))
                    }
                    post("/pair/approve") {
                        // A browser's sign-in expires; it mustn't be able to quietly make itself one that doesn't.
                        if (store.isWeb(call.deviceId()) && call.needsConfirming()) return@post
                        val req = call.receive<PairApprove>()
                        require((req.box?.length ?: 0) <= Limits.MAX_HANDOVER) { "That's too long to pass on" }
                        val ok = pairing.approve(req.code) { p -> signIn(p.deviceName, p.web, confirm = false).copy(box = req.box) }
                        if (ok) call.respond(HttpStatusCode.NoContent)
                        else call.respond(HttpStatusCode.NotFound, ApiError("No device is waiting with that code"))
                    }
                }
            }

            rateLimit(RateLimitName("login")) {
                post("/login") {
                    val req = call.receive<LoginRequest>()
                    if (store.passwordOff) {
                        call.respond(HttpStatusCode.Forbidden, ApiError(PASSWORD_OFF))
                        return@post
                    }
                    if (!passwordOk(req.password)) {
                        call.respond(HttpStatusCode.Unauthorized, ApiError("Wrong password"))
                        return@post
                    }
                    call.respond(signIn(req.deviceName, req.web, confirm = true))
                }
                post("/recovery") {
                    val req = call.receive<RecoveryLogin>()
                    if (store.useRecoveryCode(req.code)) call.respond(signIn(req.deviceName, web = true, confirm = true))
                    else call.respond(HttpStatusCode.Forbidden, ApiError("That recovery code isn't right, or it was used before"))
                }
                authenticate("device") {
                    post("/confirm") {
                        if (!passwordOk(call.receive<ConfirmPassword>().password)) {
                            call.respond(HttpStatusCode.Forbidden, ApiError(if (store.passwordOff) PASSWORD_OFF else "That password isn't right"))
                            return@post
                        }
                        confirmed[call.deviceId()] = System.currentTimeMillis()
                        call.respond(HttpStatusCode.NoContent)
                    }
                    post("/password") {
                        val req = call.receive<PasswordChange>()
                        if (!passwordOk(req.current)) {
                            call.respond(HttpStatusCode.Forbidden, ApiError("Current password is wrong"))
                            return@post
                        }
                        require(req.new.length >= 12) { "The new password needs at least 12 characters" }
                        require(req.new.length <= 200) { "That password is too long" }
                        store.setMeta(PASSWORD_META, Passwords.hash(req.new))
                        if (req.signOutOthers) {
                            store.devices().filter { it.id != call.deviceId() }.forEach { kick(it.id) }
                            store.removeDevicesExcept(call.deviceId())
                        }
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
            }

            rateLimit(RateLimitName("pin")) {
                authenticate("device") {
                    post("/profiles/{id}/unlock") {
                        val id = call.parameters["id"]!!
                        val pin = call.receive<PinCheck>().pin
                        val hash = store.pinHash(id)
                        if (hash == null || Passwords.verify(pin, hash)) call.respond(HttpStatusCode.NoContent)
                        else call.respond(HttpStatusCode.Forbidden, ApiError("Wrong PIN"))
                    }
                }
            }

            authenticate("device") {
                // Live connection for the remote, Play on TV and Watch Together (see Live).
                webSocket("/live") {
                    live.serve(call.deviceId(), this)
                }
                // The same for MB Music's Connect (see MusicLive).
                webSocket("/music/live") {
                    music.serve(call.deviceId(), call.request.queryParameters["profile"].orEmpty(), this)
                }

                // Signing in: passkeys, recovery codes and turning the password off.
                get("/security") {
                    val list = store.passkeys().map { PasskeyInfo(it.id, it.name, it.createdAt, it.lastUsed) }
                    call.respond(Security(list, store.recoveryCodesLeft(), !store.passwordOff, isConfirmed(call.deviceId())))
                }
                post("/passkeys/add/start") {
                    if (call.needsConfirming()) return@post
                    val (id, options) = passkeys.startAdding(call.deviceId())
                    call.respond(PasskeyStart(id, options))
                }
                post("/passkeys/add/finish") {
                    val req = call.receive<PasskeyFinish>()
                    passkeys.finishAdding(req.id, call.deviceId(), req.credential, req.name)
                    call.respond(HttpStatusCode.NoContent)
                }
                patch("/passkeys/{id}") {
                    if (store.renamePasskey(call.parameters["id"]!!, call.receive<PasskeyName>().name)) call.respond(HttpStatusCode.NoContent)
                    else call.respond(HttpStatusCode.NotFound, ApiError("No such passkey"))
                }
                delete("/passkeys/{id}") {
                    if (call.needsConfirming()) return@delete
                    if (store.removePasskey(call.parameters["id"]!!)) call.respond(HttpStatusCode.NoContent)
                    else call.respond(HttpStatusCode.Conflict, ApiError("With the password off, one passkey you've signed in with has to stay"))
                }
                post("/recovery-codes") {
                    if (call.needsConfirming()) return@post
                    call.respond(RecoveryCodeList(store.newRecoveryCodes()))
                }
                post("/password/off") {
                    if (call.needsConfirming()) return@post
                    val problem = when {
                        store.passkeys().none { it.lastUsed > 0 } -> "Sign in with a passkey once first, to be sure it works"
                        store.recoveryCodesLeft() == 0 -> "Save recovery codes first"
                        else -> null
                    }
                    if (problem != null) { call.respond(HttpStatusCode.Conflict, ApiError(problem)); return@post }
                    store.passwordOff = true
                    call.respond(HttpStatusCode.NoContent)
                }

                // Null removes the PIN.
                post("/profiles/{id}/pin") {
                    if (call.needsConfirming()) return@post
                    val id = call.parameters["id"]!!
                    val req = call.receive<PinChange>()
                    if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@post }
                    req.pin?.let { require(PIN.matches(it)) { "A PIN is 4 digits" } }
                    store.setPinHash(id, req.pin?.let(Passwords::hash))
                    call.respond(store.profile(id)!!)
                }

                post("/logout") {
                    kick(call.deviceId())
                    store.removeDevice(call.deviceId())
                    call.respond(HttpStatusCode.NoContent)
                }

                get("/devices") {
                    val me = call.deviceId()
                    call.respond(store.devices().map { it.copy(current = it.id == me) })
                }
                delete("/devices/{id}") {
                    kick(call.parameters["id"]!!)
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

                get("/relay") { relay.serve(call) }

                get("/backup") {
                    if (call.needsConfirming()) return@get
                    val name = "materialbox-${java.time.LocalDate.now()}.db"
                    call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, name).toString())
                    call.respondBytes(store.export(), ContentType.Application.OctetStream)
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

                // The same for the MB Music app, in a space of its own (see musicScope).
                post("/music/sync") {
                    val req = call.receive<SyncRequest>()
                    if (store.profile(req.profile) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@post }
                    validate(req, jsonFormat)
                    val result = store.sync(musicScope(req.profile), req.since, req.changes)
                    call.respond(SyncResponse(result.seq, result.changes, result.more))
                }
                // Starting over, when the key to what's there is lost.
                delete("/music/{profile}") {
                    val id = call.parameters["profile"]!!
                    if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@delete }
                    store.clear(musicScope(id))
                    music.clear(id)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
}

/** How long a sign-in or a confirmation counts for the actions that need one. */
const val CONFIRMED_MS = 10 * 60_000L
private val PRECONDITION_REQUIRED = HttpStatusCode(428, "Precondition Required")
private const val PASSWORD_OFF = "The password is turned off. Use a passkey on the web page, or sign in with a code."
private const val MAX_PROFILES = 8
private const val MAX_ADDONS = 30
private const val PASSWORD_META = "password_hash"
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

private fun ApplicationCall.deviceId(): String = principal<UserIdPrincipal>()!!.name

private fun validate(req: SyncRequest, json: Json) {
    require(req.since >= 0) { "since must be 0 or more" }
    require(req.changes.size <= Limits.MAX_CHANGES) { "At most ${Limits.MAX_CHANGES} changes per request" }
    for (c in req.changes) {
        require(c.kind.isNotEmpty() && c.kind.length <= Limits.MAX_KIND) { "Bad kind" }
        require(c.key.isNotEmpty() && c.key.length <= Limits.MAX_KEY) { "Bad key" }
        require(c.updatedAt > 0) { "Bad updatedAt" }
        c.value?.let { v ->
            require(json.encodeToString(JsonElement.serializer(), v).length <= Limits.MAX_VALUE_CHARS) { "Value too large" }
        }
    }
}

private fun sha256(s: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
