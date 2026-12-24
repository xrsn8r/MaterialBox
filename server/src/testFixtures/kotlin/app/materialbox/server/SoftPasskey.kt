package app.materialbox.server

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A passkey made in software: answers a browser's create() and get() the way a phone would. */
class SoftPasskey(val domain: String, val origin: String = "https://$domain", val verifies: Boolean = true) {
    val id: ByteArray = ByteArray(32).also(SecureRandom()::nextBytes)
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private var user = ""

    private fun clientData(type: String, challenge: String) =
        """{"type":"$type","challenge":"$challenge","origin":"$origin","crossOrigin":false}""".toByteArray()

    /** rpIdHash, flags (present, verified, has key), counter. */
    private fun authData(withKey: Boolean): ByteArray {
        val flags = 1 or (if (verifies) 4 else 0) or (if (withKey) 0x40 else 0)
        val head = sha256(domain.toByteArray()) + flags.toByte() + ByteArray(4)
        if (!withKey) return head
        return head + ByteArray(16) + ByteBuffer.allocate(2).putShort(id.size.toShort()).array() + id + coseKey()
    }

    private fun coseKey(): ByteArray {
        val w = (keys.public as ECPublicKey).w
        fun coord(n: java.math.BigInteger) = n.toByteArray().let { b -> ByteArray(32).also { out -> val t = b.takeLast(32).toByteArray(); t.copyInto(out, 32 - t.size) } }
        // {1: 2, 3: -7, -1: 1, -2: x, -3: y}
        return byteArrayOf(0xa5.toByte(), 1, 2, 3, 0x26, 0x20, 1, 0x21, 0x58, 32) + coord(w.affineX) + byteArrayOf(0x22, 0x58, 32) + coord(w.affineY)
    }

    fun create(options: JsonObject): JsonObject {
        user = options.getValue("user").jsonObject.getValue("id").jsonPrimitive.content
        val auth = authData(withKey = true)
        val out = ByteArrayOutputStream()
        out.write(0xa3)
        fun text(s: String) { out.write(0x60 + s.length); out.write(s.toByteArray()) }
        text("fmt"); text("none"); text("attStmt"); out.write(0xa0)
        text("authData"); out.write(byteArrayOf(0x59, (auth.size shr 8).toByte(), auth.size.toByte())); out.write(auth)
        return credential {
            put("clientDataJSON", b64(clientData("webauthn.create", options.challenge())))
            put("attestationObject", b64(out.toByteArray()))
        }
    }

    fun get(options: JsonObject): JsonObject {
        val auth = authData(withKey = false)
        val client = clientData("webauthn.get", options.challenge())
        val signature = Signature.getInstance("SHA256withECDSA").apply { initSign(keys.private); update(auth + sha256(client)) }.sign()
        return credential {
            put("clientDataJSON", b64(client)); put("authenticatorData", b64(auth)); put("signature", b64(signature)); put("userHandle", user)
        }
    }

    private fun credential(response: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("id", b64(id)); put("rawId", b64(id)); put("type", "public-key")
        if (!origin.startsWith("android:")) {
            putJsonObject("response", response); putJsonObject("clientExtensionResults") {}
        } else {
            // Android says a little more than browsers' answers do.
            put("authenticatorAttachment", "platform")
            putJsonObject("clientExtensionResults") { putJsonObject("credProps") { put("rk", true) } }
            putJsonObject("response") {
                response()
                putJsonArray("transports") { add("internal"); add("hybrid") }
                put("publicKeyAlgorithm", -7); put("publicKey", "AAAA")
            }
        }
    }

    private fun JsonObject.challenge() = getValue("challenge").jsonPrimitive.content
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun b64(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
}
