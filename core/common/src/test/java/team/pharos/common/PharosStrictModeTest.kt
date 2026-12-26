package team.pharos.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PharosStrictModeTest {

    @Test
    fun shouldEnableOnlyForDebugBuilds() {
        assertTrue(PharosStrictMode.shouldEnable(isDebug = true))
        assertFalse(PharosStrictMode.shouldEnable(isDebug = false))
    }

    @Test
    fun installIfDebugIsNoOpWhenNotDebug() {
        // Must return early without touching android.os.StrictMode on pure JVM.
        PharosStrictMode.installIfDebug(isDebug = false)
    }
}
