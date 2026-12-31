package app.materialbox.desktop

import app.materialbox.data.sync.signInWithPasskey
import app.materialbox.data.sync.addPasskey
import app.materialbox.data.sync.confirmOwner
import app.materialbox.data.sync.confirmOwnerWithPasskey
import app.materialbox.data.sync.startCodeSignIn
import app.materialbox.data.sync.awaitCodeSignIn
import app.materialbox.data.sync.signInWithCode
import app.materialbox.data.sync.approveDeviceCode
import app.materialbox.data.PrefStore
import app.materialbox.data.sync.SyncException
import app.materialbox.data.sync.SyncManager
import app.materialbox.server.SoftPasskey
import java.net.URI
import java.nio.file.Files
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient

/** What the phone app does with passkeys, against a real server without any: see [RealServer]. MB_E2E_CODE is a code from the server that wasn't used yet. Skipped otherwise. */
class PasskeyE2ETest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun thePhoneAddsAPasskeyAndSignsInWithIt() = runBlocking {
        val server = RealServer.url
        val ownersCode = System.getenv("MB_E2E_CODE")
        if (server == null || ownersCode == null) return@runBlocking
        val target = json.parseToJsonElement(URI("$server/.well-known/assetlinks.json").toURL().readText()).jsonArray[0].jsonObject.getValue("target").jsonObject
        val hash = target.getValue("sha256_cert_fingerprints").jsonArray[0].jsonPrimitive.content.split(":").map { it.toInt(16).toByte() }.toByteArray()
        val key = SoftPasskey("localhost", "android:apk-key-hash:" + Base64.getUrlEncoder().withoutPadding().encodeToString(hash))
        val create: suspend (String) -> String = { key.create(json.parseToJsonElement(it).jsonObject).toString() }
        val get: suspend (String) -> String = { key.get(json.parseToJsonElement(it).jsonObject).toString() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        fun phone() = SyncManager(
            object : PrefStore {
                override val data = MutableStateFlow<Map<String, Any>>(emptyMap())
                override suspend fun edit(block: (MutableMap<String, Any>) -> Unit) = data.update { it.toMutableMap().also(block) }
            },
            Files.createTempDirectory("mb-pk").toFile(), { "Test phone" }, OkHttpClient(), json, scope,
        )
        try {
            val a = phone()
            assertTrue("no passkey yet" in assertFailsWith<SyncException> { a.signInWithPasskey(server, get) }.message!!)
            val first = phone().also { it.signInWithCode(server, RealServer.code()) }
            // Signed in with a code, so it has to confirm it's the owner before adding one.
            val code = a.startCodeSignIn(server)
            first.approveDeviceCode(code.code)
            a.awaitCodeSignIn(code)
            a.syncNow()
            assertEquals(false, a.hasPasskey.first { it != null })
            assertEquals(SyncManager.CONFIRM, assertFailsWith<SyncException> { a.addPasskey(create) }.code)
            assertFailsWith<SyncException> { a.confirmOwner("not the code") }
            a.confirmOwner(ownersCode)
            a.addPasskey(create)
            assertEquals(true, a.hasPasskey.value)
            val b = phone()
            assertEquals(1, b.signInWithPasskey(server, get).size)
            b.syncNow()
            b.confirmOwnerWithPasskey(get)
        } finally { scope.cancel() }
    }
}
