package app.materialbox.data.sync

import app.materialbox.data.get
import kotlinx.serialization.json.jsonObject
import app.materialbox.common.attempt
import app.materialbox.data.set
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.serializer

// Every way to sign in, or to help another device do it: passkeys, and codes typed or approved on another screen.

internal suspend fun SyncManager.ways(server: String): SignInWays = api.read(SignInWays.serializer(), api.call("GET", "$server/api/auth"))

/** How the account this device is signed in to can be confirmed. */
suspend fun SyncManager.signInWays(): SignInWays = ways(checkNotNull(state.value.server))

// Passkeys. `ask` shows this device's own prompt: it gets the server's options and returns the answer, both as JSON.

private suspend fun SyncManager.startPasskey(url: String, token: String? = null): PasskeyStart = api.read(PasskeyStart.serializer(), api.call("POST", url, token))
private fun SyncManager.answer(text: String) = json.parseToJsonElement(text).jsonObject

/** Signs in with a passkey. Returns the profiles to choose from. */
suspend fun SyncManager.signInWithPasskey(serverInput: String, ask: suspend (String) -> String): List<SyncProfile> {
    val server = SyncManager.normalizeServer(serverInput)
    val ways = try { ways(server) } catch (e: SyncException) { throw if (e.code == 404) SyncException("Update your sync server to sign in with a passkey.") else e }
    if (!ways.passkeys) throw SyncException("This account has no passkey yet. Sign in another way first, then add one.")
    val start = startPasskey("$server/api/passkeys/login/start")
    val body = PasskeyLoginBody(start.id, answer(ask(start.publicKey.toString())), deviceName(), web = false)
    return finishSignIn(server, api.read(LoginReply.serializer(), api.call("POST", "$server/api/passkeys/login/finish", body = api.body(PasskeyLoginBody.serializer(), body))))
}

/** Adds a passkey made by this device. Throws with code [SyncManager.CONFIRM] when it has to be confirmed first that it's the owner. */
suspend fun SyncManager.addPasskey(ask: suspend (String) -> String) {
    val start = api.read(PasskeyStart.serializer(), authed("POST", "/api/passkeys/add/start"))
    val body = PasskeyAddBody(start.id, answer(ask(start.publicKey.toString())), deviceName().take(40))
    authed("POST", "/api/passkeys/add/finish", api.body(PasskeyAddBody.serializer(), body))
    passkeyAdded()
}

/** [code] is a recovery code, or one made on the server itself. */
suspend fun SyncManager.confirmOwner(code: String) { authed("POST", "/api/confirm", api.body(ConfirmBody.serializer(), ConfirmBody(code))) }

suspend fun SyncManager.confirmOwnerWithPasskey(ask: suspend (String) -> String) {
    val start = startPasskey("${checkNotNull(state.value.server)}/api/passkeys/login/start")
    authed("POST", "/api/confirm/passkey", api.body(PasskeyConfirmBody.serializer(), PasskeyConfirmBody(start.id, answer(ask(start.publicKey.toString())))))
}

/** Asks the server for a sign-in code to show; approve it from a signed-in device. */
suspend fun SyncManager.startCodeSignIn(serverInput: String): SignInCode {
    val server = SyncManager.normalizeServer(serverInput)
    val reply = api.call("POST", "$server/api/pair/start", body = api.body(PairStartBody.serializer(), PairStartBody(deviceName())))
        .let { api.read(PairCodeReply.serializer(), it) }
    return SignInCode(server, reply.code, reply.secret, System.currentTimeMillis() + reply.expiresInSeconds * 1000, reply.intervalSeconds * 1000L)
}

/**
 * Checks on [code]: null while it waits for approval, the profiles once approved (this device
 * is then signed in). Throws when the code has expired.
 */
suspend fun SyncManager.pollCodeSignIn(code: SignInCode): List<SyncProfile>? {
    val (status, text) = api.raw("POST", code.server + "/api/pair/poll", body = api.body(PairSecretBody.serializer(), PairSecretBody(code.secret)))
    return when (status) {
        200 -> finishSignIn(code.server, api.read(LoginReply.serializer(), text))
        202, 429 -> null
        410 -> throw SyncException(SyncManager.CODE_EXPIRED)
        else -> throw api.failure(status, text)
    }
}

/** Waits until [code] is approved and returns the profiles. Keeps trying through lost connections; throws once the code has expired. */
suspend fun SyncManager.awaitCodeSignIn(code: SignInCode): List<SyncProfile> {
    while (System.currentTimeMillis() < code.expiresAt) {
        delay(code.intervalMs)
        attempt { pollCodeSignIn(code) }
            .onSuccess { if (it != null) return it }
            .onFailure { if (it.message == SyncManager.CODE_EXPIRED) throw it }
    }
    throw SyncException(SyncManager.CODE_EXPIRED)
}

/** A code for this signed-in device to show. Typing it on a new device signs that one in, once. */
suspend fun SyncManager.offerCode(): SignInCode {
    val server = checkNotNull(state.value.server)
    val reply = try { api.read(PairCodeReply.serializer(), authed("POST", "/api/pair/offer", api.body(PairOfferBody.serializer(), PairOfferBody(direct = true)))) } catch (e: SyncException) { throw tooOld(e) }
    return SignInCode(server, reply.code, reply.secret, System.currentTimeMillis() + reply.expiresInSeconds * 1000, reply.intervalSeconds * 1000L)
}

/** Waits until somebody typed the offered [code] and returns the name of their device. Throws once it has expired. */
suspend fun SyncManager.awaitTyped(code: SignInCode): String {
    while (System.currentTimeMillis() < code.expiresAt) {
        delay(code.intervalMs)
        val (status, text) = attempt { api.raw("POST", code.server + "/api/pair/offered", liveCredentials()?.second, api.body(PairSecretBody.serializer(), PairSecretBody(code.secret))) }.getOrNull() ?: continue
        when (status) {
            200 -> return api.read(PairInfoReply.serializer(), text).deviceName
            202, 429 -> continue
            410 -> break
            else -> throw api.failure(status, text)
        }
    }
    throw SyncException(SyncManager.CODE_EXPIRED)
}

/** Signs in with the code [typed] from a phone's screen. Returns the profiles to choose from. */
suspend fun SyncManager.signInWithCode(serverInput: String, typed: String): List<SyncProfile> {
    val server = SyncManager.normalizeServer(serverInput)
    val reply = try {
        api.read(PairCodeReply.serializer(), api.call("POST", "$server/api/pair/claim", body = api.body(PairClaimBody.serializer(), PairClaimBody(typed, deviceName()))))
    } catch (e: SyncException) { throw tooOld(e) }
    // MB Music's codes also wait for that phone, for as long as it shows them.
    return awaitCodeSignIn(SignInCode(server, reply.code, reply.secret, System.currentTimeMillis() + 60_000, reply.intervalSeconds * 1000L))
}

/** Signs in with a [code] from MB Music on the same phone, as the [profile] that's open there. A locked one needs its [pin]. */
suspend fun SyncManager.joinWithCode(serverInput: String, code: String, profile: String, pin: String) {
    val all = signInWithCode(serverInput, code)
    val same = all.firstOrNull { it.id == profile } ?: return
    if (same.locked) {
        val problem = when (checkPin(same.id, pin)) {
            SyncManager.PinResult.OK -> null
            SyncManager.PinResult.WRONG -> "Wrong PIN"
            SyncManager.PinResult.TOO_MANY -> "Too many tries. Wait a minute."
            SyncManager.PinResult.OFFLINE -> "Can't check the PIN without a connection"
        }
        if (problem != null) { signOut(); throw SyncException(problem) }
    }
    if (state.value.profileId != same.id) useProfile(same, keepLocal = true)
}

private fun tooOld(e: SyncException) = if (e.code == 404) SyncException("Update your sync server first, then try again.") else e

/** The name of the device waiting with [code] (approve it with [approveDeviceCode]). */
suspend fun SyncManager.lookupDeviceCode(code: String): String =
    api.read(PairInfoReply.serializer(), authed("POST", "/api/pair/lookup", api.body(PairCodeBody.serializer(), PairCodeBody(code)))).deviceName

/** Signs in the device waiting with [code]. */
suspend fun SyncManager.approveDeviceCode(code: String) {
    authed("POST", "/api/pair/approve", api.body(PairCodeBody.serializer(), PairCodeBody(code)))
}
