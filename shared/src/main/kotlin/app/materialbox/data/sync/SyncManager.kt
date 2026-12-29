package app.materialbox.data.sync

import app.materialbox.data.get
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.NonCancellable
import app.materialbox.common.attempt
import kotlinx.coroutines.flow.Flow
import app.materialbox.data.PrefKey
import app.materialbox.data.PrefStore
import app.materialbox.data.booleanKey
import app.materialbox.data.longKey
import app.materialbox.data.remove
import app.materialbox.data.set
import app.materialbox.data.stringKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

/** The MaterialBox account this phone is signed in to, if any. */
data class SyncAccount(
    val server: String? = null,
    val signedIn: Boolean = false,
    val profileId: String? = null,
    val profileName: String? = null,
    val lastSyncAt: Long = 0,
    val syncing: Boolean = false,
    val error: String? = null,
)

/**
 * Keeps this device's library and settings in step with the MaterialBox sync server (server/).
 * The server is the source of truth: local changes are sent a few seconds after they happen,
 * and other devices' changes are fetched when the app comes to the front.
 */
@OptIn(FlowPreview::class)
class SyncManager(
    private val store: PrefStore,
    /** The app's private files. */
    dir: File,
    /** How this device appears in the account's device list, e.g. "Google Pixel 9 Pro". */
    private val deviceName: () -> String,
    http: OkHttpClient,
    private val json: Json,
    private val scope: CoroutineScope,
    /** Called after a sync changed the addon list, so missing addon manifests can be fetched. */
    private val onAddonsChanged: suspend () -> Unit = {},
) {
    private val serverKey = stringKey("sync_server")
    private val tokenKey = stringKey("sync_token")
    private val profileKey = stringKey("sync_profile")
    private val profileNameKey = stringKey("sync_profile_name")
    private val sinceProfileKey = longKey("sync_since_profile")
    private val sinceAccountKey = longKey("sync_since_account")
    private val lastSyncKey = longKey("sync_last")
    private val codecKey = longKey("sync_codec")
    private val profilesKey = stringKey("sync_profiles")
    private val askKey = booleanKey("sync_ask_profile")
    private val passkeyLaterKey = longKey("sync_passkey_later")

    private val _state = MutableStateFlow(SyncAccount())
    val state: StateFlow<SyncAccount> = _state
    private val _hasPasskey = MutableStateFlow<Boolean?>(null)
    /** Whether the account has a passkey yet. Null while that isn't known. */
    val hasPasskey: StateFlow<Boolean?> = _hasPasskey
    /** Whether to ask for one now: not for a week after "Later". */
    val askForPasskey: Flow<Boolean> =
        combine(_hasPasskey, store.data) { has, prefs -> has == false && System.currentTimeMillis() >= (prefs[passkeyLaterKey] ?: 0) }.distinctUntilChanged()
    private val lock = Mutex()
    private var pending: Job? = null
    private val api = SyncApi(http, json)
    private val files = SyncFiles(File(dir, "sync"), json)

    init {
        scope.launch {
            val prefs = store.data.first()
            publish(prefs)
            // Sync a few seconds after anything synced changes on this device.
            val owned = SyncCodec.ownedPrefs(SyncScope.PROFILE) + SyncCodec.ownedPrefs(SyncScope.ACCOUNT)
            store.data
                .map { p -> p.filterKeys { it in owned } }
                .distinctUntilChanged()
                .drop(1)
                .debounce(3_000)
                .collect { if (_state.value.signedIn) requestChangeSync() }
        }
    }

    private fun publish(prefs: Map<String, Any>, syncing: Boolean = _state.value.syncing, error: String? = _state.value.error) {
        _state.value = SyncAccount(
            server = prefs[serverKey],
            signedIn = prefs[tokenKey] != null,
            profileId = prefs[profileKey],
            profileName = prefs[profileNameKey],
            lastSyncAt = prefs[lastSyncKey] ?: 0,
            syncing = syncing,
            error = error,
        )
    }

    suspend fun askForPasskeyLater() = store.edit { it[passkeyLaterKey] = System.currentTimeMillis() + PASSKEY_LATER_MS }

    /** Asked after a sync until there is a passkey; a server too old to know about them says nothing. */
    private suspend fun checkPasskey(server: String) {
        if (_hasPasskey.value == true) return
        attempt { ways(server) }.onSuccess { ways ->
            // One may have been added, or the account signed out, while the question was on its way.
            _hasPasskey.update { known -> if (known == true || !_state.value.signedIn || _state.value.server != server) known else ways.passkeys }
        }
    }

    private suspend fun ways(server: String): SignInWays = api.read(SignInWays.serializer(), api.call("GET", "$server/api/auth"))

    /** How the account this device is signed in to can be confirmed. */
    suspend fun signInWays(): SignInWays = ways(checkNotNull(_state.value.server))

    // Passkeys. `ask` shows this device's own prompt: it gets the server's options and returns the answer, both as JSON.

    private suspend fun startPasskey(url: String, token: String? = null): PasskeyStart = api.read(PasskeyStart.serializer(), api.call("POST", url, token))
    private fun answer(text: String) = json.parseToJsonElement(text).jsonObject

    /** Signs in with a passkey. Returns the profiles to choose from. */
    suspend fun signInWithPasskey(serverInput: String, ask: suspend (String) -> String): List<SyncProfile> {
        val server = normalizeServer(serverInput)
        val ways = try { ways(server) } catch (e: SyncException) { throw if (e.code == 404) SyncException("Update your sync server to sign in with a passkey.") else e }
        if (!ways.passkeys) throw SyncException("This account has no passkey yet. Sign in another way first, then add one.")
        val start = startPasskey("$server/api/passkeys/login/start")
        val body = PasskeyLoginBody(start.id, answer(ask(start.publicKey.toString())), deviceName(), web = false)
        return finishSignIn(server, api.read(LoginReply.serializer(), api.call("POST", "$server/api/passkeys/login/finish", body = api.body(PasskeyLoginBody.serializer(), body))))
    }

    /** Adds a passkey made by this device. Throws with code [CONFIRM] when it has to be confirmed first that it's the owner. */
    suspend fun addPasskey(ask: suspend (String) -> String) {
        val start = api.read(PasskeyStart.serializer(), authed("POST", "/api/passkeys/add/start"))
        val body = PasskeyAddBody(start.id, answer(ask(start.publicKey.toString())), deviceName().take(40))
        authed("POST", "/api/passkeys/add/finish", api.body(PasskeyAddBody.serializer(), body))
        _hasPasskey.value = true
    }

    /** [code] is a recovery code, or one made on the server itself. */
    suspend fun confirmOwner(code: String) { authed("POST", "/api/confirm", api.body(ConfirmBody.serializer(), ConfirmBody(code))) }

    suspend fun confirmOwnerWithPasskey(ask: suspend (String) -> String) {
        val start = startPasskey("${checkNotNull(_state.value.server)}/api/passkeys/login/start")
        authed("POST", "/api/confirm/passkey", api.body(PasskeyConfirmBody.serializer(), PasskeyConfirmBody(start.id, answer(ask(start.publicKey.toString())))))
    }

    /** Asks the server for a sign-in code to show; approve it from a signed-in device. */
    suspend fun startCodeSignIn(serverInput: String): SignInCode {
        val server = normalizeServer(serverInput)
        val reply = api.call("POST", "$server/api/pair/start", body = api.body(PairStartBody.serializer(), PairStartBody(deviceName())))
            .let { api.read(PairCodeReply.serializer(), it) }
        return SignInCode(server, reply.code, reply.secret, System.currentTimeMillis() + reply.expiresInSeconds * 1000, reply.intervalSeconds * 1000L)
    }

    /**
     * Checks on [code]: null while it waits for approval, the profiles once approved (this device
     * is then signed in). Throws when the code has expired.
     */
    suspend fun pollCodeSignIn(code: SignInCode): List<SyncProfile>? {
        val (status, text) = api.raw("POST", code.server + "/api/pair/poll", body = api.body(PairSecretBody.serializer(), PairSecretBody(code.secret)))
        return when (status) {
            200 -> finishSignIn(code.server, api.read(LoginReply.serializer(), text))
            202, 429 -> null
            410 -> throw SyncException(CODE_EXPIRED)
            else -> throw api.failure(status, text)
        }
    }

    /** Waits until [code] is approved and returns the profiles. Keeps trying through lost connections; throws once the code has expired. */
    suspend fun awaitCodeSignIn(code: SignInCode): List<SyncProfile> {
        while (System.currentTimeMillis() < code.expiresAt) {
            delay(code.intervalMs)
            attempt { pollCodeSignIn(code) }
                .onSuccess { if (it != null) return it }
                .onFailure { if (it.message == CODE_EXPIRED) throw it }
        }
        throw SyncException(CODE_EXPIRED)
    }

    /** A code for this signed-in device to show. Typing it on a new device signs that one in, once. */
    suspend fun offerCode(): SignInCode {
        val server = checkNotNull(_state.value.server)
        val reply = try { api.read(PairCodeReply.serializer(), authed("POST", "/api/pair/offer", api.body(PairOfferBody.serializer(), PairOfferBody(direct = true)))) } catch (e: SyncException) { throw tooOld(e) }
        return SignInCode(server, reply.code, reply.secret, System.currentTimeMillis() + reply.expiresInSeconds * 1000, reply.intervalSeconds * 1000L)
    }

    /** Waits until somebody typed the offered [code] and returns the name of their device. Throws once it has expired. */
    suspend fun awaitTyped(code: SignInCode): String {
        while (System.currentTimeMillis() < code.expiresAt) {
            delay(code.intervalMs)
            val (status, text) = attempt { api.raw("POST", code.server + "/api/pair/offered", store.data.first()[tokenKey], api.body(PairSecretBody.serializer(), PairSecretBody(code.secret))) }.getOrNull() ?: continue
            when (status) {
                200 -> return api.read(PairInfoReply.serializer(), text).deviceName
                202, 429 -> continue
                410 -> break
                else -> throw api.failure(status, text)
            }
        }
        throw SyncException(CODE_EXPIRED)
    }

    /** Signs in with the code [typed] from a phone's screen. Returns the profiles to choose from. */
    suspend fun signInWithCode(serverInput: String, typed: String): List<SyncProfile> {
        val server = normalizeServer(serverInput)
        val reply = try {
            api.read(PairCodeReply.serializer(), api.call("POST", "$server/api/pair/claim", body = api.body(PairClaimBody.serializer(), PairClaimBody(typed, deviceName()))))
        } catch (e: SyncException) { throw tooOld(e) }
        // MB Music's codes also wait for that phone, for as long as it shows them.
        return awaitCodeSignIn(SignInCode(server, reply.code, reply.secret, System.currentTimeMillis() + 60_000, reply.intervalSeconds * 1000L))
    }

    /** Signs in with a [code] from MB Music on the same phone, as the [profile] that's open there. A locked one needs its [pin]. */
    suspend fun joinWithCode(serverInput: String, code: String, profile: String, pin: String) {
        val all = signInWithCode(serverInput, code)
        val same = all.firstOrNull { it.id == profile } ?: return
        if (same.locked) {
            val problem = when (checkPin(same.id, pin)) {
                PinResult.OK -> null
                PinResult.WRONG -> "Wrong PIN"
                PinResult.TOO_MANY -> "Too many tries. Wait a minute."
                PinResult.OFFLINE -> "Can't check the PIN without a connection"
            }
            if (problem != null) { signOut(); throw SyncException(problem) }
        }
        if (_state.value.profileId != same.id) useProfile(same, keepLocal = true)
    }

    private fun tooOld(e: SyncException) = if (e.code == 404) SyncException("Update your sync server first, then try again.") else e

    /** The name of the device waiting with [code] (approve it with [approveDeviceCode]). */
    suspend fun lookupDeviceCode(code: String): String =
        api.read(PairInfoReply.serializer(), authed("POST", "/api/pair/lookup", api.body(PairCodeBody.serializer(), PairCodeBody(code)))).deviceName

    /** Signs in the device waiting with [code]. */
    suspend fun approveDeviceCode(code: String) {
        authed("POST", "/api/pair/approve", api.body(PairCodeBody.serializer(), PairCodeBody(code)))
    }

    private suspend fun finishSignIn(server: String, reply: LoginReply): List<SyncProfile> = withContext(NonCancellable) {
        // Not while a sync is still finishing: it would note its changes as sent, but to the earlier server.
        lock.withLock {
            // What another server (or this one, before it was reset) agreed on says nothing about this account.
            val before = store.data.first()
            val fresh = before[serverKey] != server || reply.profiles.none { it.id == before[profileKey] }
            if (fresh) files.clear()
            store.edit {
                if (fresh) { it.remove(sinceAccountKey); it.remove(profileKey); it.remove(profileNameKey) }
                it[serverKey] = server
                it[tokenKey] = reply.token
                it[profilesKey] = json.encodeToString(ListSerializer(SyncProfile.serializer()), reply.profiles)
            }
        }
        // One profile: use it straight away. Several: the caller asks which.
        if (reply.profiles.size == 1) useProfile(reply.profiles.single(), keepLocal = true)
        publish(store.data.first())
        reply.profiles
    }

    /**
     * Makes [profile] the active one. [keepLocal] uploads what's on this device into it (first
     * sign-in), unless that belongs to another profile. Otherwise the profile in use is put aside, with any changes that haven't been sent,
     * and [profile] comes back as it was left here; both also work without a connection.
     */
    suspend fun useProfile(profile: SyncProfile, keepLocal: Boolean) = useProfile(profile, keepLocal, keepOld = true)

    private suspend fun useProfile(profile: SyncProfile, keepLocal: Boolean, keepOld: Boolean) {
        lock.withLock {
            withContext(NonCancellable) {
                val prefs = store.data.first()
                val current = prefs[profileKey]
                val owned = SyncCodec.ownedPrefs(SyncScope.PROFILE)
                val switching = current != profile.id && (!keepLocal || current != null)
                if (switching && current != null) {
                    if (keepOld) files.park(current, prefs.filterKeys { it in owned }, prefs[sinceProfileKey] ?: 0, prefs[codecKey] ?: 0)
                    else files.forget(current)
                }
                val back = if (switching) files.parked(profile.id) else null
                // Emptied first: if the app is killed in between, one profile's snapshot must never be
                // compared with another's library, or everything missing would be deleted on the server.
                files.saveSnapshot(SyncScope.PROFILE, emptyMap())
                store.edit { p ->
                    if (switching) {
                        owned.forEach { p.remove(it) }
                        back?.let { p.putAll(files.prefs(it)) }
                    }
                    p[profileKey] = profile.id
                    p[profileNameKey] = profile.name
                    // A newer version may know settings that were skipped when it was put aside.
                    p[sinceProfileKey] = back?.takeIf { it.codec == SyncCodec.VERSION }?.since ?: 0L
                }
                back?.let { files.saveSnapshot(SyncScope.PROFILE, files.snapshot(it)); files.forget(profile.id) }
                publish(store.data.first())
            }
        }
        requestSync(0)
    }

    suspend fun profiles(): List<SyncProfile> {
        val raw = authed("GET", "/api/profiles")
        val list = api.read(ListSerializer(SyncProfile.serializer()), raw)
        store.edit { it[profilesKey] = raw }
        return list
    }

    /** The account's profiles as last fetched (works offline); empty when signed out. */
    val cachedProfiles: Flow<List<SyncProfile>> = store.data.map { p ->
        p[profilesKey]?.let { runCatching { api.read(ListSerializer(SyncProfile.serializer()), it) }.getOrNull() }.orEmpty()
    }

    /** Whether to show "Who's watching?" when the app starts (with more than one profile). */
    val askAtLaunch: Flow<Boolean> = store.data.map { it[askKey] ?: true }
    suspend fun setAskAtLaunch(on: Boolean) { store.edit { it[askKey] = on } }

    enum class PinResult { OK, WRONG, TOO_MANY, OFFLINE }

    /** Checks a locked profile's PIN with the server. */
    suspend fun checkPin(profileId: String, pin: String): PinResult = try {
        authed("POST", "/api/profiles/$profileId/unlock", api.body(PinBody.serializer(), PinBody(pin)))
        PinResult.OK
    } catch (e: SyncException) {
        when {
            e.message == "Wrong PIN" -> PinResult.WRONG
            e.code == 429 -> PinResult.TOO_MANY
            else -> PinResult.OFFLINE
        }
    } catch (_: IOException) { PinResult.OFFLINE }

    /** Sends the current profile's changes if it can, then changes to [profile]. */
    suspend fun switchTo(profile: SyncProfile) {
        if (profile.id == _state.value.profileId) return
        attempt { syncNow() }
        useProfile(profile, keepLocal = false)
    }

    suspend fun createProfile(name: String, color: Long, avatar: String? = null): SyncProfile =
        saveProfile("POST", "/api/profiles", ProfileBody(name, color, avatar.orEmpty()))

    /** Changes a profile's name and picture on every device. */
    suspend fun updateProfile(id: String, name: String, color: Long, avatar: String?): SyncProfile {
        val saved = saveProfile("PATCH", "/api/profiles/$id", ProfileBody(name, color, avatar.orEmpty()))
        store.edit { if (it[profileKey] == id) it[profileNameKey] = saved.name }
        publish(store.data.first())
        return saved
    }

    /** An empty character means the first letter; leaving it out would keep the one before. */
    private suspend fun saveProfile(method: String, path: String, body: ProfileBody): SyncProfile {
        val saved = api.read(SyncProfile.serializer(), authed(method, path, api.body(ProfileBody.serializer(), body)))
        attempt { profiles() }
        if (!body.avatar.isNullOrEmpty() && saved.avatar == null) throw SyncException("Update your sync server to use characters. The rest was saved.")
        return saved
    }

    suspend fun devices(): List<SyncDevice> = authed("GET", "/api/devices").let { api.read(ListSerializer(SyncDevice.serializer()), it) }

    suspend fun removeDevice(id: String) { authed("DELETE", "/api/devices/$id") }

    /** Signs this phone out. Its library stays on the phone. */
    suspend fun signOut() {
        pending?.cancel()
        attempt { authed("POST", "/api/logout") }
        lock.withLock { withContext(NonCancellable) { forgetSignIn() } }
    }

    private suspend fun forgetSignIn() {
        store.edit { prefs ->
            prefs.remove(tokenKey); prefs.remove(profileKey); prefs.remove(profileNameKey)
            prefs.remove(sinceProfileKey); prefs.remove(sinceAccountKey); prefs.remove(lastSyncKey); prefs.remove(profilesKey)
        }
        files.clear()
        _hasPasskey.value = null
        _state.value = SyncAccount(server = _state.value.server)
    }

    /** Server address and device token for the live connection; null when not signed in. */
    suspend fun liveCredentials(): Pair<String, String>? {
        val prefs = store.data.first()
        val server = prefs[serverKey] ?: return null
        val token = prefs[tokenKey] ?: return null
        return server to token
    }

    private var lastAutoSyncAt = 0L
    /** A sync is talking to the server. What changes meanwhile may have missed it, so it runs again after [again] ms. */
    private var inFlight = false
    private var again: Long? = null

    /**
     * Sync after a change on this device, at most once a minute. While watching, progress is saved
     * every few seconds; syncing each save kept the radio awake for the whole episode.
     * [flush] sends anything still waiting when the app goes to the background.
     */
    @Synchronized
    private fun requestChangeSync() {
        if (inFlight) again = minOf(again ?: AUTO_SYNC_GAP_MS, AUTO_SYNC_GAP_MS)
        else if (pending?.isActive != true) requestSync((lastAutoSyncAt + AUTO_SYNC_GAP_MS - System.currentTimeMillis()).coerceAtLeast(500))
    }

    /** Sends waiting changes now, e.g. when the app leaves the screen. */
    @Synchronized
    fun flush() {
        if (pending?.isActive == true) requestSync(0)
    }

    /** Syncs soon (changes made in quick succession go together). A sync that's already under way is left to finish. */
    @Synchronized
    fun requestSync(delayMs: Long = 500) {
        if (!_state.value.signedIn) return
        if (inFlight) { again = minOf(again ?: delayMs, delayMs); return }
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            while (true) {
                begin()
                var next: Long? = null
                try { attempt { syncNow() } } finally { next = end() }
                delay(next ?: break)
            }
        }
    }

    @Synchronized private fun begin() { inFlight = true; again = null; lastAutoSyncAt = System.currentTimeMillis() }
    @Synchronized private fun end(): Long? {
        inFlight = false
        if (again == null) pending = null
        return again.also { again = null }
    }

    /** Sends this phone's changes and fetches everyone else's, for the account and the profile. */
    suspend fun syncNow() = lock.withLock {
        val prefs0 = store.data.first()
        val profile = prefs0[profileKey] ?: return@withLock
        publish(prefs0, syncing = true)
        try {
            syncScope(SyncScope.ACCOUNT, "_account", sinceAccountKey)
            syncScope(SyncScope.PROFILE, profile, sinceProfileKey)
            store.edit { it[lastSyncKey] = System.currentTimeMillis(); it[codecKey] = SyncCodec.VERSION }
            publish(store.data.first(), syncing = false, error = null)
            _state.value.server?.let { server -> scope.launch { checkPasskey(server) } }
        } catch (e: SyncException) {
            if (e.message == UNAUTHORIZED) {
                // Signed out from another device (or the server was reset): forget the sign-in.
                store.edit { it.remove(tokenKey) }
            }
            if (e.message == NO_SUCH_PROFILE) {
                // The profile was deleted (e.g. on the web page): move to another one.
                scope.launch { attempt { profiles().let { all -> all.firstOrNull { !it.locked } ?: all.firstOrNull() }?.let { useProfile(it, keepLocal = false, keepOld = false) } } }
            }
            publish(store.data.first(), syncing = false, error = e.message)
            throw e
        } catch (e: IOException) {
            publish(store.data.first(), syncing = false, error = "Couldn't reach the sync server")
            throw e
        } catch (e: Exception) {
            // Cancelled, or something unexpected: never leave it saying "syncing".
            _state.update { it.copy(syncing = false) }
            throw e
        }
    }

    private suspend fun syncScope(scope: SyncScope, remote: String, sinceKey: PrefKey<Long>) {
        val prefs = store.data.first()
        val snapshot = files.snapshot(scope).filterKeys { SyncCodec.knows(it.kind, it.key, scope) }
        val current = SyncCodec.records(prefs, scope, json)
        val outgoing = SyncDiff.localChanges(current, snapshot, System.currentTimeMillis()).filterNot(SyncCodec::isStrayDeletion)
        var since = if ((prefs[codecKey] ?: 0) < SyncCodec.VERSION) 0 else prefs[sinceKey] ?: 0
        val pulled = mutableListOf<SyncRecord>()
        // Send in chunks; keep asking while the server says there's more.
        val chunks = outgoing.chunked(500).ifEmpty { listOf(emptyList()) }
        var index = 0
        while (true) {
            val chunk = chunks.getOrElse(index) { emptyList() }
            val reply = authed("POST", "/api/sync", api.body(SyncBody.serializer(), SyncBody(remote, since, chunk)))
                .let { api.read(SyncReply.serializer(), it) }
            if (reply.seq < since) {
                // The server started over (its data was reset), so nothing it once agreed on counts any more.
                files.saveSnapshot(scope, emptyMap())
                store.edit { it[sinceKey] = 0L }
                return syncScope(scope, remote, sinceKey)
            }
            pulled += reply.changes.filter { SyncCodec.knows(it.kind, it.key, scope) }
            since = reply.seq
            index++
            if (index >= chunks.size && !reply.more) break
        }
        val nextSnapshot = SyncDiff.nextSnapshot(snapshot, outgoing, pulled)
        // Apply only what came from elsewhere (our own pushes are already on the phone).
        val ours = outgoing.associateBy { SyncCodec.Id(it.kind, it.key) }
        val foreign = pulled.filterNot(SyncCodec::isStrayDeletion).filter { r -> ours[SyncCodec.Id(r.kind, r.key)]?.let { it.updatedAt != r.updatedAt || it.deleted != r.deleted } ?: true }
        var changed = emptySet<String>()
        // Both or neither: applied changes missing from the snapshot would be sent back as our own.
        withContext(NonCancellable) {
            store.edit { p ->
                if (foreign.isNotEmpty()) {
                    // Something changed here while the server was answering is newer: it's sent next time.
                    val now = SyncCodec.records(p, scope, json)
                    val theirs = foreign.filter { r -> SyncCodec.Id(r.kind, r.key).let { now[it] == current[it] } }
                    val updates = SyncCodec.apply(p, theirs, scope, json) { id -> nextSnapshot[id]?.updatedAt ?: 0 }
                    for ((name, value) in updates) setPref(p, name, value)
                    changed = updates.keys
                }
                p[sinceKey] = since
            }
            files.saveSnapshot(scope, nextSnapshot)
        }
        if ("addon_urls" in changed) attempt { onAddonsChanged() }
    }

    private fun setPref(p: MutableMap<String, Any>, name: String, value: Any?) {
        if (value == null) p.remove(name)
        else p[name] = if (value is Set<*>) value.map { it.toString() }.toSet() else value
    }

    private suspend fun authed(method: String, path: String, body: String? = null): String {
        val prefs = store.data.first()
        val server = prefs[serverKey] ?: throw SyncException("Not signed in")
        val token = prefs[tokenKey] ?: throw SyncException("Not signed in")
        return api.call(method, server + path, token, body)
    }

    companion object {
        private const val AUTO_SYNC_GAP_MS = 60_000L
        const val NO_SUCH_PROFILE = "No such profile"
        const val CODE_EXPIRED = "This code has expired. Get a new one."
        const val UNAUTHORIZED = "Signed out of the sync server. Sign in again."

        /** "sync.example.com" → "https://sync.example.com" (no trailing slash). */
        fun normalizeServer(input: String): String {
            val t = input.trim().trimEnd('/')
            require(t.isNotEmpty()) { "Enter your server's address" }
            return if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
        }

        /** Preference names that must never leave the phone (sign-in state). */
        val PRIVATE_PREFS = setOf("sync_server", "sync_token", "sync_profile", "sync_profile_name", "sync_since_profile", "sync_since_account", "sync_last", "sync_profiles", "sync_ask_profile", "sync_codec", "sync_passkey_later")
        /** The HTTP status for "confirm it's you first". */
        const val CONFIRM = 428
        private const val PASSKEY_LATER_MS = 7 * 24 * 3600_000L

        /** The page to set up a passkey on (it opens at the right place after signing in). */
        fun passkeyPage(server: String) = "$server/#security"
        /** The page to approve a device's sign-in code on. */
        fun approvePage(server: String) = "$server/#pair"
    }
}
