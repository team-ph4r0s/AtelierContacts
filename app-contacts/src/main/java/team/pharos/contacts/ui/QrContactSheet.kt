package team.pharos.contacts.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.R
import team.pharos.contacts.qr.QrCodeEncoder
import team.pharos.contacts.qr.QrMatrix
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

internal const val QR_MIN_TOUCH_TARGET_DP = 48
internal const val QR_DEFAULT_QUIET_ZONE_MODULES = 4
internal const val QR_MAX_PAYLOAD_BYTES = QrCodeEncoder.MAX_BYTE_CAPACITY
internal const val QR_MAX_BITMAP_DIMENSION_PX = 4096

private const val DEFAULT_BITMAP_MODULE_PX = 12
private const val SHARE_DEBOUNCE_MS = 1000L
private val QrCardMaxWidth = 280.dp
private val QrCardBorderWidth = 1.dp
private val QrCardElevation = 2.dp
private val FallbackIconSize = 48.dp
private val ButtonIconSize = 18.dp

/**
 * Outcome of validating and encoding a contact `.vcf` payload into a QR matrix.
 */
internal sealed interface QrPayloadResult {
    data class Ready(
        val matrix: QrMatrix,
        val utf8ByteCount: Int
    ) : QrPayloadResult

    data class TooLarge(
        val utf8ByteCount: Int,
        val maxBytes: Int = QR_MAX_PAYLOAD_BYTES
    ) : QrPayloadResult

    data object Empty : QrPayloadResult
}

/**
 * Pure-JVM validation and encoding gate for contact QR payloads.
 */
internal fun evaluateQrPayload(payload: String): QrPayloadResult {
    if (payload.isBlank()) return QrPayloadResult.Empty
    val utf8ByteCount = payload.toByteArray(Charsets.UTF_8).size
    if (utf8ByteCount > QR_MAX_PAYLOAD_BYTES) {
        return QrPayloadResult.TooLarge(
            utf8ByteCount = utf8ByteCount,
            maxBytes = QR_MAX_PAYLOAD_BYTES
        )
    }
    val matrix = runCatching { QrCodeEncoder.encode(payload) }.getOrNull()
        ?: return QrPayloadResult.TooLarge(
            utf8ByteCount = utf8ByteCount,
            maxBytes = QR_MAX_PAYLOAD_BYTES
        )
    return QrPayloadResult.Ready(matrix = matrix, utf8ByteCount = utf8ByteCount)
}

/**
 * Computes the square pixel dimension for a rendered QR bitmap including its quiet zone.
 */
internal fun computeQrBitmapDimensionPx(
    matrixSize: Int,
    moduleSizePx: Int = DEFAULT_BITMAP_MODULE_PX,
    quietZoneModules: Int = QR_DEFAULT_QUIET_ZONE_MODULES
): Int {
    require(matrixSize > 0) { "matrixSize must be positive" }
    require(moduleSizePx > 0) { "moduleSizePx must be positive" }
    require(quietZoneModules >= 0) { "quietZoneModules must be non-negative" }
    val totalModules = matrixSize.toLong() + quietZoneModules.toLong() * 2L
    val dimensionPx = totalModules * moduleSizePx.toLong()
    require(dimensionPx in 1L..QR_MAX_BITMAP_DIMENSION_PX.toLong()) {
        "QR bitmap dimension $dimensionPx exceeds safe limit $QR_MAX_BITMAP_DIMENSION_PX"
    }
    return dimensionPx.toInt()
}

/**
 * Extracts and formats the primary contact phone number for the QR sheet subtitle.
 */
internal fun extractQrPhoneSubtitle(
    payload: String,
    explicitPhone: String? = null
): String? {
    val direct = sanitizeQrDisplayText(explicitPhone.orEmpty())
    if (direct.isNotEmpty()) {
        return PhoneNormalizer.format(direct).takeIf { it.isNotBlank() }
    }
    for (line in unfoldPayloadLines(payload)) {
        val colonIdx = line.indexOf(':')
        if (colonIdx <= 0 || colonIdx >= line.lastIndex) continue
        val propertyHead = line.substring(0, colonIdx)
        val withoutGroup = propertyHead.substringAfterLast('.')
        val propertyName = withoutGroup.substringBefore(';').trim()
        if (!propertyName.equals("TEL", ignoreCase = true)) continue

        val rawValue = unescapePayloadFieldValue(line.substring(colonIdx + 1)).trim()
        val withoutTelScheme = if (rawValue.startsWith("tel:", ignoreCase = true)) {
            rawValue.substring(4)
        } else {
            rawValue
        }
        val cleaned = sanitizeQrDisplayText(withoutTelScheme)
        if (cleaned.isEmpty()) continue
        val formatted = PhoneNormalizer.format(cleaned)
        if (formatted.isNotBlank()) return formatted
    }
    return null
}

/**
 * Strips control, bidi-override, and zero-width characters from single-line sheet labels.
 */
internal fun sanitizeQrDisplayText(raw: String): String {
    if (raw.isEmpty()) return ""
    val out = StringBuilder(raw.length)
    var lastWasSpace = false
    for (ch in raw) {
        when {
            ch in '\u200B'..'\u200F' || ch == '\u061C' ||
                ch in '\u2028'..'\u202E' || ch in '\u2066'..'\u2069' ||
                ch == '\uFEFF' || ch in '\u0080'..'\u009F' -> Unit
            ch.isISOControl() || ch.isWhitespace() -> {
                if (out.isNotEmpty() && !lastWasSpace) {
                    out.append(' ')
                    lastWasSpace = true
                }
            }
            else -> {
                out.append(ch)
                lastWasSpace = false
            }
        }
    }
    return out.toString().trim()
}

private fun unfoldPayloadLines(payload: String): List<String> {
    if (payload.isEmpty()) return emptyList()
    val lines = mutableListOf<String>()
    val normalized = payload.replace("\r\n", "\n").replace('\r', '\n')
    for (line in normalized.split('\n')) {
        if ((line.startsWith(' ') || line.startsWith('\t')) && lines.isNotEmpty()) {
            lines[lines.lastIndex] = lines.last() + line.drop(1)
        } else {
            lines.add(line)
        }
    }
    return lines
}

private fun unescapePayloadFieldValue(raw: String): String = buildString(raw.length) {
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        if (ch == '\\' && i + 1 < raw.length) {
            when (val next = raw[i + 1]) {
                '\\', ';', ',' -> {
                    append(next)
                    i += 2
                }
                'n', 'N' -> {
                    append(' ')
                    i += 2
                }
                else -> {
                    append(ch)
                    i++
                }
            }
        } else {
            append(ch)
            i++
        }
    }
}

/**
 * Renders a crisp black-on-white QR code [Bitmap] including the required quiet zone.
 */
fun renderQrBitmap(
    matrix: QrMatrix,
    moduleSizePx: Int = DEFAULT_BITMAP_MODULE_PX,
    quietZoneModules: Int = QR_DEFAULT_QUIET_ZONE_MODULES
): Bitmap {
    val dimensionPx = computeQrBitmapDimensionPx(
        matrixSize = matrix.size,
        moduleSizePx = moduleSizePx,
        quietZoneModules = quietZoneModules
    )
    val bitmap = Bitmap.createBitmap(dimensionPx, dimensionPx, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.WHITE)

    val paint = Paint().apply {
        color = android.graphics.Color.BLACK
        style = Paint.Style.FILL
        isAntiAlias = false
    }

    for (y in 0 until matrix.size) {
        val top = ((y + quietZoneModules) * moduleSizePx).toFloat()
        val bottom = top + moduleSizePx
        for (x in 0 until matrix.size) {
            if (!matrix.isDark(x, y)) continue
            val left = ((x + quietZoneModules) * moduleSizePx).toFloat()
            canvas.drawRect(left, top, left + moduleSizePx, bottom, paint)
        }
    }
    return bitmap
}

/**
 * Modal sheet content that displays a scannable `.vcf` contact QR code and share/copy actions.
 *
 * The QR surface always renders pure black modules on a pure white background with a 4-module
 * quiet zone, regardless of active light, dark, or AMOLED theme mode.
 */
@Composable
fun QrContactSheetContent(
    contactName: String,
    vCardPayload: String,
    onCopyVCard: () -> Unit,
    onShareQrImage: (Bitmap) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    contactPhone: String? = null
) {
    val qrResult = remember(vCardPayload) { evaluateQrPayload(vCardPayload) }
    val qrMatrix = (qrResult as? QrPayloadResult.Ready)?.matrix
    val sanitizedName = remember(contactName) { sanitizeQrDisplayText(contactName) }
    val formattedPhone = remember(vCardPayload, contactPhone, sanitizedName) {
        extractQrPhoneSubtitle(payload = vCardPayload, explicitPhone = contactPhone)
            ?.takeUnless { it.equals(sanitizedName, ignoreCase = true) }
    }
    val scope = rememberCoroutineScope()
    var isSharing by rememberSaveable { mutableStateOf(false) }
    var lastShareElapsedMs by rememberSaveable { mutableLongStateOf(0L) }

    LaunchedEffect(isSharing, lastShareElapsedMs) {
        if (!isSharing) return@LaunchedEffect
        val now = SystemClock.elapsedRealtime()
        val elapsed = if (lastShareElapsedMs > 0L && now >= lastShareElapsedMs) {
            now - lastShareElapsedMs
        } else {
            SHARE_DEBOUNCE_MS
        }
        val remaining = (SHARE_DEBOUNCE_MS - elapsed).coerceAtLeast(0L)
        if (remaining > 0L) {
            delay(remaining)
        }
        isSharing = false
    }

    val titleText = stringResource(R.string.qr_title)
    val qrDescription = remember(titleText, sanitizedName, formattedPhone) {
        buildString {
            append(titleText)
            if (sanitizedName.isNotBlank()) {
                append(": ")
                append(sanitizedName)
            }
            if (!formattedPhone.isNullOrBlank()) {
                append(", ")
                append(formattedPhone)
            }
        }
    }
    val cardShape = RoundedCornerShape(PharosCornerRadius.surface)
    val buttonShape = RoundedCornerShape(PharosCornerRadius.control)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.lg, vertical = PharosSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = titleText,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        if (sanitizedName.isNotBlank()) {
            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
            Text(
                text = sanitizedName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }

        if (!formattedPhone.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
            Text(
                text = formattedPhone,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.lg))

        if (qrMatrix != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = QrCardMaxWidth)
                    .aspectRatio(1f)
                    .semantics { contentDescription = qrDescription },
                shape = cardShape,
                color = Color.White,
                contentColor = Color.Black,
                tonalElevation = 0.dp,
                shadowElevation = QrCardElevation,
                border = BorderStroke(QrCardBorderWidth, PharosTheme.colors.hairline)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White)
                        .padding(PharosSpacing.xs)
                ) {
                    QrMatrixCanvas(
                        matrix = qrMatrix,
                        quietZoneModules = QR_DEFAULT_QUIET_ZONE_MODULES,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = Modifier.height(PharosSpacing.sm))

            Text(
                text = stringResource(R.string.qr_scan_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        } else {
            QrPayloadTooLargeCard(
                shape = cardShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = QrCardMaxWidth)
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            OutlinedButton(
                onClick = onCopyVCard,
                enabled = vCardPayload.isNotBlank(),
                shape = buttonShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(
                    text = stringResource(R.string.qr_copy_vcard),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }

            Button(
                onClick = {
                    val matrix = qrMatrix ?: return@Button
                    val now = SystemClock.elapsedRealtime()
                    val withinDebounce = lastShareElapsedMs > 0L &&
                        now >= lastShareElapsedMs &&
                        (now - lastShareElapsedMs) < SHARE_DEBOUNCE_MS
                    if (isSharing || withinDebounce) return@Button
                    isSharing = true
                    lastShareElapsedMs = now
                    scope.launch {
                        val bitmap = withContext(Dispatchers.Default) {
                            runCatching { renderQrBitmap(matrix) }.getOrNull()
                        }
                        if (bitmap != null) {
                            onShareQrImage(bitmap)
                        } else {
                            isSharing = false
                        }
                    }
                },
                enabled = qrMatrix != null && !isSharing,
                shape = buttonShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(
                    text = stringResource(R.string.qr_share_image),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        TextButton(
            onClick = onDismiss,
            modifier = Modifier.defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
        ) {
            Text(
                text = stringResource(R.string.action_close),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun QrMatrixCanvas(
    matrix: QrMatrix,
    quietZoneModules: Int,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        drawRect(color = Color.White)

        val totalModules = matrix.size + quietZoneModules * 2
        val sidePx = minOf(size.width, size.height)
        if (sidePx <= 0f) return@Canvas
        val modulePx = sidePx / totalModules
        val originX = (size.width - sidePx) / 2f
        val originY = (size.height - sidePx) / 2f

        for (y in 0 until matrix.size) {
            val top = floor(originY + (y + quietZoneModules) * modulePx)
            val bottom = ceil(originY + (y + quietZoneModules + 1) * modulePx)
            val rectHeight = bottom - top
            for (x in 0 until matrix.size) {
                if (!matrix.isDark(x, y)) continue
                val left = floor(originX + (x + quietZoneModules) * modulePx)
                val right = ceil(originX + (x + quietZoneModules + 1) * modulePx)
                drawRect(
                    color = Color.Black,
                    topLeft = Offset(left, top),
                    size = Size(right - left, rectHeight)
                )
            }
        }
    }
}

@Composable
private fun QrPayloadTooLargeCard(
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(PharosTheme.colors.surfaceSubtle)
            .border(QrCardBorderWidth, PharosTheme.colors.hairline, shape)
            .padding(horizontal = PharosSpacing.lg, vertical = PharosSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Icon(
            imageVector = Icons.Rounded.QrCode2,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(FallbackIconSize)
        )
        Text(
            text = stringResource(R.string.qr_payload_too_large),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
