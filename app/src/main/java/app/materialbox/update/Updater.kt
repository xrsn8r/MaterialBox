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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A newer release found on GitHub. */
data class UpdateInfo(
    val version: String,
    val versionCode: Int,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val sizeBytes: Long,
    val checksumsUrl: String?,
    val pageUrl: String,
)

/**
 * Updates from this repo's GitHub Releases (see .github/workflows/release.yml).
 * Downloads are checked against the release's SHA256SUMS.txt, and Android itself
 * refuses an update that isn't signed with the same key as the installed app.
 */
class Updater(private val context: Context, private val http: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Serializable
    private data class GhRelease(
        @SerialName("tag_name") val tag: String,
        val name: String? = null,
        val body: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        @SerialName("html_url") val htmlUrl: String,
        val assets: List<GhAsset> = emptyList(),
    )

    @Serializable
    private data class GhAsset(
        val name: String,
        val size: Long,
        @SerialName("browser_download_url") val url: String,
    )

    /** Returns the newest release if it is newer than the installed version, else null. */
    suspend fun check(includePrereleases: Boolean = false): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases?per_page=10")
            .header("Accept", "application/vnd.github+json")
            .header("Cache-Control", "no-cache")
            .build()
        val releases = http.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw IOException("GitHub returned HTTP ${res.code}")
            json.decodeFromString(ListSerializer(GhRelease.serializer()), res.body.string())
        }
        val candidate = releases
            .filter { !it.draft && (includePrereleases || !it.prerelease) }
            .mapNotNull { r -> versionCode(r.tag)?.let { r to it } }
            .maxByOrNull { it.second }
            ?: return@withContext null
        val (release, code) = candidate
        if (code <= BuildConfig.VERSION_CODE) return@withContext null
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") } ?: return@withContext null
        UpdateInfo(
            version = release.tag.removePrefix("v"),
            versionCode = code,
            notes = release.body.orEmpty().trim(),
            apkUrl = apk.url,
            apkName = apk.name,
            sizeBytes = apk.size,
            checksumsUrl = release.assets.firstOrNull { it.name == "SHA256SUMS.txt" }?.url,
            pageUrl = release.htmlUrl,
        )
    }

    /** Downloads the APK, reporting progress 0..1, and verifies its checksum. */
    suspend fun download(update: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        http.newCall(Request.Builder().url(update.apkUrl).build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Download failed (HTTP ${res.code})")
            val total = res.body.contentLength().takeIf { it > 0 } ?: update.sizeBytes
            res.body.byteStream().use { input ->
                file.outputStream().use { out ->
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
            }
        }
        update.checksumsUrl?.let { url ->
            val sums = http.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }
            val expected = expectedChecksum(sums, update.apkName)
                ?: throw IOException("Release checksums don't list ${update.apkName}")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected, ignoreCase = true)) {
                file.delete()
                throw IOException("Downloaded update is corrupted (checksum mismatch)")
            }
        }
        file
    }

    /** Android requires the user to allow this app to install updates once. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Hands the APK to the system installer; Android shows its own confirmation. */
    suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("MaterialBox.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context, sessionId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
        }
    }

    companion object {
        const val REPO = "xrsn8r/MaterialBox"

        /** Same formula as app/build.gradle.kts: v1.2.3 -> 10203. */
        fun versionCode(tag: String): Int? {
            val parts = tag.removePrefix("v").split(".", "-").take(3).map { it.toIntOrNull() ?: return null }
            if (parts.isEmpty()) return null
            val (major, minor, patch) = (parts + listOf(0, 0, 0)).take(3)
            return major * 10000 + minor * 100 + patch
        }

        /** Finds the hash for a file in `sha256sum` output ("<hash>  <name>"). */
        fun expectedChecksum(sums: String, fileName: String): String? =
            sums.lineSequence()
                .map { it.trim().split(Regex("\\s+"), limit = 2) }
                .firstOrNull { it.size == 2 && it[1].removePrefix("*") == fileName }
                ?.get(0)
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
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Update failed"
                UpdateEvents.failures.tryEmit(msg)
            }
        }
    }
}

object UpdateEvents {
    val failures = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)
}
