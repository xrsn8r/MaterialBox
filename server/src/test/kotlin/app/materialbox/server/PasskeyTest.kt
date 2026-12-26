package app.materialbox.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.statement.bodyAsText
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val DOMAIN = "sync.example.com"

class PasskeyTest {
    private val dir: File = Files.createTempDirectory("mbpasskeys").toFile()

    private fun withServer(block: suspend (Site, Store) -> Unit) {
        val store = Store(File(dir, "test.db"))
        testApplication {
            application { module(store, domain = DOMAIN) }
            block(Site(createClient { install(ContentNegotiation) { json() } }, store), store)
        }
        store.close()
    }

    /** Requests a page makes, each visitor with their own address as Caddy passes it on. */
    private class Site(val http: HttpClient, val store: Store) {
        suspend inline fun <reified T> post(path: String, body: T, token: String? = null, from: String = "203.0.113.9"): HttpResponse =
            http.post("/api$path") { token?.let(::bearerAuth); header("X-Forwarded-For", from); contentType(ContentType.Application.Json); setBody(body) }

        suspend fun code(code: String = store.newServerCode(), from: String = "203.0.113.9") = post("/recovery", RecoveryLogin(code, "Test"), from = from)
        suspend fun security(token: String) = http.get("/api/security") { bearerAuth(token) }.body<Security>()
        suspend fun ways() = http.get("/api/auth").body<SignInWays>()

        suspend fun add(key: SoftPasskey, token: String, name: String = "Pixel"): HttpResponse {
            val start = post("/passkeys/add/start", JsonObject(emptyMap()), token)
            if (start.status != HttpStatusCode.OK) return start
            val s = start.body<PasskeyStart>()
            return post("/passkeys/add/finish", PasskeyFinish(s.id, key.create(s.publicKey), name = name), token)
        }
        suspend fun start() = post("/passkeys/login/start", JsonObject(emptyMap())).body<PasskeyStart>()
        suspend fun signIn(key: SoftPasskey): HttpResponse = start().let { post("/passkeys/login/finish", PasskeyFinish(it.id, key.get(it.publicKey), "Web · Chrome")) }
        suspend fun codes(token: String) = post("/recovery-codes", JsonObject(emptyMap()), token).body<RecoveryCodeList>().codes
        suspend fun remove(id: String, token: String) = http.delete("/api/passkeys/$id") { bearerAuth(token) }
    }

    @Test fun aPasskeySignsIn() = withServer { site, _ ->
        assertEquals(SignInWays(passkeys = false, password = false), site.ways())
        val t = site.code().body<LoginResponse>().token
        val key = SoftPasskey(DOMAIN)
        assertEquals(HttpStatusCode.NoContent, site.add(key, t).status)
        assertEquals(SignInWays(passkeys = true, password = false), site.ways())
        assertEquals("Pixel", site.security(t).passkeys.single().name)
        assertEquals(0, site.security(t).passkeys.single().lastUsed)
        val login = site.signIn(key).body<LoginResponse>()
        assertEquals(1, login.profiles.size)
        val s = site.security(login.token)
        assertTrue(s.confirmed && s.passkeys.single().lastUsed > 0)
        assertEquals(HttpStatusCode.NoContent, site.http.patch("/api/passkeys/${s.passkeys.single().id}") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(PasskeyName("PC")) }.status)
        assertEquals("PC", site.security(t).passkeys.single().name)
    }

    /** Android signs with the app's certificate instead of an address, and adds fields browsers don't. */
    @Test fun thePhoneAppsUseThemToo() = withServer { site, store ->
        val links = site.http.get("/.well-known/assetlinks.json").body<JsonArray>().map { it.jsonObject.getValue("target").jsonObject }
        assertEquals(listOf("app.materialbox", "app.materialbox.music"), links.map { it.getValue("package_name").jsonPrimitive.content })
        val t = site.code().body<LoginResponse>().token
        // One passkey, made in either app, signs in to both.
        val origins = links.map { app ->
            val certificate = app.getValue("sha256_cert_fingerprints").jsonArray.single().jsonPrimitive.content.split(":").map { it.toInt(16).toByte() }.toByteArray()
            "android:apk-key-hash:" + Base64.getUrlEncoder().withoutPadding().encodeToString(certificate)
        }
        for (origin in origins) {
            val phone = SoftPasskey(DOMAIN, origin = origin)
            assertEquals(HttpStatusCode.NoContent, site.add(phone, t).status)
            assertEquals(HttpStatusCode.OK, site.signIn(phone).status)
        }
        // Any other app is refused.
        assertEquals(HttpStatusCode.BadRequest, site.add(SoftPasskey(DOMAIN, origin = "android:apk-key-hash:" + "A".repeat(43)), t).status)
        assertEquals(2, store.passkeys().size)
    }

    @Test fun onlyTheRightPasskeyForThisSiteWorksAndOnlyOnce() = withServer { site, _ ->
        val t = site.code().body<LoginResponse>().token
        val key = SoftPasskey(DOMAIN); site.add(key, t)
        assertEquals(HttpStatusCode.BadRequest, site.signIn(SoftPasskey(DOMAIN)).status, "a stranger's passkey")
        // The same answer can't be sent twice, and not for another attempt.
        val start = site.start()
        val answer = key.get(start.publicKey)
        assertEquals(HttpStatusCode.OK, site.post("/passkeys/login/finish", PasskeyFinish(start.id, answer)).status)
        assertEquals(HttpStatusCode.BadRequest, site.post("/passkeys/login/finish", PasskeyFinish(start.id, answer)).status, "replayed")
        assertEquals(HttpStatusCode.BadRequest, site.post("/passkeys/login/finish", PasskeyFinish(site.start().id, answer)).status, "another challenge")
        // Made on a look-alike site, or without checking who holds the device.
        assertEquals(HttpStatusCode.BadRequest, site.add(SoftPasskey(DOMAIN, origin = "https://sync.example.com.evil.test"), t).status)
        assertEquals(HttpStatusCode.BadRequest, site.add(SoftPasskey(domain = "evil.test"), t).status)
        assertEquals(HttpStatusCode.BadRequest, site.add(SoftPasskey(DOMAIN, verifies = false), t).status)
        assertEquals(1, site.security(t).passkeys.size)
    }

    @Test fun attemptsRunOut() {
        val store = Store(File(dir, "clock.db"))
        var now = 1_000_000L
        val passkeys = Passkeys(store, "https://Sync.Example.com/", clock = { now })
        assertEquals(DOMAIN, passkeys.domain)
        val key = SoftPasskey(DOMAIN)
        val (id, options) = passkeys.startAdding("a")
        now += Passkeys.TTL_MS + 1
        assertEquals(Passkeys.EXPIRED, runCatching { passkeys.finishAdding(id, "a", key.create(options), "x") }.exceptionOrNull()?.message)
        val (id2, options2) = passkeys.startAdding("a")
        assertEquals(Passkeys.EXPIRED, runCatching { passkeys.finishAdding(id2, "b", key.create(options2), "x") }.exceptionOrNull()?.message, "started by another device")
        store.close()
    }

    /** Someone with a copy of a browser's sign-in (or a device signed in with a code) can't take the account over. */
    @Test fun sensitiveActionsNeedConfirming() = withServer { site, store ->
        val t = site.code().body<LoginResponse>().token
        val key = SoftPasskey(DOMAIN); site.add(key, t)
        val stolen = store.addDevice("Web · Chrome", web = true).second
        val none = JsonObject(emptyMap())
        val needed = HttpStatusCode(428, "")
        val me = store.profiles().single().id
        assertEquals(needed, site.http.get("/api/backup") { bearerAuth(stolen) }.status)
        assertEquals(needed, site.post("/profiles/$me/pin", PinChange("1234"), stolen).status)
        assertEquals(needed, site.post("/passkeys/add/start", none, stolen).status)
        assertEquals(needed, site.remove(store.passkeys().single().id, stolen).status)
        assertEquals(needed, site.post("/recovery-codes", none, stolen).status)
        val code = site.post("/pair/start", PairStart("TV")).body<PairCode>().code
        assertEquals(needed, site.post("/pair/approve", PairApprove(code), stolen).status)
        // Nor by finishing what the owner started.
        val started = site.post("/passkeys/add/start", none, t).body<PasskeyStart>()
        assertEquals(HttpStatusCode.BadRequest, site.post("/passkeys/add/finish", PasskeyFinish(started.id, SoftPasskey(DOMAIN).create(started.publicKey)), stolen).status)

        assertEquals(HttpStatusCode.Forbidden, site.post("/confirm", ConfirmCode("nope"), stolen).status)
        val start = site.start()
        assertEquals(HttpStatusCode.NoContent, site.post("/confirm/passkey", PasskeyFinish(start.id, key.get(start.publicKey)), stolen).status)
        assertEquals(HttpStatusCode.OK, site.http.get("/api/backup") { bearerAuth(stolen) }.status)
        assertEquals(HttpStatusCode.NoContent, site.post("/pair/approve", PairApprove(code), stolen).status)
        // An app approves without it, as before.
        val phone = store.addDevice("Pixel").second
        val other = site.post("/pair/start", PairStart("PC")).body<PairCode>().code
        assertEquals(HttpStatusCode.NoContent, site.post("/pair/approve", PairApprove(other), phone).status)
    }

    @Test fun oneWorkingPasskeyStaysAndCodesGetBackIn() = withServer { site, store ->
        val t = site.code().body<LoginResponse>().token
        val key = SoftPasskey(DOMAIN); site.add(key, t)
        val mine = site.signIn(key).body<LoginResponse>().token
        val codes = site.codes(mine)
        assertEquals(8, codes.toSet().size)
        assertTrue(codes.all { it.matches(Regex("([A-Z2-9]{4}-){3}[A-Z2-9]{4}")) })
        // The last working passkey stays; one that never signed in doesn't count.
        site.add(SoftPasskey(DOMAIN), mine, "Untried")
        assertEquals(HttpStatusCode.Conflict, site.remove(store.passkeys().first { it.name == "Pixel" }.id, mine).status)
        assertEquals(HttpStatusCode.NoContent, site.remove(store.passkeys().first { it.name == "Untried" }.id, mine).status)

        // Lost every passkey: a code gets in once, and can add a new one.
        val rescued = site.post("/recovery", RecoveryLogin(codes[0].lowercase().replace("-", " "))).body<LoginResponse>().token
        assertEquals(HttpStatusCode.Forbidden, site.post("/recovery", RecoveryLogin(codes[0])).status)
        assertEquals(7, site.security(rescued).recoveryCodes)
        val new = SoftPasskey(DOMAIN)
        assertEquals(HttpStatusCode.NoContent, site.add(new, rescued, "New phone").status)
        assertEquals(HttpStatusCode.OK, site.signIn(new).status)
        // New codes replace the old ones.
        site.codes(rescued)
        assertEquals(HttpStatusCode.Forbidden, site.post("/recovery", RecoveryLogin(codes[1]), from = "198.51.100.7").status)
    }

    /** The first way in, and the last: only someone on the server can make one. */
    @Test fun aCodeFromTheServerWorksOnceForAnHour() = withServer { site, store ->
        val code = store.newServerCode()
        assertEquals(HttpStatusCode.OK, site.code(code.lowercase()).status)
        assertEquals(HttpStatusCode.Forbidden, site.code(code).status, "used")
        val old = store.newServerCode()
        val token = site.code().body<LoginResponse>().token
        assertEquals(HttpStatusCode.Forbidden, site.code(old).status, "replaced")
        assertFalse(store.useOwnersCode(store.newServerCode(), System.currentTimeMillis() + Store.SERVER_CODE_MS), "too late")
        assertTrue(site.security(token).confirmed)
        // It also says it's the owner, on a device that signed in some other way.
        val phone = store.addDevice("Pixel").second
        assertEquals(428, site.add(SoftPasskey(DOMAIN), phone).status.value)
        assertEquals(HttpStatusCode.NoContent, site.post("/confirm", ConfirmCode(store.newServerCode()), phone, from = "198.51.100.9").status)
        assertEquals(HttpStatusCode.NoContent, site.add(SoftPasskey(DOMAIN), phone).status)
        // Apps from when there was a password are told what to do.
        assertEquals(HttpStatusCode.Forbidden, site.post("/login", JsonObject(emptyMap()), from = "198.51.100.9").status)
        assertTrue("\"password\":false" in site.http.get("/api/auth").bodyAsText())
    }

    @Test fun oneVisitorsGuessesDontBlockAnother() = withServer { site, _ ->
        repeat(5) { site.code("guess $it", from = "198.51.100.1") }
        assertEquals(HttpStatusCode.TooManyRequests, site.code(from = "198.51.100.1").status)
        assertEquals(HttpStatusCode.OK, site.code(from = "203.0.113.9").status)
        // Made-up addresses in front of the real one don't help.
        assertEquals(HttpStatusCode.TooManyRequests, site.code(from = "1.2.3.4, 198.51.100.1").status)
    }

    @Test fun visitorsAreToldApart() {
        assertEquals("203.0.113.9", visitorOf("172.18.0.3", "203.0.113.9"))
        assertEquals("198.51.100.1", visitorOf("198.51.100.1", "203.0.113.9"), "only Caddy is believed")
        assertEquals("172.18.0.3", visitorOf("172.18.0.3", null))
        assertEquals("172.18.0.3", visitorOf("172.18.0.3", "not an address"))
        assertEquals(visitorOf("172.18.0.3", "2001:db8:1:2::1"), visitorOf("172.18.0.3", "2001:db8:1:2:ffff::9"))
        assertNotEquals(visitorOf("172.18.0.3", "2001:db8:1:2::1"), visitorOf("172.18.0.3", "2001:db8:1:3::1"))
        assertEquals("localhost", visitorOf("localhost", null))
    }

    @Test fun browsersAreSignedOutAfterAMonthWithoutUse() {
        val store = Store(File(dir, "idle.db"))
        val day = 24 * 60 * 60 * 1000L
        val start = 1_000 * day
        val web = store.addDevice("Web · Chrome", web = true, now = start).second
        val app = store.addDevice("Pixel", now = start).second
        assertNotNull(store.deviceForToken(web, start + 29 * day))
        assertNotNull(store.deviceForToken(web, start + 58 * day), "using it keeps it")
        assertNull(store.deviceForToken(web, start + 89 * day))
        assertNotNull(store.deviceForToken(app, start + 900 * day))
        store.addDevice("Web · Safari", web = true, now = start)
        assertEquals(listOf("Pixel"), store.devices(start + 40 * day).map { it.name })
        store.close()
    }

    /** From 1.12.0: browsers are told by their names, and stay signed in for now. */
    @Test fun olderSignInsAreKept() {
        val file = File(dir, "old.db")
        java.sql.DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
            c.createStatement().use {
                it.execute("CREATE TABLE devices (id TEXT PRIMARY KEY, name TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE, created_at INTEGER NOT NULL, last_seen INTEGER NOT NULL)")
                val now = System.currentTimeMillis()
                it.execute("INSERT INTO devices VALUES ('1','Web browser','${Store.hash("a")}',1,$now), ('2','Web · Edge','${Store.hash("b")}',1,$now), ('3','Pixel','${Store.hash("c")}',1,1)")
            }
        }
        val store = Store(file)
        assertEquals(mapOf("Web browser" to true, "Web · Edge" to true, "Pixel" to false), store.devices().associate { it.name to it.web })
        store.close()
    }
}
