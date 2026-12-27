package team.pharos.design

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun allSevenAccentsAreCovered() {
        assertEquals(
            setOf("COBALT", "EMERALD", "TEAL", "AMBER", "INDIGO", "SLATE", "BEACON"),
            PharosAppAccent.entries.map { it.name }.toSet()
        )
    }

    @Test
    fun allAccentsAndModesMeetWcagContrastThresholds() {
        val modes = listOf(
            PharosThemeMode.LIGHT,
            PharosThemeMode.DARK,
            PharosThemeMode.AMOLED
        )
        val failures = mutableListOf<String>()

        for (accent in PharosAppAccent.entries) {
            for (mode in modes) {
                val (scheme, extended) = pharosColorScheme(
                    accent = accent,
                    mode = mode,
                    systemDark = mode != PharosThemeMode.LIGHT
                )
                val label = "${accent.name}/${mode.name}"

                val textPairs = listOf(
                    Triple("onPrimary/primary", scheme.onPrimary to scheme.primary, AA_TEXT_MIN),
                    Triple("onPrimaryContainer/primaryContainer", scheme.onPrimaryContainer to scheme.primaryContainer, AA_TEXT_MIN),
                    Triple("onSecondaryContainer/secondaryContainer", scheme.onSecondaryContainer to scheme.secondaryContainer, AA_TEXT_MIN),
                    Triple("onTertiaryContainer/tertiaryContainer", scheme.onTertiaryContainer to scheme.tertiaryContainer, AA_TEXT_MIN),
                    Triple("onSurface/surface", scheme.onSurface to scheme.surface, AAA_PRIMARY_TEXT_MIN),
                    Triple("onSurfaceVariant/surface", scheme.onSurfaceVariant to scheme.surface, AA_TEXT_MIN),
                    Triple("onSurfaceVariant/surfaceVariant", scheme.onSurfaceVariant to scheme.surfaceVariant, AA_TEXT_MIN),
                    Triple("onSurface/surfaceContainerLowest", scheme.onSurface to scheme.surfaceContainerLowest, AA_TEXT_MIN),
                    Triple("onSurface/surfaceContainer", scheme.onSurface to scheme.surfaceContainer, AA_TEXT_MIN),
                    Triple("onSurface/surfaceContainerHigh", scheme.onSurface to scheme.surfaceContainerHigh, AA_TEXT_MIN),
                    Triple("onSurfaceVariant/surfaceContainer", scheme.onSurfaceVariant to scheme.surfaceContainer, AA_TEXT_MIN),
                    Triple("onBackground/background", scheme.onBackground to scheme.background, AAA_PRIMARY_TEXT_MIN),
                    Triple("onError/error", scheme.onError to scheme.error, AA_TEXT_MIN),
                    Triple("onErrorContainer/errorContainer", scheme.onErrorContainer to scheme.errorContainer, AA_TEXT_MIN),
                    Triple("accentInk/surface", extended.accentInk to scheme.surface, AA_TEXT_MIN),
                    Triple("success/surface", extended.success to scheme.surface, AA_TEXT_MIN),
                    Triple("warning/surface", extended.warning to scheme.surface, AA_TEXT_MIN),
                    Triple("danger/surface", extended.danger to scheme.surface, AA_TEXT_MIN)
                )

                val nonTextPairs = listOf(
                    Triple("primary/surface", scheme.primary to scheme.surface, AA_NON_TEXT_MIN),
                    Triple("outline/surface", scheme.outline to scheme.surface, AA_NON_TEXT_MIN),
                    Triple("outline/background", scheme.outline to scheme.background, AA_NON_TEXT_MIN),
                    Triple("outline/surfaceContainer", scheme.outline to scheme.surfaceContainer, AA_NON_TEXT_MIN)
                )

                for ((pairName, colors, minRatio) in textPairs + nonTextPairs) {
                    val ratio = contrastRatio(colors.first, colors.second)
                    if (ratio < minRatio) {
                        failures += String.format(
                            Locale.US,
                            "%s %s contrast ratio %.2f is below minimum %.1f",
                            label,
                            pairName,
                            ratio,
                            minRatio
                        )
                    }
                }
            }
        }

        assertTrue(
            "WCAG 2.1 AA contrast failures (${failures.size}):\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }

    @Test
    fun systemModeFollowsSystemDarkAndConcreteModesOverrideSystem() {
        for (accent in PharosAppAccent.entries) {
            val (lightScheme, lightExt) = pharosColorScheme(accent, PharosThemeMode.LIGHT, systemDark = true)
            val (systemLightScheme, systemLightExt) = pharosColorScheme(accent, PharosThemeMode.SYSTEM, systemDark = false)
            assertFalse("${accent.name} LIGHT must stay light", lightExt.isDark)
            assertFalse("${accent.name} SYSTEM(systemDark=false) must be light", systemLightExt.isDark)
            assertEquals(lightExt, systemLightExt)
            assertSchemeColorsEqual(lightScheme, systemLightScheme, "${accent.name} SYSTEM->LIGHT")

            val (darkScheme, darkExt) = pharosColorScheme(accent, PharosThemeMode.DARK, systemDark = false)
            val (systemDarkScheme, systemDarkExt) = pharosColorScheme(accent, PharosThemeMode.SYSTEM, systemDark = true)
            assertTrue("${accent.name} DARK must stay dark", darkExt.isDark)
            assertTrue("${accent.name} SYSTEM(systemDark=true) must be dark", systemDarkExt.isDark)
            assertEquals(darkExt, systemDarkExt)
            assertSchemeColorsEqual(darkScheme, systemDarkScheme, "${accent.name} SYSTEM->DARK")

            val (amoledLightSysScheme, amoledLightSysExt) = pharosColorScheme(accent, PharosThemeMode.AMOLED, systemDark = false)
            val (amoledDarkSysScheme, amoledDarkSysExt) = pharosColorScheme(accent, PharosThemeMode.AMOLED, systemDark = true)
            assertTrue("${accent.name} AMOLED must stay dark", amoledLightSysExt.isDark)
            assertEquals(Color.Black, amoledLightSysScheme.background)
            assertEquals(amoledLightSysExt, amoledDarkSysExt)
            assertSchemeColorsEqual(amoledLightSysScheme, amoledDarkSysScheme, "${accent.name} AMOLED invariant")
        }
    }

    private fun assertSchemeColorsEqual(expected: ColorScheme, actual: ColorScheme, label: String) {
        assertEquals("$label primary", expected.primary, actual.primary)
        assertEquals("$label onPrimary", expected.onPrimary, actual.onPrimary)
        assertEquals("$label primaryContainer", expected.primaryContainer, actual.primaryContainer)
        assertEquals("$label onPrimaryContainer", expected.onPrimaryContainer, actual.onPrimaryContainer)
        assertEquals("$label secondary", expected.secondary, actual.secondary)
        assertEquals("$label onSecondary", expected.onSecondary, actual.onSecondary)
        assertEquals("$label secondaryContainer", expected.secondaryContainer, actual.secondaryContainer)
        assertEquals("$label onSecondaryContainer", expected.onSecondaryContainer, actual.onSecondaryContainer)
        assertEquals("$label tertiary", expected.tertiary, actual.tertiary)
        assertEquals("$label onTertiary", expected.onTertiary, actual.onTertiary)
        assertEquals("$label tertiaryContainer", expected.tertiaryContainer, actual.tertiaryContainer)
        assertEquals("$label onTertiaryContainer", expected.onTertiaryContainer, actual.onTertiaryContainer)
        assertEquals("$label background", expected.background, actual.background)
        assertEquals("$label onBackground", expected.onBackground, actual.onBackground)
        assertEquals("$label surface", expected.surface, actual.surface)
        assertEquals("$label onSurface", expected.onSurface, actual.onSurface)
        assertEquals("$label surfaceVariant", expected.surfaceVariant, actual.surfaceVariant)
        assertEquals("$label onSurfaceVariant", expected.onSurfaceVariant, actual.onSurfaceVariant)
        assertEquals("$label surfaceContainerLowest", expected.surfaceContainerLowest, actual.surfaceContainerLowest)
        assertEquals("$label surfaceContainerLow", expected.surfaceContainerLow, actual.surfaceContainerLow)
        assertEquals("$label surfaceContainer", expected.surfaceContainer, actual.surfaceContainer)
        assertEquals("$label surfaceContainerHigh", expected.surfaceContainerHigh, actual.surfaceContainerHigh)
        assertEquals("$label surfaceContainerHighest", expected.surfaceContainerHighest, actual.surfaceContainerHighest)
        assertEquals("$label outline", expected.outline, actual.outline)
        assertEquals("$label outlineVariant", expected.outlineVariant, actual.outlineVariant)
        assertEquals("$label error", expected.error, actual.error)
        assertEquals("$label onError", expected.onError, actual.onError)
        assertEquals("$label errorContainer", expected.errorContainer, actual.errorContainer)
        assertEquals("$label onErrorContainer", expected.onErrorContainer, actual.onErrorContainer)
    }

    private companion object {
        const val AAA_PRIMARY_TEXT_MIN = 7.0
        const val AA_TEXT_MIN = 4.5
        const val AA_NON_TEXT_MIN = 3.0
    }
}
