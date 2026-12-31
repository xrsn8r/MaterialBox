package app.materialbox.server

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.application.ApplicationCall
import java.util.concurrent.ConcurrentHashMap

/** Who may do what: signs devices in and out, and knows which of them confirmed lately that it's really the owner. */
internal class Access(val store: Store, val pairing: Pairing, val passkeys: Passkeys, /** Ends its live connections. */ private val end: suspend (device: String) -> Unit) {
    private val confirmed = ConcurrentHashMap<String, Long>()

    /** Signs a new device in. Whoever just proved who they are doesn't have to do it again right away. */
    fun signIn(deviceName: String, web: Boolean, confirm: Boolean): LoginResponse {
        val (device, token) = store.addDevice(deviceName, web)
        if (confirm) confirmed[device.id] = System.currentTimeMillis()
        return LoginResponse(token, device.id, store.profiles())
    }
    fun confirm(device: String) { confirmed[device] = System.currentTimeMillis() }
    fun isConfirmed(device: String) = System.currentTimeMillis() - (confirmed[device] ?: 0) < CONFIRMED_MS
    suspend fun ApplicationCall.needsConfirming(): Boolean {
        confirmed.values.removeIf { System.currentTimeMillis() - it > CONFIRMED_MS }
        if (isConfirmed(deviceId())) return false
        respond(PRECONDITION_REQUIRED, ApiError("Confirm it's you first"))
        return true
    }
    /** Ends every live connection of a device that's signed out. */
    suspend fun kick(device: String) { pairing.withdraw(device); end(device) }
}

/** How long a sign-in or a confirmation counts for the actions that need one. */
const val CONFIRMED_MS = 10 * 60_000L
private val PRECONDITION_REQUIRED = HttpStatusCode(428, "Precondition Required")
internal fun ApplicationCall.deviceId(): String = principal<UserIdPrincipal>()!!.name
