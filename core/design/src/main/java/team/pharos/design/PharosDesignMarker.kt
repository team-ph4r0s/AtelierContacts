package team.pharos.design

import androidx.compose.ui.graphics.Color

enum class PharosAppAccent(
    val displayName: String,
    val primary: Color,
    val secondary: Color
) {
    COBALT("Cobalt", Color(0xFF1D5BD6), Color(0xFF1D5BD6)),
    EMERALD("Emerald", Color(0xFF0E8A5F), Color(0xFF0E8A5F)),
    TEAL("Teal", Color(0xFF0B7A8C), Color(0xFF0B7A8C)),
    AMBER("Amber", Color(0xFFB86B11), Color(0xFFB86B11)),
    INDIGO("Indigo", Color(0xFF3B4FD8), Color(0xFF3B4FD8)),
    SLATE("Slate", Color(0xFF334155), Color(0xFF0284C7))
}

object PharosDesignMarker {
    const val DESIGN_SYSTEM_VERSION = 1
}
