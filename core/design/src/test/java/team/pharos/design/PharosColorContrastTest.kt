package team.pharos.design

import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.theme.contrastRatio
import team.pharos.design.theme.pharosColorScheme

class PharosColorContrastTest {

    @Test
    fun designSystemVersionIsAtLeastTwo() {
        assertTrue(
            "Expected DESIGN_SYSTEM_VERSION >= 2, got ${PharosDesignMarker.DESIGN_SYSTEM_VERSION}",
            PharosDesignMarker.DESIGN_SYSTEM_VERSION >= 2
        )
    }

    @Test
    fun allAccentsAndModesMeetWcagContrastThresholds() {
        val modes = listOf(
            PharosThemeMode.LIGHT,
            PharosThemeMode.DARK,
            PharosThemeMode.AMOLED
        )

        for (accent in PharosAppAccent.entries) {
            for (mode in modes) {
                val (scheme, extended) = pharosColorScheme(
                    accent = accent,
                    mode = mode,
                    systemDark = mode != PharosThemeMode.LIGHT
                )
                val label = "${accent.name}/${mode.name}"

                assertContrast(
                    pairName = "$label onBackground/background",
                    ratio = contrastRatio(scheme.onBackground, scheme.background),
                    minRatio = 7.0
                )
                assertContrast(
                    pairName = "$label onSurface/surface",
                    ratio = contrastRatio(scheme.onSurface, scheme.surface),
                    minRatio = 7.0
                )
                assertContrast(
                    pairName = "$label onSurfaceVariant/surface",
                    ratio = contrastRatio(scheme.onSurfaceVariant, scheme.surface),
                    minRatio = 4.5
                )
                assertContrast(
                    pairName = "$label onSurfaceVariant/surfaceVariant",
                    ratio = contrastRatio(scheme.onSurfaceVariant, scheme.surfaceVariant),
                    minRatio = 4.5
                )
                assertContrast(
                    pairName = "$label onPrimary/primary",
                    ratio = contrastRatio(scheme.onPrimary, scheme.primary),
                    minRatio = 4.5
                )
                assertContrast(
                    pairName = "$label accentInk/surface",
                    ratio = contrastRatio(extended.accentInk, scheme.surface),
                    minRatio = 4.5
                )
            }
        }
    }

    private fun assertContrast(pairName: String, ratio: Double, minRatio: Double) {
        assertTrue(
            "$pairName contrast ratio %.2f is below minimum %.1f".format(ratio, minRatio),
            ratio >= minRatio
        )
    }
}
