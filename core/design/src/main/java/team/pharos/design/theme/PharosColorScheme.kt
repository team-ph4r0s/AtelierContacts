package team.pharos.design.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import team.pharos.design.PharosAppAccent

private val MineralLightBg = Color(0xFFF7F8FA)
private val MineralLightSurface = Color(0xFFFFFFFF)
private val MineralLightSurfaceVar = Color(0xFFEEF1F5)
private val MineralLightOnBg = Color(0xFF0F1419)
private val MineralLightOnSurfaceVar = Color(0xFF4E5B69)
private val MineralLightOutline = Color(0xFF7E8B9B)
private val MineralLightOutlineVar = Color(0xFFE1E6ED)

private val DeepHarborBg = Color(0xFF0D1117)
private val DeepHarborSurface = Color(0xFF161B22)
private val DeepHarborSurfaceVar = Color(0xFF1F2630)
private val DeepHarborOnBg = Color(0xFFF0F4F8)
private val DeepHarborOnSurfaceVar = Color(0xFF98A6B6)
private val DeepHarborOutline = Color(0xFF617082)
private val DeepHarborOutlineVar = Color(0xFF252E3A)

private val AmoledBg = Color(0xFF000000)
private val AmoledSurface = Color(0xFF0E1116)
private val AmoledSurfaceVar = Color(0xFF171D26)
private val AmoledOnBg = Color(0xFFF2F5F9)
private val AmoledOnSurfaceVar = Color(0xFF9AA8B8)
private val AmoledOutline = Color(0xFF5C6A7C)
private val AmoledOutlineVar = Color(0xFF1E2530)

private val LightSuccess = Color(0xFF0B7550)
private val LightWarning = Color(0xFF95530A)
private val LightDanger = Color(0xFFB91C1C)
private val DarkSuccess = Color(0xFF34D399)
private val DarkWarning = Color(0xFFF5A623)
private val DarkDanger = Color(0xFFF87171)

@Immutable
data class PharosExtendedColors(
    val isDark: Boolean,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val hairline: Color,
    val surfaceSubtle: Color,
    val accentSoft: Color,
    val accentInk: Color
)

val LocalPharosColors = staticCompositionLocalOf<PharosExtendedColors> {
    lightExtendedColors(PharosAppAccent.COBALT)
}

fun pharosColorScheme(
    accent: PharosAppAccent,
    mode: PharosThemeMode,
    systemDark: Boolean,
    dynamicColor: Boolean = false,
    context: Context? = null
): Pair<ColorScheme, PharosExtendedColors> {
    val isDark = when (mode) {
        PharosThemeMode.SYSTEM -> systemDark
        PharosThemeMode.LIGHT -> false
        PharosThemeMode.DARK, PharosThemeMode.AMOLED -> true
    }
    val isAmoled = mode == PharosThemeMode.AMOLED

    if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context != null) {
        val base = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        val scheme = if (isAmoled) base.withAmoledSurfaces() else base
        val hairline = when {
            isAmoled -> AmoledOutlineVar
            isDark -> DeepHarborOutlineVar
            else -> MineralLightOutlineVar
        }
        return scheme to PharosExtendedColors(
            isDark = isDark,
            success = if (isDark) DarkSuccess else LightSuccess,
            warning = if (isDark) DarkWarning else LightWarning,
            danger = if (isDark) DarkDanger else LightDanger,
            hairline = hairline,
            surfaceSubtle = scheme.surfaceVariant,
            accentSoft = scheme.primaryContainer,
            accentInk = scheme.onPrimaryContainer
        )
    }

    return when {
        isAmoled -> darkScheme(accent).withAmoledSurfaces() to darkExtendedColors(accent, isAmoled = true)
        isDark -> darkScheme(accent) to darkExtendedColors(accent, isAmoled = false)
        else -> lightScheme(accent) to lightExtendedColors(accent)
    }
}

fun contrastRatio(fg: Color, bg: Color): Double {
    val l1 = relativeLuminance(fg)
    val l2 = relativeLuminance(bg)
    return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}

private fun relativeLuminance(c: Color): Double =
    0.2126 * linearizeChannel(c.red.toDouble()) +
        0.7152 * linearizeChannel(c.green.toDouble()) +
        0.0722 * linearizeChannel(c.blue.toDouble())

private fun linearizeChannel(channel: Double): Double =
    if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

private fun lightScheme(accent: PharosAppAccent): ColorScheme = lightColorScheme(
    primary = accent.primary, onPrimary = accent.onPrimary,
    primaryContainer = accent.lightContainer, onPrimaryContainer = accent.onLightContainer,
    secondary = accent.primary, onSecondary = accent.onPrimary,
    secondaryContainer = accent.lightContainer, onSecondaryContainer = accent.onLightContainer,
    background = MineralLightBg, onBackground = MineralLightOnBg,
    surface = MineralLightSurface, onSurface = MineralLightOnBg,
    surfaceVariant = MineralLightSurfaceVar, onSurfaceVariant = MineralLightOnSurfaceVar,
    surfaceContainerLowest = MineralLightSurface, surfaceContainerLow = Color(0xFFF4F6F9),
    surfaceContainer = MineralLightSurfaceVar, surfaceContainerHigh = Color(0xFFE6EAF0),
    surfaceContainerHighest = Color(0xFFDDE3EB),
    outline = MineralLightOutline, outlineVariant = MineralLightOutlineVar,
    error = LightDanger, onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF7F1D1D)
)

private fun darkScheme(accent: PharosAppAccent): ColorScheme = darkColorScheme(
    primary = accent.darkPrimary, onPrimary = accent.onDarkPrimary,
    primaryContainer = accent.darkContainer, onPrimaryContainer = accent.onDarkContainer,
    secondary = accent.darkPrimary, onSecondary = accent.onDarkPrimary,
    secondaryContainer = accent.darkContainer, onSecondaryContainer = accent.onDarkContainer,
    background = DeepHarborBg, onBackground = DeepHarborOnBg,
    surface = DeepHarborSurface, onSurface = DeepHarborOnBg,
    surfaceVariant = DeepHarborSurfaceVar, onSurfaceVariant = DeepHarborOnSurfaceVar,
    surfaceContainerLowest = Color(0xFF080B0F), surfaceContainerLow = Color(0xFF11161D),
    surfaceContainer = DeepHarborSurface, surfaceContainerHigh = DeepHarborSurfaceVar,
    surfaceContainerHighest = Color(0xFF27303D),
    outline = DeepHarborOutline, outlineVariant = DeepHarborOutlineVar,
    error = DarkDanger, onError = MineralLightOnBg,
    errorContainer = Color(0xFF451A1A), onErrorContainer = Color(0xFFFECACA)
)

private fun ColorScheme.withAmoledSurfaces(): ColorScheme = copy(
    background = AmoledBg, onBackground = AmoledOnBg,
    surface = AmoledSurface, onSurface = AmoledOnBg,
    surfaceVariant = AmoledSurfaceVar, onSurfaceVariant = AmoledOnSurfaceVar,
    surfaceContainerLowest = AmoledBg, surfaceContainerLow = Color(0xFF090C10),
    surfaceContainer = AmoledSurface, surfaceContainerHigh = AmoledSurfaceVar,
    surfaceContainerHighest = Color(0xFF1F2733),
    outline = AmoledOutline, outlineVariant = AmoledOutlineVar
)

private fun lightExtendedColors(accent: PharosAppAccent) = PharosExtendedColors(
    isDark = false,
    success = LightSuccess,
    warning = LightWarning,
    danger = LightDanger,
    hairline = MineralLightOutlineVar,
    surfaceSubtle = MineralLightSurfaceVar,
    accentSoft = accent.lightContainer,
    accentInk = accent.onLightContainer
)

private fun darkExtendedColors(accent: PharosAppAccent, isAmoled: Boolean) = PharosExtendedColors(
    isDark = true,
    success = DarkSuccess,
    warning = DarkWarning,
    danger = DarkDanger,
    hairline = if (isAmoled) AmoledOutlineVar else DeepHarborOutlineVar,
    surfaceSubtle = if (isAmoled) AmoledSurfaceVar else DeepHarborSurfaceVar,
    accentSoft = accent.darkContainer,
    accentInk = accent.onDarkContainer
)
