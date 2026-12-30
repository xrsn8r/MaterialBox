package app.materialbox.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

class OwnThreadTest {
    private val done = CopyOnWriteArrayList<String>()
    private fun ms(block: () -> Unit): Long { val t = System.nanoTime(); block(); return (System.nanoTime() - t) / 1_000_000 }

    @Test fun thingsHappenInOrderAndOneThatFailsStopsNothing() {
        val t = OwnThread("test")
        t.tell { done += "one" }; t.tell { error("no") }; t.tell { done += "two" }
        assertEquals(2, t.ask(5_000) { done.size })
        t.finish { done += "end" }
        assertTrue(t.awaitEnd(5_000)); assertEquals(listOf("one", "two", "end"), done)
    }

    /** Before 2.3.1 the app itself waited for all of this. */
    @Test fun aPlayerThatHangsDoesNotHoldUpTheApp() {
        val t = OwnThread("test"); val hang = CountDownLatch(1)
        t.tell { hang.await() }
        assertTrue(ms { t.tell { done += "never" }; assertNull(t.ask(100) { 1 }) } < 1_500)
        assertTrue("Asked again, it doesn't wait again", ms { repeat(50) { assertNull(t.ask(100) { 1 }) } } < 1_000)
        assertTrue(ms { t.tellAndWait(100) { done += "never" } } < 1_500)
        assertTrue(ms { t.finish { done += "end" } } < 1_000)
        assertFalse(t.awaitEnd(100))
        hang.countDown()
        assertTrue(t.awaitEnd(5_000)); assertEquals("Only the end is left to do", listOf("end"), done)
        t.tell { done += "late" }; assertNull(t.ask { 1 }); t.finish { done += "twice" }
        assertEquals(listOf("end"), done)
    }
}
