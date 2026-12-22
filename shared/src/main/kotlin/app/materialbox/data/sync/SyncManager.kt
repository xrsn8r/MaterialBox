package app.materialbox.data.sync

import kotlinx.coroutines.flow.Flow
import app.materialbox.data.PrefKey
import app.materialbox.data.PrefStore
import app.materialbox.data.booleanKey
import app.materialbox.data.get
import app.materialbox.data.longKey
import app.materialbox.data.remove
import app.materialbox.data.set
import app.materialbox.data.stringKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException

@Serializable data class SyncProfile(val id: String, val name: String, val color: Long, val createdAt: Long = 0, val locked: Boolean = false)
@Serializable private data class PinBody(val pin: String)
@Serializable data class SyncDevice(val id: String, val name: String, val createdAt: Long, val lastSeen: Long, val current: Boolean = false)
@Serializable private data class LoginBody(val password: String, val deviceName: String)
@Serializable private data class PairStartBody(val deviceName: String)
@Serializable private data class PairCodeReply(val code: String, val secret: String, val expiresInSeconds: Long, val intervalSeconds: Int)
@Serializable private data class PairSecretBody(val secret: String)
@Serializable private data class PairCodeBody(val code: String)
@Serializable private data class PairInfoReply(val deviceName: String)

/** A code this device is showing, waiting for a signed-in device to approve it. */
data class SignInCode(val server: String, val code: String, val secret: String, val expiresAt: Long, val intervalMs: Long)

@Serializable private data class LoginReply(val token: String, val deviceId: String, val profiles: List<SyncProfile>)
@Serializable private data class SyncBody(val profile: String, val since: Long, val changes: List<SyncRecord>)
@Serializable private data class SyncReply(val seq: Long, val changes: List<SyncRecord>, val more: Boolean)
@Serializable private data class ProfileBody(val name: String? = null, val color: Long? = null)
@Serializable private data class ErrorReply(val error: String)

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

class SyncException(message: String) : IOException(message)

/**
 * Keeps this device's library and settings in step with the MaterialBox sync server (server/).
 * The server is the source of truth: local changes are sent a few seconds after they happen,
 * and other devices' changes are fetched when the app comes to the front.
 */
@OptIn(FlowPreview::class)
class SyncManager(
    private val store: PrefStore,
    /** Where sync snapshots are kept (the app's private files). */
    private val dir: File,
    /** How this device appears in the account's device list, e.g. "Google Pixel 9 Pro". */
    private val deviceName: () -> String,
    private val http: OkHttpClient,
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

    private val _state = MutableStateFlow(SyncAccount())
    val state: StateFlow<SyncAccount> = _state
    private val lock = Mutex()
    private var pending: Job? = null
    private val snapshotDir = File(dir, "sync")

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

    /** Signs in with the account password. Returns the profiles to choose from. */
    suspend fun signIn(serverInput: String, password: String): List<SyncProfile> {
        val server = normalizeServer(serverInput)
        val reply = call("POST", server, "/api/login", null, json.encodeToString(LoginBody.serializer(), LoginBody(password, deviceName())))
            .let { json.decodeFromString(LoginReply.serializer(), it) }
        return finishSignIn(server, reply)
    }

    /** Asks the server for a sign-in code to show; approve it from a signed-in device. */
    suspend fun startCodeSignIn(serverInput: String): SignInCode {
        val server = normalizeServer(serverInput)
        val reply = call("POST", server, "/api/pair/start", null, json.encodeToString(PairStartBody.serializer(), PairStartBody(deviceName())))
            .let { json.decodeFromString(PairCodeReply.serializer(), it) }
        return SignInCode(server, reply.code, reply.secret, System.currentTimeMillis() + reply.expiresInSeconds * 1000, reply.intervalSeconds * 1000L)
    }

    /**
     * Checks on [code]: null while it waits for approval, the profiles once approved (this device
     * is then signed in). Throws when the code has expired.
     */
    suspend fun pollCodeSignIn(code: SignInCode): List<SyncProfile>? {
        val (status, text) = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(code.server + "/api/pair/poll")
                .post(json.encodeToString(PairSecretBody.serializer(), PairSecretBody(code.secret)).toRequestBody(JSON)).build()
            http.newCall(request).execute().use { it.code to it.body.string() }
        }
        return when (status) {
            200 -> finishSignIn(code.server, json.decodeFromString(LoginReply.serializer(), text))
            202, 429 -> null
            410 -> throw SyncException(CODE_EXPIRED)
            else -> throw SyncException(runCatching { json.decodeFromString(ErrorReply.serializer(), text).error }.getOrNull() ?: "Server error $status")
        }
    }

    /** The name of the device waiting with [code] (approve it with [approveDeviceCode]). */
    suspend fun lookupDeviceCode(code: String): String =
        json.decodeFromString(PairInfoReply.serializer(), authed("POST", "/api/pair/lookup", json.encodeToString(PairCodeBody.serializer(), PairCodeBody(code)))).deviceName

    /** Signs in the device waiting with [code]. */
    suspend fun approveDeviceCode(code: String) {
        authed("POST", "/api/pair/approve", json.encodeToString(PairCodeBody.serializer(), PairCodeBody(code)))
    }

    private suspend fun finishSignIn(server: String, reply: LoginReply): List<SyncProfile> {
        store.edit {
            it[serverKey] = server
            it[tokenKey] = reply.token
            it[profilesKey] = json.encodeToString(ListSerializer(SyncProfile.serializer()), reply.profiles)
        }
        // One profile: use it straight away. Several: the caller asks which.
        if (reply.profiles.size == 1) useProfile(reply.profiles.single(), keepLocal = true)
        publish(store.data.first())
        return reply.profiles
    }

    /**
     * Makes [profile] the active one. [keepLocal] uploads what's on the phone into it (first
     * sign-in); otherwise the phone's library is replaced by the profile's.
     */
    suspend fun useProfile(profile: SyncProfile, keepLocal: Boolean) = lock.withLock {
        val current = store.data.first()[profileKey]
        store.edit { prefs ->
            if (!keepLocal && current != profile.id) {
                for (name in SyncCodec.ownedPrefs(SyncScope.PROFILE)) removePref(prefs, name)
            }
            prefs[profileKey] = profile.id
            prefs[profileNameKey] = profile.name
            prefs[sinceProfileKey] = 0L
        }
        saveSnapshot(SyncScope.PROFILE, emptyMap())
        publish(store.data.first())
        requestSync(0)
    }

    suspend fun profiles(): List<SyncProfile> {
        val raw = authed("GET", "/api/profiles")
        val list = json.decodeFromString(ListSerializer(SyncProfile.serializer()), raw)
        store.edit { it[profilesKey] = raw }
        return list
    }

    /** The account's profiles as last fetched (works offline); empty when signed out. */
    val cachedProfiles: Flow<List<SyncProfile>> = store.data.map { p ->
        p[profilesKey]?.let { runCatching { json.decodeFromString(ListSerializer(SyncProfile.serializer()), it) }.getOrNull() }.orEmpty()
    }

    /** Whether to show "Who's watching?" when the app starts (with more than one profile). */
    val askAtLaunch: Flow<Boolean> = store.data.map { it[askKey] ?: true }
    suspend fun setAskAtLaunch(on: Boolean) { store.edit { it[askKey] = on } }

    enum class PinResult { OK, WRONG, TOO_MANY, OFFLINE }

    /** Checks a locked profile's PIN with the server. */
    suspend fun checkPin(profileId: String, pin: String): PinResult = try {
        authed("POST", "/api/profiles/$profileId/unlock", json.encodeToString(PinBody.serializer(), PinBody(pin)))
        PinResult.OK
    } catch (e: SyncException) {
        when {
            e.message == "Wrong PIN" -> PinResult.WRONG
            e.message?.contains("429") == true -> PinResult.TOO_MANY
            else -> PinResult.OFFLINE
        }
    } catch (_: IOException) { PinResult.OFFLINE }

    /** Saves the current profile's changes, then replaces this device's library with [profile]'s. */
    suspend fun switchTo(profile: SyncProfile) {
        if (profile.id == _state.value.profileId) return
        runCatching { syncNow() }
        useProfile(profile, keepLocal = false)
    }

    suspend fun createProfile(name: String, color: Long): SyncProfile =
        authed("POST", "/api/profiles", json.encodeToString(ProfileBody.serializer(), ProfileBody(name, color)))
            .let { json.decodeFromString(SyncProfile.serializer(), it) }

    suspend fun devices(): List<SyncDevice> = authed("GET", "/api/devices").let { json.decodeFromString(ListSerializer(SyncDevice.serializer()), it) }

    suspend fun removeDevice(id: String) { authed("DELETE", "/api/devices/$id") }

    /** Signs this phone out. Its library stays on the phone. */
    suspend fun signOut() {
        runCatching { authed("POST", "/api/logout") }
        store.edit { prefs ->
            prefs.remove(tokenKey); prefs.remove(profileKey); prefs.remove(profileNameKey)
            prefs.remove(sinceProfileKey); prefs.remove(sinceAccountKey); prefs.remove(lastSyncKey); prefs.remove(profilesKey)
        }
        snapshotDir.deleteRecursively()
        _state.value = SyncAccount(server = _state.value.server)
    }

    /** Syncs soon (changes made in quick succession go together). */
    /** Server address and device token for the live connection; null when not signed in. */
    suspend fun liveCredentials(): Pair<String, String>? {
        val prefs = store.data.first()
        val server = prefs[serverKey] ?: return null
        val token = prefs[tokenKey] ?: return null
        return server to token
    }

    private var lastAutoSyncAt = 0L

    /**
     * Sync after a change on this device, at most once a minute. While watching, progress is saved
     * every few seconds; syncing each save kept the radio awake for the whole episode.
     * [flush] sends anything still waiting when the app goes to the background.
     */
    private fun requestChangeSync() {
        if (pending?.isActive == true) return
        val wait = (lastAutoSyncAt + AUTO_SYNC_GAP_MS - System.currentTimeMillis()).coerceAtLeast(500)
        requestSync(wait)
    }

    /** Sends waiting changes now, e.g. when the app leaves the screen. */
    fun flush() {
        if (pending?.isActive == true) requestSync(0)
    }

    fun requestSync(delayMs: Long = 500) {
        if (!_state.value.signedIn) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            lastAutoSyncAt = System.currentTimeMillis()
            runCatching { syncNow() }
        }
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
        } catch (e: SyncException) {
            if (e.message == UNAUTHORIZED) {
                // Signed out from another device (or the server was reset): forget the sign-in.
                store.edit { it.remove(tokenKey) }
            }
            if (e.message == NO_SUCH_PROFILE) {
                // The profile was deleted (e.g. on the web page): move to another one.
                scope.launch { runCatching { profiles().firstOrNull()?.let { useProfile(it, keepLocal = false) } } }
            }
            publish(store.data.first(), syncing = false, error = e.message)
            throw e
        } catch (e: IOException) {
            publish(store.data.first(), syncing = false, error = "Couldn't reach the sync server")
            throw e
        }
    }

    private suspend fun syncScope(scope: SyncScope, remote: String, sinceKey: PrefKey<Long>) {
        val prefs = store.data.first()
        val values = prefs
        val snapshot = loadSnapshot(scope).filterKeys { SyncCodec.knows(it.kind, it.key, scope) }
        val current = SyncCodec.records(values, scope, json)
        val outgoing = SyncDiff.localChanges(current, snapshot, System.currentTimeMillis()).filterNot(SyncCodec::isStrayDeletion)
        var since = if ((prefs[codecKey] ?: 0) < SyncCodec.VERSION) 0 else prefs[sinceKey] ?: 0
        val pulled = mutableListOf<SyncRecord>()
        // Send in chunks; keep asking while the server says there's more.
        val chunks = outgoing.chunked(500).ifEmpty { listOf(emptyList()) }
        var index = 0
        while (true) {
            val chunk = chunks.getOrElse(index) { emptyList() }
            val reply = authed("POST", "/api/sync", json.encodeToString(SyncBody.serializer(), SyncBody(remote, since, chunk)))
                .let { json.decodeFromString(SyncReply.serializer(), it) }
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
        store.edit { p ->
            if (foreign.isNotEmpty()) {
                val updates = SyncCodec.apply(p, foreign, scope, json) { id -> nextSnapshot[id]?.updatedAt ?: 0 }
                for ((name, value) in updates) setPref(p, name, value)
                changed = updates.keys
            }
            p[sinceKey] = since
        }
        saveSnapshot(scope, nextSnapshot)
        if ("addon_urls" in changed) runCatching { onAddonsChanged() }
    }

    private fun setPref(p: MutableMap<String, Any>, name: String, value: Any?) {
        if (value == null) p.remove(name)
        else p[name] = if (value is Set<*>) value.map { it.toString() }.toSet() else value
    }

    private fun removePref(p: MutableMap<String, Any>, name: String) { p.remove(name) }

    // --- Snapshots: what the server last agreed on, per scope, in the app's private files ---

    private val snapSerializer = MapSerializer(String.serializer(), Snap.serializer())

    private fun snapshotFile(scope: SyncScope) = File(snapshotDir, "${scope.name.lowercase()}.json")

    private fun loadSnapshot(scope: SyncScope): Map<SyncCodec.Id, Snap> {
        val raw = runCatching { snapshotFile(scope).readText() }.getOrNull() ?: return emptyMap()
        return runCatching { json.decodeFromString(snapSerializer, raw) }.getOrNull().orEmpty()
            .mapKeys { (k, _) -> SyncCodec.Id(k.substringBefore(SEP), k.substringAfter(SEP)) }
    }

    private fun saveSnapshot(scope: SyncScope, snapshot: Map<SyncCodec.Id, Snap>) {
        snapshotDir.mkdirs()
        val file = snapshotFile(scope)
        val tmp = File(snapshotDir, file.name + ".tmp")
        tmp.writeText(json.encodeToString(snapSerializer, snapshot.mapKeys { (id, _) -> id.kind + SEP + id.key }))
        tmp.renameTo(file)
    }

    // --- HTTP ---

    private suspend fun authed(method: String, path: String, body: String? = null): String {
        val prefs = store.data.first()
        val server = prefs[serverKey] ?: throw SyncException("Not signed in")
        val token = prefs[tokenKey] ?: throw SyncException("Not signed in")
        return call(method, server, path, token, body)
    }

    private suspend fun call(method: String, server: String, path: String, token: String?, body: String?): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(server + path)
            .method(method, body?.toRequestBody(JSON) ?: if (method == "POST") "".toRequestBody(JSON) else null)
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .build()
        http.newCall(request).execute().use { res ->
            val text = res.body.string()
            if (res.code == 401 && token != null) throw SyncException(UNAUTHORIZED)
            if (!res.isSuccessful) {
                val msg = runCatching { json.decodeFromString(ErrorReply.serializer(), text).error }.getOrNull()
                throw SyncException(msg ?: "Server error ${res.code}")
            }
            text
        }
    }

    companion object {
        private const val AUTO_SYNC_GAP_MS = 60_000L
        const val NO_SUCH_PROFILE = "No such profile"
        const val CODE_EXPIRED = "This code has expired. Get a new one."
        const val UNAUTHORIZED = "Signed out of the sync server. Sign in again."
        private const val SEP = "\u0001"
        private val JSON = "application/json".toMediaType()

        /** "sync.example.com" → "https://sync.example.com" (no trailing slash). */
        fun normalizeServer(input: String): String {
            val t = input.trim().trimEnd('/')
            require(t.isNotEmpty()) { "Enter your server's address" }
            return if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
        }

        /** Preference names that must never leave the phone (sign-in state). */
        val PRIVATE_PREFS = setOf("sync_server", "sync_token", "sync_profile", "sync_profile_name", "sync_since_profile", "sync_since_account", "sync_last", "sync_profiles", "sync_ask_profile", "sync_codec")
    }
}
