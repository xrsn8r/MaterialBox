package app.materialbox.desktop

import app.materialbox.player.ShowTracks
import app.materialbox.player.TrackChoice
import app.materialbox.player.TrackInfo
import app.materialbox.player.TrackMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Where mpv.exe comes from: the user's choice, the copy bundled with the app, or mpv on PATH. */
object MpvLocator {
    val isWindows = System.getProperty("os.name").lowercase().startsWith("windows")

    fun find(custom: String): String? {
        if (custom.isNotBlank()) return custom.takeIf { File(it).canExecute() }
        System.getProperty("compose.application.resources.dir")?.let { dir ->
            val bundled = File(dir, if (isWindows) "mpv/mpv.exe" else "mpv/mpv")
            if (bundled.canExecute()) return bundled.absolutePath
        }
        val name = if (isWindows) "mpv.exe" else "mpv"
        return System.getenv("PATH").orEmpty().split(File.pathSeparator)
            .map { File(it, name) }.firstOrNull { it.canExecute() }?.absolutePath
    }
}

/** What's playing in mpv right now. */
data class MpvState(
    val running: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** mpv reached the end of the file (rather than being closed early). */
    val ended: Boolean = false,
    val audio: TrackInfo? = null,
    val subtitle: TrackInfo? = null,
    val subtitlesOff: Boolean = false,
    val paused: Boolean = false,
)

/** What the player's controls show besides the video: title, episode and which buttons apply. */
data class PlayerInfo(
    val title: String,
    val subtitle: String,
    val hasNext: Boolean,
    val hasPrev: Boolean,
    /** RRGGBB, the app's accent colour. */
    val accent: String,
    /** The app window is full screen (only used when mpv draws inside it). */
    val fullscreen: Boolean = false,
)

/** A connection to mpv's JSON IPC: a named pipe on Windows, a Unix socket elsewhere. */
private class IpcConnection(val input: InputStream, val output: OutputStream, private val closer: () -> Unit) : AutoCloseable {
    override fun close() = runCatching { closer() }.let { }

    companion object {
        fun open(path: String): IpcConnection = if (MpvLocator.isWindows) {
            val raf = RandomAccessFile(path, "rw")
            IpcConnection(Channels.newInputStream(raf.channel), Channels.newOutputStream(raf.channel)) { raf.close() }
        } else {
            val ch = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(path)) }
            IpcConnection(Channels.newInputStream(ch), Channels.newOutputStream(ch)) { ch.close() }
        }
    }
}

/**
 * Plays videos in mpv, in its own window with MaterialBox's controls (materialbox-osc.lua), and reports progress through
 * mpv's IPC. One connection only listens (property changes and events); one-off commands use a
 * short-lived second connection, because a Windows pipe can't be read and written at once.
 */
class MpvSession(
    private val mpvPath: String,
    private val scope: CoroutineScope,
    /** Buttons in the controls that need the app: "next" or "prev". */
    private val onAction: (String) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(MpvState())
    val state: StateFlow<MpvState> = _state
    private var process: Process? = null
    @Volatile private var tracks: ShowTracks = ShowTracks()
    @Volatile private var info: PlayerInfo? = null
    @Volatile private var pendingSubs: List<String> = emptyList()
    private val ipcPath = if (MpvLocator.isWindows) "\\\\.\\pipe\\materialbox-mpv-${ProcessHandle.current().pid()}-${counter.incrementAndGet()}"
        else File(System.getProperty("java.io.tmpdir"), "materialbox-mpv-${ProcessHandle.current().pid()}-${counter.incrementAndGet()}.sock").absolutePath

    /**
     * Starts mpv. [tracks] are the audio/subtitle picks to apply once the file is loaded.
     * [onEnd] runs when mpv exits, with the last known state.
     */
    fun start(
        url: String,
        title: String,
        startMs: Long,
        subtitles: List<Pair<String, String>>,
        tracks: ShowTracks,
        extraConfig: String,
        fullscreen: Boolean,
        info: PlayerInfo? = null,
        /** Native window to draw into (the app window's video area); null for mpv's own window. */
        wid: Long? = null,
        onEnd: (MpvState) -> Unit,
    ) {
        this.tracks = tracks
        this.info = info
        this.pendingSubs = emptyList()
        val args = mutableListOf(
            mpvPath,
            "--input-ipc-server=$ipcPath",
            "--force-window=immediate",
            "--keep-open=no",
            "--idle=no",
            "--save-position-on-quit=no",
            "--force-media-title=$title",
            "--title=\${media-title} — MaterialBox",
            "--msg-level=all=warn",
            // MaterialBox's own controls instead of mpv's.
            "--osc=no",
            "--osd-bar=no",
            "--osd-on-seek=no",
            "--cursor-autohide=2500",
        )
        controlsScript()?.let { args += "--script=${it.absolutePath}" }
        if (wid != null) {
            args += "--wid=$wid"
            args += "--script-opts=materialbox-embedded=yes"
            // Embedded, mpv's own window gets no mouse input (on Windows it's disabled outright), so the
            // app forwards the mouse itself (see input()). Ignore anything mpv might see natively so
            // nothing arrives twice, and don't let a drag try to move the app window.
            args += "--input-cursor=no"
            args += "--window-dragging=no"
        } else if (fullscreen) args += "--fullscreen"
        if (startMs > 5_000) args += "--start=${startMs / 1000}"
        configFile(extraConfig)?.let { args += "--include=${it.absolutePath}" }
        subtitles.forEach { (subUrl, _) -> args += "--sub-file=$subUrl" }
        args += "--"
        args += url
        val p = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        process = p
        _state.value = MpvState(running = true, positionMs = startMs)
        scope.launch(Dispatchers.IO) { listen() }
        scope.launch(Dispatchers.IO) { pumpInput() }
        scope.launch(Dispatchers.IO) {
            p.waitFor()
            val last = _state.value.copy(running = false)
            _state.value = last
            if (!MpvLocator.isWindows) File(ipcPath).delete()
            withContext(Dispatchers.Default) { onEnd(last) }
        }
    }

    fun stop() { process?.destroy() }

    /** Plays another video in the same window (next/previous episode), without closing mpv. */
    fun load(url: String, title: String, startMs: Long, subtitles: List<String>, tracks: ShowTracks, headers: String, info: PlayerInfo) {
        this.tracks = tracks
        this.info = info
        this.pendingSubs = subtitles
        _state.value = _state.value.copy(positionMs = startMs, durationMs = 0, ended = false)
        scope.launch(Dispatchers.IO) {
            setProperty("force-media-title", title)
            setProperty("start", if (startMs > 5_000) "${startMs / 1000}" else "none")
            setProperty("http-header-fields", headers)
            command(JsonArray(listOf(JsonPrimitive("loadfile"), JsonPrimitive(url), JsonPrimitive("replace"))))
        }
    }

    /** Remote control and keyboard-free actions from the app. */
    fun togglePause() = scope.launch(Dispatchers.IO) { command(JsonArray(listOf(JsonPrimitive("cycle"), JsonPrimitive("pause")))) }
    fun setPaused(paused: Boolean) = scope.launch(Dispatchers.IO) { setProperty("pause", if (paused) "yes" else "no") }
    fun seekTo(ms: Long) = scope.launch(Dispatchers.IO) { command(JsonArray(listOf(JsonPrimitive("seek"), JsonPrimitive((ms / 1000.0).toString()), JsonPrimitive("absolute"), JsonPrimitive("exact")))) }
    fun seekBy(ms: Long) = scope.launch(Dispatchers.IO) { command(JsonArray(listOf(JsonPrimitive("seek"), JsonPrimitive((ms / 1000.0).toString()), JsonPrimitive("relative"), JsonPrimitive("exact")))) }

    /** Skip buttons for the controls: a JSON list of {start, end, label}, in seconds. */
    fun setSegments(json: String) = scope.launch(Dispatchers.IO) {
        command(JsonArray(listOf(JsonPrimitive("script-message"), JsonPrimitive("materialbox-segments"), JsonPrimitive(json))))
    }

    /** Presses a key in the player, so the app window's keyboard reaches the controls. */
    fun keypress(key: String) = input("keypress", key)

    /** Keyboard and mouse input from the app's video area, sent strictly in order (a click must follow its move). */
    private val inputs = kotlinx.coroutines.channels.Channel<List<String>>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    fun input(vararg cmd: String) { inputs.trySend(cmd.toList()) }

    /** Updates what the controls show (e.g. after the app window enters or leaves full screen). */
    fun updateInfo(i: PlayerInfo) {
        info = i
        scope.launch(Dispatchers.IO) { sendInfo() }
    }

    private suspend fun sendInfo() {
        val i = info ?: return
        val payload = JsonObject(mapOf(
            "title" to JsonPrimitive(i.title), "subtitle" to JsonPrimitive(i.subtitle),
            "hasNext" to JsonPrimitive(i.hasNext), "hasPrev" to JsonPrimitive(i.hasPrev), "accent" to JsonPrimitive(i.accent),
            "fullscreen" to JsonPrimitive(i.fullscreen),
        ))
        command(JsonArray(listOf(JsonPrimitive("script-message"), JsonPrimitive("materialbox-info"), JsonPrimitive(payload.toString()))))
    }

    /**
     * Sends keyboard and mouse input over one connection that stays open, in order. Opening a connection
     * per command is far too slow for the mouse (moves lag, and two clicks never land close enough
     * together to count as a double-click). Runs of mouse moves are collapsed to the latest one.
     */
    private suspend fun pumpInput() {
        var conn: IpcConnection? = null
        var reader: BufferedReader? = null
        fun roundTrip(c: IpcConnection, r: BufferedReader, cmd: JsonArray, id: Int) {
            send(c.output, cmd, requestId = id)
            repeat(200) {
                val line = r.readLine() ?: error("mpv closed the connection")
                if ("\"request_id\":$id" in line) return
            }
        }
        try {
            for (first in inputs) {
                val batch = mutableListOf(first)
                while (true) batch += inputs.tryReceive().getOrNull() ?: break
                val cmds = batch.filterIndexed { i, c -> !(c.first() == "mouse" && batch.getOrNull(i + 1)?.first() == "mouse") }
                for (cmd in cmds) {
                    if (conn == null) {
                        conn = connect() ?: break
                        reader = BufferedReader(InputStreamReader(conn.input, Charsets.UTF_8))
                        // Only replies on this connection; events go to the listening one.
                        runCatching { roundTrip(conn, reader, JsonArray(listOf(JsonPrimitive("disable_event"), JsonPrimitive("all"))), 1) }
                    }
                    val c = conn ?: break
                    val ok = runCatching { roundTrip(c, reader!!, JsonArray(cmd.map { JsonPrimitive(it) }), 2) }.isSuccess
                    if (!ok) { c.close(); conn = null; reader = null }
                }
            }
        } finally {
            conn?.close()
        }
    }

    private suspend fun connect(): IpcConnection? {
        repeat(100) {
            if (process?.isAlive != true) return null
            runCatching { return IpcConnection.open(ipcPath) }
            delay(100)
        }
        return null
    }

    private suspend fun listen() {
        val conn = connect() ?: return
        conn.use { c ->
            val observe = listOf("time-pos", "duration", "eof-reached", "current-tracks/audio", "current-tracks/sub", "pause")
            observe.forEachIndexed { i, prop -> send(c.output, JsonArray(listOf(JsonPrimitive("observe_property"), JsonPrimitive(i + 1), JsonPrimitive(prop)))) }
            val reader = BufferedReader(InputStreamReader(c.input, Charsets.UTF_8))
            while (true) {
                val line = runCatching { reader.readLine() }.getOrNull() ?: break
                val msg = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                when (msg["event"]?.jsonPrimitive?.contentOrNull) {
                    "property-change" -> onProperty(msg["name"]?.jsonPrimitive?.contentOrNull, msg["data"])
                    "file-loaded" -> scope.launch(Dispatchers.IO) {
                        pendingSubs.forEach { sub -> command(JsonArray(listOf(JsonPrimitive("sub-add"), JsonPrimitive(sub), JsonPrimitive("auto")))) }
                        pendingSubs = emptyList()
                        applyTracks(tracks)
                        sendInfo()
                    }
                    "end-file" -> if (msg["reason"]?.jsonPrimitive?.contentOrNull == "eof") _state.value = _state.value.copy(ended = true)
                    "client-message" -> {
                        val args = (msg["args"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                        when (args.firstOrNull()) {
                            "materialbox-next" -> onAction("next")
                            "materialbox-prev" -> onAction("prev")
                            "materialbox-fullscreen" -> onAction("fullscreen")
                        }
                    }
                }
            }
        }
    }

    private fun onProperty(name: String?, data: JsonElement?) {
        val s = _state.value
        _state.value = when (name) {
            "time-pos" -> data?.jsonPrimitive?.doubleOrNull?.let { s.copy(positionMs = (it * 1000).toLong()) } ?: s
            "duration" -> data?.jsonPrimitive?.doubleOrNull?.let { s.copy(durationMs = (it * 1000).toLong()) } ?: s
            "pause" -> s.copy(paused = data?.jsonPrimitive?.booleanOrNull == true)
            "eof-reached" -> if (data?.jsonPrimitive?.booleanOrNull == true) s.copy(ended = true) else s
            "current-tracks/audio" -> s.copy(audio = (data as? JsonObject)?.let(::trackInfo))
            "current-tracks/sub" -> (data as? JsonObject)?.let { s.copy(subtitle = trackInfo(it), subtitlesOff = false) } ?: s.copy(subtitle = null, subtitlesOff = true)
            else -> s
        }
    }

    /** Applies the remembered or default audio/subtitle picks with the same matching as the phone. */
    private suspend fun applyTracks(tracks: ShowTracks) {
        val list = command(JsonArray(listOf(JsonPrimitive("get_property"), JsonPrimitive("track-list"))))
            ?.let { it as? JsonArray }?.mapNotNull { it as? JsonObject } ?: return
        fun of(type: String) = list.filter { it["type"]?.jsonPrimitive?.contentOrNull == type }.map(::trackInfo)
        tracks.audio?.let { choice ->
            (TrackMatcher.pick(of("audio"), choice) as? TrackMatcher.Pick.Track)?.let { setProperty("aid", it.id) }
        }
        tracks.subtitle?.let { choice ->
            when (val pick = TrackMatcher.pick(of("sub"), choice)) {
                is TrackMatcher.Pick.Track -> setProperty("sid", pick.id)
                TrackMatcher.Pick.Off -> setProperty("sid", "no")
                TrackMatcher.Pick.None -> Unit
            }
        }
    }

    private suspend fun setProperty(name: String, value: String) {
        command(JsonArray(listOf(JsonPrimitive("set_property"), JsonPrimitive(name), JsonPrimitive(value))))
    }

    /** Sends one command on a fresh connection and returns its "data". */
    private suspend fun command(cmd: JsonArray): JsonElement? = withContext(Dispatchers.IO) {
        val c = connect() ?: return@withContext null
        c.use {
            send(it.output, cmd, requestId = 99)
            val reader = BufferedReader(InputStreamReader(it.input, Charsets.UTF_8))
            repeat(200) {
                val line = reader.readLine() ?: return@withContext null
                val msg = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@repeat
                if (msg["request_id"]?.jsonPrimitive?.intOrNull == 99) return@withContext msg["data"]?.takeIf { d -> d !is JsonNull }
            }
            null
        }
    }

    private fun send(out: OutputStream, cmd: JsonArray, requestId: Int? = null) {
        val obj = JsonObject(buildMap { put("command", cmd); requestId?.let { put("request_id", JsonPrimitive(it)) } })
        out.write((obj.toString() + "\n").toByteArray(Charsets.UTF_8))
        out.flush()
    }

    /** The controls script, copied out of the app so mpv can load it. */
    private fun controlsScript(): File? = runCatching {
        val text = MpvSession::class.java.getResourceAsStream("/materialbox-osc.lua")?.use { it.readBytes() } ?: return null
        File.createTempFile("materialbox-osc", ".lua").apply { deleteOnExit(); writeBytes(text) }
    }.getOrNull()

    private fun configFile(text: String): File? {
        if (text.isBlank()) return null
        return File.createTempFile("materialbox-mpv", ".conf").apply { deleteOnExit(); writeText(text) }
    }

    companion object {
        private val counter = AtomicInteger()

        /** An mpv track-list entry as the shared [TrackInfo] (languages named as the phone names them). */
        fun trackInfo(o: JsonObject): TrackInfo {
            val lang = o["lang"]?.jsonPrimitive?.contentOrNull
            val language = lang?.let { Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
            val title = o["title"]?.jsonPrimitive?.contentOrNull
            val label = listOfNotNull(title ?: language, o["codec"]?.jsonPrimitive?.contentOrNull?.uppercase()?.takeIf { title == null })
                .joinToString(" · ").ifBlank { "Track ${o["id"]}" }
            return TrackInfo(o["id"]?.jsonPrimitive?.contentOrNull ?: "", label, language, o["selected"]?.jsonPrimitive?.booleanOrNull == true)
        }

        /** What to remember for a show after the user changed tracks in mpv. */
        fun choices(s: MpvState): Pair<TrackChoice?, TrackChoice?> =
            s.audio?.let(TrackMatcher::choiceFor) to (if (s.subtitlesOff) TrackChoice(off = true) else s.subtitle?.let(TrackMatcher::choiceFor))
    }
}
