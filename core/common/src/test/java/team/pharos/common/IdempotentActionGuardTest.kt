package team.pharos.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException

class IdempotentActionGuardTest {

    // -------------------------------------------------------------------------
    // IdempotentActionGuard
    // -------------------------------------------------------------------------

    @Test
    fun idempotentGuardExecutesReturnsResultAndResetsFlag() {
        val guard = IdempotentActionGuard()
        assertFalse(guard.isRunning)

        val result = guard.runOrSkip {
            assertTrue(guard.isRunning)
            "done"
        }

        assertEquals("done", result)
        assertFalse(guard.isRunning)
    }

    @Test
    fun idempotentGuardSkipsReentrantCallAndAllowsNullResult() {
        val guard = IdempotentActionGuard()
        var nestedRan = false

        val outerResult = guard.runOrSkip<String?> {
            val nestedResult = guard.runOrSkip {
                nestedRan = true
                "nested"
            }
            assertNull(nestedResult)
            null
        }

        assertNull(outerResult)
        assertFalse(nestedRan)
        assertFalse(guard.isRunning)

        assertEquals("next", guard.runOrSkip { "next" })
    }

    @Test
    fun idempotentGuardReleasesOnExceptionAndRethrowsCancellation() {
        val guard = IdempotentActionGuard()
        val failure = IllegalStateException("failure")

        try {
            guard.runOrSkip { throw failure }
            fail("Expected IllegalStateException")
        } catch (e: IllegalStateException) {
            assertSame(failure, e)
        }
        assertFalse(guard.isRunning)

        val cancellation = CancellationException("cancelled")
        try {
            guard.runOrSkip { throw cancellation }
            fail("Expected CancellationException")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
        assertFalse(guard.isRunning)

        assertEquals(7, guard.runOrSkip { 7 })
    }

    @Test
    fun idempotentGuardAllowsOnlyOneConcurrentExecution() {
        val guard = IdempotentActionGuard()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executions = AtomicInteger(0)
        val executor = Executors.newFixedThreadPool(4)
        try {
            val first = executor.submit<String?> {
                guard.runOrSkip {
                    executions.incrementAndGet()
                    entered.countDown()
                    assertTrue(release.await(5, TimeUnit.SECONDS))
                    "winner"
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertTrue(guard.isRunning)

            val contenders = (1..3).map {
                executor.submit<String?> {
                    guard.runOrSkip {
                        executions.incrementAndGet()
                        "contender"
                    }
                }
            }
            contenders.forEach { assertNull(it.get(5, TimeUnit.SECONDS)) }

            release.countDown()
            assertEquals("winner", first.get(5, TimeUnit.SECONDS))
            assertEquals(1, executions.get())
            assertFalse(guard.isRunning)

            assertEquals("after", guard.runOrSkip { "after" })
        } finally {
            executor.shutdownNow()
        }
    }

    // -------------------------------------------------------------------------
    // KeyedActionGuard
    // -------------------------------------------------------------------------

    @Test
    fun keyedGuardSkipsSameKeyAndAllowsDistinctKeysConcurrently() {
        val guard = KeyedActionGuard<String>()
        assertFalse(guard.isRunning("a"))
        assertFalse(guard.isRunning("b"))

        val bothEntered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val taskA = executor.submit<String?> {
                guard.runOrSkip("a") {
                    assertTrue(guard.isRunning("a"))
                    assertNull(guard.runOrSkip("a") { "duplicate-a" })
                    bothEntered.countDown()
                    assertTrue(release.await(5, TimeUnit.SECONDS))
                    "a-ok"
                }
            }
            val taskB = executor.submit<String?> {
                guard.runOrSkip("b") {
                    assertTrue(guard.isRunning("b"))
                    bothEntered.countDown()
                    assertTrue(release.await(5, TimeUnit.SECONDS))
                    "b-ok"
                }
            }

            assertTrue(bothEntered.await(5, TimeUnit.SECONDS))
            release.countDown()

            assertEquals("a-ok", taskA.get(5, TimeUnit.SECONDS))
            assertEquals("b-ok", taskB.get(5, TimeUnit.SECONDS))
            assertFalse(guard.isRunning("a"))
            assertFalse(guard.isRunning("b"))
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun keyedGuardReleasesOnlyFailingKeyAndRethrowsCancellation() {
        val guard = KeyedActionGuard<Long>()
        val cancellation = CancellationException("stop key 1")

        try {
            guard.runOrSkip(1L) {
                guard.runOrSkip(2L) {
                    assertTrue(guard.isRunning(1L))
                    assertTrue(guard.isRunning(2L))
                    throw cancellation
                }
            }
            fail("Expected CancellationException")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }

        assertFalse(guard.isRunning(1L))
        assertFalse(guard.isRunning(2L))
        assertEquals("retry", guard.runOrSkip(1L) { "retry" })
    }
}
