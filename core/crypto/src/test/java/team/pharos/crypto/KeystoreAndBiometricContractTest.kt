package team.pharos.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class KeystoreAndBiometricContractTest {
    @Test
    fun keystoreKeyInvalidatedExceptionExtendsKeystoreCryptoException() {
        val cause = IllegalStateException("root cause")
        val error = KeystoreKeyInvalidatedException("key invalidated", cause)

        assertTrue(error is KeystoreCryptoException)
        assertTrue(error is Exception)
        assertEquals("key invalidated", error.message)
        assertSame(cause, error.cause)
    }

    @Test
    fun validateGcmIvAcceptsOnlyTwelveBytes() {
        assertEquals(12, KeystoreKeyManager.GCM_IV_BYTES)
        KeystoreKeyManager.validateGcmIv(ByteArray(12))

        listOf(0, 1, 8, 11, 13, 16, 255).forEach { size ->
            var rejected = false
            try {
                KeystoreKeyManager.validateGcmIv(ByteArray(size))
            } catch (_: IllegalArgumentException) {
                rejected = true
            }
            assertTrue("Expected IV length $size to be rejected", rejected)
        }
    }

    @Test
    fun biometricMapErrorCodeCoversKnownAndUnknownCodes() {
        assertEquals(BiometricAuthError.HW_UNAVAILABLE, BiometricVaultHelper.mapErrorCode(1))
        assertEquals(BiometricAuthError.TIMEOUT, BiometricVaultHelper.mapErrorCode(3))
        assertEquals(BiometricAuthError.CANCELED, BiometricVaultHelper.mapErrorCode(5))
        assertEquals(BiometricAuthError.LOCKOUT, BiometricVaultHelper.mapErrorCode(7))
        assertEquals(BiometricAuthError.LOCKOUT_PERMANENT, BiometricVaultHelper.mapErrorCode(9))
        assertEquals(BiometricAuthError.CANCELED, BiometricVaultHelper.mapErrorCode(10))
        assertEquals(BiometricAuthError.NO_BIOMETRICS, BiometricVaultHelper.mapErrorCode(11))
        assertEquals(BiometricAuthError.NEGATIVE_BUTTON, BiometricVaultHelper.mapErrorCode(13))
        assertEquals(BiometricAuthError.SECURITY_UPDATE_REQUIRED, BiometricVaultHelper.mapErrorCode(15))
        assertEquals(BiometricAuthError.UNKNOWN, BiometricVaultHelper.mapErrorCode(0))
        assertEquals(BiometricAuthError.UNKNOWN, BiometricVaultHelper.mapErrorCode(-1))
        assertEquals(BiometricAuthError.UNKNOWN, BiometricVaultHelper.mapErrorCode(999))
    }

    @Test
    fun biometricMapStatusHandlesSecurityUpdateAndUnknown() {
        assertEquals(
            BiometricAvailability.AVAILABLE,
            BiometricVaultHelper.mapBiometricStatus(BiometricVaultHelper.STATUS_SUCCESS)
        )
        assertEquals(
            BiometricAvailability.NO_HARDWARE,
            BiometricVaultHelper.mapBiometricStatus(BiometricVaultHelper.STATUS_ERROR_NO_HARDWARE)
        )
        assertEquals(
            BiometricAvailability.NO_HARDWARE,
            BiometricVaultHelper.mapBiometricStatus(BiometricVaultHelper.STATUS_ERROR_HW_UNAVAILABLE)
        )
        assertEquals(
            BiometricAvailability.NONE_ENROLLED,
            BiometricVaultHelper.mapBiometricStatus(BiometricVaultHelper.STATUS_ERROR_NONE_ENROLLED)
        )
        assertEquals(
            BiometricAvailability.UNSUPPORTED,
            BiometricVaultHelper.mapBiometricStatus(BiometricVaultHelper.STATUS_ERROR_SECURITY_UPDATE_REQUIRED)
        )
        assertEquals(
            BiometricAvailability.UNSUPPORTED,
            BiometricVaultHelper.mapBiometricStatus(BiometricVaultHelper.STATUS_UNKNOWN)
        )
        assertEquals(
            BiometricAvailability.UNSUPPORTED,
            BiometricVaultHelper.mapBiometricStatus(42)
        )
    }

    @Test
    fun dispatchOnceDeliversOnlyFirstCallback() {
        val delivered = AtomicBoolean(false)
        val count = AtomicInteger(0)

        assertTrue(BiometricVaultHelper.dispatchOnce(delivered) { count.incrementAndGet() })
        assertFalse(BiometricVaultHelper.dispatchOnce(delivered) { count.incrementAndGet() })
        assertFalse(BiometricVaultHelper.dispatchOnce(delivered) { count.incrementAndGet() })
        assertEquals(1, count.get())

        val separateGuard = AtomicBoolean(false)
        assertTrue(BiometricVaultHelper.dispatchOnce(separateGuard) { count.incrementAndGet() })
        assertEquals(2, count.get())
    }

    @Test
    fun dispatchOnceIsThreadSafeUnderContention() {
        val delivered = AtomicBoolean(false)
        val invocations = AtomicInteger(0)
        val threadCount = 8
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threadCount)

        repeat(threadCount) {
            Thread {
                try {
                    startGate.await()
                    BiometricVaultHelper.dispatchOnce(delivered) { invocations.incrementAndGet() }
                } finally {
                    doneGate.countDown()
                }
            }.start()
        }

        startGate.countDown()
        assertTrue(doneGate.await(5, TimeUnit.SECONDS))
        assertEquals(1, invocations.get())
    }
}
