package app.materialbox.server

import io.ktor.server.routing.get
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// What requests and answers look like.

@Serializable data class LoginResponse(val token: String, val deviceId: String, val profiles: List<Profile>, /** What the approving device passed on, sealed for this one. */ val box: String? = null)
@Serializable data class ProfileRequest(val name: String? = null, val color: Long? = null, val avatar: String? = null)
@Serializable data class SyncRequest(val profile: String, val since: Long = 0, val changes: List<SyncRecord> = emptyList())
@Serializable data class SyncResponse(val seq: Long, val changes: List<SyncRecord>, val more: Boolean)
@Serializable data class Health(val ok: Boolean, val version: String)
@Serializable data class ApiError(val error: String)
@Serializable data class AddonList(val urls: List<String>)
@Serializable data class RecordItem(val key: String, val value: JsonElement?, val updatedAt: Long)
@Serializable data class PinChange(val pin: String? = null)
@Serializable data class PinCheck(val pin: String)
@Serializable data class PairStart(val deviceName: String = "Device", val web: Boolean = false, val key: String? = null)
@Serializable data class PairCode(val code: String, val secret: String, val expiresInSeconds: Long, val intervalSeconds: Int)
@Serializable data class PairOffer(val direct: Boolean = true)
@Serializable data class PairClaim(val code: String, val deviceName: String = "Device", val key: String? = null)
@Serializable data class PairPoll(val secret: String)
@Serializable data class PairApprove(val code: String, val box: String? = null)
@Serializable data class PairInfo(val deviceName: String, val key: String? = null)
@Serializable data class ProfileOverview(val addons: List<String>, val counts: Map<String, Int>)

/** What the sign-in pages and apps need to know before anyone has signed in. */
@Serializable data class SignInWays(val passkeys: Boolean, /** Always false. Older apps can't do without it. */ val password: Boolean)
/** A passkey attempt: what to hand the browser, and the id to finish with. */
@Serializable data class PasskeyStart(val id: String, val publicKey: JsonObject)
@Serializable data class PasskeyFinish(val id: String, val credential: JsonObject, val deviceName: String = "Web browser", val name: String = "", val web: Boolean = true)
@Serializable data class PasskeyName(val name: String)
@Serializable data class PasskeyInfo(val id: String, val name: String, val createdAt: Long, val lastUsed: Long)
@Serializable data class Security(val passkeys: List<PasskeyInfo>, val recoveryCodes: Int, val confirmed: Boolean)
@Serializable data class RecoveryLogin(val code: String, val deviceName: String = "Web browser")
@Serializable data class RecoveryCodeList(val codes: List<String>)
@Serializable data class ConfirmCode(val code: String)
