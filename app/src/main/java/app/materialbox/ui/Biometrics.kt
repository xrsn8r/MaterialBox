package app.materialbox.ui

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

/**
 * Fingerprint / face unlock for locked profiles, using Android's built-in prompt.
 * The profile PIN is a household lock, so a successful check with the phone's own biometrics
 * stands in for typing it.
 */
internal object Biometrics {
    private const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.BIOMETRIC_WEAK

    /** True when this device has a fingerprint (or face) enrolled. Always false on TVs. */
    fun available(context: Context): Boolean {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return false
        val manager = context.getSystemService(BiometricManager::class.java) ?: return false
        return runCatching { manager.canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS }.getOrDefault(false)
    }

    /** Shows the system prompt. [onSuccess] runs on the main thread; cancelling or failing calls [onFailed]. */
    fun prompt(
        context: Context,
        title: String,
        subtitle: String? = null,
        cancelLabel: String = "Use PIN",
        onFailed: (String?) -> Unit = {},
        onSuccess: () -> Unit,
    ): CancellationSignal? {
        val executor = context.mainExecutor
        val prompt = runCatching {
            BiometricPrompt.Builder(context)
                .setTitle(title)
                .apply { if (subtitle != null) setSubtitle(subtitle) }
                .setAllowedAuthenticators(AUTHENTICATORS)
                .setNegativeButton(cancelLabel, executor) { _, _ -> onFailed(null) }
                .build()
        }.getOrElse { onFailed(it.message); return null }
        val cancel = CancellationSignal()
        prompt.authenticate(cancel, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val quiet = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                onFailed(if (quiet) null else errString.toString())
            }
        })
        return cancel
    }
}
