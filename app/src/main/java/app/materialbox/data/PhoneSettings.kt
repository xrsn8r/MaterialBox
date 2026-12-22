package app.materialbox.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** The shared settings plus the ones that belong to this device and never sync. */
class PhoneSettings(store: PrefStore) : SettingsRepository(store) {
    private val biometricKey = booleanKey("biometric_unlock")
    /** Locked profiles can be opened with a fingerprint instead of the PIN. */
    val biometricUnlock: Flow<Boolean> = flag(biometricKey, false)
    suspend fun setBiometricUnlock(on: Boolean) = put(biometricKey, on)
}

/** Theme mode name and pure black flag, read directly for the crash screen. */
object CrashThemePrefs {
    suspend fun read(context: Context): Pair<String, Boolean> {
        val prefs = DataStorePrefStore(context.dataStore).data.first()
        return (prefs[stringKey("theme_mode")] ?: "SYSTEM") to (prefs[booleanKey("pure_black")] ?: false)
    }
}
