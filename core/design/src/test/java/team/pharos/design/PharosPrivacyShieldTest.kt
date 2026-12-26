package team.pharos.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.design.security.WindowFlagRefCounter

class PharosPrivacyShieldTest {

    @Test
    fun nestedAcquireAndReleaseOnlyToggleAtBoundaries() {
        val counter = WindowFlagRefCounter<String>()

        assertTrue(counter.acquire("main"))
        assertEquals(1, counter.count("main"))

        assertFalse(counter.acquire("main"))
        assertEquals(2, counter.count("main"))

        assertFalse(counter.acquire("main"))
        assertEquals(3, counter.count("main"))

        assertFalse(counter.release("main"))
        assertEquals(2, counter.count("main"))

        assertFalse(counter.release("main"))
        assertEquals(1, counter.count("main"))

        assertTrue(counter.release("main"))
        assertEquals(0, counter.count("main"))
    }

    @Test
    fun doubleReleaseClampsAtZeroAndAllowsCleanReacquire() {
        val counter = WindowFlagRefCounter<String>()

        assertFalse(counter.release("unseen"))
        assertEquals(0, counter.count("unseen"))

        assertTrue(counter.acquire("dialog"))
        assertTrue(counter.release("dialog"))
        assertFalse(counter.release("dialog"))
        assertFalse(counter.release("dialog"))
        assertEquals(0, counter.count("dialog"))

        assertTrue(counter.acquire("dialog"))
        assertEquals(1, counter.count("dialog"))
        assertTrue(counter.release("dialog"))
        assertEquals(0, counter.count("dialog"))
    }

    @Test
    fun independentWindowsDoNotInterfere() {
        val counter = WindowFlagRefCounter<String>()

        assertTrue(counter.acquire("activity"))
        assertTrue(counter.acquire("dialog"))
        assertFalse(counter.acquire("dialog"))

        assertEquals(1, counter.count("activity"))
        assertEquals(2, counter.count("dialog"))

        assertTrue(counter.release("activity"))
        assertEquals(0, counter.count("activity"))
        assertEquals(2, counter.count("dialog"))

        assertFalse(counter.release("dialog"))
        assertTrue(counter.release("dialog"))
        assertEquals(0, counter.count("dialog"))
    }
}
