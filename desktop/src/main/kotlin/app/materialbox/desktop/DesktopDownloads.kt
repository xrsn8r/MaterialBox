package app.materialbox.desktop

import okhttp3.Call
import app.materialbox.data.DownloadRecord
import app.materialbox.data.DownloadStatus
import app.materialbox.data.DownloadStatus.State
import app.materialbox.data.Downloads
import app.materialbox.data.decodeListSafely
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.StreamOption
import app.materialbox.player.Episodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Downloads on this computer. Two at a time, into "<file>.part" until complete. An interrupted
 * download (connection lost, app closed) carries on from where it stopped, but only when the server
 * confirms it's still the same file; otherwise it starts again.
 */
class DesktopDownloads(
    http: OkHttpClient,
    private val json: Json,
    private val scope: CoroutineScope,
    dir: File,
    private val retryDelayMs: Long = 15_000,
    private val folder: suspend () -> File,
) {
    @Serializable
    private data class Entry(
        val record: DownloadRecord,
        val path: String,
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val total: Long = 0,
        /** The server's ETag or Last-Modified, to resume only the same file. */
        val validator: String? = null,
        val done: Boolean = false,
        val failure: String? = null,
    )

    private class Failed(message: String) : Exception(message)

    // Files are already compressed, and a transparent gzip layer would hide their size.
    private val http = http.newBuilder().addNetworkInterceptor { it.proceed(it.request().newBuilder().header("Accept-Encoding", "identity").build()) }.build()
    private val index = File(dir, "downloads.json")
    private val detailsDir = File(dir, "downloads")
    private val serializer = ListSerializer(Entry.serializer())
    private val entries = MutableStateFlow(load())
    private val _statuses = MutableStateFlow<Map<Long, DownloadStatus>>(emptyMap())
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val calls = ConcurrentHashMap<Long, Call>()
    private val slots = Semaphore(2)
    private val lock = Mutex()

    val records: StateFlow<List<DownloadRecord>> = entries.map { l -> l.map { it.record } }.stateIn(scope, SharingStarted.Eagerly, entries.value.map { it.record })
    val statuses: StateFlow<Map<Long, DownloadStatus>> = _statuses

    init {
        refresh()
        // Closing the app ends reads that are waiting for data, so their files are let go of.
        scope.launch { try { awaitCancellation() } finally { calls.values.forEach { it.cancel() } } }
        entries.value.filter { !it.done && it.failure == null }.forEach { launchDownload(it.record.id) }
    }

    /** Checks the files are still there (they can be deleted or moved in Explorer). */
    fun refresh() = _statuses.update { old -> entries.value.associate { e -> e.record.id to (old[e.record.id]?.takeIf { it.active } ?: resting(e)) } }

    private fun resting(e: Entry): DownloadStatus {
        val file = File(e.path)
        val part = part(e).length()
        return when {
            e.done && file.exists() -> DownloadStatus(State.DONE, file.length(), file.length())
            e.done -> DownloadStatus(State.MISSING, 0, 0)
            e.failure != null -> DownloadStatus(State.FAILED, part, e.total, e.failure)
            else -> DownloadStatus(State.QUEUED, part, e.total)
        }
    }

    suspend fun enqueue(details: Details, episode: EpisodeItem, option: StreamOption): DownloadRecord {
        val url = option.url ?: error("This stream can't be downloaded")
        require(Downloads.canDownload(option)) { "Streaming playlists (HLS) can't be downloaded. Pick another stream." }
        entries.value.filter { it.record.item.id == details.item.id && it.record.videoId == episode.videoId }.forEach { delete(it.record) }
        val label = Episodes.label(details, episode)
        val target = folder()
        return withContext(Dispatchers.IO) {
            if (!target.isDirectory && !target.mkdirs()) error("Can't save to $target. Choose another folder in Settings → Playback.")
            detailsDir.mkdirs()
            detailsFile(details.item.id).writeText(json.encodeToString(Details.serializer(), details))
            lock.withLock {
                val id = maxOf(System.currentTimeMillis(), (entries.value.maxOfOrNull { it.record.id } ?: 0) + 1)
                val file = free(File(target, Downloads.fileName(details.item.title, label, url)))
                val record = DownloadRecord(id, details.item.copy(description = null), episode.videoId, label, episode.title.takeIf { details.movie == null }, file.name, option.subtitles, id)
                save(listOf(Entry(record, file.absolutePath, url, option.headers)) + entries.value)
                record
            }
        }.also { launchDownload(it.id) }
    }

    fun retry(record: DownloadRecord) = scope.launch {
        var ended = false
        change(record.id) { e -> ended = e.failure != null || e.done; e.copy(failure = null, done = false) }
        // It says it failed just before its job is over; starting in that moment would be ignored.
        if (ended) jobs[record.id]?.join()
        launchDownload(record.id)
    }.let { }

    suspend fun delete(record: DownloadRecord) {
        jobs.remove(record.id)?.let { job ->
            job.cancel()
            calls[record.id]?.cancel() // also ends a read that is waiting for data
            job.join()
        }
        val e = entries.value.firstOrNull { it.record.id == record.id } ?: return
        withContext(Dispatchers.IO) {
            File(e.path).delete(); part(e).delete()
            lock.withLock { save(entries.value.filterNot { it.record.id == record.id }) }
            if (entries.value.none { it.record.item.id == record.item.id }) detailsFile(record.item.id).delete()
        }
        _statuses.update { it - record.id }
    }

    /** The finished download of an episode as a stream, if there is one. */
    fun offline(itemId: String, videoId: String): StreamOption? = entries.value
        .firstOrNull { it.done && it.record.item.id == itemId && it.record.videoId == videoId && File(it.path).exists() }
        ?.let { Downloads.asStream(it.record, it.path) }

    /** A downloaded title's details as they were then, for playing without a connection. */
    fun details(itemId: String): Details? = runCatching { json.decodeFromString(Details.serializer(), detailsFile(itemId).readText()) }.getOrNull()

    fun fileOf(record: DownloadRecord): File? = entries.value.firstOrNull { it.record.id == record.id }?.let { File(it.path) }

    private fun launchDownload(id: Long) {
        jobs.compute(id) { _, running -> if (running?.isActive == true) running else scope.launch(Dispatchers.IO) { run(id) } }
    }

    private suspend fun run(id: Long) {
        fun entry() = entries.value.firstOrNull { it.record.id == id }
        fun show(s: DownloadStatus) = _statuses.update { it + (id to s) }
        entry()?.let { show(DownloadStatus(State.QUEUED, part(it).length(), it.total)) } ?: return
        slots.withPermit {
            while (true) {
                currentCoroutineContext().ensureActive()
                try {
                    fetch(entry() ?: return) { bytes, total -> show(DownloadStatus(State.RUNNING, bytes, total)) }
                    change(id) { it.copy(done = true, failure = null) }
                    entry()?.let { show(resting(it)) }
                    return
                } catch (e: Failed) {
                    change(id) { it.copy(failure = e.message) }
                    entry()?.let { show(resting(it)) }
                    return
                } catch (_: IOException) {
                    currentCoroutineContext().ensureActive()
                    entry()?.let { show(DownloadStatus(State.PAUSED, part(it).length(), it.total)) }
                    delay(retryDelayMs)
                }
            }
        }
    }

    private suspend fun fetch(e: Entry, onProgress: (Long, Long) -> Unit) {
        val part = part(e)
        // Nothing to compare against means there's no safe way to resume.
        val from = if (e.validator != null) part.length() else 0L
        val request = Request.Builder().url(e.url).apply {
            e.headers.forEach { (k, v) -> header(k, v) }
            if (from > 0) { header("Range", "bytes=$from-"); header("If-Range", e.validator!!) }
        }.build()
        val call = http.newCall(request)
        val context = currentCoroutineContext()
        calls[e.record.id] = call
        try {
            call.execute().use { res ->
                if (res.code == 416) { part.delete(); throw IOException("Start again") }
                if (res.code >= 500 || res.code == 429) throw IOException("Server busy")
                if (!res.isSuccessful) throw Failed("The link no longer works (error ${res.code}). Delete it and download again.")
                val type = res.body.contentType()
                if (type?.type == "text" || type?.subtype == "json") throw Failed("The link gave a web page instead of a video. Pick another stream.")
                val resumed = res.code == 206
                val start = if (resumed) from else 0L
                val length = res.body.contentLength()
                val total = if (length >= 0) start + length else 0L
                // Weak ETags ("W/…") can't be used to resume.
                val validator = res.header("ETag")?.takeIf { it.startsWith('"') } ?: res.header("Last-Modified")
                change(e.record.id) { it.copy(total = total, validator = validator) }
                if (length > 0 && part.absoluteFile.parentFile.usableSpace.let { it in 1 until length }) {
                    throw Failed("Not enough space: this needs ${DownloadStatus.size(length)} more.")
                }
                var done = start
                var shown = 0L
                FileOutputStream(part, resumed).use { out ->
                    val input = res.body.byteStream()
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        context.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        try { out.write(buf, 0, n) } catch (x: IOException) { throw Failed("Couldn't write the file: ${x.message}") }
                        done += n
                        val now = System.nanoTime() / 1_000_000
                        if (now - shown > 500) { shown = now; onProgress(done, total) }
                    }
                }
                if (total > 0 && done != total) throw IOException("Connection lost")
            }
        } finally { calls.remove(e.record.id, call) }
        val file = File(e.path)
        // Windows won't rename a file that something else has open, such as an antivirus scanning the new download.
        for (attempt in 1..RENAME_TRIES) {
            if (part.renameTo(file)) return
            delay(250)
        }
        throw Failed("Couldn't save ${file.name}. Another program may be using it.")
    }

    private companion object { const val RENAME_TRIES = 40 }

    private fun part(e: Entry) = File(e.path + ".part")
    private fun detailsFile(itemId: String) = File(detailsDir, MessageDigest.getInstance("SHA-256").digest(itemId.toByteArray()).take(12).joinToString("") { "%02x".format(it) } + ".json")

    /** [file], or "name (2).mkv" when something else already has the name. */
    private fun free(file: File): File {
        val taken = entries.value.map { it.path }.toSet()
        return generateSequence(1) { it + 1 }
            .map { if (it == 1) file else File(file.parentFile, "${file.nameWithoutExtension} ($it).${file.extension}") }
            .first { !it.exists() && it.absolutePath !in taken }
    }

    private suspend fun change(id: Long, block: (Entry) -> Entry) = lock.withLock { save(entries.value.map { if (it.record.id == id) block(it) else it }) }

    private fun load(): List<Entry> = json.decodeListSafely(Entry.serializer(), runCatching { index.readText() }.getOrNull())

    private fun save(list: List<Entry>) {
        entries.value = list
        index.absoluteFile.parentFile.mkdirs()
        index.writeAtomically(json.encodeToString(serializer, list))
    }
}

/** Replaces the file in one step, so a crash halfway never leaves a broken one. */
internal fun File.writeAtomically(text: String) {
    val tmp = File(absoluteFile.parentFile, "$name.tmp")
    tmp.writeText(text)
    // On Windows this is refused while something else, such as an antivirus, has the file open.
    repeat(5) {
        try { Files.move(tmp.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING); return } catch (_: FileSystemException) { Thread.sleep(50) }
    }
    Files.move(tmp.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING)
}
