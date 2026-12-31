package app.materialbox.common

import android.content.ContentProvider
import android.content.ContentProviderClient
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** My apps that know each other. [certificate] is the SHA-256 of what their releases are signed with, which anyone can read from the APK. */
enum class FamilyApp(val id: String, val title: String, val about: String, internal val certificate: String, internal val page: String) {
    BOX("app.materialbox", "MaterialBox", "Films, shows and anime", "388bf69740f247843a1f586fdc9963de8f915d5f23a2addc61ecbc32ba76c144", "https://github.com/xrsn8r/MaterialBox/releases/latest"),
    MUSIC("app.materialbox.music", "MB Music", "Your music", "19fec805f2c2cf5512a58317ca3342338bc9c8176968eca666db28a643defdfc", "https://github.com/xrsn8r/MaterialBox-Music/releases/latest"),
    BOOKS("app.materialbox.books", "MB Books", "Books, manga and audiobooks", "388bf69740f247843a1f586fdc9963de8f915d5f23a2addc61ecbc32ba76c144", "https://github.com/xrsn8r/MB-Books/releases/latest"),
}

/** Who another app, [of], is signed in as. */
data class FamilyAccount(val server: String, val profile: String, val name: String, val color: Long, val avatar: String?, /** It needs its PIN. */ val locked: Boolean, /** That app has an OpenRouter key. */ val aiKey: Boolean, val of: FamilyApp? = null)

/** What an app tells the others. Its Application is one. */
interface FamilyMember {
    val family: Family
    /** Null when it isn't signed in. */
    suspend fun account(): FamilyAccount?
    /** Something that signs one device in, once and only for a few minutes: the server's address and a code. */
    suspend fun signInCode(): Pair<String, String>
    suspend fun aiKey(): String?
    /** What somebody watches or plays, as short lines like "Watched: Kites (2020)", newest first. Only for recommendations, and only when that was turned on in the app that asks. */
    suspend fun taste(): List<String> = emptyList()
    /** The title of the book that a film or show comes from. */
    suspend fun bookOf(title: String, item: String?): String? = null
}

/** The other apps, seen from [me]. Only real ones count: [genuine] looks at what an app was signed with. */
class Family(private val context: Context, val me: FamilyApp, private val genuine: (FamilyApp) -> Boolean = { signedByUs(context, it) }) {
    private val notes = context.getSharedPreferences("family", Context.MODE_PRIVATE)
    val others: List<FamilyApp> = FamilyApp.entries - me

    fun has(app: FamilyApp): Boolean = app == me || genuine(app)
    /** Whether the app called [id] may be told something. */
    fun trusts(id: String?): Boolean = FamilyApp.entries.any { it != me && it.id == id && genuine(it) }

    /** "Continue as" is only offered by itself once. It stays in Settings. */
    var offered: Boolean
        get() = notes.getBoolean("offered", false)
        set(value) = notes.edit().putBoolean("offered", value).apply()

    /** The first of the others that's signed in. Null when none is there and answers. */
    suspend fun account(): FamilyAccount? = others.firstNotNullOfOrNull { account(it) }
    suspend fun account(app: FamilyApp): FamilyAccount? = attempt { asking(app) { it.ask(ACCOUNT) } }.getOrNull()?.run {
        FamilyAccount(getString("server") ?: return null, getString("profile") ?: return null, getString("name") ?: return null, getLong("color"), getString("avatar"), getBoolean("locked"), getBoolean("aiKey"), app)
    }

    /** Gives [block] a fresh code from [app], which is kept awake until it's done: it may have to let this one in. */
    suspend fun <T> withCode(app: FamilyApp, block: suspend (server: String, code: String) -> T): T = asking(app) { client ->
        val answer = client.ask(CODE)
        val code = answer?.getString("code") ?: throw java.io.IOException(answer?.getString("problem") ?: "${app.title} didn't answer. Open it once, then try again.")
        block(answer.getString("server").orEmpty(), code)
    }

    suspend fun aiKey(app: FamilyApp): String? = attempt { asking(app) { it.ask(AI_KEY) } }.getOrNull()?.getString("key")?.ifBlank { null }

    /** What you watch and play in the others. [profile] is who's asking: what's behind a PIN is only for the same one. */
    suspend fun taste(profile: String?): Map<FamilyApp, List<String>> = others.associateWith { app ->
        attempt { asking(app) { it.ask(TASTE, profile) } }.getOrNull()?.getStringArrayList("lines").orEmpty().map { it.take(160) }.filter { it.isNotBlank() }.take(MOST_LINES)
    }.filterValues { it.isNotEmpty() }

    suspend fun bookOf(title: String, item: String?): String? = attempt { asking(FamilyApp.BOOKS) { c -> c.ask(BOOK, title, item?.let { Bundle().apply { putString(ITEM, it) } }) } }.getOrNull()?.getString("book")?.ifBlank { null }

    private suspend fun <T> asking(app: FamilyApp, block: suspend (ContentProviderClient) -> T): T {
        val client = if (app != me && has(app)) context.contentResolver.acquireContentProviderClient(Uri.parse("content://${app.id}.family")) else null
        if (client == null) throw java.io.IOException("${app.title} isn't on this phone, or needs an update.")
        return client.use { block(it) }
    }
    private suspend fun ContentProviderClient.ask(what: String, about: String? = null, more: Bundle? = null): Bundle? = runInterruptible(Dispatchers.IO) { call(what, about, more) }

    /** Changes to [app] with something to show there, or to where it can be downloaded. */
    fun open(app: FamilyApp, what: Intent.() -> Unit = {}): Boolean = runCatching {
        context.startActivity(
            if (has(app)) Intent(OPEN).setClassName(app.id, "${app.id}.MainActivity").apply(what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            else Intent(Intent.ACTION_VIEW, Uri.parse(app.page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess

    companion object {
        const val OPEN = "app.materialbox.family.OPEN"
        /** A film or show by its name, and as MaterialBox knows it. */
        const val TITLE = "title"; const val SHOW = "show"; const val ITEM = "item"
        /** What's shown to somebody is never this long. */
        fun text(intent: Intent, name: String, most: Int = 300): String? = runCatching { intent.getStringExtra(name) }.getOrNull()?.takeIf { it.isNotBlank() && it.length <= most }

        internal const val ACCOUNT = "account"; internal const val CODE = "code"; internal const val AI_KEY = "ai key"
        internal const val TASTE = "taste"; internal const val BOOK = "book"; internal const val MOST_LINES = 60

        /** Its release, or a test build of mine next to another one. Anything unclear counts as somebody else's. */
        internal fun signedByUs(context: Context, app: FamilyApp): Boolean = runCatching {
            val packages = context.packageManager
            val signed = packages.getPackageInfo(app.id, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners?.singleOrNull()?.toByteArray()
            signed != null && MessageDigest.getInstance("SHA-256").digest(signed).toHexString() == app.certificate ||
                packages.checkSignatures(context.packageName, app.id) == PackageManager.SIGNATURE_MATCH
        }.getOrDefault(false)
    }
}

/** The door between the apps. It opens for the others in the family and nobody else, and never hands over a sign-in itself. */
class FamilyProvider : ContentProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val member = context?.applicationContext as? FamilyMember ?: return null; val from = callingPackage
        return runBlocking {
            withTimeoutOrNull(15_000) {
                // A provider is there before the rest of a starting app; the main thread is free once that is too.
                withContext(Dispatchers.Main) {}
                if (!member.family.trusts(from)) throw SecurityException("Not one of us")
                when (method) {
                    Family.ACCOUNT -> member.account()?.let { a -> Bundle().apply {
                        putString("server", a.server); putString("profile", a.profile); putString("name", a.name); putLong("color", a.color)
                        putString("avatar", a.avatar); putBoolean("locked", a.locked); putBoolean("aiKey", a.aiKey)
                    } }
                    Family.CODE -> attempt { member.signInCode() }.fold(
                        { (server, code) -> Bundle().apply { putString("server", server); putString("code", code) } },
                        { Bundle().apply { putString("problem", it.message) } },
                    )
                    Family.AI_KEY -> Bundle().apply { putString("key", member.aiKey()) }
                    Family.TASTE -> { val a = member.account(); if (a?.locked == true && a.profile != arg) null else Bundle().apply { putStringArrayList("lines", ArrayList(member.taste().take(Family.MOST_LINES))) } }
                    Family.BOOK -> arg?.takeIf { it.isNotBlank() && it.length <= 300 }?.let { t -> Bundle().apply { putString("book", member.bookOf(t, extras?.getString(Family.ITEM)?.takeIf { it.length <= 20_000 })) } }
                    else -> null
                }
            }
        }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
