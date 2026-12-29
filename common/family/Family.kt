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
}

/** Who another app is signed in as. */
data class FamilyAccount(val server: String, val profile: String, val name: String, val color: Long, val avatar: String?, /** It needs its PIN. */ val locked: Boolean, /** That app has an OpenRouter key. */ val aiKey: Boolean)

/** What an app tells the others. Its Application is one. */
interface FamilyMember {
    val family: Family
    /** Null when it isn't signed in. */
    suspend fun account(): FamilyAccount?
    /** Something that signs one device in, once and only for a few minutes: the server's address and a code. */
    suspend fun signInCode(): Pair<String, String>
    suspend fun aiKey(): String?
}

/** The other apps, seen from [me]. Only real ones count: [genuine] looks at what an app was signed with. */
class Family(private val context: Context, val me: FamilyApp, private val genuine: (FamilyApp) -> Boolean = { signedByUs(context, it) }) {
    private val notes = context.getSharedPreferences("family", Context.MODE_PRIVATE)
    val other: FamilyApp = FamilyApp.entries.first { it != me }

    fun has(app: FamilyApp): Boolean = app == me || genuine(app)
    /** Whether the app called [id] may be told something. */
    fun trusts(id: String?): Boolean = FamilyApp.entries.any { it != me && it.id == id && genuine(it) }

    /** "Continue as" is only offered by itself once. It stays in Settings. */
    var offered: Boolean
        get() = notes.getBoolean("offered", false)
        set(value) = notes.edit().putBoolean("offered", value).apply()

    /** Null when the other app isn't there, isn't signed in or doesn't answer. */
    suspend fun account(): FamilyAccount? = attempt { asking { it.ask(ACCOUNT) } }.getOrNull()?.run {
        FamilyAccount(getString("server") ?: return null, getString("profile") ?: return null, getString("name") ?: return null, getLong("color"), getString("avatar"), getBoolean("locked"), getBoolean("aiKey"))
    }

    /** Gives [block] a fresh code from the other app, which is kept awake until it's done: it may have to let this one in. */
    suspend fun <T> withCode(block: suspend (server: String, code: String) -> T): T = asking { client ->
        val answer = client.ask(CODE)
        val code = answer?.getString("code") ?: throw java.io.IOException(answer?.getString("problem") ?: "${other.title} didn't answer. Open it once, then try again.")
        block(answer.getString("server").orEmpty(), code)
    }

    suspend fun aiKey(): String? = attempt { asking { it.ask(AI_KEY) } }.getOrNull()?.getString("key")?.ifBlank { null }

    private suspend fun <T> asking(block: suspend (ContentProviderClient) -> T): T {
        val client = if (has(other)) context.contentResolver.acquireContentProviderClient(Uri.parse("content://${other.id}.family")) else null
        if (client == null) throw java.io.IOException("${other.title} isn't on this phone, or needs an update.")
        return client.use { block(it) }
    }
    private suspend fun ContentProviderClient.ask(what: String): Bundle? = runInterruptible(Dispatchers.IO) { call(what, null, null) }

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
