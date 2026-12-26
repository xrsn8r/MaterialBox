package app.materialbox.server

import io.ktor.client.request.patch
import io.ktor.client.statement.readRawBytes
import kotlinx.serialization.json.jsonArray
import io.ktor.client.statement.bodyAsText
import io.ktor.client.request.put
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerTest {
    private val password = "correct horse battery"
    private val dir: File = Files.createTempDirectory("mbserver").toFile()

    private fun withServer(block: suspend ApplicationTestBuilder.(HttpClient, Store) -> Unit) {
        val store = Store(File(dir, "test.db"))
        testApplication {
            application { module(store, password) }
            val client = createClient { install(ContentNegotiation) { json() } }
            block(client, store)
        }
        store.close()
    }

    private suspend fun HttpClient.login(pw: String = password) = post("/api/login") {
        contentType(ContentType.Application.Json)
        setBody(LoginRequest(pw, "Pixel 9 Pro"))
    }

    private suspend fun HttpClient.sync(token: String, req: SyncRequest) = post("/api/sync") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(req)
    }.body<SyncResponse>()

    @Test fun webPageIsServedWithStrictHeaders() = withServer { client, _ ->
        val res = client.get("/")
        assertEquals(HttpStatusCode.OK, res.status)
        assertTrue(res.bodyAsText().contains("app.js"))
        assertTrue(res.headers["Content-Security-Policy"]!!.contains("script-src 'self'"))
        assertEquals("DENY", res.headers["X-Frame-Options"])
        assertEquals(HttpStatusCode.OK, client.get("/app.js").status)
    }

    @Test fun profileAddonsCanBeSetAndReachDevicesThroughSync() = withServer { client, _ ->
        val t = client.login().body<LoginResponse>()
        val me = t.profiles.single().id
        val put = client.put("/api/profiles/$me/addons") {
            bearerAuth(t.token); contentType(ContentType.Application.Json)
            setBody(AddonList(listOf("https://b.example/manifest.json", "https://a.example/manifest.json")))
        }
        assertEquals(HttpStatusCode.OK, put.status)
        val overview = client.get("/api/profiles/$me/overview") { bearerAuth(t.token) }.body<ProfileOverview>()
        assertEquals(listOf("https://a.example/manifest.json", "https://b.example/manifest.json"), overview.addons)
        // The phone sees it as an ordinary synced setting.
        val rec = client.sync(t.token, SyncRequest(me, 0)).changes.single { it.kind == "setting" && it.key == "addon_urls" }
        assertEquals(2, rec.value!!.jsonArray.size)
        // Bad URLs are refused.
        val bad = client.put("/api/profiles/$me/addons") {
            bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(AddonList(listOf("javascript:alert(1)")))
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test fun passwordCanBeChangedAndOtherDevicesAreSignedOut() = withServer { client, _ ->
        val web = client.login().body<LoginResponse>()
        val phone = client.login().body<LoginResponse>()
        fun change(current: String, new: String) = kotlinx.coroutines.runBlocking {
            client.post("/api/password") { bearerAuth(web.token); contentType(ContentType.Application.Json); setBody(PasswordChange(current, new)) }
        }
        assertEquals(HttpStatusCode.Forbidden, change("not it at all", "a brand new password").status)
        assertEquals(HttpStatusCode.NoContent, change(password, "a brand new password").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/profiles") { bearerAuth(phone.token) }.status)
        assertEquals(HttpStatusCode.OK, client.get("/api/profiles") { bearerAuth(web.token) }.status)
        // (Password attempts share the 5-a-minute limit, so the old password isn't retried here.)
        assertEquals(HttpStatusCode.OK, client.login("a brand new password").status)
    }

    @Test fun historyAndWatchlistCanBeBrowsedAndRemoved() = withServer { client, _ ->
        val t = client.login().body<LoginResponse>()
        val me = t.profiles.single().id
        val item = buildJsonObject { put("title", "Frieren") }
        client.sync(t.token, SyncRequest(me, 0, listOf(
            SyncRecord("watchlist", "tvdb:1", item, updatedAt = 1_000),
            SyncRecord("log", "tvdb:1|tvdb:1:1:1", item, updatedAt = 2_000),
        )))
        val list = client.get("/api/profiles/$me/records?kind=watchlist") { bearerAuth(t.token) }.body<List<RecordItem>>()
        assertEquals(listOf("tvdb:1"), list.map { it.key })
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/profiles/$me/records?kind=watchlist&key=tvdb:1") { bearerAuth(t.token) }.status)
        assertTrue(client.get("/api/profiles/$me/records?kind=watchlist") { bearerAuth(t.token) }.body<List<RecordItem>>().isEmpty())
        // The phone sees the removal as an ordinary deletion.
        assertTrue(client.sync(t.token, SyncRequest(me, 0)).changes.single { it.kind == "watchlist" }.deleted)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/profiles/$me/records?kind=secrets") { bearerAuth(t.token) }.status)
    }

    @Test fun onlyKnownSettingsWithValidValuesCanBeEdited() = withServer { client, _ ->
        val t = client.login().body<LoginResponse>()
        val me = t.profiles.single().id
        suspend fun put(body: String) = client.put("/api/profiles/$me/settings") { bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(body) }.status
        assertEquals(HttpStatusCode.NoContent, put("""{"theme_mode":"DARK","pure_black":true,"player_anime":"EXOPLAYER"}"""))
        assertEquals(HttpStatusCode.BadRequest, put("""{"theme_mode":"PURPLE"}"""))
        assertEquals(HttpStatusCode.BadRequest, put("""{"pure_black":"yes"}"""))
        assertEquals(HttpStatusCode.BadRequest, put("""{"tmdb_key":"x"}"""))
        assertEquals(HttpStatusCode.NoContent, put("""{"theme_mode":null}"""))
        val settings = client.get("/api/profiles/$me/records?kind=setting") { bearerAuth(t.token) }.body<List<RecordItem>>().associate { it.key to it.value }
        assertEquals(setOf("pure_black", "player_anime"), settings.keys)
    }

    @Test fun backupDownloadsTheDatabase() = withServer { client, _ ->
        val t = client.login().body<LoginResponse>()
        val res = client.get("/api/backup") { bearerAuth(t.token) }
        assertEquals(HttpStatusCode.OK, res.status)
        assertTrue(res.headers["Content-Disposition"]!!.contains("attachment"))
        assertEquals("SQLite format 3", String(res.readRawBytes().copyOfRange(0, 15)))
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/backup").status)
    }

    @Test fun profilePinIsSetByTheOwnerAndUnlocksWithTheRightPin() = withServer { client, _ ->
        val t = client.login().body<LoginResponse>()
        val me = t.profiles.single().id
        suspend fun setPin(pin: String?) = client.post("/api/profiles/$me/pin") {
            bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(PinChange(pin))
        }
        suspend fun unlock(pin: String) = client.post("/api/profiles/$me/unlock") {
            bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(PinCheck(pin))
        }.status
        assertEquals(HttpStatusCode.NoContent, unlock("0000")) // no PIN set: always opens
        assertEquals(HttpStatusCode.BadRequest, setPin("12a4").status)
        assertTrue(setPin("1234").body<Profile>().locked)
        assertTrue(client.get("/api/profiles") { bearerAuth(t.token) }.body<List<Profile>>().single().locked)
        assertEquals(HttpStatusCode.Forbidden, unlock("4321"))
        assertEquals(HttpStatusCode.NoContent, unlock("1234"))
        assertTrue(!setPin(null).body<Profile>().locked)
    }

    @Test fun healthNeedsNoSignIn() = withServer { client, _ ->
        assertEquals(HttpStatusCode.OK, client.get("/api/health").status)
    }

    @Test fun wrongPasswordIsRejectedAndEndpointsNeedAToken() = withServer { client, _ ->
        assertEquals(HttpStatusCode.Unauthorized, client.login("nope").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/profiles").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/profiles") { bearerAuth("made-up") }.status)
    }

    @Test fun loginGivesATokenAndTheDefaultProfile() = withServer { client, _ ->
        val res = client.login().body<LoginResponse>()
        assertEquals(listOf("Me"), res.profiles.map { it.name })
        assertEquals(HttpStatusCode.OK, client.get("/api/profiles") { bearerAuth(res.token) }.status)
    }

    @Test fun tooManyPasswordGuessesAreSlowedDown() = withServer { client, _ ->
        repeat(5) { client.login("guess$it") }
        assertEquals(HttpStatusCode.TooManyRequests, client.login().status)
    }

    @Test fun signingOutAnotherDeviceRevokesItsToken() = withServer { client, _ ->
        val phone = client.login().body<LoginResponse>()
        val tv = client.login().body<LoginResponse>()
        val devices = client.get("/api/devices") { bearerAuth(phone.token) }.body<List<Device>>()
        assertEquals(2, devices.size)
        assertTrue(devices.single { it.id == phone.deviceId }.current)
        client.delete("/api/devices/${tv.deviceId}") { bearerAuth(phone.token) }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/profiles") { bearerAuth(tv.token) }.status)
    }

    @Test fun profilesCanBeAddedButNotAllDeleted() = withServer { client, _ ->
        val t = client.login().body<LoginResponse>()
        val me = t.profiles.single()
        val kid = client.post("/api/profiles") {
            bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(ProfileRequest("Kid", 0xFF00AA00))
        }.body<Profile>()
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/profiles/${kid.id}") { bearerAuth(t.token) }.status)
        assertEquals(HttpStatusCode.Conflict, client.delete("/api/profiles/${me.id}") { bearerAuth(t.token) }.status)
    }

    @Test fun profilesKeepTheirCharacter() = withServer { client, _ ->
        val t = client.login().body<LoginResponse>()
        suspend fun change(id: String, body: String) = client.patch("/api/profiles/$id") {
            bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(body)
        }.body<Profile>()
        val kid = client.post("/api/profiles") {
            bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(ProfileRequest("Kid", 0xFF00AA00, "fox"))
        }.body<Profile>()
        assertEquals("fox", kid.avatar)
        assertEquals("fox", change(kid.id, """{"name":"Kiddo"}""").avatar) // Older apps don't send one.
        assertEquals("owl", change(kid.id, """{"avatar":"owl"}""").avatar)
        assertEquals("Kiddo", client.get("/api/profiles") { bearerAuth(t.token) }.body<List<Profile>>().single { it.avatar == "owl" }.name)
        assertNull(change(kid.id, """{"avatar":""}""").avatar)
        assertNull(change(kid.id, """{"avatar":"<svg>"}""").avatar)
    }

    @Test fun changesSyncBetweenDevicesAndNewestWins() = withServer { client, _ ->
        val phone = client.login().body<LoginResponse>()
        val tv = client.login().body<LoginResponse>()
        val profile = phone.profiles.single().id
        val progress = buildJsonObject { put("positionMs", 60_000) }

        // Phone records progress; the TV pulls it.
        val first = client.sync(phone.token, SyncRequest(profile, 0, listOf(SyncRecord("progress", "tt1|tt1:1:1", progress, updatedAt = 1_000))))
        val pulled = client.sync(tv.token, SyncRequest(profile, 0))
        assertEquals(listOf("tt1|tt1:1:1"), pulled.changes.map { it.key })
        assertEquals(first.seq, pulled.seq)

        // An older change from the TV loses; a newer one wins and reaches the phone.
        client.sync(tv.token, SyncRequest(profile, pulled.seq, listOf(SyncRecord("progress", "tt1|tt1:1:1", JsonPrimitive("old"), updatedAt = 500))))
        assertTrue(client.sync(phone.token, SyncRequest(profile, first.seq)).changes.isEmpty())
        client.sync(tv.token, SyncRequest(profile, pulled.seq, listOf(SyncRecord("progress", "tt1|tt1:1:1", deleted = true, updatedAt = 2_000))))
        val latest = client.sync(phone.token, SyncRequest(profile, first.seq)).changes.single()
        assertTrue(latest.deleted)
        assertNull(latest.value)
    }

    @Test fun profilesDontSeeEachOthersRecords() = withServer { client, store ->
        val t = client.login().body<LoginResponse>()
        val me = t.profiles.single().id
        val other = store.createProfile("Other", 0).id
        client.sync(t.token, SyncRequest(me, 0, listOf(SyncRecord("watched", "a", JsonPrimitive(true), updatedAt = 1))))
        client.sync(t.token, SyncRequest(ACCOUNT_SCOPE, 0, listOf(SyncRecord("addons", "list", JsonPrimitive("x"), updatedAt = 1))))
        assertTrue(client.sync(t.token, SyncRequest(other, 0)).changes.isEmpty())
        assertEquals(listOf("addons"), client.sync(t.token, SyncRequest(ACCOUNT_SCOPE, 0)).changes.map { it.kind })
    }

    @Test fun unknownProfileAndOversizedRequestsAreRefused() = withServer { client, _ ->
        val t = client.login().body<LoginResponse>()
        val bad = client.post("/api/sync") {
            bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(SyncRequest("nope"))
        }
        assertEquals(HttpStatusCode.NotFound, bad.status)
        val big = client.post("/api/sync") {
            bearerAuth(t.token); contentType(ContentType.Application.Json)
            setBody(SyncRequest(t.profiles.single().id, 0, listOf(SyncRecord("x", "k", JsonPrimitive("a".repeat(70_000)), updatedAt = 1))))
        }
        assertEquals(HttpStatusCode.BadRequest, big.status)
    }

    /** A database from before characters (and PINs) opens, keeps its profiles and can be changed. */
    @Test fun olderDatabasesAreUpgraded() {
        val file = File(dir, "older.db")
        java.sql.DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
            c.createStatement().use {
                it.execute("CREATE TABLE profiles (id TEXT PRIMARY KEY, name TEXT NOT NULL, color INTEGER NOT NULL, created_at INTEGER NOT NULL)")
                it.execute("INSERT INTO profiles VALUES ('a', 'Alex', 5, 7)")
            }
        }
        Store(file).use { assertNull(it.profiles().single().avatar); it.updateProfile("a", null, null, "cat") }
        Store(file).use { assertEquals(Profile("a", "Alex", 5, 7, avatar = "cat"), it.profiles().single()) }
    }

    @Test fun largeSyncsComeBackInPages() {
        val store = Store(File(dir, "pages.db"))
        val profile = store.profiles().single().id
        store.sync(profile, 0, (1..25).map { SyncRecord("watched", "k$it", JsonPrimitive(true), updatedAt = 1) })
        val first = store.sync(profile, 0, emptyList(), limit = 10)
        assertEquals(10, first.changes.size)
        assertTrue(first.more)
        val second = store.sync(profile, first.seq, emptyList(), limit = 10)
        val third = store.sync(profile, second.seq, emptyList(), limit = 10)
        assertEquals(5, third.changes.size)
        assertFalse(third.more)
        assertEquals(25, (first.changes + second.changes + third.changes).map { it.key }.toSet().size)
        store.close()
    }

    @Test fun backupsKeepAWeek() {
        val store = Store(File(dir, "backup.db"))
        val backups = File(dir, "backups")
        repeat(9) { store.backup(backups, today = LocalDate.of(2026, 12, 1).plusDays(it.toLong())) }
        val names = backups.listFiles()!!.map { it.name }.sorted()
        assertEquals(7, names.size)
        assertEquals("materialbox-2026-12-09.db", names.last())
        // A backup is a working database.
        Store(File(backups, names.last())).use { assertEquals(listOf("Me"), it.profiles().map { p -> p.name }) }
        store.close()
    }

    @Test fun codeSignInWorksOnceApprovedFromASignedInDevice() = withServer { client, _ ->
        val phone = client.login().body<LoginResponse>()
        val start = client.post("/api/pair/start") { contentType(ContentType.Application.Json); setBody(PairStart("onn 4K")) }.body<PairCode>()
        assertTrue(Regex("[A-Z2-9]{4}-[A-Z2-9]{4}").matches(start.code))
        suspend fun poll() = client.post("/api/pair/poll") { contentType(ContentType.Application.Json); setBody(PairPoll(start.secret)) }
        assertEquals(HttpStatusCode.Accepted, poll().status)

        // Approving needs a signed-in device.
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/pair/approve") { contentType(ContentType.Application.Json); setBody(PairApprove(start.code)) }.status)
        // Typed loosely: lower case, no dash.
        val typed = start.code.replace("-", "").lowercase()
        val info = client.post("/api/pair/lookup") { bearerAuth(phone.token); contentType(ContentType.Application.Json); setBody(PairApprove(typed)) }.body<PairInfo>()
        assertEquals("onn 4K", info.deviceName)
        assertEquals(HttpStatusCode.NoContent, client.post("/api/pair/approve") { bearerAuth(phone.token); contentType(ContentType.Application.Json); setBody(PairApprove(typed)) }.status)

        val tv = poll().body<LoginResponse>()
        assertTrue(tv.profiles.isNotEmpty())
        assertEquals(HttpStatusCode.OK, client.get("/api/profiles") { bearerAuth(tv.token) }.status)
        val devices = client.get("/api/devices") { bearerAuth(phone.token) }.bodyAsText()
        assertTrue("onn 4K" in devices)
        // The approval is handed out once; the code can't be reused.
        assertEquals(HttpStatusCode.Gone, poll().status)
        assertEquals(HttpStatusCode.NotFound, client.post("/api/pair/approve") { bearerAuth(phone.token); contentType(ContentType.Application.Json); setBody(PairApprove(start.code)) }.status)
    }

    @Test fun aCodeShownByThePhoneSignsANewDeviceInOnce() = withServer { client, _ ->
        val phone = client.login().body<LoginResponse>()
        suspend fun send(path: String, body: Any, token: String? = null) = client.post(path) { token?.let { bearerAuth(it) }; contentType(ContentType.Application.Json); setBody(body) }
        assertEquals(HttpStatusCode.Unauthorized, send("/api/pair/offer", PairOffer()).status)
        val first = send("/api/pair/offer", PairOffer(), phone.token).body<PairCode>(); val offer = send("/api/pair/offer", PairOffer(), phone.token).body<PairCode>()
        assertEquals(HttpStatusCode.Accepted, send("/api/pair/offered", PairPoll(offer.secret), phone.token).status)
        assertEquals(HttpStatusCode.BadRequest, send("/api/pair/claim", PairClaim(first.code, "PC")).status, "Replaced by the second")

        val claim = send("/api/pair/claim", PairClaim(offer.code.replace("-", "").lowercase(), "PC")).body<PairCode>()
        val pc = send("/api/pair/poll", PairPoll(claim.secret)).body<LoginResponse>()
        assertEquals(HttpStatusCode.OK, client.get("/api/profiles") { bearerAuth(pc.token) }.status)
        assertEquals("PC", send("/api/pair/offered", PairPoll(offer.secret), phone.token).body<PairInfo>().deviceName)
        // Nobody else hears about it, and it can't be used again.
        assertEquals(HttpStatusCode.Gone, send("/api/pair/offered", PairPoll(offer.secret), pc.token).status)
        assertEquals(HttpStatusCode.BadRequest, send("/api/pair/claim", PairClaim(offer.code, "Another")).status)
        assertEquals(HttpStatusCode.Gone, send("/api/pair/poll", PairPoll(claim.secret)).status)
    }

    /** MB Music's code: the phone first seals its key for whoever typed it. */
    @Test fun aCodeCanWaitForThePhoneToPassItsKeyOn() = withServer { client, _ ->
        val phone = client.login().body<LoginResponse>()
        suspend fun send(path: String, body: Any, token: String? = null) = client.post(path) { token?.let { bearerAuth(it) }; contentType(ContentType.Application.Json); setBody(body) }
        val offer = send("/api/pair/offer", PairOffer(direct = false), phone.token).body<PairCode>()
        val claim = send("/api/pair/claim", PairClaim(offer.code, "PC", "public")).body<PairCode>()
        assertEquals(HttpStatusCode.Accepted, send("/api/pair/poll", PairPoll(claim.secret)).status)
        assertEquals("public", send("/api/pair/offered", PairPoll(offer.secret), phone.token).body<PairInfo>().key)
        assertEquals(HttpStatusCode.NoContent, send("/api/pair/approve", PairApprove(offer.code, "sealed"), phone.token).status)
        assertEquals("sealed", send("/api/pair/poll", PairPoll(claim.secret)).body<LoginResponse>().box)
    }

    @Test fun aSignedOutPhonesCodeStopsWorking() = withServer { client, _ ->
        val phone = client.login().body<LoginResponse>()
        val offer = client.post("/api/pair/offer") { bearerAuth(phone.token); contentType(ContentType.Application.Json); setBody(PairOffer()) }.body<PairCode>()
        client.post("/api/logout") { bearerAuth(phone.token) }
        assertEquals(HttpStatusCode.BadRequest, client.post("/api/pair/claim") { contentType(ContentType.Application.Json); setBody(PairClaim(offer.code)) }.status)
    }

    /** The approving device can pass a secret on; the server only carries it, once. */
    @Test fun approvingCanPassASealedSecretOn() = withServer { client, _ ->
        val phone = client.login().body<LoginResponse>()
        suspend fun send(path: String, body: Any, token: String? = null) = client.post(path) { token?.let { bearerAuth(it) }; contentType(ContentType.Application.Json); setBody(body) }
        val start = send("/api/pair/start", PairStart("PC", key = "public")).body<PairCode>()
        assertEquals("public", send("/api/pair/lookup", PairApprove(start.code), phone.token).body<PairInfo>().key)
        assertEquals(HttpStatusCode.BadRequest, send("/api/pair/approve", PairApprove(start.code, "x".repeat(1_001)), phone.token).status)
        assertEquals(HttpStatusCode.NoContent, send("/api/pair/approve", PairApprove(start.code, "sealed"), phone.token).status)
        assertEquals("sealed", send("/api/pair/poll", PairPoll(start.secret)).body<LoginResponse>().box)
        assertEquals(HttpStatusCode.Gone, send("/api/pair/poll", PairPoll(start.secret)).status)
        assertEquals(HttpStatusCode.BadRequest, send("/api/pair/start", PairStart("PC", key = "x".repeat(1_001))).status)
    }

    /** MB Music shares the account and its profiles, but neither app sees the other's records. */
    @Test fun musicHasItsOwnSpaceInAProfile() = withServer { client, store ->
        val t = client.login().body<LoginResponse>(); val me = t.profiles.single().id
        suspend fun music(req: SyncRequest) = client.post("/api/music/sync") { bearerAuth(t.token); contentType(ContentType.Application.Json); setBody(req) }
        client.sync(t.token, SyncRequest(me, 0, listOf(SyncRecord("watchlist", "tt1", JsonPrimitive("film"), 1_000))))
        val first = music(SyncRequest(me, 0, listOf(SyncRecord("liked", "a", JsonPrimitive("sealed"), 1_000)))).body<SyncResponse>()
        assertEquals(listOf("a"), first.changes.map { it.key })
        assertEquals(listOf("tt1"), client.sync(t.token, SyncRequest(me, 0)).changes.map { it.key })
        // An older change loses, a newer one wins.
        assertEquals(emptyList(), music(SyncRequest(me, first.seq, listOf(SyncRecord("liked", "a", JsonPrimitive("old"), 900)))).body<SyncResponse>().changes)
        assertEquals(JsonPrimitive("new"), music(SyncRequest(me, first.seq, listOf(SyncRecord("liked", "a", JsonPrimitive("new"), 1_100)))).body<SyncResponse>().changes.single().value)

        assertEquals(HttpStatusCode.NotFound, music(SyncRequest("nobody", 0)).status)
        assertEquals(HttpStatusCode.NotFound, music(SyncRequest(ACCOUNT_SCOPE, 0)).status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/music/sync") { contentType(ContentType.Application.Json); setBody(SyncRequest(me, 0)) }.status)

        // Starting over empties the music only.
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/music/$me") { bearerAuth(t.token) }.status)
        assertTrue(music(SyncRequest(me, 0)).body<SyncResponse>().changes.isEmpty())
        assertEquals(1, client.sync(t.token, SyncRequest(me, 0)).changes.size)

        // A deleted profile takes its music along.
        val other = store.createProfile("Other", 0)
        music(SyncRequest(other.id, 0, listOf(SyncRecord("liked", "b", JsonPrimitive("x"), 1_000))))
        store.deleteProfile(other.id)
        assertTrue(store.sync(musicScope(other.id), 0, emptyList()).changes.isEmpty())
    }

    @Test fun signInCodesExpire() {
        var now = 1_000L
        val pairing = Pairing { now }
        val o = pairing.offer("phone", direct = true)
        now += Pairing.OFFER_MS
        assertNull(pairing.offered(o.secret, "phone")); assertNull(pairing.claim(o.code, "PC", false, null) { error("expired") })
        val p = pairing.start("TV")
        assertTrue(pairing.find(p.code) != null)
        now += Pairing.TTL_MS
        assertNull(pairing.find(p.code))
        assertEquals(Pairing.Poll.Gone, pairing.poll(p.secret))
    }

    /** A device that had read further than the backup goes still gets everything after it's restored, every time. */
    @Test fun devicesReadARestoredBackupFromTheStart() {
        val dir = java.nio.file.Files.createTempDirectory("mbrestore").toFile()
        fun change(key: String, at: Long) = SyncRecord("k", key, kotlinx.serialization.json.JsonPrimitive(key), at, false)
        val backup = Store(java.io.File(dir, "a.db")).use { s ->
            s.sync("p", 0, listOf(change("one", 1), change("two", 2)))
            s.backup(dir)
        }
        var since = 500L
        repeat(2) { n ->
            val file = backup.copyTo(java.io.File(dir, "r$n.db"))
            Store(file).use { s ->
                assertEquals(0, s.sync("p", since, emptyList()).changes.size)
                s.afterRestore(1_000_000_000_000L + n * 60_000)
                val got = s.sync("p", since, emptyList())
                assertEquals(listOf("one", "two"), got.changes.map { it.key })
                since = s.sync("p", got.seq, listOf(change("later", 3))).seq
                assertEquals(0, s.sync("p", since, emptyList()).changes.size)
            }
        }
        Store(java.io.File(dir, "empty.db")).use { it.afterRestore(); assertEquals(0, it.sync("p", 0, emptyList()).changes.size) }
    }
}
