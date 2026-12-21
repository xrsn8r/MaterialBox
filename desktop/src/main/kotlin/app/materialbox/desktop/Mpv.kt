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
 * Plays one video in mpv, in its own window with mpv's own controls, and reports progress through
 * mpv's IPC. One connection only listens (property changes and events); one-off commands use a
 * short-lived second connection, because a Windows pipe can't be read and written at once.
 */
class MpvSession(
    private val mpvPath: String,
    private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(MpvState())
    val state: StateFlow<MpvState> = _state
    private var process: Process? = null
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
        onEnd: (MpvState) -> Unit,
    ) {
        val args = mutableListOf(
            mpvPath,
            "--input-ipc-server=$ipcPath",
            "--force-window=immediate",
            "--keep-open=no",
            "--idle=no",
            "--save-position-on-quit=no",
            "--force-media-title=$title",
            "--title=$title — MaterialBox",
            "--msg-level=all=warn",
        )
        if (fullscreen) args += "--fullscreen"
        if (startMs > 5_000) args += "--start=${startMs / 1000}"
        configFile(extraConfig)?.let { args += "--include=${it.absolutePath}" }
        subtitles.forEach { (subUrl, _) -> args += "--sub-file=$subUrl" }
        args += "--"
        args += url
        val p = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        process = p
        _state.value = MpvState(running = true, positionMs = startMs)
        scope.launch(Dispatchers.IO) { listen(tracks) }
        scope.launch(Dispatchers.IO) {
            p.waitFor()
            val last = _state.value.copy(running = false)
            _state.value = last
            if (!MpvLocator.isWindows) File(ipcPath).delete()
            withContext(Dispatchers.Default) { onEnd(last) }
        }
    }

    fun stop() { process?.destroy() }

    private suspend fun connect(): IpcConnection? {
        repeat(100) {
            if (process?.isAlive != true) return null
            runCatching { return IpcConnection.open(ipcPath) }
            delay(100)
        }
        return null
    }

    private suspend fun listen(tracks: ShowTracks) {
        val conn = connect() ?: return
        conn.use { c ->
            val observe = listOf("time-pos", "duration", "eof-reached", "current-tracks/audio", "current-tracks/sub")
            observe.forEachIndexed { i, prop -> send(c.output, JsonArray(listOf(JsonPrimitive("observe_property"), JsonPrimitive(i + 1), JsonPrimitive(prop)))) }
            val reader = BufferedReader(InputStreamReader(c.input, Charsets.UTF_8))
            while (true) {
                val line = runCatching { reader.readLine() }.getOrNull() ?: break
                val msg = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                when (msg["event"]?.jsonPrimitive?.contentOrNull) {
                    "property-change" -> onProperty(msg["name"]?.jsonPrimitive?.contentOrNull, msg["data"])
                    "file-loaded" -> scope.launch(Dispatchers.IO) { applyTracks(tracks) }
                    "end-file" -> if (msg["reason"]?.jsonPrimitive?.contentOrNull == "eof") _state.value = _state.value.copy(ended = true)
                }
            }
        }
    }

    private fun onProperty(name: String?, data: JsonElement?) {
        val s = _state.value
        _state.value = when (name) {
            "time-pos" -> data?.jsonPrimitive?.doubleOrNull?.let { s.copy(positionMs = (it * 1000).toLong()) } ?: s
            "duration" -> data?.jsonPrimitive?.doubleOrNull?.let { s.copy(durationMs = (it * 1000).toLong()) } ?: s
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
