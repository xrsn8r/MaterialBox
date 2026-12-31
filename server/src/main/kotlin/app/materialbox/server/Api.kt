package app.materialbox.server

import java.io.IOException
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
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.http.content.staticResources
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.response.header
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import io.ktor.http.ContentType
import io.ktor.server.request.path
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import kotlin.time.Duration.Companion.minutes

const val SERVER_VERSION = "1.23.0"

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
 * code, a code shown or approved on another device or one made on the server itself (sign-in-code.sh).
 *
 * What could take over the account or empty it (backups, PINs, passkeys, approving devices from a
 * browser) also needs a fresh confirmation: signing in or answering /api/confirm within
 * [CONFIRMED_MS], or the answer is 428.
 */
fun Application.module(store: Store, pairing: Pairing = Pairing(), live: Live = Live(store), music: MusicLive = MusicLive(store), relay: Relay = Relay(), covers: Covers = Covers(null), tunnel: Tunnel = Tunnel(), solver: Solver = Solver(null), domain: String? = null) {
    val access = Access(store, pairing, Passkeys(store, domain)) { device -> live.kick(device); music.kick(device); tunnel.kick(device) }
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
        // Recovery code guesses: 5 a minute per visitor.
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
            get("/auth") { call.respond(SignInWays(store.passkeys().isNotEmpty(), password = false)) }

            signInRoutes(access)
            unlockRoute(access)

            authenticate("device") {
                // Live connection for the remote, Play on TV and Watch Together (see Live).
                webSocket("/live") {
                    live.serve(call.deviceId(), this)
                }
                // The same for MB Music's Connect (see MusicLive).
                webSocket("/music/live") {
                    music.serve(call.deviceId(), call.request.queryParameters["profile"].orEmpty(), this)
                }

                // MB Books' extensions reach their sites through here (see Tunnel and Solver).
                webSocket("/books/tunnel") {
                    tunnel.serve(call.deviceId(), this)
                }
                post("/books/solve") {
                    val url = call.receive<SolveRequest>().url
                    try {
                        call.respond(solver.solve(url))
                    } catch (_: Solver.NotRunning) {
                        call.respond(HttpStatusCode.ServiceUnavailable, ApiError("FlareSolverr isn't running on this server"))
                    } catch (e: IOException) {
                        call.respond(HttpStatusCode.BadGateway, ApiError(e.message ?: "The check couldn't be passed"))
                    }
                }

                securityRoutes(access)
                profileRoutes(access, music)
                syncRoutes(access, music, jsonFormat)

                get("/relay") { relay.serve(call) }
                // An album's moving cover, when the cover finder runs here (see Covers).
                get("/music/cover") {
                    val asked = call.request.queryParameters
                    try {
                        val found = covers.find(asked["artist"].orEmpty(), asked["album"].orEmpty())
                        if (found == null) call.respond(HttpStatusCode.NotFound, ApiError("No moving cover")) else call.respond(found)
                    } catch (_: Covers.NotRunning) {
                        call.respond(HttpStatusCode.ServiceUnavailable, ApiError("The cover finder isn't running on this server"))
                    } catch (_: IOException) {
                        call.respond(HttpStatusCode.BadGateway, ApiError("The cover finder isn't answering right now"))
                    }
                }
            }
        }
    }
}
