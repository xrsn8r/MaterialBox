package app.materialbox.data.live

import app.materialbox.data.StreamHabit
import app.materialbox.data.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** What a device is playing, shown on the others (the remote, "Playing on …" cards). */
@Serializable
data class NowPlaying(
    val item: MediaItem,
    val videoId: String,
    val episodeLabel: String,
    val positionMs: Long,
    val durationMs: Long,
    val playing: Boolean,
    /** When [positionMs] was read, so others can move the position on while it plays. */
    val atMs: Long,
    /** Label of the skip button showing right now ("Skip opening"), if any. */
    val skipLabel: String? = null,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    /** Still opening or buffering: the time isn't moving yet. */
    val loading: Boolean = false,
) {
    fun positionAt(now: Long): Long =
        if (playing) (positionMs + (now - atMs)).coerceAtMost(durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE) else positionMs
}

@Serializable
data class LiveDevice(
    val id: String,
    val name: String,
    val kind: String,
    val now: NowPlaying? = null,
    val self: Boolean = false,
) {
    val isTv get() = kind == "tv"
}

/** A command from one device to another: the remote, or "Play on TV". */
@Serializable
data class RemoteCommand(
    /** toggle, play, pause, seekTo, seekBy, next, skip, stop, open */
    val cmd: String,
    val positionMs: Long? = null,
    val deltaMs: Long? = null,
    /** For "open": what to play, where to start, and the kind of stream picked on the sending device. */
    val item: MediaItem? = null,
    val videoId: String? = null,
    val hint: StreamHabit? = null,
)

data class IncomingCommand(val from: String, val command: RemoteCommand)

/** A Watch Together room message. Every playback message carries where and whether the sender is playing. */
@Serializable
data class RoomMessage(
    /** sync (heartbeat), play, pause, seek, open, hello, chat, react */
    val op: String,
    val positionMs: Long = 0,
    val playing: Boolean = false,
    val sentAt: Long = 0,
    val item: MediaItem? = null,
    val videoId: String? = null,
    val episodeLabel: String? = null,
    val text: String? = null,
)

data class IncomingRoomMessage(val from: String, val name: String, val message: RoomMessage)

data class LiveRoom(val code: String, val members: List<Member>) {
    data class Member(val id: String, val name: String)
}

enum class LiveStatus { OFF, CONNECTING, ONLINE, UNSUPPORTED, OFFLINE }

/**
 * The live connection to the sync server (see the server's Live.kt). It is only open while some
 * part of the app [retain]s it (the app on screen, a player playing, a Watch Together room), so it
 * costs nothing in the background.
 */
class LiveClient(
    http: OkHttpClient,
    private val json: Json,
    private val scope: CoroutineScope,
    /** phone, tv or desktop. */
    private val kind: String,
    /** Server address and device token, or null when not signed in. */
    private val credentials: suspend () -> Pair<String, String>?,
) {
    private val http = http.newBuilder().pingInterval(25, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()

    private val _status = MutableStateFlow(LiveStatus.OFF)
    val status: StateFlow<LiveStatus> = _status.asStateFlow()
    private val _devices = MutableStateFlow<List<LiveDevice>>(emptyList())
    /** Online devices, this one included (marked [LiveDevice.self]). */
    val devices: StateFlow<List<LiveDevice>> = _devices.asStateFlow()
    private val _room = MutableStateFlow<LiveRoom?>(null)
    val room: StateFlow<LiveRoom?> = _room.asStateFlow()
    private val _commands = MutableSharedFlow<IncomingCommand>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val commands: SharedFlow<IncomingCommand> = _commands.asSharedFlow()
    private val _roomMessages = MutableSharedFlow<IncomingRoomMessage>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val roomMessages: SharedFlow<IncomingRoomMessage> = _roomMessages.asSharedFlow()
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    private val reasons = mutableSetOf<String>()
    private var loop: Job? = null
    @Volatile private var socket: WebSocket? = null
    @Volatile private var lastNow: NowPlaying? = null
    @Volatile private var lastSentNow: NowPlaying? = null
    @Volatile private var lastSentAt = 0L
    /** A room to rejoin after reconnecting. */
    @Volatile private var roomCode: String? = null

    /** Keep the connection open while [reason] holds (e.g. "foreground", "playing", "room"). */
    @Synchronized
    fun retain(reason: String) {
        reasons += reason
        if (loop?.isActive != true) loop = scope.launch { run() }
    }

    @Synchronized
    fun release(reason: String) {
        reasons -= reason
        if (reasons.isEmpty()) {
            loop?.cancel(); loop = null
            socket?.close(1000, null); socket = null
            _status.value = LiveStatus.OFF
            _devices.value = emptyList()
        }
    }

    /** Reconnect now, e.g. after signing in or switching server. */
    fun restart() {
        socket?.cancel()
    }

    private suspend fun run() {
        var backoff = 2_000L
        while (true) {
            val creds = credentials()
            if (creds == null) { _status.value = LiveStatus.OFF; delay(10_000); continue }
            _status.value = LiveStatus.CONNECTING
            val result = connectOnce(creds.first, creds.second)
            _devices.value = emptyList()
            when (result) {
                Outcome.UNSUPPORTED -> { _status.value = LiveStatus.UNSUPPORTED; delay(10 * 60_000L) }
                Outcome.CLOSED_AFTER_OPEN -> { backoff = 2_000L; _status.value = LiveStatus.CONNECTING; delay(1_000) }
                Outcome.FAILED -> { _status.value = LiveStatus.OFFLINE; delay(backoff); backoff = (backoff * 2).coerceAtMost(60_000L) }
            }
        }
    }

    private enum class Outcome { UNSUPPORTED, CLOSED_AFTER_OPEN, FAILED }

    private suspend fun connectOnce(server: String, token: String): Outcome = suspendCancellableCoroutine { cont ->
        var opened = false
        // A mistyped address isn't one it can ever connect to.
        val request = runCatching { Request.Builder().url(server.trimEnd('/') + "/api/live").header("Authorization", "Bearer $token").build() }.getOrNull() ?: return@suspendCancellableCoroutine cont.resume(Outcome.FAILED)
        val ws = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened = true
                socket = webSocket
                _status.value = LiveStatus.ONLINE
                webSocket.send(buildJsonObject { put("t", "hello"); put("kind", kind) }.toString())
                lastNow?.let { sendNow(webSocket, it) }
                roomCode?.let { webSocket.send(buildJsonObject { put("t", "room.join"); put("code", it) }.toString()) }
            }
            override fun onMessage(webSocket: WebSocket, text: String) { runCatching { handle(text) } }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = finish(webSocket)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (response?.code == 404) { if (cont.isActive) cont.resume(Outcome.UNSUPPORTED) } else finish(webSocket)
            }
            private fun finish(webSocket: WebSocket) {
                if (socket === webSocket) socket = null
                if (cont.isActive) cont.resume(if (opened) Outcome.CLOSED_AFTER_OPEN else Outcome.FAILED)
            }
        })
        cont.invokeOnCancellation { ws.cancel() }
    }

    internal fun handle(text: String) {
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        when (o["t"]?.jsonPrimitive?.contentOrNull) {
            "presence" -> _devices.value = o["devices"]?.jsonArray.orEmpty().mapNotNull { el ->
                runCatching {
                    val d = el.jsonObject
                    val id = d.str("id")!!
                    val now = d["now"]?.takeIf { it != JsonNull }?.let { runCatching { json.decodeFromJsonElement(NowPlaying.serializer(), it) }.getOrNull() }
                    LiveDevice(
                        id = id, name = d.str("name") ?: "Device", kind = d.str("kind") ?: "phone",
                        now = now?.let { localTime(id, it) },
                        self = d["self"]?.jsonPrimitive?.contentOrNull == "true",
                    )
                }.getOrNull()
            }
            "msg" -> {
                val body = o["body"] ?: return
                val cmd = runCatching { json.decodeFromJsonElement(RemoteCommand.serializer(), body) }.getOrNull() ?: return
                _commands.tryEmit(IncomingCommand(o.str("from").orEmpty(), cmd))
            }
            "room" -> {
                val code = o.str("code")
                roomCode = code
                _room.value = code?.let { c ->
                    LiveRoom(c, o["members"]?.jsonArray.orEmpty().map { m -> LiveRoom.Member(m.jsonObject.str("id").orEmpty(), m.jsonObject.str("name") ?: "Device") })
                }
            }
            "room.msg" -> {
                val body = o["body"] ?: return
                val msg = runCatching { json.decodeFromJsonElement(RoomMessage.serializer(), body) }.getOrNull() ?: return
                _roomMessages.tryEmit(IncomingRoomMessage(o.str("from").orEmpty(), o.str("name") ?: "Someone", msg))
            }
            "error" -> o.str("message")?.let { _errors.tryEmit(it) }
        }
    }

    /** Sender's stamp → this device's clock when that update first arrived, per device. */
    private val arrivals = ConcurrentHashMap<String, Pair<Long, Long>>()

    /**
     * Devices' clocks can be seconds apart, so [NowPlaying.atMs] from another device can't be used
     * with this device's clock (the remote would run ahead while playing and jump back on pause).
     * Each update is re-stamped with when it arrived here; a repeat of the same update (presence is
     * re-sent whenever any device changes) keeps its first arrival time.
     */
    private fun localTime(deviceId: String, now: NowPlaying): NowPlaying {
        val prev = arrivals[deviceId]
        val local = if (prev != null && prev.first == now.atMs) prev.second else System.currentTimeMillis().also { arrivals[deviceId] = now.atMs to it }
        return now.copy(atMs = local)
    }

    /**
     * What this device is playing (null when nothing). Cheap to call often: it is only sent when
     * something changed that others can't work out themselves (they move the position on from [NowPlaying.atMs]).
     */
    fun publish(now: NowPlaying?) {
        lastNow = now
        val ws = socket ?: return
        val prev = lastSentNow
        val t = System.currentTimeMillis()
        val changed = if (prev == null || now == null) prev !== now else
            prev.videoId != now.videoId || prev.playing != now.playing || prev.loading != now.loading || prev.skipLabel != now.skipLabel ||
            prev.hasNext != now.hasNext || prev.hasPrevious != now.hasPrevious ||
            prev.durationMs != now.durationMs || abs(prev.positionAt(t) - now.positionMs) > 3_000 ||
            t - lastSentAt > 30_000
        if (changed) sendNow(ws, now)
    }

    private fun sendNow(ws: WebSocket, now: NowPlaying?) {
        lastSentNow = now
        lastSentAt = System.currentTimeMillis()
        val nowJson: JsonElement = now?.let { json.encodeToJsonElement(NowPlaying.serializer(), it) } ?: JsonNull
        ws.send(buildJsonObject { put("t", "state"); put("now", nowJson) }.toString())
    }

    /** Sends [command] to device [to]. False when not connected. */
    fun send(to: String, command: RemoteCommand): Boolean {
        val ws = socket ?: return false
        return ws.send(buildJsonObject {
            put("t", "send"); put("to", to); put("body", json.encodeToJsonElement(RemoteCommand.serializer(), command))
        }.toString())
    }

    fun createRoom(): Boolean = socket?.send("""{"t":"room.create"}""") ?: false

    fun joinRoom(code: String): Boolean {
        val clean = code.uppercase().filter { it.isLetterOrDigit() }
        return socket?.send(buildJsonObject { put("t", "room.join"); put("code", clean) }.toString()) ?: false
    }

    fun leaveRoom() {
        roomCode = null
        _room.value = null
        socket?.send("""{"t":"room.leave"}""")
    }

    fun sendRoom(message: RoomMessage): Boolean {
        val ws = socket ?: return false
        return ws.send(buildJsonObject {
            put("t", "room.send"); put("body", json.encodeToJsonElement(RoomMessage.serializer(), message))
        }.toString())
    }

    private fun JsonObject.str(key: String) = this[key]?.takeIf { it != JsonNull }?.jsonPrimitive?.contentOrNull
}
