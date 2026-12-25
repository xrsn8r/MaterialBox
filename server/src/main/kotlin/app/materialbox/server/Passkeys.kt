package app.materialbox.server

import com.yubico.webauthn.AssertionRequest
import com.yubico.webauthn.CredentialRepository
import com.yubico.webauthn.FinishAssertionOptions
import com.yubico.webauthn.FinishRegistrationOptions
import com.yubico.webauthn.RegisteredCredential
import com.yubico.webauthn.RelyingParty
import com.yubico.webauthn.StartAssertionOptions
import com.yubico.webauthn.StartRegistrationOptions
import com.yubico.webauthn.data.AuthenticatorSelectionCriteria
import com.yubico.webauthn.data.AuthenticatorTransport
import com.yubico.webauthn.data.ByteArray as Bytes
import com.yubico.webauthn.data.PublicKeyCredential
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions
import com.yubico.webauthn.data.PublicKeyCredentialDescriptor
import com.yubico.webauthn.data.RelyingPartyIdentity
import com.yubico.webauthn.data.ResidentKeyRequirement
import com.yubico.webauthn.data.UserIdentity
import com.yubico.webauthn.data.UserVerificationRequirement
import java.util.Optional
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.putJsonObject

/**
 * Passkey sign-in (WebAuthn). There is one account, so every passkey belongs to the same user. The
 * device always checks who is using it (fingerprint, face or PIN), and a passkey only answers to
 * [domain], which is what makes it useless to a look-alike site.
 *
 * Each attempt starts with a challenge that works once and lasts [TTL_MS]; those live in memory.
 */
class Passkeys(private val store: Store, domain: String?, private val clock: () -> Long = System::currentTimeMillis) {
    val domain: String = domain.orEmpty().trim().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore(':').lowercase().ifEmpty { "localhost" }

    private sealed interface Pending { val expiresAt: Long }
    private class Adding(val options: PublicKeyCredentialCreationOptions, val device: String, override val expiresAt: Long) : Pending
    private class SigningIn(val request: AssertionRequest, override val expiresAt: Long) : Pending

    private val pending = LinkedHashMap<String, Pending>()

    private val rp: RelyingParty = RelyingParty.builder()
        .identity(RelyingPartyIdentity.builder().id(this.domain).name("MaterialBox").build())
        .credentialRepository(Repository())
        .origins((if (this.domain == "localhost") setOf("http://localhost", "https://localhost") else setOf("https://${this.domain}")) + AndroidApp.origins)
        // Only while developing: a real address has exactly one origin.
        .allowOriginPort(this.domain == "localhost")
        .build()

    /** What the browser needs to make a passkey, and the id to finish with. */
    fun startAdding(device: String): Pair<String, JsonObject> {
        val options = rp.startRegistration(
            StartRegistrationOptions.builder()
                .user(UserIdentity.builder().name(USER).displayName(USER).id(userHandle()).build())
                .authenticatorSelection(
                    AuthenticatorSelectionCriteria.builder()
                        .residentKey(ResidentKeyRequirement.REQUIRED)
                        .userVerification(UserVerificationRequirement.REQUIRED)
                        .build()
                )
                .timeout(TTL_MS)
                .build()
        )
        return remember(Adding(options, device, clock() + TTL_MS)) to publicKey(options.toCredentialsCreateJson())
    }

    /** Checks and stores the new passkey. Throws [IllegalArgumentException] when it isn't right. */
    fun finishAdding(id: String, device: String, credential: JsonObject, name: String) {
        val adding = take(id) as? Adding
        require(adding != null && adding.device == device) { EXPIRED }
        val result = checked {
            rp.finishRegistration(
                FinishRegistrationOptions.builder().request(adding.options)
                    .response(PublicKeyCredential.parseRegistrationResponseJson(essentials(credential, NEW_FIELDS))).build()
            )
        }
        require(store.passkeys().size < MAX_PASSKEYS) { "At most $MAX_PASSKEYS passkeys" }
        store.addPasskey(
            Passkey(
                id = result.keyId.id.base64Url, name = name, publicKey = result.publicKeyCose.base64Url, signCount = result.signatureCount,
                transports = result.keyId.transports.map { t -> t.map(AuthenticatorTransport::getId) }.orElse(emptyList()),
                createdAt = clock(), lastUsed = 0,
            )
        )
    }

    fun startSignIn(): Pair<String, JsonObject> {
        val request = rp.startAssertion(
            StartAssertionOptions.builder().userVerification(UserVerificationRequirement.REQUIRED).timeout(TTL_MS).build()
        )
        return remember(SigningIn(request, clock() + TTL_MS)) to publicKey(request.toCredentialsGetJson())
    }

    /** Throws [IllegalArgumentException] unless [credential] answers this attempt's challenge with a known passkey. */
    fun finishSignIn(id: String, credential: JsonObject) {
        val signingIn = requireNotNull(take(id) as? SigningIn) { EXPIRED }
        val result = checked {
            rp.finishAssertion(
                FinishAssertionOptions.builder().request(signingIn.request)
                    .response(PublicKeyCredential.parseAssertionResponseJson(essentials(credential, SIGN_IN_FIELDS))).build()
            )
        }
        require(result.isSuccess && result.isUserVerified) { REFUSED }
        store.passkeyUsed(result.credential.credentialId.base64Url, result.signatureCount, clock())
    }

    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        // The details help nobody but someone poking at it; the server's log has them.
        System.err.println("Passkey refused: ${e.message}")
        throw IllegalArgumentException(REFUSED)
    }

    /** Phones and password apps may add fields the library doesn't know, which it would refuse. Only what gets checked is passed on. */
    private fun essentials(credential: JsonObject, fields: Set<String>): String = buildJsonObject {
        for (key in listOf("id", "rawId", "type")) credential[key]?.let { put(key, it) }
        put("response", JsonObject(credential.getValue("response").jsonObject.filter { (key, value) -> key in fields && value !is JsonNull }))
        putJsonObject("clientExtensionResults") {}
    }.toString()

    /** The browser gets the part inside "publicKey". */
    private fun publicKey(json: String) = Json.parseToJsonElement(json).jsonObject.getValue("publicKey").jsonObject

    @Synchronized private fun remember(p: Pending): String {
        val now = clock()
        pending.values.removeIf { it.expiresAt <= now }
        // Anyone can start signing in, so the oldest attempts make room instead of filling the memory.
        while (pending.size >= MAX_PENDING) pending.remove(pending.keys.first())
        return Store.randomToken().also { pending[it] = p }
    }

    @Synchronized private fun take(id: String): Pending? = pending.remove(id)?.takeIf { it.expiresAt > clock() }

    /** Random and always the same: it's how a device knows two passkeys are for one account. */
    private fun userHandle(): Bytes = synchronized(store) {
        Bytes.fromBase64Url(store.meta(HANDLE_META) ?: Store.randomToken().also { store.setMeta(HANDLE_META, it) })
    }

    private inner class Repository : CredentialRepository {
        private fun Passkey.registered() = RegisteredCredential.builder()
            .credentialId(Bytes.fromBase64Url(id)).userHandle(userHandle()).publicKeyCose(Bytes.fromBase64Url(publicKey)).signatureCount(signCount).build()

        override fun getCredentialIdsForUsername(username: String): Set<PublicKeyCredentialDescriptor> =
            store.passkeys().map { p ->
                PublicKeyCredentialDescriptor.builder().id(Bytes.fromBase64Url(p.id)).transports(p.transports.map(AuthenticatorTransport::of).toSet()).build()
            }.toSet()

        override fun getUserHandleForUsername(username: String): Optional<Bytes> = Optional.of(userHandle()).filter { username == USER }
        override fun getUsernameForUserHandle(handle: Bytes): Optional<String> = Optional.of(USER).filter { handle == userHandle() }
        override fun lookup(credentialId: Bytes, handle: Bytes): Optional<RegisteredCredential> =
            Optional.ofNullable(store.passkeys().firstOrNull { it.id == credentialId.base64Url }?.registered()).filter { handle == userHandle() }

        override fun lookupAll(credentialId: Bytes): Set<RegisteredCredential> =
            store.passkeys().filter { it.id == credentialId.base64Url }.map { it.registered() }.toSet()
    }

    companion object {
        const val TTL_MS = 5 * 60_000L
        const val MAX_PENDING = 200
        const val MAX_PASSKEYS = 20
        const val EXPIRED = "That took too long. Try again."
        const val REFUSED = "That passkey didn't work"
        private const val USER = "MaterialBox"
        private val NEW_FIELDS = setOf("clientDataJSON", "attestationObject", "transports")
        private val SIGN_IN_FIELDS = setOf("clientDataJSON", "authenticatorData", "signature", "userHandle")
        private const val HANDLE_META = "passkey_user"
    }
}
