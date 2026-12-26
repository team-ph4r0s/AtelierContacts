package team.pharos.contacts.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.os.SystemClock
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
import team.pharos.contacts.R
import team.pharos.contacts.qr.QrCodeEncoder
import team.pharos.contacts.qr.QrMatrix
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val DEFAULT_QUIET_ZONE_MODULES = 4
private const val DEFAULT_BITMAP_MODULE_PX = 12
private const val SHARE_DEBOUNCE_MS = 1000L
private val QrCardMaxWidth = 280.dp
private val QrCardBorderWidth = 1.dp
private val FallbackIconSize = 48.dp
private val ButtonIconSize = 18.dp

/**
 * Renders a crisp black-on-white QR code [Bitmap] including the required quiet zone.
 */
fun renderQrBitmap(
    matrix: QrMatrix,
    moduleSizePx: Int = DEFAULT_BITMAP_MODULE_PX,
    quietZoneModules: Int = DEFAULT_QUIET_ZONE_MODULES
): Bitmap {
    require(moduleSizePx > 0) { "moduleSizePx must be positive" }
    require(quietZoneModules >= 0) { "quietZoneModules must be non-negative" }

    val totalModules = matrix.size + quietZoneModules * 2
    val dimensionPx = totalModules * moduleSizePx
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
 * Modal sheet content that displays a scannable vCard QR code and share/copy actions.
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
    modifier: Modifier = Modifier
) {
    val qrMatrix = remember(vCardPayload) {
        runCatching { QrCodeEncoder.encode(vCardPayload) }.getOrNull()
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
    val qrDescription = if (contactName.isNotBlank()) "$titleText: $contactName" else titleText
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
            textAlign = TextAlign.Center
        )

        if (contactName.isNotBlank()) {
            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
            Text(
                text = contactName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.lg))

        if (qrMatrix != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = QrCardMaxWidth)
                    .aspectRatio(1f)
                    .clip(cardShape)
                    .background(Color.White)
                    .border(QrCardBorderWidth, PharosTheme.colors.hairline, cardShape)
                    .semantics { contentDescription = qrDescription }
            ) {
                QrMatrixCanvas(
                    matrix = qrMatrix,
                    quietZoneModules = DEFAULT_QUIET_ZONE_MODULES,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.sm))

            Text(
                text = stringResource(R.string.qr_scan_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                shape = buttonShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(
                    text = stringResource(R.string.qr_copy_vcard),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(
                    text = stringResource(R.string.qr_share_image),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        TextButton(
            onClick = onDismiss,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(text = stringResource(R.string.action_close))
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
