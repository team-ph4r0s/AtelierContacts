package team.pharos.design

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.design.tokens.PharosMotion

class PharosMotionAndChromeTest {

    @Test
    fun motionTimingConstants_stayWithinSnappyThresholds() {
        assertTrue(
            "TAB_FADE_IN_MS must be in 1..$MAX_TAB_FADE_IN_MS, got ${PharosMotion.TAB_FADE_IN_MS}",
            PharosMotion.TAB_FADE_IN_MS in 1..MAX_TAB_FADE_IN_MS
        )
        assertTrue(
            "TAB_FADE_OUT_MS must be in 1..$MAX_TAB_FADE_OUT_MS, got ${PharosMotion.TAB_FADE_OUT_MS}",
            PharosMotion.TAB_FADE_OUT_MS in 1..MAX_TAB_FADE_OUT_MS
        )
        assertTrue(
            "TAB_FADE_OUT_MS (${PharosMotion.TAB_FADE_OUT_MS}) should not exceed TAB_FADE_IN_MS (${PharosMotion.TAB_FADE_IN_MS})",
            PharosMotion.TAB_FADE_OUT_MS <= PharosMotion.TAB_FADE_IN_MS
        )
        assertTrue(
            "OVERLAY_ENTER_MS must be in 1..$MAX_OVERLAY_ENTER_MS, got ${PharosMotion.OVERLAY_ENTER_MS}",
            PharosMotion.OVERLAY_ENTER_MS in 1..MAX_OVERLAY_ENTER_MS
        )
        assertTrue(
            "OVERLAY_EXIT_MS must be in 1..$MAX_OVERLAY_EXIT_MS, got ${PharosMotion.OVERLAY_EXIT_MS}",
            PharosMotion.OVERLAY_EXIT_MS in 1..MAX_OVERLAY_EXIT_MS
        )
        assertTrue(
            "OVERLAY_EXIT_MS (${PharosMotion.OVERLAY_EXIT_MS}) should not exceed OVERLAY_ENTER_MS (${PharosMotion.OVERLAY_ENTER_MS})",
            PharosMotion.OVERLAY_EXIT_MS <= PharosMotion.OVERLAY_ENTER_MS
        )
        assertTrue(
            "TAB_SLIDE_DIVISOR must be positive, got ${PharosMotion.TAB_SLIDE_DIVISOR}",
            PharosMotion.TAB_SLIDE_DIVISOR > 0
        )
    }

    @Test
    fun motionPhysicsConstants_stayWithinComfortableBounds() {
        assertTrue(
            "PILL_SPRING_DAMPING must be in (0.6f, 1.0f], got ${PharosMotion.PILL_SPRING_DAMPING}",
            PharosMotion.PILL_SPRING_DAMPING > MIN_SPRING_DAMPING &&
                PharosMotion.PILL_SPRING_DAMPING <= MAX_SPRING_DAMPING
        )
        assertTrue(
            "PILL_SPRING_STIFFNESS must be positive and finite, got ${PharosMotion.PILL_SPRING_STIFFNESS}",
            PharosMotion.PILL_SPRING_STIFFNESS > 0f && PharosMotion.PILL_SPRING_STIFFNESS.isFinite()
        )
        assertTrue(
            "PRESS_SCALE_TARGET must be in (0.9f, 1.0f), got ${PharosMotion.PRESS_SCALE_TARGET}",
            PharosMotion.PRESS_SCALE_TARGET > MIN_PRESS_SCALE &&
                PharosMotion.PRESS_SCALE_TARGET < MAX_PRESS_SCALE
        )
    }

    @Test
    fun pillSpringSpecs_matchTokenConstants() {
        assertEquals(PharosMotion.PILL_SPRING_DAMPING, PharosMotion.pillSpring.dampingRatio, 0f)
        assertEquals(PharosMotion.PILL_SPRING_STIFFNESS, PharosMotion.pillSpring.stiffness, 0f)
        assertEquals(PharosMotion.PILL_SPRING_DAMPING, PharosMotion.pillDpSpring.dampingRatio, 0f)
        assertEquals(PharosMotion.PILL_SPRING_STIFFNESS, PharosMotion.pillDpSpring.stiffness, 0f)
    }

    @Test
    fun pharosNavItem_isAnnotatedImmutable() {
        val navItemSource = resolveDesignMainFile("chrome/PharosNavItem.kt")
            .readText(Charsets.UTF_8)

        assertTrue(
            "PharosNavItem.kt must annotate PharosNavItem with @Immutable",
            Regex("""@Immutable\s+data\s+class\s+PharosNavItem\b""").containsMatchIn(navItemSource)
        )
    }

    @Test
    fun pharosAdaptiveNavigation_usesGraphicsLayerWithoutPillWidthDpAnimation() {
        val adaptiveNavSource = resolveDesignMainFile("chrome/PharosAdaptiveNavigation.kt")
            .readText(Charsets.UTF_8)

        assertTrue(
            "PharosAdaptiveNavigation.kt must use graphicsLayer for GPU-composited pill/icon transitions",
            Regex("""\.graphicsLayer\s*\{""").containsMatchIn(adaptiveNavSource)
        )
        assertTrue(
            "PharosAdaptiveNavigation.kt must drive pill/icon transitions with animateFloatAsState",
            adaptiveNavSource.contains("animateFloatAsState")
        )
        assertFalse(
            "PharosAdaptiveNavigation.kt must avoid layout-thrashing animateDpAsState inside the pill indicator",
            adaptiveNavSource.contains("animateDpAsState")
        )
    }

    @Test
    fun pharosMotionSource_usesRememberSaveableStateHolderForScrollPreservation() {
        val motionSource = resolveDesignMainFile("tokens/PharosMotion.kt")
            .readText(Charsets.UTF_8)

        assertTrue(
            "PharosMotion.kt must use rememberSaveableStateHolder to preserve tab scroll state",
            motionSource.contains("rememberSaveableStateHolder")
        )
        assertTrue(
            "PharosMotion.kt must wrap tab content in SaveableStateProvider",
            motionSource.contains("SaveableStateProvider")
        )
    }

    @Test
    fun pharosOverlayHostSource_declaresOverlayHostAndStateOverlayHost() {
        val overlayFile = resolveDesignMainFile("chrome/PharosOverlayHost.kt")
        assertTrue("PharosOverlayHost.kt must be non-empty", overlayFile.length() > 0L)

        val overlaySource = overlayFile.readText(Charsets.UTF_8)
        assertTrue(
            "PharosOverlayHost.kt must declare fun PharosOverlayHost",
            Regex("""fun\s+PharosOverlayHost\s*\(""").containsMatchIn(overlaySource)
        )
        assertTrue(
            "PharosOverlayHost.kt must declare fun PharosStateOverlayHost",
            Regex("""fun\s+<[^>]+>\s+PharosStateOverlayHost\s*\(""").containsMatchIn(overlaySource)
        )
        assertTrue(
            "PharosOverlayHost.kt must use graphicsLayer for composited overlay transitions",
            overlaySource.contains("graphicsLayer")
        )
        assertTrue(
            "PharosOverlayHost.kt must use PharosMotion.OVERLAY_ENTER_MS",
            overlaySource.contains("PharosMotion.OVERLAY_ENTER_MS")
        )
        assertTrue(
            "PharosOverlayHost.kt must use PharosMotion.OVERLAY_EXIT_MS",
            overlaySource.contains("PharosMotion.OVERLAY_EXIT_MS")
        )
    }

    private fun resolveDesignMainFile(relativePath: String): File {
        val candidates = listOf(
            "src/main/java/team/pharos/design/$relativePath",
            "core/design/src/main/java/team/pharos/design/$relativePath"
        )
        return candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private companion object {
        const val MAX_TAB_FADE_IN_MS = 160
        const val MAX_TAB_FADE_OUT_MS = 120
        const val MAX_OVERLAY_ENTER_MS = 240
        const val MAX_OVERLAY_EXIT_MS = 180
        const val MIN_SPRING_DAMPING = 0.6f
        const val MAX_SPRING_DAMPING = 1.0f
        const val MIN_PRESS_SCALE = 0.9f
        const val MAX_PRESS_SCALE = 1.0f
    }
}
