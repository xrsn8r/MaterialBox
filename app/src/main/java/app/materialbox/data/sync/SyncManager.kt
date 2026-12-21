package app.materialbox.data.sync

import kotlinx.coroutines.flow.Flow
import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.materialbox.data.dataStore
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
 * Keeps this phone's library and settings in step with the MaterialBox sync server (server/).
 * The server is the source of truth: local changes are sent a few seconds after they happen,
 * and other devices' changes are fetched when the app comes to the front.
 */
@OptIn(FlowPreview::class)
class SyncManager(
    private val context: Context,
    private val http: OkHttpClient,
    private val json: Json,
    private val scope: CoroutineScope,
    /** Called after a sync changed the addon list, so missing addon manifests can be fetched. */
    private val onAddonsChanged: suspend () -> Unit = {},
) {
    private val serverKey = stringPreferencesKey("sync_server")
    private val tokenKey = stringPreferencesKey("sync_token")
    private val profileKey = stringPreferencesKey("sync_profile")
    private val profileNameKey = stringPreferencesKey("sync_profile_name")
    private val sinceProfileKey = longPreferencesKey("sync_since_profile")
    private val sinceAccountKey = longPreferencesKey("sync_since_account")
    private val lastSyncKey = longPreferencesKey("sync_last")
    private val profilesKey = stringPreferencesKey("sync_profiles")
    private val askKey = booleanPreferencesKey("sync_ask_profile")

    private val _state = MutableStateFlow(SyncAccount())
    val state: StateFlow<SyncAccount> = _state
    private val lock = Mutex()
    private var pending: Job? = null
    private val snapshotDir = File(context.filesDir, "sync")

    init {
        scope.launch {
            val prefs = context.dataStore.data.first()
            publish(prefs)
            // Sync a few seconds after anything synced changes on this device.
            val owned = SyncCodec.ownedPrefs(SyncScope.PROFILE) + SyncCodec.ownedPrefs(SyncScope.ACCOUNT)
            context.dataStore.data
                .map { p -> p.asMap().filterKeys { it.name in owned }.mapKeys { it.key.name } }
                .distinctUntilChanged()
                .drop(1)
                .debounce(3_000)
                .collect { if (_state.value.signedIn) requestSync() }
        }
    }

    private fun publish(prefs: Preferences, syncing: Boolean = _state.value.syncing, error: String? = _state.value.error) {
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
        context.dataStore.edit {
            it[serverKey] = server
            it[tokenKey] = reply.token
            it[profilesKey] = json.encodeToString(ListSerializer(SyncProfile.serializer()), reply.profiles)
        }
        // One profile: use it straight away. Several: the caller asks which.
        if (reply.profiles.size == 1) useProfile(reply.profiles.single(), keepLocal = true)
        publish(context.dataStore.data.first())
        return reply.profiles
    }

    /**
     * Makes [profile] the active one. [keepLocal] uploads what's on the phone into it (first
     * sign-in); otherwise the phone's library is replaced by the profile's.
     */
    suspend fun useProfile(profile: SyncProfile, keepLocal: Boolean) = lock.withLock {
        val current = context.dataStore.data.first()[profileKey]
        context.dataStore.edit { prefs ->
            if (!keepLocal && current != profile.id) {
                for (name in SyncCodec.ownedPrefs(SyncScope.PROFILE)) removePref(prefs, name)
            }
            prefs[profileKey] = profile.id
            prefs[profileNameKey] = profile.name
            prefs[sinceProfileKey] = 0
        }
        saveSnapshot(SyncScope.PROFILE, emptyMap())
        publish(context.dataStore.data.first())
        requestSync(0)
    }

    suspend fun profiles(): List<SyncProfile> {
        val raw = authed("GET", "/api/profiles")
        val list = json.decodeFromString(ListSerializer(SyncProfile.serializer()), raw)
        context.dataStore.edit { it[profilesKey] = raw }
        return list
    }

    /** The account's profiles as last fetched (works offline); empty when signed out. */
    val cachedProfiles: Flow<List<SyncProfile>> = context.dataStore.data.map { p ->
        p[profilesKey]?.let { runCatching { json.decodeFromString(ListSerializer(SyncProfile.serializer()), it) }.getOrNull() }.orEmpty()
    }

    /** Whether to show "Who's watching?" when the app starts (with more than one profile). */
    val askAtLaunch: Flow<Boolean> = context.dataStore.data.map { it[askKey] ?: true }
    suspend fun setAskAtLaunch(on: Boolean) { context.dataStore.edit { it[askKey] = on } }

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
        context.dataStore.edit { prefs ->
            prefs.remove(tokenKey); prefs.remove(profileKey); prefs.remove(profileNameKey)
            prefs.remove(sinceProfileKey); prefs.remove(sinceAccountKey); prefs.remove(lastSyncKey); prefs.remove(profilesKey)
        }
        snapshotDir.deleteRecursively()
        _state.value = SyncAccount(server = _state.value.server)
    }

    /** Syncs soon (changes made in quick succession go together). */
    fun requestSync(delayMs: Long = 500) {
        if (!_state.value.signedIn) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            runCatching { syncNow() }
        }
    }

    /** Sends this phone's changes and fetches everyone else's, for the account and the profile. */
    suspend fun syncNow() = lock.withLock {
        val prefs0 = context.dataStore.data.first()
        val profile = prefs0[profileKey] ?: return@withLock
        publish(prefs0, syncing = true)
        try {
            syncScope(SyncScope.ACCOUNT, "_account", sinceAccountKey)
            syncScope(SyncScope.PROFILE, profile, sinceProfileKey)
            context.dataStore.edit { it[lastSyncKey] = System.currentTimeMillis() }
            publish(context.dataStore.data.first(), syncing = false, error = null)
        } catch (e: SyncException) {
            if (e.message == UNAUTHORIZED) {
                // Signed out from another device (or the server was reset): forget the sign-in.
                context.dataStore.edit { it.remove(tokenKey) }
            }
            if (e.message == NO_SUCH_PROFILE) {
                // The profile was deleted (e.g. on the web page): move to another one.
                scope.launch { runCatching { profiles().firstOrNull()?.let { useProfile(it, keepLocal = false) } } }
            }
            publish(context.dataStore.data.first(), syncing = false, error = e.message)
            throw e
        } catch (e: IOException) {
            publish(context.dataStore.data.first(), syncing = false, error = "Couldn't reach the sync server")
            throw e
        }
    }

    private suspend fun syncScope(scope: SyncScope, remote: String, sinceKey: Preferences.Key<Long>) {
        val prefs = context.dataStore.data.first()
        val values = prefs.asMap().mapKeys { it.key.name }
        val snapshot = loadSnapshot(scope)
        val current = SyncCodec.records(values, scope, json)
        val outgoing = SyncDiff.localChanges(current, snapshot, System.currentTimeMillis())
        var since = prefs[sinceKey] ?: 0
        val pulled = mutableListOf<SyncRecord>()
        // Send in chunks; keep asking while the server says there's more.
        val chunks = outgoing.chunked(500).ifEmpty { listOf(emptyList()) }
        var index = 0
        while (true) {
            val chunk = chunks.getOrElse(index) { emptyList() }
            val reply = authed("POST", "/api/sync", json.encodeToString(SyncBody.serializer(), SyncBody(remote, since, chunk)))
                .let { json.decodeFromString(SyncReply.serializer(), it) }
            pulled += reply.changes
            since = reply.seq
            index++
            if (index >= chunks.size && !reply.more) break
        }
        val nextSnapshot = SyncDiff.nextSnapshot(snapshot, outgoing, pulled)
        // Apply only what came from elsewhere (our own pushes are already on the phone).
        val ours = outgoing.associateBy { SyncCodec.Id(it.kind, it.key) }
        val foreign = pulled.filter { r -> ours[SyncCodec.Id(r.kind, r.key)]?.let { it.updatedAt != r.updatedAt || it.deleted != r.deleted } ?: true }
        var changed = emptySet<String>()
        context.dataStore.edit { p ->
            if (foreign.isNotEmpty()) {
                val updates = SyncCodec.apply(p.asMap().mapKeys { it.key.name }, foreign, scope, json) { id -> nextSnapshot[id]?.updatedAt ?: 0 }
                for ((name, value) in updates) setPref(p, name, value)
                changed = updates.keys
            }
            p[sinceKey] = since
        }
        saveSnapshot(scope, nextSnapshot)
        if ("addon_urls" in changed) runCatching { onAddonsChanged() }
    }

    private fun setPref(p: MutablePreferences, name: String, value: Any?) {
        if (value == null) { removePref(p, name); return }
        when (value) {
            is String -> p[stringPreferencesKey(name)] = value
            is Boolean -> p[booleanPreferencesKey(name)] = value
            is Set<*> -> p[stringSetPreferencesKey(name)] = value.map { it.toString() }.toSet()
        }
    }

    private fun removePref(p: MutablePreferences, name: String) {
        p.asMap().keys.filter { it.name == name }.forEach { key -> @Suppress("UNCHECKED_CAST") p.remove(key as Preferences.Key<Any>) }
    }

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
        val prefs = context.dataStore.data.first()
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

        private fun deviceName(): String = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".trim()

        /** Preference names that must never leave the phone (sign-in state). */
        val PRIVATE_PREFS = setOf("sync_server", "sync_token", "sync_profile", "sync_profile_name", "sync_since_profile", "sync_since_account", "sync_last", "sync_profiles", "sync_ask_profile")
    }
}
