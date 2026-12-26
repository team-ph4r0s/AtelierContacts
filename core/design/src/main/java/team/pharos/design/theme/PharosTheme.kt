package team.pharos.design.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.tokens.PharosShapes
import team.pharos.design.tokens.PharosTypography

object PharosTheme {
    val colors: PharosExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalPharosColors.current
}

@Composable
fun PharosTheme(
    accent: PharosAppAccent = PharosAppAccent.COBALT,
    mode: PharosThemeMode = PharosThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    hapticsEnabled: Boolean = true,
    typography: Typography = PharosTypography,
    shapes: Shapes = PharosShapes,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    val haptics = remember(appContext, hapticsEnabled) {
        PharosHaptics(appContext, hapticsEnabled)
    }
    val (colorScheme, extendedColors) = remember(accent, mode, systemDark, dynamicColor, context) {
        pharosColorScheme(
            accent = accent,
            mode = mode,
            systemDark = systemDark,
            dynamicColor = dynamicColor,
            context = context
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !extendedColors.isDark
            insetsController.isAppearanceLightNavigationBars = !extendedColors.isDark
        }
    }

    CompositionLocalProvider(
        LocalPharosColors provides extendedColors,
        LocalPharosHaptics provides haptics
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content
        )
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
