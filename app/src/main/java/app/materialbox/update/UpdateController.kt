package app.materialbox.update

import app.materialbox.common.attempt
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.materialbox.BuildConfig
import app.materialbox.data.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.datastore.preferences.core.stringPreferencesKey

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo, val dismissed: Boolean = false) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class NeedsPermission(val info: UpdateInfo) : UpdateState
    data class Installing(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** App-wide update state shared by the startup prompt and Settings. */
class UpdateController(
    private val context: Context,
    private val updater: Updater,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    private val lastCheckKey = longPreferencesKey("update_last_check")
    private val lastSeenKey = stringPreferencesKey("whats_new_seen")

    /** Notes for the version just installed, shown once after an update (not after a fresh install). */
    val whatsNew = MutableStateFlow<WhatsNew?>(null)

    data class WhatsNew(val version: String, val notes: String)

    fun checkWhatsNew(current: String) {
        scope.launch {
            val seen = context.dataStore.data.first()[lastSeenKey]
            if (seen == current) return@launch
            if (seen != null) {
                val notes = updater.notesFor(current) ?: return@launch // try again next launch
                whatsNew.value = WhatsNew(current, notes)
            }
            context.dataStore.edit { it[lastSeenKey] = current }
        }
    }

    /** Opens the notes for [current] on request (Settings). */
    fun showWhatsNew(current: String, onUnavailable: () -> Unit) {
        scope.launch {
            val notes = updater.notesFor(current)
            if (notes == null) onUnavailable() else whatsNew.value = WhatsNew(current, notes)
        }
    }

    init {
        scope.launch {
            UpdateEvents.failures.collect { _state.value = UpdateState.Failed(it) }
        }
    }

    /**
     * Release builds check each time the app opens: on a cold start, and when coming back after
     * 30 minutes or more away. Debug builds have their own app ID and never update.
     */
    fun checkOnLaunch(minGapMs: Long = 0) {
        if (BuildConfig.DEBUG) return
        if (_state.value is UpdateState.Available) return
        scope.launch {
            val last = context.dataStore.data.first()[lastCheckKey] ?: 0L
            if (System.currentTimeMillis() - last < minGapMs) return@launch
            check(manual = false)
        }
    }

    fun check(manual: Boolean = true) {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        scope.launch {
            _state.value = UpdateState.Checking
            val result = attempt { updater.check() }
            context.dataStore.edit { it[lastCheckKey] = System.currentTimeMillis() }
            _state.value = result.fold(
                { info -> if (info != null) UpdateState.Available(info) else UpdateState.UpToDate },
                // A failed background check shouldn't bother the user.
                { if (manual) UpdateState.Failed("Couldn't check for updates: ${it.message}") else UpdateState.Idle },
            )
        }
    }

    fun dismiss() {
        val s = _state.value
        _state.value = if (s is UpdateState.Available) s.copy(dismissed = true) else UpdateState.Idle
    }

    fun install(info: UpdateInfo) {
        if (!updater.canInstall()) {
            _state.value = UpdateState.NeedsPermission(info)
            // Some TVs have no per-app "install unknown apps" screen; say where to allow it instead.
            runCatching { context.startActivity(updater.installPermissionIntent()) }.onFailure {
                _state.value = UpdateState.Failed("Allow MaterialBox to install apps in the TV's Settings (Apps → Security & restrictions → Unknown sources), then try again.")
            }
            return
        }
        scope.launch {
            _state.value = UpdateState.Downloading(info, 0f)
            attempt {
                updater.downloadAndInstall(info) { p ->
                    _state.value = if (p >= 1f) UpdateState.Installing(info) else UpdateState.Downloading(info, p)
                }
                _state.value = UpdateState.Installing(info)
            }.onFailure { _state.value = UpdateState.Failed(it.message ?: "Update failed") }
        }
    }

    /** Called when returning from the "install unknown apps" settings screen. */
    fun onResume() {
        val s = _state.value
        if (s is UpdateState.NeedsPermission && updater.canInstall()) install(s.info)
    }
}
