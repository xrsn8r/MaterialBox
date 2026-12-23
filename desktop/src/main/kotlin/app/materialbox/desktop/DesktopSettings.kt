package app.materialbox.desktop

import app.materialbox.data.PrefStore
import app.materialbox.data.SettingsRepository
import app.materialbox.data.remove
import app.materialbox.data.stringKey
import kotlinx.coroutines.flow.Flow

/** The shared settings plus the ones that belong to this computer and never sync. */
class DesktopSettings(store: PrefStore) : SettingsRepository(store) {
    private val accentKey = stringKey("desktop_accent")
    /** Accent colour name (see ui.Accent); the phone takes its colours from the wallpaper instead. */
    val accent: Flow<String> = text(accentKey, "VIOLET")
    suspend fun setAccent(name: String) = put(accentKey, name)

    private val mpvPathKey = stringKey(MPV_PATH)
    /** The mpv.exe to use; empty means the one bundled with the app (or mpv on PATH). */
    val mpvPath: Flow<String> = text(mpvPathKey)
    suspend fun setMpvPath(path: String) = if (path.isBlank()) store.edit { it.remove(mpvPathKey) } else put(mpvPathKey, path.trim())

    private val downloadDirKey = stringKey("desktop_download_dir")
    /** Where new downloads are saved; empty means Videos\\MaterialBox. */
    val downloadDir: Flow<String> = text(downloadDirKey)
    suspend fun setDownloadDir(path: String) = put(downloadDirKey, path)

    private val homeArtworkKey = stringKey("desktop_home_artwork")
    /** The banner artwork Home last had, for the haze behind "Who's watching?". */
    val homeArtwork: Flow<String> = text(homeArtworkKey)
    suspend fun setHomeArtwork(url: String) = put(homeArtworkKey, url)

    companion object { const val MPV_PATH = "desktop_mpv_path" }
}
