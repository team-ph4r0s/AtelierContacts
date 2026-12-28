package team.pharos.messages.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.interop.ArcaInstallStatus
import team.pharos.messages.R
import team.pharos.messages.core.MmsAttachmentItem
import team.pharos.messages.sandbox.GuestInspectionReport
import team.pharos.messages.sandbox.GuestSafetyLevel

private val DialogMaxWidth = 420.dp
private val DialogCornerRadius = 24.dp
private val DialogPlateSize = 40.dp
private val DialogPlateIconSize = 22.dp
private val HairlineStroke = 0.75.dp
private val PreviewMinHeight = 72.dp
private val PreviewMaxHeight = 240.dp
private const val SHORT_HASH_LENGTH = 16
private const val MAX_PREVIEW_IMAGE_BYTES = 16 * 1024 * 1024
private const val MAX_SANITIZED_FILENAME_LENGTH = 120
private const val TABULAR_NUMBERS = "tnum"

@Composable
private fun rememberDialogIsRussian(): Boolean {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }
}

private fun dialogText(isRu: Boolean, ru: String, en: String): String =
    if (isRu) ru else en

/**
 * Strips bidi overrides/isolates, zero-width characters, control chars, and path separators
 * so untrusted attachment filenames cannot spoof displayed extensions or layout.
 */
internal fun sanitizeAttachmentFileName(raw: String, fallback: String): String {
    if (raw.isBlank()) return fallback
    val cleaned = buildString(raw.length) {
        var i = 0
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            val isBidi = cp in 0x202A..0x202E ||
                cp in 0x2066..0x2069 ||
                cp == 0x200E ||
                cp == 0x200F ||
                cp == 0x061C
            val isZeroWidth = cp in 0x200B..0x200D ||
                cp == 0x2060 ||
                cp == 0xFEFF
            val isControl = cp < 0x20 || cp in 0x7F..0x9F
            if (!isBidi && !isZeroWidth && !isControl) {
                appendCodePoint(cp)
            }
            i += Character.charCount(cp)
        }
    }
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .trim()
        .take(MAX_SANITIZED_FILENAME_LENGTH)
        .trimEnd()
    return cleaned.ifEmpty { fallback }
}

internal fun formatAttachmentBytes(context: Context, sizeBytes: Long): String {
    if (sizeBytes <= 0L) return ""
    return runCatching { Formatter.formatShortFileSize(context, sizeBytes) }.getOrDefault("")
}

@Composable
fun ArcaRequiredDialog(
    untrustedSignature: Boolean,
    onInstallArca: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: (() -> Unit)? = null
) {
    val isRu = rememberDialogIsRussian()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PharosPrivacyShield(enabled = true)

        val warning = PharosTheme.colors.warning
        val plateBg = if (untrustedSignature) {
            warning.copy(alpha = 0.14f)
        } else {
            PharosTheme.colors.accentSoft
        }
        val plateTint = if (untrustedSignature) {
            warning
        } else {
            PharosTheme.colors.accentInk
        }

        Surface(
            shape = RoundedCornerShape(DialogCornerRadius),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            border = BorderStroke(HairlineStroke, PharosTheme.colors.hairline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md)
                .widthIn(max = DialogMaxWidth)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(PharosSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    Box(
                        modifier = Modifier
                            .size(DialogPlateSize)
                            .clip(CircleShape)
                            .background(plateBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (untrustedSignature) {
                                Icons.Rounded.GppBad
                            } else {
                                Icons.Rounded.Shield
                            },
                            contentDescription = null,
                            tint = plateTint,
                            modifier = Modifier.size(DialogPlateIconSize)
                        )
                    }
                    Text(
                        text = stringResource(
                            if (untrustedSignature) {
                                R.string.arca_untrusted_title
                            } else {
                                R.string.arca_required_title
                            }
                        ),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (untrustedSignature) {
                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        color = warning.copy(alpha = 0.10f),
                        border = BorderStroke(HairlineStroke, warning.copy(alpha = 0.35f)),
                        tonalElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = dialogText(
                                isRu = isRu,
                                ru = "Arca установлена не из PharosSuite. Переустановите её, чтобы безопасно открывать вложения.",
                                en = "Arca wasn't installed from PharosSuite. Reinstall it to open attachments safely."
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(PharosSpacing.sm)
                        )
                    }
                } else {
                    Text(
                        text = dialogText(
                            isRu = isRu,
                            ru = "Вложения открываются в Arca — отдельном просмотрщике без доступа к сети и вашим данным. Установите Arca через PharosSuite, чтобы открыть файл.",
                            en = "Attachments open in Arca, a separate viewer with no network or data access. Install Arca via PharosSuite to open this file."
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = stringResource(R.string.arca_threat_boundary_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Button(
                        onClick = onInstallArca,
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = if (untrustedSignature) {
                                dialogText(isRu, "Переустановить Arca", "Reinstall Arca")
                            } else {
                                stringResource(R.string.arca_install_via_suite)
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (onOpenSettings != null) {
                            Arrangement.SpaceBetween
                        } else {
                            Arrangement.End
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onOpenSettings != null) {
                            TextButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            ) {
                                Text(
                                    text = stringResource(R.string.arca_open_settings),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Text(
                                text = stringResource(R.string.action_close),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DisableArcaWarningDialog(
    onConfirmAllowGuest: () -> Unit,
    onKeepArcaOnly: () -> Unit
) {
    val isRu = rememberDialogIsRussian()

    Dialog(
        onDismissRequest = onKeepArcaOnly,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PharosPrivacyShield(enabled = true)

        val warning = PharosTheme.colors.warning
        Surface(
            shape = RoundedCornerShape(DialogCornerRadius),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            border = BorderStroke(HairlineStroke, PharosTheme.colors.hairline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md)
                .widthIn(max = DialogMaxWidth)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(PharosSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    Box(
                        modifier = Modifier
                            .size(DialogPlateSize)
                            .clip(CircleShape)
                            .background(warning.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = warning,
                            modifier = Modifier.size(DialogPlateIconSize)
                        )
                    }
                    Text(
                        text = stringResource(R.string.arca_disable_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = dialogText(
                        isRu = isRu,
                        ru = "Без Arca вложения проходят упрощённую проверку прямо в приложении. Документы, PDF, архивы и подозрительные файлы по-прежнему не будут открываться.",
                        en = "Without Arca, attachments get a basic check inside Messages. Documents, PDFs, archives, and suspicious files remain blocked."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onConfirmAllowGuest,
                        colors = ButtonDefaults.textButtonColors(contentColor = warning),
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.arca_disable_confirm),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Button(
                        onClick = onKeepArcaOnly,
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.arca_disable_keep_on),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GuestAttachmentViewerDialog(
    report: GuestInspectionReport,
    attachment: MmsAttachmentItem?,
    arcaStatus: ArcaInstallStatus,
    onOpenInArca: (() -> Unit)?,
    onInstallArca: () -> Unit,
    onDismiss: () -> Unit,
    onNotify: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val isRu = rememberDialogIsRussian()
    val unnamedFallback = stringResource(R.string.attachment_unnamed_file)
    val hashCopiedMessage = stringResource(R.string.guest_hash_copied)
    val safeFileName = remember(attachment?.fileName, unnamedFallback) {
        attachment?.fileName?.let { sanitizeAttachmentFileName(it, unnamedFallback) }
    }
    val formattedSize = remember(report.sizeBytes, context) {
        if (report.sizeBytes > 0L) {
            formatAttachmentBytes(context, report.sizeBytes)
        } else {
            ""
        }
    }
    val shortHash = remember(report.sha256Hex) {
        val hex = report.sha256Hex.trim()
        when {
            hex.isEmpty() -> ""
            hex.length <= SHORT_HASH_LENGTH -> hex
            else -> "${hex.take(SHORT_HASH_LENGTH)}…"
        }
    }
    val decodedBitmap = remember(report.level, report.reencodedPngBytes) {
        val bytes = report.reencodedPngBytes
        if (report.level == GuestSafetyLevel.SAFE_RASTER_REENCODED &&
            bytes != null &&
            bytes.isNotEmpty() &&
            bytes.size <= MAX_PREVIEW_IMAGE_BYTES
        ) {
            runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        } else {
            null
        }
    }

    val isOfficialArcaInstalled = arcaStatus is ArcaInstallStatus.InstalledOfficial

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        PharosPrivacyShield(enabled = true)

        Surface(
            shape = RoundedCornerShape(DialogCornerRadius),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            border = BorderStroke(HairlineStroke, PharosTheme.colors.hairline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.lg)
                .widthIn(max = DialogMaxWidth)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(PharosSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.guest_viewer_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IsolationProcessBanner(
                    ranInIsolatedProcess = report.ranInIsolatedProcess,
                    isRu = isRu
                )

                GuestVerdictChip(level = report.level)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PharosCornerRadius.control))
                        .background(PharosTheme.colors.surfaceSubtle)
                        .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs)
                ) {
                    if (!safeFileName.isNullOrBlank()) {
                        GuestMetadataRow(
                            label = stringResource(R.string.guest_meta_file),
                            value = safeFileName
                        )
                        HorizontalDivider(thickness = HairlineStroke, color = PharosTheme.colors.hairline)
                    }
                    GuestMetadataRow(
                        label = stringResource(R.string.guest_meta_detected_format),
                        value = report.detectedFormat.ifBlank { "-" },
                        mono = true
                    )
                    HorizontalDivider(thickness = HairlineStroke, color = PharosTheme.colors.hairline)
                    GuestMetadataRow(
                        label = stringResource(R.string.guest_meta_declared_mime),
                        value = report.declaredMime.ifBlank { "-" },
                        mono = true
                    )
                    if (formattedSize.isNotEmpty()) {
                        HorizontalDivider(thickness = HairlineStroke, color = PharosTheme.colors.hairline)
                        GuestMetadataRow(
                            label = stringResource(R.string.guest_meta_size),
                            value = formattedSize,
                            tabular = true
                        )
                    }
                    if (shortHash.isNotEmpty()) {
                        HorizontalDivider(thickness = HairlineStroke, color = PharosTheme.colors.hairline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                        ) {
                            Text(
                                text = stringResource(R.string.guest_meta_sha256),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(0.42f)
                            )
                            Row(
                                modifier = Modifier
                                    .weight(0.58f)
                                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                                    .clickable(role = Role.Button) {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("SHA-256", report.sha256Hex))
                                        onNotify(hashCopiedMessage)
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End
                            ) {
                                Text(
                                    text = shortHash,
                                    style = PharosTextStyles.monoCode.copy(
                                        fontSize = 12.sp,
                                        fontFeatureSettings = TABULAR_NUMBERS
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = stringResource(R.string.guest_copy_hash_cd),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                if (report.warnings.isNotEmpty()) {
                    val warningTint = if (report.level == GuestSafetyLevel.BLOCKED_DANGEROUS) {
                        PharosTheme.colors.danger
                    } else {
                        PharosTheme.colors.warning
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.guest_warnings_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        report.warnings.forEach { warningText ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = if (report.level == GuestSafetyLevel.BLOCKED_DANGEROUS) {
                                        Icons.Rounded.Block
                                    } else {
                                        Icons.Rounded.WarningAmber
                                    },
                                    contentDescription = null,
                                    tint = warningTint,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(16.dp)
                                )
                                Text(
                                    text = warningText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                when {
                    report.level == GuestSafetyLevel.SAFE_TEXT && report.sanitizedTextPreview != null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.guest_preview_text_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = PreviewMinHeight, max = PreviewMaxHeight)
                                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(
                                        HairlineStroke,
                                        PharosTheme.colors.hairline,
                                        RoundedCornerShape(PharosCornerRadius.control)
                                    )
                                    .verticalScroll(rememberScrollState())
                                    .padding(PharosSpacing.sm)
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = report.sanitizedTextPreview,
                                        style = PharosTextStyles.monoCode.copy(fontSize = 12.sp, lineHeight = 18.sp),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    report.level == GuestSafetyLevel.SAFE_RASTER_REENCODED && report.reencodedPngBytes != null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.guest_preview_image_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (decodedBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = PreviewMinHeight, max = PreviewMaxHeight)
                                        .clip(RoundedCornerShape(PharosCornerRadius.control))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(
                                            HairlineStroke,
                                            PharosTheme.colors.hairline,
                                            RoundedCornerShape(PharosCornerRadius.control)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = decodedBitmap,
                                        contentDescription = safeFileName ?: stringResource(R.string.guest_preview_image_label),
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = PreviewMaxHeight)
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.guest_preview_exif_stripped),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.guest_preview_image_failed),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    report.level == GuestSafetyLevel.BLOCKED_DANGEROUS -> {
                        GuestBlockedNotice(text = stringResource(R.string.guest_blocked_explanation))
                    }

                    report.level == GuestSafetyLevel.SUSPICIOUS -> {
                        GuestBlockedNotice(text = stringResource(R.string.guest_suspicious_explanation))
                    }

                    else -> {
                        GuestBlockedNotice(
                            text = dialogText(
                                isRu = isRu,
                                ru = "Документы, PDF, архивы и неизвестные файлы не открываются внутри Сообщений. Откройте этот файл в Arca.",
                                en = "Documents, PDFs, archives, and unknown files are not rendered inside Messages. Open this file in Arca."
                            )
                        )
                    }
                }

                Text(
                    text = dialogText(
                        isRu = isRu,
                        ru = "Без Arca вложения проходят упрощённую проверку и не заменяют полноценный просмотр в Arca. Открывайте только ожидаемые файлы.",
                        en = "Without Arca, attachments get a basic check instead of full viewing in Arca. Only open files you expect."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.action_close),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isOfficialArcaInstalled && onOpenInArca != null) {
                        Button(
                            onClick = onOpenInArca,
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.arca_open_in_arca),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onInstallArca,
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Text(
                                text = if (arcaStatus is ArcaInstallStatus.InstalledUntrustedSignature) {
                                    dialogText(isRu, "Переустановить Arca", "Reinstall Arca")
                                } else {
                                    stringResource(R.string.arca_install_short)
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IsolationProcessBanner(
    ranInIsolatedProcess: Boolean,
    isRu: Boolean
) {
    val tint = if (ranInIsolatedProcess) PharosTheme.colors.success else PharosTheme.colors.warning
    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = tint.copy(alpha = 0.10f),
        border = BorderStroke(HairlineStroke, tint.copy(alpha = 0.32f)),
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = if (ranInIsolatedProcess) Icons.Rounded.Lock else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (ranInIsolatedProcess) {
                    dialogText(
                        isRu = isRu,
                        ru = "Проверка в изолированном режиме",
                        en = "Checked in isolated mode"
                    )
                } else {
                    stringResource(R.string.guest_isolated_fallback_warning)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun GuestVerdictChip(level: GuestSafetyLevel) {
    val (labelRes, color) = when (level) {
        GuestSafetyLevel.SAFE_TEXT -> R.string.guest_verdict_safe_text to PharosTheme.colors.success
        GuestSafetyLevel.SAFE_RASTER_REENCODED -> R.string.guest_verdict_safe_raster to PharosTheme.colors.success
        GuestSafetyLevel.SUSPICIOUS -> R.string.guest_verdict_suspicious to PharosTheme.colors.warning
        GuestSafetyLevel.BLOCKED_DANGEROUS -> R.string.guest_verdict_blocked to PharosTheme.colors.danger
        GuestSafetyLevel.UNSUPPORTED_USE_ARCA -> R.string.guest_verdict_use_arca to PharosTheme.colors.accentInk
    }
    val containerColor: Color = if (level == GuestSafetyLevel.UNSUPPORTED_USE_ARCA) {
        PharosTheme.colors.accentSoft
    } else {
        color.copy(alpha = 0.12f)
    }

    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.chip),
        color = containerColor,
        tonalElevation = 0.dp
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = color,
            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 5.dp)
        )
    }
}

@Composable
private fun GuestMetadataRow(
    label: String,
    value: String,
    mono: Boolean = false,
    tabular: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            style = when {
                mono -> PharosTextStyles.monoCode.copy(fontSize = 12.sp)
                tabular -> MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TABULAR_NUMBERS)
                else -> MaterialTheme.typography.bodySmall
            },
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
private fun GuestBlockedNotice(text: String) {
    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineStroke, PharosTheme.colors.hairline),
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(PharosSpacing.sm)
        )
    }
}
