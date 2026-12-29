package app.materialbox.server

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate
import java.util.Base64
import java.util.UUID

/** A synced value: one entry of one kind (e.g. "watched" / "tt123|tt123:1:2") in one profile. */
@Serializable
data class SyncRecord(
    val kind: String,
    val key: String,
    /** Any JSON the app stores; null for deletions. */
    val value: JsonElement? = null,
    /** When the device changed it (ms since epoch). The newest change wins. */
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class Profile(val id: String, val name: String, val color: Long, val createdAt: Long, val locked: Boolean = false, val avatar: String? = null)

@Serializable
data class Device(
    val id: String, val name: String, val createdAt: Long, val lastSeen: Long, val current: Boolean = false,
    /** A browser: signed out by itself after [Store.WEB_IDLE_MS] without use. Apps stay signed in. */
    val web: Boolean = false,
)

/** A passkey that can sign in. [id] and [publicKey] are base64url; [lastUsed] is 0 until it has signed in once. */
data class Passkey(
    val id: String, val name: String, val publicKey: String, val signCount: Long, val transports: List<String>,
    val createdAt: Long, val lastUsed: Long,
)

/** Profile ID for records shared by every profile (addons, account-wide settings). */
const val ACCOUNT_SCOPE = "_account"

/**
 * Where a profile's music (the MB Music app) is kept: apart from its films and series, so neither app
 * ever downloads the other's. The app encrypts these records itself; the server can't read them.
 */
fun musicScope(profile: String) = "$profile/music"

/** The same for the MB Tube app: what was watched, the channels and the settings. Also locked by the app. */
fun tubeScope(profile: String) = "$profile/tube"

/** The same for the MB Books app: the library, places, highlights and settings, but not the files. Also locked by the app. */
fun booksScope(profile: String) = "$profile/books"

/**
 * Everything the server keeps, in one SQLite file. Writes are serialised (one account, a handful of
 * devices), so a single connection guarded by a lock is plenty.
 */
class Store(private val file: File) : AutoCloseable {
    private val conn: Connection
    private val lock = Any()
    private val json = Json

    init {
        file.absoluteFile.parentFile?.mkdirs()
        conn = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
        conn.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
            st.execute("PRAGMA foreign_keys=ON")
            st.execute(
                """CREATE TABLE IF NOT EXISTS devices (
                    id TEXT PRIMARY KEY, name TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE,
                    created_at INTEGER NOT NULL, last_seen INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS profiles (
                    id TEXT PRIMARY KEY, name TEXT NOT NULL, color INTEGER NOT NULL, created_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS records (
                    profile_id TEXT NOT NULL, kind TEXT NOT NULL, key TEXT NOT NULL,
                    value TEXT, updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL, seq INTEGER NOT NULL,
                    PRIMARY KEY (profile_id, kind, key))"""
            )
            st.execute("CREATE INDEX IF NOT EXISTS records_seq ON records (profile_id, seq)")
            st.execute("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
            // Added in 1.3.0: an optional hashed PIN per profile.
            val columns = st.executeQuery("PRAGMA table_info(profiles)").use { rs -> generateSequence { if (rs.next()) rs.getString("name") else null }.toSet() }
            if ("pin_hash" !in columns) st.execute("ALTER TABLE profiles ADD COLUMN pin_hash TEXT")
            // Added in 1.12.0: the character on a profile's picture.
            if ("avatar" !in columns) st.execute("ALTER TABLE profiles ADD COLUMN avatar TEXT")
            // Added in 1.13.0: passkeys, recovery codes, and which sign-ins are browsers (told by name until then).
            val deviceColumns = st.executeQuery("PRAGMA table_info(devices)").use { rs -> generateSequence { if (rs.next()) rs.getString("name") else null }.toSet() }
            if ("web" !in deviceColumns) {
                st.execute("ALTER TABLE devices ADD COLUMN web INTEGER NOT NULL DEFAULT 0")
                st.execute("UPDATE devices SET web = 1 WHERE name = 'Web browser' OR name LIKE 'Web · %'")
            }
            st.execute(
                """CREATE TABLE IF NOT EXISTS passkeys (
                    id TEXT PRIMARY KEY, name TEXT NOT NULL, public_key TEXT NOT NULL, sign_count INTEGER NOT NULL,
                    transports TEXT NOT NULL, created_at INTEGER NOT NULL, last_used INTEGER NOT NULL)"""
            )
            st.execute("CREATE TABLE IF NOT EXISTS recovery_codes (hash TEXT PRIMARY KEY)")
            // Added in 1.15.0: the queue MB Music shares between a profile's devices.
            st.execute("CREATE TABLE IF NOT EXISTS shared_queues (profile_id TEXT PRIMARY KEY, host TEXT, queue TEXT NOT NULL, state TEXT NOT NULL)")
        }
        synchronized(lock) {
            if (profiles().isEmpty()) createProfile("Me", DEFAULT_COLOR)
        }
    }

    // --- Devices (sign-ins) ---

    /** Signs a device in; returns the token it uses from now on. Only a hash of it is stored. */
    fun addDevice(name: String, web: Boolean = false, now: Long = System.currentTimeMillis()): Pair<Device, String> = synchronized(lock) {
        val token = randomToken()
        val device = Device(UUID.randomUUID().toString(), name.ifBlank { "Device" }.take(MAX_NAME), now, now, web = web)
        conn.prepareStatement("INSERT INTO devices (id, name, token_hash, created_at, last_seen, web) VALUES (?,?,?,?,?,?)").use {
            it.setString(1, device.id); it.setString(2, device.name); it.setString(3, hash(token))
            it.setLong(4, now); it.setLong(5, now); it.setInt(6, if (web) 1 else 0); it.executeUpdate()
        }
        device to token
    }

    /** The device a token belongs to, or null. Marks it as seen. */
    fun deviceForToken(token: String, now: Long = System.currentTimeMillis()): Device? = synchronized(lock) {
        val device = conn.prepareStatement("SELECT id, name, created_at, last_seen, web FROM devices WHERE token_hash = ?").use {
            it.setString(1, hash(token))
            it.executeQuery().use { rs -> if (rs.next()) Device(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), web = rs.getInt(5) == 1) else null }
        } ?: return null
        if (device.web && now - device.lastSeen > WEB_IDLE_MS) { removeDevice(device.id); return null }
        // Don't write on every request: once a minute is plenty for "last seen".
        if (now - device.lastSeen > 60_000) {
            conn.prepareStatement("UPDATE devices SET last_seen = ? WHERE id = ?").use { it.setLong(1, now); it.setString(2, device.id); it.executeUpdate() }
        }
        device
    }

    fun devices(now: Long = System.currentTimeMillis()): List<Device> = synchronized(lock) {
        conn.prepareStatement("DELETE FROM devices WHERE web = 1 AND last_seen < ?").use { it.setLong(1, now - WEB_IDLE_MS); it.executeUpdate() }
        conn.prepareStatement("SELECT id, name, created_at, last_seen, web FROM devices ORDER BY last_seen DESC").use {
            it.executeQuery().use { rs -> buildList { while (rs.next()) add(Device(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), web = rs.getInt(5) == 1)) } }
        }
    }

    fun isWeb(id: String): Boolean = devices().any { it.id == id && it.web }

    fun removeDevice(id: String): Boolean = synchronized(lock) {
        conn.prepareStatement("DELETE FROM devices WHERE id = ?").use { it.setString(1, id); it.executeUpdate() > 0 }
    }

    // --- Passkeys and recovery codes ---

    fun passkeys(): List<Passkey> = synchronized(lock) {
        conn.prepareStatement("SELECT id, name, public_key, sign_count, transports, created_at, last_used FROM passkeys ORDER BY created_at").use {
            it.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        Passkey(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5).split(',').filter(String::isNotEmpty), rs.getLong(6), rs.getLong(7))
                    )
                }
            }
        }
    }

    fun addPasskey(p: Passkey): Unit = synchronized(lock) {
        conn.prepareStatement("INSERT INTO passkeys (id, name, public_key, sign_count, transports, created_at, last_used) VALUES (?,?,?,?,?,?,?)").use {
            it.setString(1, p.id); it.setString(2, p.name.trim().take(MAX_NAME).ifEmpty { "Passkey" }); it.setString(3, p.publicKey); it.setLong(4, p.signCount)
            it.setString(5, p.transports.joinToString(",")); it.setLong(6, p.createdAt); it.setLong(7, p.lastUsed); it.executeUpdate()
        }
    }

    fun renamePasskey(id: String, name: String): Boolean = synchronized(lock) {
        val clean = name.trim().take(MAX_NAME)
        clean.isNotEmpty() && conn.prepareStatement("UPDATE passkeys SET name = ? WHERE id = ?").use { it.setString(1, clean); it.setString(2, id); it.executeUpdate() > 0 }
    }

    fun passkeyUsed(id: String, signCount: Long, now: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        conn.prepareStatement("UPDATE passkeys SET sign_count = ?, last_used = ? WHERE id = ?").use { it.setLong(1, signCount); it.setLong(2, now); it.setString(3, id); it.executeUpdate() }
    }

    /** Removes a passkey, but never the last one that's known to work: that would lock everyone out. */
    fun removePasskey(id: String): Boolean = synchronized(lock) {
        val working = passkeys().filter { it.lastUsed > 0 }
        if (working.size == 1 && working.single().id == id) return false
        conn.prepareStatement("DELETE FROM passkeys WHERE id = ?").use { it.setString(1, id); it.executeUpdate() > 0 }
    }

    /** Replaces the recovery codes. Only their hashes are kept. */
    fun newRecoveryCodes(): List<String> = synchronized(lock) {
        val codes = List(RECOVERY_CODES) { RecoveryCodes.random() }
        inTransaction {
            conn.createStatement().use { it.executeUpdate("DELETE FROM recovery_codes") }
            conn.prepareStatement("INSERT INTO recovery_codes (hash) VALUES (?)").use { for (c in codes) { it.setString(1, hash(c)); it.executeUpdate() } }
        }
        codes.map(RecoveryCodes::display)
    }

    fun recoveryCodesLeft(): Int = synchronized(lock) {
        conn.createStatement().use { st -> st.executeQuery("SELECT COUNT(*) FROM recovery_codes").use { it.next(); it.getInt(1) } }
    }

    /** True once per code. */
    fun useRecoveryCode(input: String): Boolean = synchronized(lock) {
        conn.prepareStatement("DELETE FROM recovery_codes WHERE hash = ?").use { it.setString(1, hash(RecoveryCodes.normalize(input))); it.executeUpdate() > 0 }
    }

    /**
     * A code that signs in once within [SERVER_CODE_MS]. Only someone on the server can ask for one (sign-in-code.sh):
     * for the first sign-in, and for when every passkey and recovery code is lost. A new one replaces the last.
     */
    fun newServerCode(now: Long = System.currentTimeMillis()): String = RecoveryCodes.random().let {
        setMeta(SERVER_CODE, "${now + SERVER_CODE_MS} ${hash(it)}"); RecoveryCodes.display(it)
    }

    private fun useServerCode(input: String, now: Long): Boolean = synchronized(lock) {
        val (until, hash) = meta(SERVER_CODE)?.split(' ') ?: return false
        (now < until.toLong() && hash == hash(RecoveryCodes.normalize(input))).also { if (it) setMeta(SERVER_CODE, null) }
    }

    /** True once per code, whether it's a recovery code or one from the server. */
    fun useOwnersCode(input: String, now: Long = System.currentTimeMillis()): Boolean = useServerCode(input, now) || useRecoveryCode(input)

    // --- Profiles ---

    fun profiles(): List<Profile> = synchronized(lock) {
        conn.prepareStatement("SELECT id, name, color, created_at, pin_hash IS NOT NULL, avatar FROM profiles ORDER BY created_at").use {
            it.executeQuery().use { rs -> buildList { while (rs.next()) add(Profile(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getInt(5) == 1, rs.getString(6))) } }
        }
    }

    fun profile(id: String): Profile? = profiles().firstOrNull { it.id == id }

    fun createProfile(name: String, color: Long, avatar: String? = null, now: Long = System.currentTimeMillis()): Profile = synchronized(lock) {
        val p = Profile(UUID.randomUUID().toString(), name.trim().take(MAX_NAME).ifEmpty { "Profile" }, color, now, avatar = character(avatar))
        conn.prepareStatement("INSERT INTO profiles (id, name, color, created_at, avatar) VALUES (?,?,?,?,?)").use {
            it.setString(1, p.id); it.setString(2, p.name); it.setLong(3, p.color); it.setLong(4, p.createdAt); it.setString(5, p.avatar); it.executeUpdate()
        }
        p
    }

    /** The apps know which characters there are; the server only keeps the name. */
    private fun character(name: String?): String? = name?.takeIf { it.matches(Regex("[a-z]{1,20}")) }

    /** Null leaves a value as it is; an empty [avatar] goes back to the first letter. */
    fun updateProfile(id: String, name: String?, color: Long?, avatar: String? = null): Profile? = synchronized(lock) {
        val p = profile(id) ?: return null
        val updated = p.copy(name = name?.trim()?.take(MAX_NAME)?.ifEmpty { null } ?: p.name, color = color ?: p.color, avatar = if (avatar == null) p.avatar else character(avatar))
        conn.prepareStatement("UPDATE profiles SET name = ?, color = ?, avatar = ? WHERE id = ?").use {
            it.setString(1, updated.name); it.setLong(2, updated.color); it.setString(3, updated.avatar); it.setString(4, id); it.executeUpdate()
        }
        updated
    }

    fun pinHash(id: String): String? = synchronized(lock) {
        conn.prepareStatement("SELECT pin_hash FROM profiles WHERE id = ?").use {
            it.setString(1, id); it.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }
    }

    fun setPinHash(id: String, hash: String?): Unit = synchronized(lock) {
        conn.prepareStatement("UPDATE profiles SET pin_hash = ? WHERE id = ?").use { it.setString(1, hash); it.setString(2, id); it.executeUpdate() }
    }

    /** Deletes a profile and everything synced in it. The last profile can't be deleted. */
    fun deleteProfile(id: String): Boolean = synchronized(lock) {
        if (profiles().size <= 1 || profile(id) == null) return false
        inTransaction {
            conn.prepareStatement("DELETE FROM records WHERE profile_id IN (?, ?, ?, ?)").use { listOf(id, musicScope(id), tubeScope(id), booksScope(id)).forEachIndexed { i, s -> it.setString(i + 1, s) }; it.executeUpdate() }
            conn.prepareStatement("DELETE FROM profiles WHERE id = ?").use { it.setString(1, id); it.executeUpdate() }
            saveSharedQueue(id, null)
        }
        true
    }

    // --- Connect (see MusicLive) ---

    /** What a profile's devices play together, sealed by them. [host] is the device that plays it. */
    class SharedQueue(val host: String?, val queue: String, val state: String)

    fun sharedQueue(profile: String): SharedQueue? = synchronized(lock) {
        conn.prepareStatement("SELECT host, queue, state FROM shared_queues WHERE profile_id = ?").use {
            it.setString(1, profile); it.executeQuery().use { rs -> if (rs.next()) SharedQueue(rs.getString(1), rs.getString(2), rs.getString(3)) else null }
        }
    }

    fun saveSharedQueue(profile: String, shared: SharedQueue?): Unit = synchronized(lock) {
        if (shared == null) conn.prepareStatement("DELETE FROM shared_queues WHERE profile_id = ?").use { it.setString(1, profile); it.executeUpdate() }
        else conn.prepareStatement("INSERT OR REPLACE INTO shared_queues (profile_id, host, queue, state) VALUES (?,?,?,?)").use {
            it.setString(1, profile); it.setString(2, shared.host); it.setString(3, shared.queue); it.setString(4, shared.state); it.executeUpdate()
        }
    }

    // --- Sync ---

    data class SyncResult(val seq: Long, val changes: List<SyncRecord>, val more: Boolean)

    /**
     * Applies [incoming] changes to [scope] (a profile ID or [ACCOUNT_SCOPE]), newest change winning,
     * then returns everything changed after [since] (including what was just applied), oldest first.
     */
    fun sync(scope: String, since: Long, incoming: List<SyncRecord>, limit: Int = PAGE): SyncResult = synchronized(lock) {
        inTransaction {
            var seq = currentSeq()
            for (r in incoming) {
                val existing = conn.prepareStatement("SELECT updated_at FROM records WHERE profile_id = ? AND kind = ? AND key = ?").use {
                    it.setString(1, scope); it.setString(2, r.kind); it.setString(3, r.key)
                    it.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else null }
                }
                if (existing != null && existing >= r.updatedAt) continue
                seq++
                conn.prepareStatement("INSERT OR REPLACE INTO records VALUES (?,?,?,?,?,?,?)").use {
                    it.setString(1, scope); it.setString(2, r.kind); it.setString(3, r.key)
                    it.setString(4, if (r.deleted) null else r.value?.let { v -> json.encodeToString(JsonElement.serializer(), v) })
                    it.setLong(5, r.updatedAt); it.setInt(6, if (r.deleted) 1 else 0); it.setLong(7, seq)
                    it.executeUpdate()
                }
            }
            setSeq(seq)
        }
        val rows = conn.prepareStatement(
            "SELECT kind, key, value, updated_at, deleted, seq FROM records WHERE profile_id = ? AND seq > ? ORDER BY seq LIMIT ?"
        ).use {
            it.setString(1, scope); it.setLong(2, since); it.setInt(3, limit + 1)
            it.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        rs.getLong(6) to SyncRecord(
                            kind = rs.getString(1),
                            key = rs.getString(2),
                            value = rs.getString(3)?.let { v -> json.parseToJsonElement(v) },
                            updatedAt = rs.getLong(4),
                            deleted = rs.getInt(5) == 1,
                        )
                    )
                }
            }
        }
        val page = rows.take(limit)
        val more = rows.size > limit
        // A full page hands back the last seq in it, so the next call continues from there.
        SyncResult(if (more) page.last().first else currentSeq(), page.map { it.second }, more)
    }

    /** Removes everything in [scope]. */
    fun clear(scope: String): Unit = synchronized(lock) {
        conn.prepareStatement("DELETE FROM records WHERE profile_id = ?").use { it.setString(1, scope); it.executeUpdate() }
    }

    /** One record of [scope], or null if it was never written. */
    fun record(scope: String, kind: String, key: String): SyncRecord? = synchronized(lock) {
        conn.prepareStatement("SELECT value, updated_at, deleted FROM records WHERE profile_id = ? AND kind = ? AND key = ?").use {
            it.setString(1, scope); it.setString(2, kind); it.setString(3, key)
            it.executeQuery().use { rs ->
                if (!rs.next()) null
                else SyncRecord(kind, key, rs.getString(1)?.let { v -> json.parseToJsonElement(v) }, rs.getLong(2), rs.getInt(3) == 1)
            }
        }
    }

    /** Writes one record as a change made now (always newer than what's stored). */
    fun put(scope: String, kind: String, key: String, value: JsonElement?, now: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        val at = maxOf(now, (record(scope, kind, key)?.updatedAt ?: 0) + 1)
        sync(scope, Long.MAX_VALUE, listOf(SyncRecord(kind, key, value, at, deleted = value == null)), limit = 0)
    }

    /** How many live records of each kind a profile has (for the web page's summary). */
    fun counts(scope: String): Map<String, Int> = synchronized(lock) {
        conn.prepareStatement("SELECT kind, COUNT(*) FROM records WHERE profile_id = ? AND deleted = 0 GROUP BY kind").use {
            it.setString(1, scope)
            it.executeQuery().use { rs -> buildMap { while (rs.next()) put(rs.getString(1), rs.getInt(2)) } }
        }
    }

    /** A profile's live records of one kind, newest first. */
    fun records(scope: String, kind: String, limit: Int = 500): List<SyncRecord> = synchronized(lock) {
        conn.prepareStatement(
            "SELECT key, value, updated_at FROM records WHERE profile_id = ? AND kind = ? AND deleted = 0 ORDER BY updated_at DESC LIMIT ?"
        ).use {
            it.setString(1, scope); it.setString(2, kind); it.setInt(3, limit)
            it.executeQuery().use { rs ->
                buildList { while (rs.next()) add(SyncRecord(kind, rs.getString(1), rs.getString(2)?.let { v -> json.parseToJsonElement(v) }, rs.getLong(3))) }
            }
        }
    }

    fun meta(key: String): String? = synchronized(lock) {
        conn.prepareStatement("SELECT value FROM meta WHERE key = ?").use {
            it.setString(1, key); it.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }
    }

    fun setMeta(key: String, value: String?): Unit = synchronized(lock) {
        if (value == null) conn.prepareStatement("DELETE FROM meta WHERE key = ?").use { it.setString(1, key); it.executeUpdate() }
        else conn.prepareStatement("INSERT OR REPLACE INTO meta VALUES (?, ?)").use { it.setString(1, key); it.setString(2, value); it.executeUpdate() }
    }

    /** A consistent copy of the whole database, as bytes (for download). */
    fun export(): ByteArray = synchronized(lock) {
        val tmp = File.createTempFile("materialbox-export", ".db").also { it.delete() }
        try {
            conn.prepareStatement("VACUUM INTO ?").use { it.setString(1, tmp.absolutePath); it.execute() }
            tmp.readBytes()
        } finally { tmp.delete() }
    }

    private fun currentSeq(): Long =
        conn.prepareStatement("SELECT value FROM meta WHERE key = 'seq'").use { it.executeQuery().use { rs -> if (rs.next()) rs.getString(1).toLong() else 0L } }

    private fun setSeq(seq: Long) {
        conn.prepareStatement("INSERT OR REPLACE INTO meta VALUES ('seq', ?)").use { it.setString(1, seq.toString()); it.executeUpdate() }
    }

    // --- Backups ---

    /** Writes a consistent copy to [dir] (one per day) and keeps the newest [keep]. */
    fun backup(dir: File, keep: Int = 7, today: LocalDate = LocalDate.now()): File = synchronized(lock) {
        dir.mkdirs()
        val target = File(dir, "materialbox-$today.db")
        if (target.exists()) target.delete()
        conn.prepareStatement("VACUUM INTO ?").use { it.setString(1, target.absolutePath); it.execute() }
        dir.listFiles { f -> f.name.startsWith("materialbox-") && f.name.endsWith(".db") }
            ?.sortedByDescending { it.name }
            ?.drop(keep)
            ?.forEach { it.delete() }
        target
    }

    /**
     * Call once after a backup is put back. Devices remember how far they had read, which is now
     * further than this older copy goes; numbering everything afresh from the clock makes each
     * device read it all again.
     */
    fun afterRestore(now: Long = System.currentTimeMillis()) = synchronized(lock) {
        inTransaction {
            conn.createStatement().use { it.executeUpdate("UPDATE records SET seq = seq + $now - (SELECT MIN(seq) FROM records)") }
            setSeq(maxOf(now, conn.createStatement().use { st -> st.executeQuery("SELECT COALESCE(MAX(seq), 0) FROM records").use { it.next(); it.getLong(1) } }))
        }
    }

    private inline fun <T> inTransaction(block: () -> T): T {
        conn.autoCommit = false
        try {
            val result = block()
            conn.commit()
            return result
        } catch (e: Throwable) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = true
        }
    }

    override fun close() = conn.close()

    companion object {
        const val PAGE = 2_000
        const val MAX_NAME = 40
        const val RECOVERY_CODES = 8
        const val SERVER_CODE_MS = 60 * 60_000L
        private const val SERVER_CODE = "server_code"
        /** A browser that hasn't been used for 30 days has to sign in again. */
        const val WEB_IDLE_MS = 30L * 24 * 60 * 60 * 1000
        const val DEFAULT_COLOR = 0xFF6B45E0

        private val random = SecureRandom()
        fun randomToken(): String = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        fun hash(token: String): String =
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
