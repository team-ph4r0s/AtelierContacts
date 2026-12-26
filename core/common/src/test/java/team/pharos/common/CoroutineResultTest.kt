package team.pharos.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

class CoroutineResultTest {

    @Test
    fun runCatchingCancellableReturnsSuccessForNormalValue() {
        val result = runCatchingCancellable { 42 }
        assertTrue(result.isSuccess)
        assertEquals(42, result.getOrNull())
    }

    @Test
    fun runCatchingCancellableCapturesNonCancellationExceptions() {
        val error = IllegalStateException("boom")
        val result = runCatchingCancellable<Int> { throw error }
        assertTrue(result.isFailure)
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun runCatchingCancellableRethrowsCancellationException() {
        val cancellation = CancellationException("cancelled")
        try {
            runCatchingCancellable { throw cancellation }
            fail("Expected CancellationException to be rethrown")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }

    @Test
    fun runCatchingCancellableRethrowsCancellationExceptionSubclass() {
        class CustomCancellation(message: String) : CancellationException(message)

        val cancellation = CustomCancellation("child cancelled")
        try {
            runCatchingCancellable { throw cancellation }
            fail("Expected CustomCancellation to be rethrown")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }

    @Test
    fun receiverRunCatchingCancellableReturnsSuccessWithReceiver() {
        val result = "pharos".runCatchingCancellable { uppercase() }
        assertTrue(result.isSuccess)
        assertEquals("PHAROS", result.getOrNull())
    }

    @Test
    fun receiverRunCatchingCancellableCapturesFailureAndRethrowsCancellation() {
        val failure = IllegalArgumentException("bad input")
        val result = "pharos".runCatchingCancellable<String, Int> { throw failure }
        assertTrue(result.isFailure)
        assertSame(failure, result.exceptionOrNull())

        val cancellation = CancellationException("stop")
        try {
            "pharos".runCatchingCancellable { throw cancellation }
            fail("Expected CancellationException to be rethrown")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }
}
