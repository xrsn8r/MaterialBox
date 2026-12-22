package app.materialbox.update

import androidx.core.content.IntentCompat
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import app.materialbox.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow

/** A newer release found on GitHub. */
data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val sizeBytes: Long,
    val checksumsUrl: String?,
)

/**
 * Updates from this repo's GitHub Releases (see .github/workflows/release.yml).
 * Downloads are checked against the release's SHA256SUMS.txt, and Android itself
 * refuses an update that isn't signed with the same key as the installed app.
 */
class Updater(private val context: Context, private val http: OkHttpClient) {

    private val releases = Releases(http)

    suspend fun notesFor(version: String): String? = releases.notesFor(version)

    /** Returns the newest release if it is newer than the installed version, else null. */
    suspend fun check(includePrereleases: Boolean = false): UpdateInfo? {
        val release = releases.newerThan(BuildConfig.VERSION_CODE, includePrereleases) ?: return null
        val name = pickApk(release.assets.map { it.name }, Build.SUPPORTED_ABIS.toList())
        val apk = release.assets.firstOrNull { it.name == name } ?: return null
        return UpdateInfo(release.version, release.body.orEmpty().trim(), apk.url, apk.name, apk.size, release.checksumsUrl)
    }

    /**
     * Streams the APK straight into Android's installer while hashing it, then commits only if the
     * checksum matches. Nothing is saved to a file first, so an update needs its own size in free
     * storage rather than twice that (TV boxes are often nearly full).
     */
    suspend fun downloadAndInstall(update: UpdateInfo, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        File(context.cacheDir, "updates").deleteRecursively() // leftovers from older versions
        val expected = update.checksumsUrl?.let { url ->
            val sums = http.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }
            Releases.expectedChecksum(sums, update.apkName) ?: throw IOException("Release checksums don't list ${update.apkName}")
        }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        var committed = false
        try {
            installer.openSession(sessionId).use { session ->
                val digest = MessageDigest.getInstance("SHA-256")
                http.newCall(Request.Builder().url(update.apkUrl).build()).execute().use { res ->
                    if (!res.isSuccessful) throw IOException("Download failed (HTTP ${res.code})")
                    val total = res.body.contentLength().takeIf { it > 0 } ?: update.sizeBytes
                    val space = try {
                        session.openWrite("MaterialBox.apk", 0, if (total > 0) total else -1)
                    } catch (e: IOException) {
                        val mb = (total / 1_000_000).coerceAtLeast(1)
                        throw IOException("Not enough free storage to install the update (needs about $mb MB). Free some space, then try again.", e)
                    }
                    space.use { out ->
                        res.body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            var read = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                read += n
                                if (total > 0) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                        session.fsync(out)
                    }
                }
                if (expected != null) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expected, ignoreCase = true)) throw IOException("Downloaded update is corrupted (checksum mismatch)")
                }
                val intent = Intent(context, InstallResultReceiver::class.java)
                val pending = PendingIntent.getBroadcast(
                    context, sessionId, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
                committed = true
            }
        } finally {
            if (!committed) runCatching { installer.abandonSession(sessionId) }
        }
    }

    /** Android requires the user to allow this app to install updates once. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        /**
         * The APK for this device: the one built for its preferred processor type (about half the
         * size), else the universal one (named without a processor), else any APK.
         */
        fun pickApk(names: List<String>, abis: List<String>): String? {
            val apks = names.filter { it.endsWith(".apk") }
            for (abi in abis) apks.firstOrNull { it.endsWith(".$abi.apk") }?.let { return it }
            val known = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            return apks.firstOrNull { name -> known.none { name.endsWith(".$it.apk") } } ?: apks.firstOrNull()
        }
    }
}

/** Receives the installer's status; when Android needs the user to confirm, shows its dialog. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // The app is replaced and restarted by the system.
            PackageInstaller.STATUS_FAILURE_STORAGE ->
                UpdateEvents.failures.tryEmit("Not enough free storage to install the update. Free some space (uninstall unused apps or clear app caches), then try again.")
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Update failed"
                UpdateEvents.failures.tryEmit(msg)
            }
        }
    }
}

object UpdateEvents {
    val failures = MutableSharedFlow<String>(extraBufferCapacity = 1)
}
