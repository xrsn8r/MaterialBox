package app.materialbox.server

import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Connect, for the MB Music app: the devices of one profile share a queue, and at most one of them (the host)
 * plays it. The queue and where it is are sealed by the apps, so this only keeps the latest and passes it on.
 *
 * Devices send JSON objects with a "t" (type):
 * - `hello {kind}`: phone or desktop.
 * - `beat {next}`: still here, and back within `next` seconds. Answered with a `beat`.
 * - `claim {state, queue?}`: this device plays from now on.
 * - `state {state, queue?}`: news from the host. Without a queue it's still the same one.
 * - `put {state, queue?}`: nobody plays. From the host, or from anyone while there's no host around.
 * - `send {to, body}`: delivered to that device as `msg {from, body}`, or answered with `gone {to}`.
 *
 * They get `devices {devices}` when someone comes or goes, and `shared {host, state, queue?, age}` with what
 * others changed. A new device gets both in full, and so does one whose change came too late to count.
 */
class MusicLive(private val store: Store, private val now: () -> Long = System::currentTimeMillis) {
    private class Conn(val device: String) {
        @Volatile var kind = "phone"
        val out = Channel<String>(BACKLOG)
    }

    /** Everything in it is only touched while it's locked, so every device hears of changes in the same order. */
    private inner class Room(val profile: String) {
        val conns = LinkedHashMap<String, Conn>()
        var shared: Store.SharedQueue? = store.sharedQueue(profile)
        /** When the state was heard, and when its host left. */
        var heardAt = now()
        var goneAt: Long? = heardAt
        var savedAt = 0L

        fun hostOnline() = shared?.host?.let(conns::containsKey) == true

        fun tell(to: Conn, full: Boolean) {
            val s = shared
            to.say(buildJsonObject {
                put("t", "shared"); put("host", s?.host); put("state", s?.state)
                if (full || s == null) put("queue", s?.queue)
                // How long the music went on after its host said where it was.
                put("age", ((goneAt ?: now()) - heardAt).coerceAtLeast(0))
            })
        }

        fun tellDevices() {
            val names = store.devices().associate { it.id to it.name }
            conns.values.toList().forEach { me ->
                me.say(buildJsonObject {
                    put("t", "devices")
                    put("devices", buildJsonArray {
                        conns.values.forEach { c -> add(buildJsonObject { put("id", c.device); put("name", names[c.device] ?: "Device"); put("kind", c.kind); put("self", c === me) }) }
                    })
                })
            }
        }

        fun change(from: Conn, host: String?, state: String?, queue: String?) {
            val whole = queue ?: shared?.queue
            // Not knowing the queue it's about, it asks for everything by saying that there's nothing.
            if (state == null || state.length > MAX_STATE || whole == null || whole.length > MAX_QUEUE) return tell(from, full = true)
            val before = shared
            shared = Store.SharedQueue(host, whole, state)
            heardAt = now(); goneAt = if (host == null) heardAt else null
            // Moving a slider makes many small changes, which needn't all reach the disk.
            if (queue != null || before?.host != host || now() - savedAt > SAVE_MS) save()
            conns.values.filter { it !== from }.forEach { tell(it, full = queue != null) }
        }

        fun save() { savedAt = now(); store.saveSharedQueue(profile, shared) }
    }

    private val rooms = ConcurrentHashMap<String, Room>()
    private val json = Json { ignoreUnknownKeys = true }

    private fun Conn.say(message: JsonObject) {
        // One that doesn't keep up is let go. It gets everything again when it comes back.
        if (out.trySend(message.toString()).isFailure) out.close()
    }

    /** Runs one connection until it closes. */
    suspend fun serve(device: String, profile: String, session: DefaultWebSocketServerSession) {
        if (store.profile(profile) == null) return session.close(CloseReason(NO_PROFILE, "No such profile"))
        // Phones choose how often they're heard from: rarely with the screen off, to save battery.
        session.pingIntervalMillis = -1
        session.maxFrameSize = MAX_QUEUE + 2L * MAX_STATE
        val me = Conn(device)
        val room = rooms.computeIfAbsent(profile) { Room(it) }
        coroutineScope {
            val writer = launch {
                runCatching { for (text in me.out) session.send(Frame.Text(text)) }
                session.close(CloseReason(CloseReason.Codes.GOING_AWAY, "Closed"))
            }
            try {
                synchronized(room) {
                    // After losing its network a device can be back before the server notices.
                    room.conns.put(device, me)?.out?.close()
                    if (room.shared?.host == device) room.goneAt = null
                    room.tellDevices(); room.tell(me, full = true)
                }
                var wait = FIRST_BEAT_MS
                while (true) {
                    val frame = withTimeoutOrNull(wait) { session.incoming.receiveCatching().getOrNull() } ?: break
                    val message = (frame as? Frame.Text)?.let { runCatching { json.parseToJsonElement(it.data.decodeToString()).jsonObject }.getOrNull() } ?: continue
                    if (message.text("t") == "beat") {
                        wait = ((message["next"] as? JsonPrimitive)?.intOrNull ?: 60).coerceIn(1, MAX_BEAT_S) * 1000L + GRACE_MS
                        me.say(buildJsonObject { put("t", "beat") })
                    } else synchronized(room) { if (room.conns[device] === me) room.handle(me, message) }
                }
            } finally {
                synchronized(room) {
                    if (room.conns[device] === me) {
                        room.conns.remove(device)
                        if (room.shared?.host == device) { room.goneAt = now(); room.save() }
                        room.tellDevices()
                    }
                }
                me.out.close()
                writer.cancel()
            }
        }
    }

    private fun Room.handle(from: Conn, message: JsonObject) {
        val state = message.text("state"); val queue = message.text("queue")
        when (message.text("t")) {
            "hello" -> { from.kind = message.text("kind")?.takeIf { it in KINDS } ?: "phone"; tellDevices() }
            "claim" -> change(from, from.device, state, queue)
            "state" -> if (shared?.host == from.device) change(from, from.device, state, queue) else tell(from, full = true)
            "put" -> if (shared?.host == from.device || !hostOnline()) change(from, null, state, queue) else tell(from, full = true)
            "send" -> {
                val to = message.text("to") ?: return
                val body = message.text("body")?.takeIf { it.length <= MAX_QUEUE } ?: return
                val target = conns[to] ?: return from.say(buildJsonObject { put("t", "gone"); put("to", to) })
                target.say(buildJsonObject { put("t", "msg"); put("from", from.device); put("body", body) })
            }
        }
    }

    /** Closes the connections of a device that was signed out. */
    fun kick(device: String) = rooms.values.forEach { room -> synchronized(room) { room.conns[device]?.out?.close() } }

    /** After the profile's music was cleared, or the profile itself deleted. */
    fun clear(profile: String) {
        store.saveSharedQueue(profile, null)
        val room = rooms[profile] ?: return
        val gone = store.profile(profile) == null
        synchronized(room) {
            room.shared = null
            if (gone) { rooms.remove(profile); room.conns.values.forEach { it.out.close() } } else room.conns.values.forEach { room.tell(it, full = true) }
        }
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        private val KINDS = setOf("phone", "desktop")
        const val NO_PROFILE: Short = 4404
        const val MAX_QUEUE = 1_500_000
        const val MAX_STATE = 16_000
        private const val BACKLOG = 256
        private const val FIRST_BEAT_MS = 90_000L
        private const val GRACE_MS = 30_000L
        private const val MAX_BEAT_S = 600
        private const val SAVE_MS = 10_000L
    }
}
