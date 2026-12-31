package app.materialbox.common

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class FamilyTestApp : Application(), FamilyMember {
    /** What counts as genuine in a test: only one other app. */
    var real = setOf(FamilyApp.MUSIC)
    override val family by lazy { Family(this, FamilyApp.BOX) { it in real } }
    var me: FamilyAccount? = FamilyAccount("https://sync.example.com", "p1", "Alex", 0xFF2563EB, "fox", locked = true, aiKey = true)
    override suspend fun account() = me
    override suspend fun signInCode() = "https://sync.example.com" to "ABCD-EFGH"
    override suspend fun aiKey(): String? = "a key"
    override suspend fun taste() = listOf("Watched: Kites (2020)")
    override suspend fun bookOf(title: String, item: String?) = "$title, the book of $item"
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = FamilyTestApp::class)
class FamilyTest {
    private val app = ApplicationProvider.getApplicationContext<FamilyTestApp>()
    private val door = Robolectric.buildContentProvider(FamilyProvider::class.java).create("app.materialbox.family").get()

    /** From another thread, as calls from another app come in. */
    private fun ask(from: String?, what: String, about: String? = null, more: android.os.Bundle? = null): CompletableFuture<android.os.Bundle?> {
        shadowOf(door).setCallingPackage(from)
        return CompletableFuture.supplyAsync { door.call(what, about, more) }.also { f ->
            val until = System.currentTimeMillis() + 10_000
            while (!f.isDone && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        }
    }

    @Test fun opensForTheOtherAppOnly() {
        assertEquals("Alex", ask("app.materialbox.music", Family.ACCOUNT).get(1, TimeUnit.SECONDS)?.getString("name"))
        assertEquals("ABCD-EFGH", ask("app.materialbox.music", Family.CODE).get(1, TimeUnit.SECONDS)?.getString("code"))
        assertEquals("a key", ask("app.materialbox.music", Family.AI_KEY).get(1, TimeUnit.SECONDS)?.getString("key"))
        for (stranger in listOf("com.example.other", "app.materialbox", null)) assertTrue("$stranger", ask(stranger, Family.AI_KEY).isCompletedExceptionally)
        // The right name, but signed by somebody else.
        app.real = emptySet()
        for (what in listOf(Family.ACCOUNT, Family.CODE, Family.AI_KEY, Family.TASTE, Family.BOOK)) assertTrue(what, ask("app.materialbox.music", what).isCompletedExceptionally)
    }

    @Test fun tellsWhatYouWatchOnlyToTheSamePerson() {
        fun lines(profile: String?) = ask("app.materialbox.music", Family.TASTE, profile).get(1, TimeUnit.SECONDS)?.getStringArrayList("lines")
        assertEquals("Behind a PIN", null, lines("p2")); assertNull(lines(null)); assertEquals(listOf("Watched: Kites (2020)"), lines("p1"))
        app.me = app.me!!.copy(locked = false); assertEquals(1, lines("p2")!!.size)
        val book = ask("app.materialbox.music", Family.BOOK, "Kites", android.os.Bundle().apply { putString(Family.ITEM, "{}") }).get(1, TimeUnit.SECONDS)
        assertEquals("Kites, the book of {}", book?.getString("book")); assertNull(ask("app.materialbox.music", Family.BOOK, "a".repeat(301)).get(1, TimeUnit.SECONDS))
    }

    @Test fun saysNothingWhenSignedOut() {
        app.me = null
        assertNull(ask("app.materialbox.music", Family.ACCOUNT).get(1, TimeUnit.SECONDS))
    }

    @Test fun doesntAskAnAppThatIsntThere() = runBlocking {
        app.real = emptySet()
        assertNull(app.family.account()); assertNull(app.family.aiKey(FamilyApp.MUSIC)); assertTrue(app.family.taste("p1").isEmpty()); assertNull(app.family.bookOf("Kites", null))
        assertTrue(runCatching { app.family.withCode(FamilyApp.MUSIC) { _, _ -> } }.isFailure)
    }

    private fun install(id: String, signature: ByteArray) = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
        packageName = id; applicationInfo = ApplicationInfo().apply { packageName = id }
        @Suppress("DEPRECATION") signatures = arrayOf(Signature(signature))
        signingInfo = SigningInfo(1, listOf(Signature(signature)), null, null)
    })

    /** The real check. */
    @Test fun nobodyIsTrustedByNameAlone() {
        val family = Family(app, FamilyApp.BOX)
        assertFalse(family.has(FamilyApp.MUSIC)); assertFalse(family.trusts("app.materialbox.music")); assertTrue(family.has(FamilyApp.BOX))
        install("app.materialbox.music", byteArrayOf(1, 2, 3))
        assertFalse(family.has(FamilyApp.MUSIC)); assertFalse(family.trusts("app.materialbox.music"))
        // Two test builds from the same computer know each other.
        install("app.materialbox.music", byteArrayOf(7)); install(app.packageName, byteArrayOf(7))
        assertTrue(family.has(FamilyApp.MUSIC)); assertTrue(family.trusts("app.materialbox.music"))
        assertFalse(family.trusts("app.materialbox")); assertFalse(family.trusts("com.example.other"))
    }

    @Test fun opensTheAppOrItsDownload() {
        assertTrue(app.family.open(FamilyApp.MUSIC) { putExtra(Family.TITLE, "Kites") })
        shadowOf(app).nextStartedActivity.let { assertEquals("app.materialbox.music.MainActivity", it.component?.className); assertEquals(Family.OPEN, it.action); assertEquals("Kites", Family.text(it, Family.TITLE)) }
        app.real = emptySet(); app.family.open(FamilyApp.MUSIC)
        shadowOf(app).nextStartedActivity.let { assertEquals(Intent.ACTION_VIEW, it.action); assertEquals("https://github.com/xrsn8r/MaterialBox-Music/releases/latest", it.dataString) }
    }

    @Test fun ignoresTextThatIsTooLong() {
        assertNull(Family.text(Intent().putExtra(Family.TITLE, "a".repeat(301)), Family.TITLE)); assertNull(Family.text(Intent(), Family.TITLE)); assertNull(Family.text(Intent().putExtra(Family.TITLE, " "), Family.TITLE))
    }
}
