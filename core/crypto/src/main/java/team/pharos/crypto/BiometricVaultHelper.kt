package team.pharos.crypto

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import android.os.CancellationSignal
import android.annotation.TargetApi

enum class BiometricAvailability {
    AVAILABLE,
    NO_HARDWARE,
    NONE_ENROLLED,
    UNSUPPORTED
}

object BiometricVaultHelper {
    fun checkAvailability(context: Context): BiometricAvailability {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> checkAvailabilityApi30(context)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> checkAvailabilityApi29(context)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> checkAvailabilityApi28(context)
            else -> BiometricAvailability.UNSUPPORTED
        }
    }

    fun authenticate(
        activity: Activity,
        title: String,
        subtitle: String? = null,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        onCancel: () -> Unit = {}
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("Biometric authentication is not supported on this Android version")
            return
        }
        authenticateApi28(
            activity = activity,
            title = title,
            subtitle = subtitle,
            negativeButtonText = negativeButtonText,
            onSuccess = onSuccess,
            onError = onError,
            onCancel = onCancel
        )
    }

    @TargetApi(Build.VERSION_CODES.R)
    private fun checkAvailabilityApi30(context: Context): BiometricAvailability {
        val manager = context.getSystemService(BiometricManager::class.java)
            ?: return BiometricAvailability.UNSUPPORTED
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        return mapBiometricStatus(manager.canAuthenticate(authenticators))
    }

    @TargetApi(Build.VERSION_CODES.Q)
    @Suppress("DEPRECATION")
    private fun checkAvailabilityApi29(context: Context): BiometricAvailability {
        val manager = context.getSystemService(BiometricManager::class.java)
            ?: return BiometricAvailability.UNSUPPORTED
        return mapBiometricStatus(manager.canAuthenticate())
    }

    @TargetApi(Build.VERSION_CODES.P)
    @Suppress("DEPRECATION")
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

    @TargetApi(Build.VERSION_CODES.Q)
    private fun mapBiometricStatus(status: Int): BiometricAvailability {
        return when (status) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricAvailability.NO_HARDWARE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NONE_ENROLLED
            else -> BiometricAvailability.UNSUPPORTED
        }
    }

    @TargetApi(Build.VERSION_CODES.P)
    internal fun authenticateApi28(
        activity: Activity,
        title: String,
        subtitle: String?,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        onCancel: () -> Unit
    ) {
        val executor = activity.mainExecutor
        val cancellationSignal = CancellationSignal()
        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setNegativeButton(negativeButtonText, executor) { _, _ ->
                onCancel()
            }

        if (!subtitle.isNullOrBlank()) {
            builder.setSubtitle(subtitle)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            configureAllowedAuthenticatorsApi30(builder)
        }

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                ) {
                    onCancel()
                } else {
                    onError(errString?.toString() ?: "Biometric authentication failed")
                }
            }
        }

        try {
            builder.build().authenticate(cancellationSignal, executor, callback)
        } catch (error: SecurityException) {
            onError(error.message ?: "Biometric permission denied")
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
