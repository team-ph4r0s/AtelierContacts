package team.pharos.design

import androidx.compose.ui.graphics.Color

enum class PharosAppAccent(
    val displayName: String,
    val primary: Color,
    val secondary: Color,
    val darkPrimary: Color,
    val onPrimary: Color,
    val onDarkPrimary: Color,
    val lightContainer: Color,
    val onLightContainer: Color,
    val darkContainer: Color,
    val onDarkContainer: Color
) {
    COBALT(
        displayName = "Cobalt",
        primary = Color(0xFF1D5BD6),
        secondary = Color(0xFF1D5BD6),
        darkPrimary = Color(0xFF5A93FF),
        onPrimary = Color(0xFFFFFFFF),
        onDarkPrimary = Color(0xFF0F1419),
        lightContainer = Color(0xFFE8F0FE),
        onLightContainer = Color(0xFF1442A3),
        darkContainer = Color(0xFF142952),
        onDarkContainer = Color(0xFFD6E4FF)
    ),
    EMERALD(
        displayName = "Emerald",
        primary = Color(0xFF0B7550),
        secondary = Color(0xFF0B7550),
        darkPrimary = Color(0xFF34D399),
        onPrimary = Color(0xFFFFFFFF),
        onDarkPrimary = Color(0xFF0F1419),
        lightContainer = Color(0xFFE3F5EE),
        onLightContainer = Color(0xFF085A3D),
        darkContainer = Color(0xFF0D3326),
        onDarkContainer = Color(0xFFC8F5E3)
    ),
    TEAL(
        displayName = "Teal",
        primary = Color(0xFF0B7A8C),
        secondary = Color(0xFF0B7A8C),
        darkPrimary = Color(0xFF38BDF8),
        onPrimary = Color(0xFFFFFFFF),
        onDarkPrimary = Color(0xFF0F1419),
        lightContainer = Color(0xFFE0F4F7),
        onLightContainer = Color(0xFF075461),
        darkContainer = Color(0xFF0C2F3D),
        onDarkContainer = Color(0xFFCBEFFE)
    ),
    AMBER(
        displayName = "Amber",
        primary = Color(0xFF9C580C),
        secondary = Color(0xFF9C580C),
        darkPrimary = Color(0xFFF5A623),
        onPrimary = Color(0xFFFFFFFF),
        onDarkPrimary = Color(0xFF0F1419),
        lightContainer = Color(0xFFFDF0DC),
        onLightContainer = Color(0xFF7A4306),
        darkContainer = Color(0xFF3A2608),
        onDarkContainer = Color(0xFFFDE7C2)
    ),
    INDIGO(
        displayName = "Indigo",
        primary = Color(0xFF3B4FD8),
        secondary = Color(0xFF3B4FD8),
        darkPrimary = Color(0xFF818CF8),
        onPrimary = Color(0xFFFFFFFF),
        onDarkPrimary = Color(0xFF0F1419),
        lightContainer = Color(0xFFECEFFE),
        onLightContainer = Color(0xFF2736A1),
        darkContainer = Color(0xFF1F2554),
        onDarkContainer = Color(0xFFDDE2FF)
    ),
    SLATE(
        displayName = "Slate",
        primary = Color(0xFF334155),
        secondary = Color(0xFF0284C7),
        darkPrimary = Color(0xFF38BDF8),
        onPrimary = Color(0xFFFFFFFF),
        onDarkPrimary = Color(0xFF0F1419),
        lightContainer = Color(0xFFE8EDF3),
        onLightContainer = Color(0xFF1E293B),
        darkContainer = Color(0xFF162836),
        onDarkContainer = Color(0xFFCBEFFE)
    ),
    BEACON(
        displayName = "Beacon",
        primary = Color(0xFF0F4C81),
        secondary = Color(0xFF0F4C81),
        darkPrimary = Color(0xFF60A5FA),
        onPrimary = Color(0xFFFFFFFF),
        onDarkPrimary = Color(0xFF0F1419),
        lightContainer = Color(0xFFE3EEF9),
        onLightContainer = Color(0xFF0A355C),
        darkContainer = Color(0xFF102842),
        onDarkContainer = Color(0xFFD6E9FF)
    )
}

object PharosDesignMarker {
    const val DESIGN_SYSTEM_VERSION = 2
}
