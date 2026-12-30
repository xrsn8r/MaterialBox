package app.materialbox.player

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Something slow, on a thread of its own: it's told things one after the other, and whoever tells it carries on.
 * mpv can take seconds to answer while it changes decoders or closes a connection, and the app froze with it.
 */
class OwnThread(name: String) {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, name).apply { isDaemon = true } }
    private val gone = CountDownLatch(1)
    @Volatile var finished = false; private set
    private var asked: Future<*>? = null

    fun tell(what: () -> Unit) {
        if (!finished) thread.execute { if (!finished) runCatching(what) }
    }

    /** Like [tell], and waits until it's done, but never longer than [atMostMs]. */
    fun tellAndWait(atMostMs: Long, what: () -> Unit) {
        if (finished) return
        val done = CountDownLatch(1)
        thread.execute { try { if (!finished) runCatching(what) } finally { done.countDown() } }
        done.await(atMostMs, TimeUnit.MILLISECONDS)
    }

    /** The answer, or null when there's none soon. While it still owes an answer to an earlier question, there's no waiting at all. */
    fun <T : Any> ask(atMostMs: Long = ANSWER_MS, question: () -> T?): T? {
        if (finished || asked?.isDone == false) return null
        val answer = thread.submit<T?> { if (finished) null else question() }
        asked = answer
        return runCatching { answer.get(atMostMs, TimeUnit.MILLISECONDS) }.getOrNull()
    }

    /** Nothing it was told before runs any more, except what it's doing right now. [last] comes after that. */
    fun finish(last: () -> Unit) {
        if (finished) return
        finished = true
        thread.execute { try { runCatching(last) } finally { gone.countDown() } }
        thread.shutdown()
    }

    /** Whether it's really gone, after waiting for [atMostMs] at most. */
    fun awaitEnd(atMostMs: Long) = gone.await(atMostMs, TimeUnit.MILLISECONDS)

    private companion object { const val ANSWER_MS = 200L }
}
