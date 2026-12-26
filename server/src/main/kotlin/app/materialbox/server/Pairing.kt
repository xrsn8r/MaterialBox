package app.materialbox.server

import java.security.SecureRandom
import java.util.Base64

/**
 * Code sign-in: a TV or computer asks for a short code, shows it, and polls. Any signed-in device
 * (the phone, or the web page) approves the code, which signs the new device in without anyone
 * typing the password on it. Pending codes live only in memory and last [TTL_MS].
 *
 * It works the other way round too: a signed-in phone [offer]s a code, and whoever types it on a new
 * device ([claim]) is signed in. Such a code works once, and only for [OFFER_MS].
 */
class Pairing(private val clock: () -> Long = System::currentTimeMillis) {
    class Pending(val code: String, val secret: String, val deviceName: String, val web: Boolean, val expiresAt: Long, /** A public key of the waiting device, for handing it a secret the server can't read. */ val key: String? = null) {
        @Volatile var approved: LoginResponse? = null
    }

    /** A code shown by the signed-in device [by]. With [direct] typing it is enough; otherwise [by] approves whoever did, to hand it something. */
    class Offer(val code: String, val secret: String, val by: String, val direct: Boolean, val expiresAt: Long) {
        @Volatile var taker: Pending? = null
    }

    private val offers = HashMap<String, Offer>()
    private val byCode = HashMap<String, Pending>()
    private val bySecret = HashMap<String, Pending>()
    private val random = SecureRandom()

    @Synchronized fun start(deviceName: String, web: Boolean = false, key: String? = null): Pending {
        purge()
        require(byCode.size < MAX_PENDING) { "Too many sign-in codes waiting; try again in a few minutes" }
        return add(newCode(), deviceName, web, key)
    }

    private fun add(code: String, deviceName: String, web: Boolean, key: String?): Pending {
        val p = Pending(code, newSecret(), deviceName.ifBlank { "Device" }.take(60), web, clock() + TTL_MS, key)
        byCode[code] = p; bySecret[p.secret] = p
        return p
    }

    private fun newCode(): String {
        var code: String
        do { code = (1..CODE_LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("") } while (code in byCode || code in offers)
        return code
    }
    private fun newSecret() = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    /** A new code for [by] to show. The one it showed before stops working. */
    @Synchronized fun offer(by: String, direct: Boolean): Offer {
        purge()
        withdraw(by)
        require(offers.size < MAX_PENDING) { "Too many sign-in codes waiting; try again in a few minutes" }
        return Offer(newCode(), newSecret(), by, direct, clock() + OFFER_MS).also { offers[it.code] = it }
    }

    /** Ends the code [by] is showing, for instance because that device was signed out. */
    @Synchronized fun withdraw(by: String) { offers.values.removeIf { it.by == by } }

    /** Takes the offered [code] for a new device, or null when nobody shows it (any more). A direct one is signed in with [login]. */
    @Synchronized fun claim(code: String, deviceName: String, web: Boolean, key: String?, login: (Pending) -> LoginResponse): Pending? {
        purge()
        val o = offers[normalize(code)]?.takeIf { it.taker == null } ?: return null
        val p = add(o.code, deviceName, web, key)
        o.taker = p
        if (o.direct) p.approved = login(p)
        return p
    }

    /** The offer that [by] is showing, by its [secret]; its taker is set once somebody typed the code. */
    @Synchronized fun offered(secret: String, by: String): Offer? { purge(); return offers.values.firstOrNull { it.secret == secret && it.by == by } }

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
        offers.values.removeIf { it.expiresAt <= now }
        byCode.values.filter { it.expiresAt <= now }.forEach { byCode.remove(it.code); bySecret.remove(it.secret) }
    }

    companion object {
        /** No 0/O, 1/I/L: easy to read off a TV across the room. */
        const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        const val CODE_LENGTH = 8
        const val TTL_MS = 10 * 60_000L
        const val OFFER_MS = 5 * 60_000L
        const val MAX_PENDING = 50
        fun normalize(input: String) = input.uppercase().filter { it in ALPHABET }
        fun display(code: String) = code.chunked(4).joinToString("-")
    }
}
