package app.materialbox.server

import io.ktor.websocket.CloseReason
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Live connections between the account's devices, all in memory.
 *
 * Clients send JSON objects with a "t" (type):
 * - `hello {kind}`: phone, tv or desktop. Sent first.
 * - `state {now}`: what this device is playing (any JSON, or null), shown to the others.
 * - `send {to, body}`: delivered to device `to` as `msg {from, body}` (remote control, Play on TV).
 * - `room.create`, `room.join {code}`, `room.leave`, `room.send {body}`: Watch Together. Room messages
 *   reach the other members as `room.msg {from, name, body}`.
 *
 * The server sends `presence {devices}` whenever someone connects, leaves or changes what's playing,
 * `room {code, members}` when the device's room changes (code null when it has none), and `error {message}`.
 */
class Live(private val store: Store) {
    private class Conn(val deviceId: String, val session: DefaultWebSocketSession) {
        @Volatile var kind: String = "phone"
        @Volatile var now: JsonElement = JsonNull
        @Volatile var room: String? = null
    }

    private val conns = ConcurrentHashMap<DefaultWebSocketSession, Conn>()
    private val rooms = ConcurrentHashMap<String, MutableSet<String>>() // code -> device ids
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()
    private val lock = Any()

    /** Runs one connection until it closes. */
    suspend fun serve(deviceId: String, session: DefaultWebSocketSession) {
        val conn = Conn(deviceId, session)
        conns[session] = conn
        try {
            broadcastPresence()
            for (frame in session.incoming) {
                if (frame !is Frame.Text) continue
                val text = frame.data.decodeToString()
                if (text.length > MAX_MESSAGE) { send(conn, error("Message too large")); continue }
                // A device signed out from another device loses its live connection too.
                if (store.devices().none { it.id == deviceId }) break
                val msg = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: continue
                handle(conn, msg)
            }
        } finally {
            conns.remove(session)
            leaveRoom(conn)
            broadcastPresence()
        }
    }

    private suspend fun handle(conn: Conn, msg: JsonObject) {
        when (msg["t"]?.jsonPrimitive?.contentOrNull) {
            "hello" -> {
                conn.kind = msg["kind"]?.jsonPrimitive?.contentOrNull?.takeIf { it in KINDS } ?: "phone"
                broadcastPresence()
                sendRoom(conn)
            }
            "state" -> {
                conn.now = msg["now"] ?: JsonNull
                broadcastPresence()
            }
            "send" -> {
                val to = msg["to"]?.jsonPrimitive?.contentOrNull ?: return
                val targets = conns.values.filter { it.deviceId == to }
                if (targets.isEmpty()) { send(conn, error("That device isn't connected")); return }
                val out = buildJsonObject {
                    put("t", "msg"); put("from", conn.deviceId); put("body", msg["body"] ?: JsonNull)
                }.toString()
                targets.forEach { send(it, out) }
            }
            "room.create" -> {
                leaveRoom(conn)
                val code = synchronized(lock) {
                    var c: String
                    do { c = newCode() } while (rooms.containsKey(c))
                    rooms[c] = mutableSetOf(conn.deviceId)
                    c
                }
                conn.room = code
                roomChanged(code)
            }
            "room.join" -> {
                val code = msg["code"]?.jsonPrimitive?.contentOrNull?.uppercase()?.filter { it.isLetterOrDigit() } ?: return
                val joined = synchronized(lock) { rooms[code]?.add(conn.deviceId) != null }
                if (!joined) { send(conn, error("No Watch Together room with that code")); return }
                if (conn.room != code) { leaveRoom(conn); synchronized(lock) { rooms[code]?.add(conn.deviceId) } }
                conn.room = code
                roomChanged(code)
            }
            "room.leave" -> { leaveRoom(conn); sendRoom(conn) }
            "room.send" -> {
                val code = conn.room ?: return
                val out = buildJsonObject {
                    put("t", "room.msg"); put("from", conn.deviceId); put("name", deviceName(conn.deviceId))
                    put("body", msg["body"] ?: JsonNull)
                }.toString()
                conns.values.filter { it.room == code && it.session !== conn.session }.forEach { send(it, out) }
            }
        }
    }

    private suspend fun leaveRoom(conn: Conn) {
        val code = conn.room ?: return
        conn.room = null
        // Only leave the room when this device has no other connection still in it.
        val stillThere = conns.values.any { it.deviceId == conn.deviceId && it.room == code && it.session !== conn.session }
        if (!stillThere) synchronized(lock) {
            rooms[code]?.let { members -> members.remove(conn.deviceId); if (members.isEmpty()) rooms.remove(code) }
        }
        roomChanged(code)
    }

    private suspend fun roomChanged(code: String) {
        conns.values.filter { it.room == code }.forEach { sendRoom(it) }
    }

    private suspend fun sendRoom(conn: Conn) {
        val code = conn.room
        val members = code?.let { c -> synchronized(lock) { rooms[c]?.toList() } }.orEmpty()
        send(conn, buildJsonObject {
            put("t", "room")
            put("code", code)
            put("members", buildJsonArray {
                members.forEach { id -> add(buildJsonObject { put("id", id); put("name", deviceName(id)) }) }
            })
        }.toString())
    }

    private suspend fun broadcastPresence() {
        val names = store.devices().associate { it.id to it.name }
        val online = conns.values.groupBy { it.deviceId }
        conns.values.forEach { me ->
            val out = buildJsonObject {
                put("t", "presence")
                put("devices", buildJsonArray {
                    online.forEach { (id, cs) ->
                        // A device with several connections shows the one that's playing something.
                        val c = cs.firstOrNull { it.now != JsonNull } ?: cs.first()
                        add(buildJsonObject {
                            put("id", id); put("name", names[id] ?: "Device"); put("kind", c.kind)
                            put("now", c.now); put("self", id == me.deviceId)
                        })
                    }
                })
            }.toString()
            send(me, out)
        }
    }

    /** Closes every connection of a device that was signed out. */
    suspend fun kick(deviceId: String) {
        conns.values.filter { it.deviceId == deviceId }.forEach {
            runCatching { it.session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Signed out")) }
        }
    }

    fun onlineCount(): Int = conns.size

    private fun deviceName(id: String) = store.devices().firstOrNull { it.id == id }?.name ?: "Device"
    private fun error(message: String) = buildJsonObject { put("t", "error"); put("message", message) }.toString()
    private suspend fun send(conn: Conn, text: String) {
        try { conn.session.send(Frame.Text(text)) } catch (_: ClosedSendChannelException) {} catch (_: Exception) {}
    }

    /** Six characters without look-alikes (no 0/O, 1/I/L). */
    private fun newCode(): String = (1..6).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    companion object {
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private const val MAX_MESSAGE = 64 * 1024
        private val KINDS = setOf("phone", "tv", "desktop")
    }
}
