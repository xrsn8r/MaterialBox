package app.materialbox.desktop

import app.materialbox.data.sync.addPasskey
import app.materialbox.data.sync.awaitCodeSignIn
import app.materialbox.data.sync.signInWithCode
import app.materialbox.data.AnimeMapping
import app.materialbox.data.LibraryRepository
import app.materialbox.data.PrefStore
import app.materialbox.data.sync.SignInCode
import app.materialbox.data.sync.SyncManager
import app.materialbox.data.sync.SyncException
import app.materialbox.data.sync.SyncProfile
import app.materialbox.data.writeAtomically
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sync against a small stand-in for the server that keeps the same rules (newest change wins, numbered changes). */
class SyncManagerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dir = Files.createTempDirectory("mb-sync").toFile()
    private val anna = SyncProfile("anna", "Anna", 1)
    private val ben = SyncProfile("ben", "Ben", 2)

    private class MemoryStore : PrefStore {
        override val data = MutableStateFlow<Map<String, Any>>(emptyMap())
        override suspend fun edit(block: (MutableMap<String, Any>) -> Unit) = data.update { it.toMutableMap().also(block) }
    }

    private inner class Server(vararg profiles: SyncProfile) {
        val records = LinkedHashMap<Triple<String, String, String>, Pair<Long, JsonObject>>()
        var seq = 0L
        val syncs = AtomicInteger()
        @Volatile var down = false
        /** Answers with a web page, as a hotel's sign-in page would. */
        @Volatile var portal = false
        @Volatile var delayMs = 0L
        /** Whether the account has a passkey; null for a server from before them. */
        @Volatile var passkey: Boolean? = null
        /** Runs after the answer about passkeys is decided and before it is sent. */
        @Volatile var beforeAuthAnswer: () -> Unit = {}
        @Volatile var onSync: (String) -> Unit = {}
        private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
            createContext("/") { ex ->
                val body = ex.requestBody.readBytes().decodeToString()
                val path = ex.requestURI.path
                val out = when {
                    down -> null
                    portal -> "<html>Welcome to our Wi-Fi</html>"
                    path == "/api/pair/claim" -> """{"code":"x","secret":"s","expiresInSeconds":60,"intervalSeconds":0}"""
                    path == "/api/pair/poll" -> """{"token":"t","deviceId":"d","profiles":${profiles.joinToString(",", "[", "]") { json.encodeToString(SyncProfile.serializer(), it) }}}"""
                    path.startsWith("/api/profiles") -> profiles(ex.requestMethod, path.substringAfterLast('/'), body)
                    path == "/api/auth" -> (passkey?.let { """{"passkeys":$it}""" } ?: "[]").also { beforeAuthAnswer() }
                    path == "/api/passkeys/add/start" -> """{"id":"x","publicKey":{}}"""
                    path == "/api/sync" -> sync(json.parseToJsonElement(body).jsonObject)
                    else -> "[]"
                }
                if (out == null) ex.close() else {
                    val bytes = out.toByteArray()
                    runCatching { ex.sendResponseHeaders(200, bytes.size.toLong()); ex.responseBody.use { it.write(bytes) } }
                }
            }
            start()
        }
        val url = "http://127.0.0.1:${http.address.port}"

        val people = profiles.toMutableList()
        /** A server from before characters: it ignores them. */
        @Volatile var older = false
        private fun profiles(method: String, id: String, body: String): String {
            fun text(p: SyncProfile) = json.encodeToString(SyncProfile.serializer(), p)
            if (method == "GET") return people.joinToString(",", "[", "]", transform = ::text)
            val req = json.parseToJsonElement(body).jsonObject
            fun said(key: String) = req[key]?.jsonPrimitive?.content
            val before = people.firstOrNull { it.id == id } ?: SyncProfile("new", "", 0)
            val p = before.copy(name = said("name")!!, color = said("color")!!.toLong(), avatar = if (older) null else said("avatar")?.ifEmpty { null })
            people.removeAll { it.id == p.id }; people += p
            return text(p)
        }

        private fun sync(req: JsonObject): String {
            val scope = req["profile"]!!.jsonPrimitive.content
            syncs.incrementAndGet()
            val out = synchronized(records) {
                req["changes"]!!.jsonArray.forEach { put(scope, it.jsonObject) }
                val since = req["since"]!!.jsonPrimitive.long
                val changes = records.filter { (k, v) -> k.first == scope && v.first > since }.values.map { it.second }
                buildJsonObject { put("seq", seq); put("changes", JsonArray(changes)); put("more", false) }.toString()
            }
            onSync(scope)
            Thread.sleep(delayMs)
            return out
        }

        fun put(scope: String, r: JsonObject) = synchronized(records) {
            val k = Triple(scope, r["kind"]!!.jsonPrimitive.content, r["key"]!!.jsonPrimitive.content)
            val at = r["updatedAt"]!!.jsonPrimitive.long
            if ((records[k]?.second?.get("updatedAt")?.jsonPrimitive?.long ?: -1) < at) records[k] = ++seq to r
        }

        fun watched(profile: String, key: String, on: Boolean, at: Long = System.currentTimeMillis()) = put(profile, buildJsonObject {
            put("kind", "watched"); put("key", key); put("updatedAt", at); if (on) put("value", true) else put("deleted", true)
        })

        fun live(scope: String) = synchronized(records) {
            records.filter { (k, v) -> k.first == scope && v.second["deleted"]?.jsonPrimitive?.boolean != true }.keys.map { "${it.second} ${it.third}" }.toSet()
        }

        /** Waits out the sync that signing in asks for by itself. */
        suspend fun settle() { do { val n = syncs.get(); delay(400) } while (syncs.get() != n) }

        fun reset() = synchronized(records) { records.clear(); seq = 0 }
        fun stop() = http.stop(0)
    }

    private val servers = mutableListOf<Server>()
    private fun server(vararg profiles: SyncProfile) = Server(*profiles).also { servers += it }

    private inner class Device(name: String = "phone") {
        val store = MemoryStore()
        val library = LibraryRepository(store, json)
        val sync = SyncManager(store, dir.resolve(name), { name }, OkHttpClient(), json, scope)
        suspend fun watch(id: String) = library.setWatched(id, "$id:1", true)
        suspend fun watched() = library.watched.first()
    }

    @AfterTest fun tidy() { scope.cancel(); servers.forEach { it.stop() }; dir.deleteRecursively() }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(20_000, block) }

    @Test fun aProfileCanGetAnotherNameAndCharacter() = test {
        val s = server(anna, ben); val d = Device()
        d.sync.signInWithCode(s.url, "x"); d.sync.useProfile(anna, keepLocal = true)
        s.settle() // so no sync refreshes the name by chance
        d.sync.updateProfile("anna", "Ann", 9, "fox")
        assertEquals(listOf("Ben" to null, "Ann" to "fox"), d.sync.cachedProfiles.first().map { it.name to it.avatar })
        assertEquals("Ann", d.sync.state.value.profileName)
        assertNull(d.sync.updateProfile("anna", "Ann", 9, null).avatar) // back to the letter
        assertEquals("owl", d.sync.createProfile("Kid", 3, "owl").avatar)
        s.older = true
        assertTrue("Update your sync server" in assertFailsWith<SyncException> { d.sync.updateProfile("anna", "Anne", 9, "cat") }.message!!)
        assertEquals("Anne", d.sync.cachedProfiles.first().single { it.id == "anna" }.name) // the rest was saved
    }

    @Test fun asksForAPasskeyUntilThereIsOne() = test {
        val s = server(anna); val d = Device()
        d.sync.signInWithCode(s.url, "x"); d.sync.syncNow(); s.settle()
        assertNull(d.sync.hasPasskey.value) // an old server knows nothing about them
        s.passkey = false
        d.sync.syncNow()
        d.sync.askForPasskey.first { it }
        d.sync.askForPasskeyLater()
        d.sync.askForPasskey.first { !it }
        assertEquals(false, d.sync.hasPasskey.value) // Settings still says so
        s.passkey = true
        d.sync.syncNow()
        d.sync.hasPasskey.first { it == true }
    }

    /** The question sent after a sync can be answered after a passkey was added meanwhile; that old "no" must not win. */
    @Test fun aLateAnswerDoesNotForgetANewPasskey() = test {
        val s = server(anna); val d = Device()
        d.sync.signInWithCode(s.url, "x"); d.sync.syncNow(); s.settle()
        val asked = java.util.concurrent.CountDownLatch(1); val added = java.util.concurrent.CountDownLatch(1); val sent = java.util.concurrent.CountDownLatch(1)
        s.passkey = false
        s.beforeAuthAnswer = { asked.countDown(); added.await(); sent.countDown() }
        d.sync.syncNow()
        withContext(Dispatchers.IO) { asked.await() }
        d.sync.addPasskey { "{}" }
        added.countDown()
        withContext(Dispatchers.IO) { sent.await() }
        delay(300) // time for the old answer to arrive
        assertEquals(true, d.sync.hasPasskey.value)
    }

    @Test fun switchingProfilesOfflineKeepsWhatWasNotSent() = test {
        val s = server(anna, ben); val d = Device()
        d.sync.signInWithCode(s.url, "x"); d.sync.useProfile(anna, keepLocal = true); d.sync.syncNow()
        s.watched("ben", "b|b:1", on = true)
        s.down = true
        d.watch("a")
        d.sync.switchTo(ben)
        assertEquals(emptySet(), d.watched()) // nothing of Anna's shows for Ben
        d.watch("c")
        d.sync.switchTo(anna)
        assertEquals(setOf("a|a:1"), d.watched()) // back as it was left, without a connection
        s.down = false
        d.sync.syncNow()
        assertEquals(setOf("watched a|a:1"), s.live("anna"))
        d.sync.switchTo(ben); d.sync.syncNow()
        assertEquals(setOf("b|b:1", "c|c:1"), d.watched())
        assertEquals(setOf("watched b|b:1", "watched c|c:1"), s.live("ben"))
        assertEquals(setOf("watched a|a:1"), s.live("anna"))
    }

    @Test fun aSecondSyncSendsNothing() = test {
        val s = server(anna); val d = Device()
        d.watch("a"); d.sync.signInWithCode(s.url, "x"); d.sync.syncNow()
        d.watch("b"); d.sync.syncNow()
        val seq = s.seq
        d.sync.syncNow()
        assertEquals(seq, s.seq)
        assertEquals(setOf("watched a|a:1", "watched b|b:1"), s.live("anna"))
    }

    @Test fun aWebPageInsteadOfTheServerIsAnErrorAndNotStuckSyncing() = test {
        val s = server(anna); val d = Device()
        d.sync.signInWithCode(s.url, "x"); d.sync.syncNow()
        s.portal = true
        assertFailsWith<IOException> { d.sync.syncNow() }
        assertFalse(d.sync.state.value.syncing)
        assertNotNull(d.sync.state.value.error)
        s.portal = false
        d.sync.syncNow()
        assertNull(d.sync.state.value.error)
    }

    @Test fun leavingInTheMiddleOfASyncIsNotStuckSyncing() = test {
        val s = server(anna); val d = Device()
        d.sync.signInWithCode(s.url, "x"); d.sync.syncNow()
        s.settle()
        s.delayMs = 500
        val job: Job = launch(Dispatchers.Default) { d.sync.syncNow() }
        d.sync.state.first { it.syncing }
        job.cancelAndJoin()
        assertFalse(d.sync.state.value.syncing)
    }

    @Test fun aResetServerGetsEverythingAgain() = test {
        val s = server(anna); val d = Device()
        d.store.edit { it["mdblist_key"] = "key" }
        d.watch("a"); d.sync.signInWithCode(s.url, "x"); d.sync.syncNow()
        val before = s.live("_account") to s.live("anna")
        assertTrue(before.first.isNotEmpty())
        s.reset()
        d.sync.syncNow()
        assertEquals(before, s.live("_account") to s.live("anna"))
        assertEquals(setOf("a|a:1"), d.watched())
    }

    @Test fun movingToAnotherServerTakesEverythingAlong() = test {
        val old = server(anna); val new = server(ben); val d = Device()
        d.store.edit { it["mdblist_key"] = "key" }
        d.watch("a"); d.sync.signInWithCode(old.url, "x"); d.sync.syncNow()
        d.sync.signInWithCode(new.url, "x"); d.sync.syncNow()
        assertEquals(old.live("_account"), new.live("_account"))
        assertEquals(setOf("watched a|a:1"), new.live("ben"))
    }

    @Test fun signingInAgainAsSomeoneElseDoesNotMixLibraries() = test {
        val s = server(anna, ben); val d = Device()
        d.sync.signInWithCode(s.url, "x"); d.sync.useProfile(anna, keepLocal = true); d.watch("a"); d.sync.syncNow()
        d.sync.signInWithCode(s.url, "x"); d.sync.useProfile(ben, keepLocal = true); d.sync.syncNow()
        assertEquals(emptySet(), s.live("ben"))
        assertEquals(setOf("watched a|a:1"), s.live("anna"))
    }

    @Test fun aChangeMadeDuringASyncIsKept() = test {
        val s = server(anna); val d = Device()
        d.watch("a"); d.sync.signInWithCode(s.url, "x"); d.sync.syncNow()
        s.watched("anna", "a|a:1", on = true, at = System.currentTimeMillis() + 5) // someone else's word on the same episode
        s.onSync = { if (it == "anna") { s.onSync = {}; runBlocking { d.library.setWatched("a", "a:1", false) } } }
        d.sync.syncNow()
        assertEquals(emptySet(), d.watched())
        delay(10); d.sync.syncNow()
        assertEquals(emptySet(), s.live("anna"))
    }

    @Test fun askingDuringASyncRunsAnotherInsteadOfStoppingIt() = test {
        val s = server(anna); val d = Device()
        d.sync.signInWithCode(s.url, "x"); d.sync.syncNow()
        s.settle()
        val before = s.syncs.get()
        s.delayMs = 200
        d.sync.requestSync(0)
        while (s.syncs.get() == before) delay(10)
        d.sync.requestSync(0)
        while (s.syncs.get() < before + 4) delay(20) // two full syncs: account and profile each
        d.sync.state.first { !it.syncing }
        assertNull(d.sync.state.value.error)
    }

    @Test fun aSignInCodeStopsWaitingWhenItExpires() = test {
        val s = server(anna).apply { down = true }; val d = Device()
        val code = SignInCode(s.url, "ABCD-EFGH", "x", System.currentTimeMillis() + 200, 50)
        assertEquals(SyncManager.CODE_EXPIRED, assertFailsWith<IOException> { d.sync.awaitCodeSignIn(code) }.message)
    }

    @Test fun filesAreReplaced() {
        val f = dir.resolve("x.json")
        dir.mkdirs(); f.writeAtomically("one"); f.writeAtomically("two")
        assertEquals("two", f.readText())
        assertEquals(listOf("x.json"), dir.list()!!.toList())
    }

    /** A failed lookup used to be remembered as "no entries", which hid Skip opening until the app restarted. */
    @Test fun animeLookupsAreTriedAgainAfterAFailure() = test {
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            if (calls.incrementAndGet() == 1) throw IOException("offline")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""[{"myanimelist":5,"thetvdb-season":1,"media":"TV"}]""".toResponseBody()).build()
        }.build()
        val anime = AnimeMapping(http)
        assertNull(anime.malEpisode("tvdb:1", 1, 3))
        assertEquals(5, anime.malEpisode("tvdb:1", 1, 3)?.malId)
    }
}
