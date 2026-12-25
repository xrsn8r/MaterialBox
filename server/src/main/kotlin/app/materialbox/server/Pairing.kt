package app.materialbox.server

import java.security.SecureRandom
import java.util.Base64

/**
 * Code sign-in: a TV or computer asks for a short code, shows it, and polls. Any signed-in device
 * (the phone, or the web page) approves the code, which signs the new device in without anyone
 * typing the password on it. Pending codes live only in memory and last [TTL_MS].
 */
class Pairing(private val clock: () -> Long = System::currentTimeMillis) {
    class Pending(val code: String, val secret: String, val deviceName: String, val web: Boolean, val expiresAt: Long, /** A public key of the waiting device, for handing it a secret the server can't read. */ val key: String? = null) {
        @Volatile var approved: LoginResponse? = null
    }

    private val byCode = HashMap<String, Pending>()
    private val bySecret = HashMap<String, Pending>()
    private val random = SecureRandom()

    @Synchronized fun start(deviceName: String, web: Boolean = false, key: String? = null): Pending {
        purge()
        require(byCode.size < MAX_PENDING) { "Too many sign-in codes waiting; try again in a few minutes" }
        var code: String
        do { code = (1..CODE_LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("") } while (code in byCode)
        val secret = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        val p = Pending(code, secret, deviceName.ifBlank { "Device" }.take(60), web, clock() + TTL_MS, key)
        byCode[code] = p; bySecret[secret] = p
        return p
    }

    /** A still-waiting request for [code] (typed with or without the dash, any case), or null. */
    @Synchronized fun find(code: String): Pending? {
        purge()
        return byCode[normalize(code)]?.takeIf { it.approved == null }
    }

    /** Marks [code] approved with the new device's sign-in. False when it isn't waiting any more. */
    @Synchronized fun approve(code: String, login: (Pending) -> LoginResponse): Boolean {
        val p = find(code) ?: return false
        p.approved = login(p)
        return true
    }

    sealed interface Poll {
        data object Waiting : Poll
        data object Gone : Poll
        data class Approved(val login: LoginResponse) : Poll
    }

    /** What the waiting device sees. An approval is handed out once, then forgotten. */
    @Synchronized fun poll(secret: String): Poll {
        purge()
        val p = bySecret[secret] ?: return Poll.Gone
        val login = p.approved ?: return Poll.Waiting
        bySecret.remove(p.secret); byCode.remove(p.code)
        return Poll.Approved(login)
    }

    private fun purge() {
        val now = clock()
        byCode.values.filter { it.expiresAt <= now }.forEach { byCode.remove(it.code); bySecret.remove(it.secret) }
    }

    companion object {
        /** No 0/O, 1/I/L: easy to read off a TV across the room. */
        const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        const val CODE_LENGTH = 8
        const val TTL_MS = 10 * 60_000L
        const val MAX_PENDING = 50
        fun normalize(input: String) = input.uppercase().filter { it in ALPHABET }
        fun display(code: String) = code.chunked(4).joinToString("-")
    }
}
