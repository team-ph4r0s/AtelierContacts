package team.pharos.crypto

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean

enum class BiometricAvailability {
    AVAILABLE,
    NO_HARDWARE,
    NONE_ENROLLED,
    UNSUPPORTED
}

enum class BiometricAuthError {
    CANCELED,
    NEGATIVE_BUTTON,
    LOCKOUT,
    LOCKOUT_PERMANENT,
    NO_BIOMETRICS,
    HW_UNAVAILABLE,
    TIMEOUT,
    SECURITY_UPDATE_REQUIRED,
    UNKNOWN
}

object BiometricVaultHelper {
    internal const val ERROR_HW_UNAVAILABLE = 1
    internal const val ERROR_TIMEOUT = 3
    internal const val ERROR_CANCELED = 5
    internal const val ERROR_LOCKOUT = 7
    internal const val ERROR_LOCKOUT_PERMANENT = 9
    internal const val ERROR_USER_CANCELED = 10
    internal const val ERROR_NO_BIOMETRICS = 11
    internal const val ERROR_NEGATIVE_BUTTON = 13
    internal const val ERROR_SECURITY_UPDATE_REQUIRED = 15

    internal const val STATUS_UNKNOWN = -1
    internal const val STATUS_SUCCESS = 0
    internal const val STATUS_ERROR_HW_UNAVAILABLE = 1
    internal const val STATUS_ERROR_NONE_ENROLLED = 11
    internal const val STATUS_ERROR_NO_HARDWARE = 12
    internal const val STATUS_ERROR_SECURITY_UPDATE_REQUIRED = 15

    /**
     * Checks device biometric availability. Callers enabling biometrics must declare
     * `android.permission.USE_BIOMETRIC` (and `android.permission.USE_FINGERPRINT`
     * with `android:maxSdkVersion="28"` for API 28).
     */
    fun checkAvailability(context: Context): BiometricAvailability {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> checkAvailabilityApi30(context)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> checkAvailabilityApi29(context)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> checkAvailabilityApi28(context)
            else -> BiometricAvailability.UNSUPPORTED
        }
    }

    /**
     * Shows the system biometric prompt. Callers enabling biometrics must declare
     * `android.permission.USE_BIOMETRIC` (and `android.permission.USE_FINGERPRINT`
     * with `android:maxSdkVersion="28"` for API 28).
     */
    fun authenticate(
        activity: Activity,
        title: String,
        subtitle: String? = null,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        onCancel: () -> Unit = {}
    ): CancellationSignal? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("Biometric authentication is not supported on this Android version")
            return null
        }
        if (activity.isFinishing || activity.isDestroyed) {
            onCancel()
            return null
        }
        return authenticateApi28(
            activity = activity,
            title = title,
            subtitle = subtitle,
            negativeButtonText = negativeButtonText,
            onSuccess = onSuccess,
            onError = onError,
            onCancel = onCancel
        )
    }

    internal fun mapErrorCode(code: Int): BiometricAuthError {
        return when (code) {
            ERROR_CANCELED,
            ERROR_USER_CANCELED -> BiometricAuthError.CANCELED
            ERROR_NEGATIVE_BUTTON -> BiometricAuthError.NEGATIVE_BUTTON
            ERROR_LOCKOUT -> BiometricAuthError.LOCKOUT
            ERROR_LOCKOUT_PERMANENT -> BiometricAuthError.LOCKOUT_PERMANENT
            ERROR_NO_BIOMETRICS -> BiometricAuthError.NO_BIOMETRICS
            ERROR_HW_UNAVAILABLE -> BiometricAuthError.HW_UNAVAILABLE
            ERROR_TIMEOUT -> BiometricAuthError.TIMEOUT
            ERROR_SECURITY_UPDATE_REQUIRED -> BiometricAuthError.SECURITY_UPDATE_REQUIRED
            else -> BiometricAuthError.UNKNOWN
        }
    }

    internal fun dispatchOnce(delivered: AtomicBoolean, action: () -> Unit): Boolean {
        if (!delivered.compareAndSet(false, true)) {
            return false
        }
        action()
        return true
    }

    @TargetApi(Build.VERSION_CODES.R)
    @SuppressLint("MissingPermission")
    private fun checkAvailabilityApi30(context: Context): BiometricAvailability {
        return try {
            val manager = context.getSystemService(BiometricManager::class.java)
                ?: return BiometricAvailability.UNSUPPORTED
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            mapBiometricStatus(manager.canAuthenticate(authenticators))
        } catch (_: SecurityException) {
            BiometricAvailability.UNSUPPORTED
        }
    }

    @TargetApi(Build.VERSION_CODES.Q)
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun checkAvailabilityApi29(context: Context): BiometricAvailability {
        return try {
            val manager = context.getSystemService(BiometricManager::class.java)
                ?: return BiometricAvailability.UNSUPPORTED
            mapBiometricStatus(manager.canAuthenticate())
        } catch (_: SecurityException) {
            BiometricAvailability.UNSUPPORTED
        }
    }

    @TargetApi(Build.VERSION_CODES.P)
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun checkAvailabilityApi28(context: Context): BiometricAvailability {
        return try {
            val manager = context.getSystemService(FingerprintManager::class.java)
                ?: return BiometricAvailability.NO_HARDWARE
            when {
                !manager.isHardwareDetected -> BiometricAvailability.NO_HARDWARE
                !manager.hasEnrolledFingerprints() -> BiometricAvailability.NONE_ENROLLED
                else -> BiometricAvailability.AVAILABLE
            }
        } catch (_: SecurityException) {
            BiometricAvailability.UNSUPPORTED
        }
    }

    internal fun mapBiometricStatus(status: Int): BiometricAvailability {
        return when (status) {
            STATUS_SUCCESS -> BiometricAvailability.AVAILABLE
            STATUS_ERROR_NO_HARDWARE,
            STATUS_ERROR_HW_UNAVAILABLE -> BiometricAvailability.NO_HARDWARE
            STATUS_ERROR_NONE_ENROLLED -> BiometricAvailability.NONE_ENROLLED
            STATUS_ERROR_SECURITY_UPDATE_REQUIRED,
            STATUS_UNKNOWN -> BiometricAvailability.UNSUPPORTED
            else -> BiometricAvailability.UNSUPPORTED
        }
    }

    @TargetApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission")
    internal fun authenticateApi28(
        activity: Activity,
        title: String,
        subtitle: String?,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        onCancel: () -> Unit
    ): CancellationSignal? {
        val delivered = AtomicBoolean(false)
        val executor = activity.mainExecutor
        val cancellationSignal = CancellationSignal()
        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setNegativeButton(negativeButtonText, executor) { _, _ ->
                dispatchOnce(delivered, onCancel)
            }

        if (!subtitle.isNullOrBlank()) {
            builder.setSubtitle(subtitle)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            configureAllowedAuthenticatorsApi30(builder)
        }

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                dispatchOnce(delivered, onSuccess)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                when (mapErrorCode(errorCode)) {
                    BiometricAuthError.CANCELED,
                    BiometricAuthError.NEGATIVE_BUTTON -> dispatchOnce(delivered, onCancel)
                    else -> dispatchOnce(delivered) {
                        onError(errString?.toString() ?: "Biometric authentication failed")
                    }
                }
            }
        }

        return try {
            builder.build().authenticate(cancellationSignal, executor, callback)
            cancellationSignal
        } catch (error: SecurityException) {
            dispatchOnce(delivered) {
                onError(error.message ?: "Biometric permission denied")
            }
            null
        } catch (error: WindowManager.BadTokenException) {
            dispatchOnce(delivered) {
                onError(error.message ?: "Biometric prompt window is unavailable")
            }
            null
        } catch (error: IllegalStateException) {
            dispatchOnce(delivered) {
                onError(error.message ?: "Biometric prompt cannot be displayed")
            }
            null
        }
    }

    @TargetApi(Build.VERSION_CODES.R)
    private fun configureAllowedAuthenticatorsApi30(builder: BiometricPrompt.Builder) {
        builder.setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
        )
    }
}
