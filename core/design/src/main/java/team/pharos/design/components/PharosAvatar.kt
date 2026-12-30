package team.pharos.design.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import team.pharos.design.theme.PharosTheme

@Immutable
private data class AvatarTone(
    val container: Color,
    val content: Color
)

private val LightAvatarTones = listOf(
    AvatarTone(Color(0xFFE7ECF4), Color(0xFF2B4162)), // Muted slate blue
    AvatarTone(Color(0xFFE5EFEA), Color(0xFF285143)), // Calm sage
    AvatarTone(Color(0xFFF3ECE2), Color(0xFF63482B)), // Warm sand
    AvatarTone(Color(0xFFE6EFF1), Color(0xFF244F5A)), // Soft teal
    AvatarTone(Color(0xFFECEAF4), Color(0xFF423B69)), // Muted indigo
    AvatarTone(Color(0xFFF2E8EC), Color(0xFF613647)), // Dusty plum
    AvatarTone(Color(0xFFEBEDF0), Color(0xFF3E4652)), // Neutral stone
    AvatarTone(Color(0xFFF2EBE8), Color(0xFF624034))  // Muted clay
)

private val DarkAvatarTones = listOf(
    AvatarTone(Color(0xFF253244), Color(0xFFC5D4EA)),
    AvatarTone(Color(0xFF21352E), Color(0xFFBEDAC9)),
    AvatarTone(Color(0xFF382F23), Color(0xFFE5D2BA)),
    AvatarTone(Color(0xFF1E3338), Color(0xFFBCDCE3)),
    AvatarTone(Color(0xFF2D2A3F), Color(0xFFD2CCE9)),
    AvatarTone(Color(0xFF392730), Color(0xFFE4C8D4)),
    AvatarTone(Color(0xFF2C3138), Color(0xFFD0D5DC)),
    AvatarTone(Color(0xFF382A25), Color(0xFFE3CCC2))
)

@Composable
fun PharosAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    photo: ImageBitmap? = null,
    isStarred: Boolean = false
) {
    val isDark = PharosTheme.colors.isDark
    val tone = remember(name, isDark) {
        val palette = if (isDark) DarkAvatarTones else LightAvatarTones
        palette[stableAvatarBucket(name, palette.size)]
    }
    val initials = remember(name) { extractAvatarInitials(name) }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val fontSize = remember(size, initials.length, fontScale) {
        val scale = if (initials.length > 1) 0.36f else 0.42f
        val baseSp = (size.value * scale).coerceIn(11f, 34f)
        val clampedScaleFactor = fontScale.coerceAtMost(MAX_AVATAR_FONT_SCALE) / fontScale
        (baseSp * clampedScaleFactor).sp
    }

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(tone.container),
            contentAlignment = Alignment.Center
        ) {
            if (photo != null) {
                Image(
                    bitmap = photo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val titleMedium = MaterialTheme.typography.titleMedium
                val initialsTextStyle = remember(titleMedium, fontSize) {
                    titleMedium.copy(
                        fontSize = fontSize,
                        lineHeight = fontSize,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = initials,
                    style = initialsTextStyle,
                    color = tone.content,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (isStarred) {
            val badgeSize = (size * 0.36f).coerceIn(14.dp, 20.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(width = StarBadgeBorderWidth, color = MaterialTheme.colorScheme.surface, shape = CircleShape)
                    .padding(StarBadgePadding),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = PharosTheme.colors.warning,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private const val MAX_AVATAR_FONT_SCALE = 1.15f
private val StarBadgeBorderWidth = 1.dp
private val StarBadgePadding = 1.5.dp
private val AvatarTokenSplitRegex = Regex("[\\s\\-_]+")

private fun stableAvatarBucket(name: String, bucketCount: Int): Int {
    val normalized = name.trim().lowercase(Locale.ROOT)
    if (normalized.isEmpty()) return 0
    var hash = 0x811c9dc5.toInt()
    for (i in normalized.indices) {
        hash = hash xor normalized[i].code
        hash *= 0x01000193
    }
    return (hash and 0x7FFFFFFF) % bucketCount
}

internal fun extractAvatarInitials(rawName: String): String {
    val cleaned = rawName.trim()
    if (cleaned.isEmpty()) return "?"
    val tokens = cleaned
        .split(AvatarTokenSplitRegex)
        .mapNotNull { token -> firstAlphanumericCodePoint(token) }

    return when {
        tokens.isEmpty() -> "?"
        tokens.size == 1 -> uppercaseCodePoint(tokens.first())
        else -> uppercaseCodePoint(tokens.first()) + uppercaseCodePoint(tokens.last())
    }
}

private fun firstAlphanumericCodePoint(token: String): Int? {
    var index = 0
    while (index < token.length) {
        val codePoint = token.codePointAt(index)
        if (Character.isLetterOrDigit(codePoint)) {
            return codePoint
        }
        index += Character.charCount(codePoint)
    }
    return null
}

private fun uppercaseCodePoint(codePoint: Int): String =
    String(Character.toChars(Character.toUpperCase(codePoint)))
