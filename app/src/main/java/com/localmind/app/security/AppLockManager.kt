package com.localmind.app.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * Zero-dependency optional app-lock helper using platform [BiometricPrompt]
 * (API 28+) with [KeyguardManager] device-credential fallback (API 26–27 or
 * when biometrics are unavailable/unenrolled).
 */
object AppLockManager {

    /**
     * True when the device has either usable biometrics or a secure lock
     * screen (PIN, pattern, or password).
     */
    fun canAuthenticate(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val hasDeviceLock = runCatching { km?.isDeviceSecure == true }.getOrDefault(false)
        if (hasDeviceLock) return true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bm = context.getSystemService(Context.BIOMETRIC_SERVICE) as? BiometricManager
            if (bm != null) {
                val res = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        bm.canAuthenticate(
                            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                                BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        bm.canAuthenticate()
                    }
                }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)
                return res == BiometricManager.BIOMETRIC_SUCCESS
            }
        }
        return false
    }

    /**
     * Launches biometric or device-credential authentication.
     *
     * On API 30+, `BIOMETRIC_WEAK | DEVICE_CREDENTIAL` handles both in a single
     * prompt. On API 28–29, uses `BiometricPrompt` with a Cancel button and
     * falls back to [onFallbackIntent] if biometrics cannot start. On API 26–27,
     * invokes [onFallbackIntent] with `KeyguardManager.createConfirmDeviceCredentialIntent`.
     */
    fun authenticate(
        activity: Activity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        onFallbackIntent: ((Intent) -> Unit)? = null,
    ) {
        if (!canAuthenticate(activity)) {
            onError("No screen lock or biometric is set up on this device.")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val started = runCatching {
                val executor = activity.mainExecutor
                val builder = BiometricPrompt.Builder(activity)
                    .setTitle(title)
                    .setSubtitle(subtitle)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    builder.setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                    )
                } else {
                    builder.setNegativeButton("Cancel", executor) { _, _ ->
                        onError("Authentication cancelled.")
                    }
                }

                val prompt = builder.build()
                val cancellation = CancellationSignal()
                prompt.authenticate(
                    cancellation,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(
                            result: BiometricPrompt.AuthenticationResult?,
                        ) {
                            onSuccess()
                        }

                        override fun onAuthenticationError(
                            errorCode: Int,
                            errString: CharSequence?,
                        ) {
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
                                errorCode == BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS &&
                                onFallbackIntent != null
                            ) {
                                launchKeyguardFallback(activity, title, subtitle, onFallbackIntent, onError)
                            } else {
                                onError(errString?.toString().orEmpty().ifBlank { "Authentication failed." })
                            }
                        }

                        override fun onAuthenticationFailed() {
                            // System prompt stays open for retries.
                        }
                    },
                )
            }.isSuccess

            if (started) return
        }

        if (onFallbackIntent != null) {
            launchKeyguardFallback(activity, title, subtitle, onFallbackIntent, onError)
        } else {
            onError("Biometric authentication is not available on this device.")
        }
    }

    @Suppress("DEPRECATION")
    private fun launchKeyguardFallback(
        activity: Activity,
        title: String,
        subtitle: String,
        onFallbackIntent: (Intent) -> Unit,
        onError: (String) -> Unit,
    ) {
        val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val intent = runCatching { km?.createConfirmDeviceCredentialIntent(title, subtitle) }
            .getOrNull()
        if (intent != null) {
            onFallbackIntent(intent)
        } else {
            onError("Device credential confirmation is unavailable.")
        }
    }
}
