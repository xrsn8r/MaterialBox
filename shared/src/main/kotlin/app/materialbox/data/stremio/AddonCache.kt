package app.materialbox.data.stremio

import app.materialbox.data.writeAtomically
import kotlinx.coroutines.delay
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * What the addons last answered, on disk, so the same thing isn't asked again and again. It also stands in when an
 * addon refuses to answer. Only good answers are kept here.
 */
class AddonCache(private val dir: File) {
    class Saved(val body: String, val at: Long)

    private val writes = AtomicInteger()

    // Named by a hash: an addon's address can hold the user's keys.
    private fun file(url: String) =
        File(dir, MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })

    fun read(url: String): Saved? = runCatching { file(url).takeIf { it.exists() }?.let { Saved(it.readText(), it.lastModified()) } }.getOrNull()

    fun write(url: String, body: String, at: Long) {
        runCatching {
            dir.mkdirs()
            file(url).run { writeAtomically(body); setLastModified(at) }
            if (writes.getAndIncrement() % 25 == 0) trim()
        }
    }

    /** Lets go of the oldest answers once there are too many. */
    private fun trim() {
        var bytes = 0L
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEachIndexed { i, f ->
            bytes += f.length()
            if (i >= MAX_FILES || bytes > MAX_BYTES) f.delete()
        }
    }

    private companion object { const val MAX_FILES = 800; const val MAX_BYTES = 40L * 1024 * 1024 }
}

/** Spreads requests out: [burst] at once, then one every [everyMs]. */
internal class Pace(private val burst: Int, private val everyMs: Long, private val now: () -> Long) {
    private var next = 0L

    suspend fun take() {
        val wait = synchronized(this) {
            val t = now()
            next = maxOf(next, t - (burst - 1) * everyMs)
            (next - t).also { next += everyMs }
        }
        if (wait > 0) delay(wait)
    }

    /** The addon asked for a break: nothing new goes out for [ms]. */
    fun hold(ms: Long) = synchronized(this) { next = maxOf(next, now() + ms) }
}
