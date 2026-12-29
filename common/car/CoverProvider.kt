package app.materialbox.common

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Covers for Android Auto, which only takes them from a provider. Each address holds a random key that was made on
 * this phone, so only an app that was shown a list can open its covers.
 */
abstract class CoverProvider : ContentProvider() {
    /** The picture that was named in [address], or null when there's none. */
    protected abstract suspend fun cover(what: String): File?

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val (key, what) = uri.pathSegments.takeIf { it.size == 2 && mode == "r" } ?: throw FileNotFoundException()
        if (!MessageDigest.isEqual(key.toByteArray(), key(context!!).toByteArray())) throw FileNotFoundException()
        val file = runBlocking { withTimeoutOrNull(WAIT_MS) { attempt { cover(what) }.getOrNull() } } ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/*"
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        private const val WAIT_MS = 20_000L
        private const val MOST = 300
        @Volatile private var kept: String? = null

        private fun key(context: Context): String = kept ?: synchronized(this) {
            kept ?: context.getSharedPreferences("covers", Context.MODE_PRIVATE).let { p -> p.getString("key", null) ?: UUID.randomUUID().toString().also { p.edit().putString("key", it).commit() } }.also { kept = it }
        }

        fun address(context: Context, what: String): Uri = Uri.Builder().scheme("content").authority("${context.packageName}.covers").appendPath(key(context)).appendPath(what).build()

        /** A cover from the web, kept in the cache. */
        suspend fun fromWeb(context: Context, http: OkHttpClient, url: String): File? = runInterruptible(Dispatchers.IO) {
            val dir = File(context.cacheDir, "car-covers").apply { mkdirs() }
            val file = File(dir, MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })
            if (file.exists()) return@runInterruptible file
            val part = File.createTempFile("new", null, dir)
            try {
                http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (!r.isSuccessful) return@runInterruptible null; part.outputStream().use { r.body.byteStream().copyTo(it) } }
                part.renameTo(file)
            } finally { part.delete() }
            dir.listFiles().orEmpty().let { all -> if (all.size > MOST) all.sortedBy { it.lastModified() }.take(all.size - MOST).forEach { it.delete() } }
            file
        }
    }
}
