package app.materialbox.desktop

import app.materialbox.common.attempt
import app.materialbox.update.Releases
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.system.exitProcess

/**
 * Updates from GitHub Releases: each release carries MaterialBox-<version>.msi next to the APKs.
 * The download is checked against SHA256SUMS.txt, then Windows Installer upgrades in place.
 */
class DesktopUpdater(private val http: OkHttpClient, private val scope: CoroutineScope) {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val version: String, val notes: String, val url: String, val name: String, val sums: String?) : State
        data class Downloading(val version: String, val progress: Float) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private val releases = Releases(http)

    fun check(quiet: Boolean = false) {
        if (_state.value is State.Checking || _state.value is State.Downloading) return
        _state.value = State.Checking
        scope.launch {
            _state.value = attempt { latest() }.fold(
                onSuccess = { it ?: State.UpToDate },
                onFailure = { if (quiet) State.Idle else State.Failed(it.message ?: "Couldn't check for updates") },
            )
        }
    }

    private suspend fun latest(): State.Available? {
        val release = releases.newerThan(Releases.versionCode(BuildInfo.VERSION) ?: 0) ?: return null
        val msi = release.assets.firstOrNull { it.name.endsWith(".msi") } ?: return null
        return State.Available(release.version, release.body.orEmpty().trim(), msi.url, msi.name, release.checksumsUrl)
    }

    /** Downloads the installer, checks it, starts it and closes the app so files can be replaced. */
    fun install(update: State.Available) {
        scope.launch(Dispatchers.IO) {
            try {
                _state.value = State.Downloading(update.version, 0f)
                val file = File(System.getProperty("java.io.tmpdir"), update.name)
                val digest = MessageDigest.getInstance("SHA-256")
                http.newCall(Request.Builder().url(update.url).build()).execute().use { res ->
                    if (!res.isSuccessful) throw IOException("Download failed (HTTP ${res.code})")
                    val total = res.body.contentLength()
                    res.body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf); if (n < 0) break
                                out.write(buf, 0, n); digest.update(buf, 0, n); done += n
                                if (total > 0) _state.value = State.Downloading(update.version, done.toFloat() / total)
                            }
                        }
                    }
                }
                update.sums?.let { url ->
                    val sums = http.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }
                    val expected = Releases.expectedChecksum(sums, update.name)
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (expected != null && !expected.equals(actual, ignoreCase = true)) {
                        file.delete(); throw IOException("The download was damaged. Try again.")
                    }
                }
                ProcessBuilder("msiexec", "/i", file.absolutePath, "/passive").start()
                exitProcess(0)
            } catch (e: Exception) {
                _state.value = State.Failed(e.message ?: "Update failed")
            }
        }
    }
}
