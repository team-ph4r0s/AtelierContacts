package team.pharos.dialer.ui

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.DateTimeFormatters
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.PharosVaultStream
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.data.CallRecordingEntity
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.EncryptedRecordingStore
import team.pharos.dialer.recording.RecordingFormat

enum class RecordingsFilter { ALL, STARRED, WITH_NOTES, INCOMING, OUTGOING }
enum class RecordingsSort { NEWEST, LONGEST, LARGEST }

internal const val KEY_RECORDING_LEGAL_NOTICE = "recordings_legal_consent_notice"
internal const val CONTENT_TYPE_RECORDING_LEGAL_NOTICE = "recording_legal_notice"
internal const val CONTENT_TYPE_RECORDING_ROW = "recording_row"
internal const val RECORDINGS_MIN_TOUCH_TARGET_DP = 48
internal const val RECORDING_VAULT_EXPORT_MIN_PASSPHRASE_LENGTH = 8

private const val DIRECTION_INCOMING = "INCOMING"
private const val DIRECTION_OUTGOING = "OUTGOING"
private const val MILLIS_PER_SECOND = 1000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3600L
private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L
private const val PHONE_CANONICAL_SUFFIX_LENGTH = 10
private const val TABULAR_NUMBERS = "tnum"
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val RECORDINGS_ACTION_COOLDOWN_MS = 450L
private const val RECORDINGS_STAR_COOLDOWN_MS = 350L
private const val VAULT_EXPORT_TEMP_DIR_NAME = EncryptedRecordingStore.VAULT_EXPORT_TEMP_DIR_NAME
private const val VAULT_EXPORT_BUFFER_BYTES = 32 * 1024
private const val VAULT_EXPORT_MIME_TYPE = "application/octet-stream"
private const val VAULT_EXPORT_PREFIX = "pharos_recordings_vault"
private const val VAULT_EXPORT_EXTENSION = "phvault"
private const val CONSENT_BORDER_ALPHA = 0.45f
private const val CONSENT_ICON_BG_ALPHA = 0.14f

private val RowAvatarSize = 42.dp
private val RowSlotSpacing = 12.dp
private val RowMinHeight = 68.dp
private val RowDividerIndent = 70.dp
private val DirectionIconSize = 14.dp
private val LockIconSize = 12.dp
private val SummaryLockIconSize = 13.dp
private val TrailingIconSize = 20.dp
private val SortIconSize = 16.dp
private val ActionIconSize = 18.dp
private val DropdownArrowSize = 18.dp
private val ChipDividerWidth = 1.dp
private val ChipDividerHeight = 20.dp
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val GroupedCardBorderWidth = 0.5.dp
private val GroupedCardShapeSingle = RoundedCornerShape(PharosCornerRadius.surface)
private val GroupedCardShapeTop = RoundedCornerShape(
    topStart = PharosCornerRadius.surface,
    topEnd = PharosCornerRadius.surface
)
private val GroupedCardShapeBottom = RoundedCornerShape(
    bottomStart = PharosCornerRadius.surface,
    bottomEnd = PharosCornerRadius.surface
)

internal fun shouldShowRecordingConsentReminder(legalConsentAcknowledged: Boolean): Boolean =
    !legalConsentAcknowledged

internal fun resolveRecordingPhoneSubtitle(recording: CallRecordingEntity): String? {
    val name = recording.contactName.trim()
    val phone = recording.phoneNumber.trim()
    if (name.isEmpty() || phone.isEmpty()) return null
    val formatted = PhoneNormalizer.format(phone).trim()
    if (formatted.isEmpty() || formatted.equals(name, ignoreCase = true)) return null
    return formatted
}

internal fun buildRecordingVaultExportFileName(nowMillis: Long = System.currentTimeMillis()): String =
    SafFileHelper.buildTimestampedFileName(
        prefix = VAULT_EXPORT_PREFIX,
        extension = VAULT_EXPORT_EXTENSION,
        nowMillis = nowMillis
    )

internal fun buildVaultAudioEntryName(recording: CallRecordingEntity, index: Int): String {
    val safeIndex = (index + 1).coerceAtLeast(1)
    val format = RecordingFormat.entries.firstOrNull {
        it.name.equals(recording.format.trim(), ignoreCase = true) ||
            it.extension.equals(recording.format.trim(), ignoreCase = true)
    } ?: RecordingFormat.M4A
    val rawName = String.format(
        Locale.ROOT,
        "%03d_recording_%d.%s",
        safeIndex,
        recording.id.coerceAtLeast(0L),
        format.extension
    )
    return SafFileHelper.sanitizeFileName(rawName, fallback = "recording_${safeIndex}.${format.extension}")
}

internal fun encodeRecordingVaultManifestJson(recordings: List<CallRecordingEntity>): String {
    val sb = StringBuilder(256 + recordings.size * 160)
    sb.append("{\"schemaVersion\":1,\"count\":")
    sb.append(recordings.size)
    sb.append(",\"recordings\":[")
    recordings.forEachIndexed { index, recording ->
        if (index > 0) sb.append(',')
        sb.append('{')
        sb.append("\"id\":").append(recording.id).append(',')
        sb.append("\"entryName\":\"").append(escapeJsonString(buildVaultAudioEntryName(recording, index))).append("\",")
        sb.append("\"phoneNumber\":\"").append(escapeJsonString(recording.phoneNumber)).append("\",")
        sb.append("\"contactName\":\"").append(escapeJsonString(recording.contactName)).append("\",")
        sb.append("\"direction\":\"").append(escapeJsonString(recording.direction)).append("\",")
        sb.append("\"startedAtMillis\":").append(recording.startedAtMillis).append(',')
        sb.append("\"durationMs\":").append(recording.durationMs.coerceAtLeast(0L)).append(',')
        sb.append("\"format\":\"").append(escapeJsonString(recording.format)).append("\",")
        sb.append("\"note\":\"").append(escapeJsonString(recording.note)).append("\",")
        sb.append("\"isStarred\":").append(recording.isStarred)
        sb.append('}')
    }
    sb.append("]}")
    return sb.toString()
}

internal fun recordingExportActionLabel(isRu: Boolean): String =
    if (isRu) "Экспорт архива" else "Export vault"

internal fun recordingConsentReviewLabel(isRu: Boolean): String =
    if (isRu) "Ознакомиться и подтвердить" else "Review & confirm"

private fun escapeJsonString(raw: String): String = buildString(raw.length + 8) {
    for (ch in raw) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            else -> if (ch.code < 0x20) {
                append(String.format(Locale.ROOT, "\\u%04x", ch.code))
            } else {
                append(ch)
            }
        }
    }
}

@Immutable
private class RecordingTimeFormatters(
    val time: DateTimeFormatter,
    val monthDayTime: DateTimeFormatter,
    val fullDate: DateTimeFormatter
)

private val recordingFormatterCache = ConcurrentHashMap<Locale, RecordingTimeFormatters>()

private fun recordingFormattersFor(locale: Locale): RecordingTimeFormatters =
    recordingFormatterCache.getOrPut(locale) {
        RecordingTimeFormatters(
            time = DateTimeFormatter.ofPattern("HH:mm", locale),
            monthDayTime = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale),
            fullDate = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        )
    }

private fun tryAcquireRecordingCooldown(
    lastActionTimeMs: androidx.compose.runtime.MutableLongState,
    cooldownMs: Long
): Boolean {
    val now = SystemClock.elapsedRealtime()
    val last = lastActionTimeMs.longValue
    if (last != 0L && (now - last) in 0L until cooldownMs) {
        return false
    }
    lastActionTimeMs.longValue = now
    return true
}

private fun Modifier.groupedRecordingItemChrome(
    isFirst: Boolean,
    isLast: Boolean,
    backgroundColor: Color,
    borderColor: Color?
): Modifier {
    val shape = when {
        isFirst && isLast -> GroupedCardShapeSingle
        isFirst -> GroupedCardShapeTop
        isLast -> GroupedCardShapeBottom
        else -> RectangleShape
    }
    val base = this
        .clip(shape)
        .background(backgroundColor)
    if (borderColor == null) return base
    return base.drawWithContent {
        drawContent()
        val strokePx = GroupedCardBorderWidth.toPx()
        val half = strokePx / 2f
        val w = size.width
        val h = size.height
        val radiusPx = PharosCornerRadius.surface.toPx().coerceAtMost(minOf(w, h) / 2f)
        val diameter = (radiusPx - half).coerceAtLeast(0f) * 2f
        val stroke = Stroke(width = strokePx)
        when {
            isFirst && isLast -> {
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(half, half),
                    size = Size((w - strokePx).coerceAtLeast(0f), (h - strokePx).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(
                        (radiusPx - half).coerceAtLeast(0f),
                        (radiusPx - half).coerceAtLeast(0f)
                    ),
                    style = stroke
                )
            }
            isFirst -> {
                val path = Path().apply {
                    moveTo(half, h)
                    lineTo(half, radiusPx)
                    arcTo(Rect(half, half, half + diameter, half + diameter), 180f, 90f, false)
                    lineTo(w - radiusPx, half)
                    arcTo(Rect(w - half - diameter, half, w - half, half + diameter), 270f, 90f, false)
                    lineTo(w - half, h)
                }
                drawPath(path = path, color = borderColor, style = stroke)
            }
            isLast -> {
                val path = Path().apply {
                    moveTo(half, 0f)
                    lineTo(half, h - radiusPx)
                    arcTo(Rect(half, h - half - diameter, half + diameter, h - half), 180f, -90f, false)
                    lineTo(w - radiusPx, h - half)
                    arcTo(Rect(w - half - diameter, h - half - diameter, w - half, h - half), 90f, -90f, false)
                    lineTo(w - half, 0f)
                }
                drawPath(path = path, color = borderColor, style = stroke)
            }
            else -> {
                drawLine(color = borderColor, start = Offset(half, 0f), end = Offset(half, h), strokeWidth = strokePx)
                drawLine(color = borderColor, start = Offset(w - half, 0f), end = Offset(w - half, h), strokeWidth = strokePx)
            }
        }
    }
}

@Composable
fun RecordingsScreen(
    recordings: List<CallRecordingEntity>,
    onOpenRecording: (CallRecordingEntity) -> Unit,
    onToggleStar: (CallRecordingEntity) -> Unit,
    onDeleteRecording: (CallRecordingEntity) -> Unit,
    onOpenDiagnostic: () -> Unit,
    modifier: Modifier = Modifier,
    filterPhone: String? = null,
    onClearFilterPhone: () -> Unit = {},
    onOpenContact: ((phone: String, name: String?) -> Unit)? = null,
    onCreateCalendarEvent: ((title: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val recordingManager = remember(appContext) { CallRecordingManager.getInstance(appContext) }
    val recordingConfig by recordingManager.config.collectAsStateWithLifecycle()
    val showConsentReminder = shouldShowRecordingConsentReminder(recordingConfig.legalConsentAcknowledged)
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0] ?: Locale.getDefault()
        }
    }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(zone, recordings) { LocalDate.now(zone) }
    val lastActionTimeMs = remember { mutableLongStateOf(0L) }
    val lastStarTimes = remember { HashMap<Long, Long>() }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(RecordingsFilter.ALL) }
    var selectedSort by rememberSaveable { mutableStateOf(RecordingsSort.NEWEST) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showLegalConsentDialog by rememberSaveable { mutableStateOf(false) }
    var showVaultPassphraseDialog by remember { mutableStateOf(false) }
    var pendingExportPassphrase by remember { mutableStateOf<CharArray?>(null) }
    var exportPickerInFlight by remember { mutableStateOf(false) }
    var isExportingVault by remember { mutableStateOf(false) }
    var exportStatusMessage by remember { mutableStateOf<String?>(null) }
    var exportStatusIsError by remember { mutableStateOf(false) }

    val latestRecordings by rememberUpdatedState(recordings)
    val latestIsRu by rememberUpdatedState(isRu)

    DisposableEffect(Unit) {
        onDispose {
            pendingExportPassphrase?.fill('\u0000')
            pendingExportPassphrase = null
        }
    }

    val exportVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(VAULT_EXPORT_MIME_TYPE)
    ) { uri: Uri? ->
        exportPickerInFlight = false
        val passphrase = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri == null || passphrase == null || passphrase.isEmpty()) {
            passphrase?.fill('\u0000')
            return@rememberLauncherForActivityResult
        }
        val snapshot = latestRecordings
        if (snapshot.isEmpty()) {
            passphrase.fill('\u0000')
            return@rememberLauncherForActivityResult
        }
        isExportingVault = true
        exportStatusMessage = null
        exportStatusIsError = false
        scope.launch {
            val result = exportRecordingsVaultToUri(
                appContext = appContext,
                recordings = snapshot,
                destinationUri = uri,
                passphrase = passphrase
            )
            isExportingVault = false
            result.onSuccess { exportedCount ->
                haptics.confirm()
                exportStatusIsError = false
                exportStatusMessage = if (latestIsRu) {
                    "Зашифрованный архив сохранён ($exportedCount)"
                } else {
                    "Encrypted archive saved ($exportedCount)"
                }
            }.onFailure {
                haptics.warning()
                exportStatusIsError = true
                exportStatusMessage = if (latestIsRu) {
                    "Не удалось экспортировать архив записей"
                } else {
                    "Could not export recordings archive"
                }
            }
        }
    }

    val guardedOnStartVaultExport = remember(lastActionTimeMs, haptics) {
        {
            if (!isExportingVault &&
                !exportPickerInFlight &&
                tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)
            ) {
                haptics.tick()
                exportStatusMessage = null
                showVaultPassphraseDialog = true
            }
        }
    }

    val latestOnOpenRecording by rememberUpdatedState(onOpenRecording)
    val latestOnToggleStar by rememberUpdatedState(onToggleStar)
    val latestOnDeleteRecording by rememberUpdatedState(onDeleteRecording)
    val latestOnOpenDiagnostic by rememberUpdatedState(onOpenDiagnostic)
    val latestOnClearFilterPhone by rememberUpdatedState(onClearFilterPhone)
    val latestOnOpenContact by rememberUpdatedState(onOpenContact)
    val latestOnCreateCalendarEvent by rememberUpdatedState(onCreateCalendarEvent)

    val guardedOnOpenRecording = remember(lastActionTimeMs) {
        { recording: CallRecordingEntity ->
            if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                latestOnOpenRecording(recording)
            }
        }
    }
    val guardedOnToggleStar = remember(lastStarTimes, haptics) {
        { recording: CallRecordingEntity ->
            val now = SystemClock.elapsedRealtime()
            val last = lastStarTimes[recording.id] ?: 0L
            if (last == 0L || (now - last) !in 0L until RECORDINGS_STAR_COOLDOWN_MS) {
                lastStarTimes[recording.id] = now
                haptics.tick()
                latestOnToggleStar(recording)
            }
        }
    }
    val guardedOnRequestDelete = remember(haptics) {
        { recording: CallRecordingEntity ->
            if (pendingDeleteId == null) {
                haptics.warning()
                pendingDeleteId = recording.id
            }
        }
    }
    val guardedOnOpenDiagnostic = remember(lastActionTimeMs) {
        {
            if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                latestOnOpenDiagnostic()
            }
        }
    }
    val guardedOnClearFilterPhone = remember(lastActionTimeMs, haptics) {
        {
            if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                haptics.tick()
                latestOnClearFilterPhone()
            }
        }
    }
    val hasOpenContactCallback = onOpenContact != null
    val guardedOnOpenContact = remember(hasOpenContactCallback, lastActionTimeMs, haptics) {
        if (hasOpenContactCallback) {
            { recording: CallRecordingEntity ->
                if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                    val phone = recording.phoneNumber.trim()
                    if (phone.isNotEmpty()) {
                        haptics.tick()
                        val name = recording.contactName.trim().takeIf { it.isNotEmpty() }
                        latestOnOpenContact?.invoke(phone, name)
                    }
                }
            }
        } else {
            null
        }
    }
    val hasCreateCalendarEventCallback = onCreateCalendarEvent != null
    val guardedOnCreateCalendarEvent = remember(hasCreateCalendarEventCallback, lastActionTimeMs, haptics) {
        if (hasCreateCalendarEventCallback) {
            { title: String ->
                if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                    haptics.tick()
                    latestOnCreateCalendarEvent?.invoke(title)
                }
            }
        } else {
            null
        }
    }
    val stableOnQueryChange = remember { { value: String -> query = value } }
    val stableOnSelectSort = remember(haptics) {
        { sort: RecordingsSort ->
            haptics.tick()
            selectedSort = sort
        }
    }
    val stableOnSelectFilter = remember(haptics) {
        { filter: RecordingsFilter ->
            haptics.tick()
            selectedFilter = filter
        }
    }

    val activeFilterPhone = remember(filterPhone) {
        filterPhone?.trim()?.takeIf { it.isNotEmpty() }
    }

    if (recordings.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            if (showConsentReminder) {
                RecordingConsentReminderCard(
                    isRu = isRu,
                    onReviewClick = {
                        haptics.tick()
                        showLegalConsentDialog = true
                    }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(vertical = PharosSpacing.xl),
                contentAlignment = Alignment.Center
            ) {
                PharosEmptyState(
                    icon = Icons.Rounded.Mic,
                    title = stringResource(R.string.recordings_empty_title),
                    description = stringResource(R.string.recordings_empty_desc),
                    actionLabel = stringResource(R.string.recordings_open_diagnostic),
                    onAction = guardedOnOpenDiagnostic
                )
            }
        }
        if (showLegalConsentDialog) {
            RecordingLegalWarningDialog(
                requireConsent = true,
                onConfirm = {
                    showLegalConsentDialog = false
                    haptics.confirm()
                    val currentConfig = recordingManager.config.value
                    recordingManager.updateConfig(
                        currentConfig.copy(legalConsentAcknowledged = true)
                    )
                },
                onDismiss = { showLegalConsentDialog = false }
            )
        }
        return
    }

    val filteredRecordings = remember(recordings, query, selectedFilter, selectedSort, activeFilterPhone, locale) {
        filterAndSortRecordings(
            recordings = recordings,
            query = query,
            filter = selectedFilter,
            sort = selectedSort,
            filterPhone = activeFilterPhone,
            locale = locale
        )
    }
    val totalSizeBytes = remember(recordings) {
        recordings.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
    }
    val hasActiveFilter = selectedFilter != RecordingsFilter.ALL ||
        query.isNotBlank() ||
        activeFilterPhone != null
    val onResetFilters = remember(hasActiveFilter, activeFilterPhone, lastActionTimeMs, haptics) {
        if (hasActiveFilter) {
            {
                if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                    haptics.tick()
                    query = ""
                    selectedFilter = RecordingsFilter.ALL
                    if (activeFilterPhone != null) {
                        latestOnClearFilterPhone()
                    }
                }
            }
        } else {
            null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosSearchBar(
            query = query,
            onQueryChange = stableOnQueryChange,
            placeholder = stringResource(R.string.recordings_search_hint),
            clearContentDescription = stringResource(R.string.search_clear),
            modifier = Modifier.padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = PharosSpacing.xs
            )
        )

        RecordingsControlsRow(
            selectedSort = selectedSort,
            selectedFilter = selectedFilter,
            activeFilterPhone = activeFilterPhone,
            isRu = isRu,
            onClearFilterPhone = guardedOnClearFilterPhone,
            onSelectSort = stableOnSelectSort,
            onSelectFilter = stableOnSelectFilter,
            modifier = Modifier.padding(top = PharosSpacing.xs)
        )

        RecordingsStorageSummaryRow(
            count = recordings.size,
            totalSizeBytes = totalSizeBytes,
            locale = locale,
            isRu = isRu,
            isExportingVault = isExportingVault,
            onExportVault = guardedOnStartVaultExport,
            onOpenDiagnostic = guardedOnOpenDiagnostic,
            modifier = Modifier.padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = PharosSpacing.xxs
            )
        )

        val currentExportStatus = exportStatusMessage
        if (!currentExportStatus.isNullOrBlank()) {
            VaultExportStatusBanner(
                message = currentExportStatus,
                isError = exportStatusIsError,
                onDismiss = { exportStatusMessage = null },
                modifier = Modifier.padding(
                    horizontal = PharosSpacing.screenHorizontal,
                    vertical = PharosSpacing.xxs
                )
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (filteredRecordings.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
                ) {
                    if (showConsentReminder) {
                        RecordingConsentReminderCard(
                            isRu = isRu,
                            onReviewClick = {
                                haptics.tick()
                                showLegalConsentDialog = true
                            }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = PharosSpacing.xl),
                        contentAlignment = Alignment.Center
                    ) {
                        PharosEmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = stringResource(R.string.recordings_no_results_title),
                            description = stringResource(R.string.recordings_no_results_desc),
                            actionLabel = if (hasActiveFilter) {
                                stringResource(R.string.recordings_reset_filters)
                            } else {
                                null
                            },
                            onAction = onResetFilters
                        )
                    }
                }
            } else {
                val cardSurfaceColor = MaterialTheme.colorScheme.surface
                val cardBorderColor = if (!PharosTheme.colors.isDark) PharosTheme.colors.hairline else null
                val lastIndex = filteredRecordings.lastIndex
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = PharosSpacing.screenHorizontal,
                        end = PharosSpacing.screenHorizontal,
                        top = PharosSpacing.xxs,
                        bottom = PharosSpacing.lg
                    )
                ) {
                    if (showConsentReminder) {
                        item(
                            key = KEY_RECORDING_LEGAL_NOTICE,
                            contentType = CONTENT_TYPE_RECORDING_LEGAL_NOTICE
                        ) {
                            RecordingConsentReminderCard(
                                isRu = isRu,
                                onReviewClick = {
                                    haptics.tick()
                                    showLegalConsentDialog = true
                                },
                                modifier = Modifier.padding(bottom = PharosSpacing.sm)
                            )
                        }
                    }

                    itemsIndexed(
                        items = filteredRecordings,
                        key = { _, recording -> recording.id },
                        contentType = { _, _ -> CONTENT_TYPE_RECORDING_ROW }
                    ) { index, recording ->
                        val isFirst = index == 0
                        val isLast = index == lastIndex
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .groupedRecordingItemChrome(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    backgroundColor = cardSurfaceColor,
                                    borderColor = cardBorderColor
                                )
                        ) {
                            RecordingRow(
                                recording = recording,
                                locale = locale,
                                isRu = isRu,
                                zone = zone,
                                today = today,
                                onOpenRecording = guardedOnOpenRecording,
                                onToggleStarRecording = guardedOnToggleStar,
                                onRequestDeleteRecording = guardedOnRequestDelete,
                                onOpenContact = guardedOnOpenContact,
                                onCreateCalendarEvent = guardedOnCreateCalendarEvent
                            )
                            if (!isLast) {
                                PharosInsetDivider(startIndent = RowDividerIndent)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLegalConsentDialog) {
        RecordingLegalWarningDialog(
            requireConsent = true,
            onConfirm = {
                showLegalConsentDialog = false
                haptics.confirm()
                val currentConfig = recordingManager.config.value
                recordingManager.updateConfig(
                    currentConfig.copy(legalConsentAcknowledged = true)
                )
            },
            onDismiss = { showLegalConsentDialog = false }
        )
    }

    if (showVaultPassphraseDialog) {
        RecordingVaultPassphraseDialog(
            recordingsCount = recordings.size,
            isRu = isRu,
            onDismiss = { showVaultPassphraseDialog = false },
            onConfirm = { passphrase ->
                showVaultPassphraseDialog = false
                pendingExportPassphrase?.fill('\u0000')
                pendingExportPassphrase = passphrase
                exportPickerInFlight = true
                val suggestedName = buildRecordingVaultExportFileName()
                runCatching { exportVaultLauncher.launch(suggestedName) }
                    .onFailure {
                        exportPickerInFlight = false
                        pendingExportPassphrase?.fill('\u0000')
                        pendingExportPassphrase = null
                        exportStatusIsError = true
                        exportStatusMessage = if (isRu) {
                            "Не удалось открыть выбор файла"
                        } else {
                            "Could not open file picker"
                        }
                    }
            }
        )
    }

    val deleteTarget = remember(pendingDeleteId, recordings) {
        val targetId = pendingDeleteId ?: return@remember null
        recordings.firstOrNull { it.id == targetId }
    }
    if (deleteTarget != null) {
        DeleteRecordingConfirmDialog(
            recording = deleteTarget,
            onConfirm = {
                haptics.warning()
                pendingDeleteId = null
                latestOnDeleteRecording(deleteTarget)
            },
            onDismiss = { pendingDeleteId = null }
        )
    }
}

@Composable
private fun RecordingsControlsRow(
    selectedSort: RecordingsSort,
    selectedFilter: RecordingsFilter,
    activeFilterPhone: String?,
    isRu: Boolean,
    onClearFilterPhone: () -> Unit,
    onSelectSort: (RecordingsSort) -> Unit,
    onSelectFilter: (RecordingsFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val filters = remember {
        listOf(
            RecordingsFilter.ALL to R.string.filter_all,
            RecordingsFilter.STARRED to R.string.recordings_filter_starred,
            RecordingsFilter.WITH_NOTES to R.string.recordings_filter_with_notes,
            RecordingsFilter.INCOMING to R.string.filter_incoming,
            RecordingsFilter.OUTGOING to R.string.filter_outgoing
        )
    }

    if (isLargeFontScale) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            SortDropdownChip(
                selectedSort = selectedSort,
                isRu = isRu,
                onSelectSort = onSelectSort
            )
            Box(
                modifier = Modifier
                    .width(ChipDividerWidth)
                    .height(ChipDividerHeight)
                    .background(PharosTheme.colors.hairline)
            )
            RecordingsFilterChipsContent(
                filters = filters,
                selectedFilter = selectedFilter,
                activeFilterPhone = activeFilterPhone,
                onClearFilterPhone = onClearFilterPhone,
                onSelectFilter = onSelectFilter
            )
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.padding(start = PharosSpacing.screenHorizontal)) {
                SortDropdownChip(
                    selectedSort = selectedSort,
                    isRu = isRu,
                    onSelectSort = onSelectSort
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Box(
                modifier = Modifier
                    .width(ChipDividerWidth)
                    .height(ChipDividerHeight)
                    .background(PharosTheme.colors.hairline)
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(start = PharosSpacing.xs, end = PharosSpacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                RecordingsFilterChipsContent(
                    filters = filters,
                    selectedFilter = selectedFilter,
                    activeFilterPhone = activeFilterPhone,
                    onClearFilterPhone = onClearFilterPhone,
                    onSelectFilter = onSelectFilter
                )
            }
        }
    }
}

@Composable
private fun RecordingsFilterChipsContent(
    filters: List<Pair<RecordingsFilter, Int>>,
    selectedFilter: RecordingsFilter,
    activeFilterPhone: String?,
    onClearFilterPhone: () -> Unit,
    onSelectFilter: (RecordingsFilter) -> Unit
) {
    if (activeFilterPhone != null) {
        val formattedPhone = remember(activeFilterPhone) {
            PhoneNormalizer.format(activeFilterPhone)
        }
        FilterChip(
            selected = true,
            onClick = onClearFilterPhone,
            label = {
                Text(
                    text = formattedPhone,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = TABULAR_NUMBERS
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_clear),
                    modifier = Modifier.size(SortIconSize)
                )
            },
            shape = ChipShape,
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = PharosTheme.colors.accentSoft,
                selectedLabelColor = PharosTheme.colors.accentInk,
                selectedTrailingIconColor = PharosTheme.colors.accentInk
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = true,
                borderColor = Color.Transparent,
                selectedBorderColor = Color.Transparent
            )
        )
    }
    filters.forEach { (filter, labelRes) ->
        val selected = filter == selectedFilter
        FilterChip(
            selected = selected,
            onClick = { onSelectFilter(filter) },
            label = {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false
                )
            },
            shape = ChipShape,
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = PharosTheme.colors.accentSoft,
                selectedLabelColor = PharosTheme.colors.accentInk,
                selectedLeadingIconColor = PharosTheme.colors.accentInk
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                borderColor = PharosTheme.colors.hairline,
                selectedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
private fun SortDropdownChip(
    selectedSort: RecordingsSort,
    isRu: Boolean,
    onSelectSort: (RecordingsSort) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val isNonDefault = selectedSort != RecordingsSort.NEWEST
    val sortOptions = remember {
        listOf(
            RecordingsSort.NEWEST,
            RecordingsSort.LONGEST,
            RecordingsSort.LARGEST
        )
    }

    Box {
        FilterChip(
            selected = isNonDefault,
            onClick = { expanded = true },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.SwapVert,
                    contentDescription = stringResource(R.string.recordings_sort_cd),
                    modifier = Modifier.size(SortIconSize)
                )
            },
            label = {
                Text(
                    text = sortLabel(selectedSort, isRu),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(DropdownArrowSize)
                )
            },
            shape = ChipShape,
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = PharosTheme.colors.accentSoft,
                selectedLabelColor = PharosTheme.colors.accentInk,
                selectedLeadingIconColor = PharosTheme.colors.accentInk,
                selectedTrailingIconColor = PharosTheme.colors.accentInk
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = isNonDefault,
                borderColor = PharosTheme.colors.hairline,
                selectedBorderColor = Color.Transparent
            )
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            sortOptions.forEach { sort ->
                val isCurrent = sort == selectedSort
                DropdownMenuItem(
                    text = {
                        Text(
                            text = sortLabel(sort, isRu),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isCurrent) {
                                PharosTheme.colors.accentInk
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    },
                    trailingIcon = if (isCurrent) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = PharosTheme.colors.accentInk,
                                modifier = Modifier.size(DropdownArrowSize)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        if (!isCurrent) {
                            onSelectSort(sort)
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordingsStorageSummaryRow(
    count: Int,
    totalSizeBytes: Long,
    locale: Locale,
    isRu: Boolean,
    isExportingVault: Boolean,
    onExportVault: () -> Unit,
    onOpenDiagnostic: () -> Unit,
    modifier: Modifier = Modifier
) {
    val formattedSize = remember(totalSizeBytes, locale) {
        formatStorageSize(totalSizeBytes, locale)
    }
    val exportLabel = remember(isRu, isExportingVault) {
        if (isExportingVault) {
            if (isRu) "Экспорт…" else "Exporting…"
        } else {
            recordingExportActionLabel(isRu)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = stringResource(R.string.recordings_encrypted_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(SummaryLockIconSize)
            )
            Text(
                text = stringResource(R.string.recordings_storage_summary, count, formattedSize),
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            OutlinedButton(
                onClick = onExportVault,
                enabled = !isExportingVault && count > 0,
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                if (isExportingVault) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(ActionIconSize),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                }
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(
                    text = exportLabel,
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            TextButton(
                onClick = onOpenDiagnostic,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.recordings_open_diagnostic),
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecordingConsentReminderCard(
    isRu: Boolean,
    onReviewClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, PharosTheme.colors.warning.copy(alpha = CONSENT_BORDER_ALPHA)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(ChipShape)
                        .background(PharosTheme.colors.warning.copy(alpha = CONSENT_ICON_BG_ALPHA)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = PharosTheme.colors.warning,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Text(
                        text = stringResource(R.string.rec_legal_warning_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.rec_legal_warning_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedButton(
                onClick = onReviewClick,
                shape = ControlShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = recordingConsentReviewLabel(isRu),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun VaultExportStatusBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isError) {
        PharosTheme.colors.danger.copy(alpha = 0.12f)
    } else {
        PharosTheme.colors.accentSoft
    }
    val contentColor = if (isError) {
        PharosTheme.colors.danger
    } else {
        PharosTheme.colors.accentInk
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ControlShape,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.sm, end = PharosSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = PharosSpacing.xs)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = contentColor
                )
            }
        }
    }
}

@Composable
private fun RecordingVaultPassphraseDialog(
    recordingsCount: Int,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val minLength = RECORDING_VAULT_EXPORT_MIN_PASSPHRASE_LENGTH
    val isValid = passphrase.length >= minLength

    val title = if (isRu) "Экспорт зашифрованного архива" else "Export encrypted archive"
    val body = if (isRu) {
        "Записи ($recordingsCount) будут упакованы и зашифрованы вашей парольной фразой на устройстве (минимум $minLength символов). Пароль не сохраняется."
    } else {
        "Your recordings ($recordingsCount) will be packaged and encrypted with your passphrase on this device (at least $minLength characters). Your passphrase is never stored."
    }
    val fieldLabel = if (isRu) "Парольная фраза" else "Passphrase"
    val showCd = if (isRu) "Показать пароль" else "Show passphrase"
    val hideCd = if (isRu) "Скрыть пароль" else "Hide passphrase"
    val confirmLabel = if (isRu) "Выбрать файл" else "Choose file"

    DisposableEffect(Unit) {
        onDispose {
            passphrase = ""
        }
    }

    AlertDialog(
        onDismissRequest = {
            passphrase = ""
            onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(fieldLabel) },
                    singleLine = true,
                    visualTransformation = if (visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { visible = !visible },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (visible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (visible) hideCd else showCd,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    val chars = passphrase.toCharArray()
                    passphrase = ""
                    onConfirm(chars)
                },
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = confirmLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    passphrase = ""
                    onDismiss()
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun RecordingRow(
    recording: CallRecordingEntity,
    locale: Locale,
    isRu: Boolean,
    zone: ZoneId,
    today: LocalDate,
    onOpenRecording: (CallRecordingEntity) -> Unit,
    onToggleStarRecording: (CallRecordingEntity) -> Unit,
    onRequestDeleteRecording: (CallRecordingEntity) -> Unit,
    onOpenContact: ((CallRecordingEntity) -> Unit)? = null,
    onCreateCalendarEvent: ((String) -> Unit)? = null
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val unknownLabel = stringResource(R.string.recents_unknown)
    val displayTitle = remember(recording.contactName, recording.phoneNumber, unknownLabel) {
        recordingDisplayTitle(recording, unknownLabel)
    }
    val phoneSubtitle = remember(recording.contactName, recording.phoneNumber) {
        resolveRecordingPhoneSubtitle(recording)
    }
    val (directionIcon, directionTint) = recordingDirectionVisuals(recording.direction)
    val directionDescription = stringResource(recordingDirectionLabelRes(recording.direction))
    val metaText = remember(recording.startedAtMillis, recording.durationMs, locale, zone, today) {
        buildRecordingMeta(recording.startedAtMillis, recording.durationMs, locale, zone, today)
    }
    val formatLabel = remember(recording.format) {
        formatRecordingCodecLabel(recording.format)
    }
    val trimmedNote = remember(recording.note) { recording.note.trim() }
    val onOpen = remember(onOpenRecording, recording) { { onOpenRecording(recording) } }
    val onToggleStar = remember(onToggleStarRecording, recording) { { onToggleStarRecording(recording) } }
    val onRequestDelete = remember(onRequestDeleteRecording, recording) { { onRequestDeleteRecording(recording) } }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = RowMinHeight)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
                top = 10.dp,
                bottom = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PharosAvatar(
            name = displayTitle,
            size = RowAvatarSize,
            isStarred = recording.isStarred
        )

        Spacer(modifier = Modifier.width(RowSlotSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (phoneSubtitle != null) {
                Text(
                    text = phoneSubtitle,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = directionIcon,
                    contentDescription = directionDescription,
                    tint = directionTint,
                    modifier = Modifier.size(DirectionIconSize)
                )
                Text(
                    text = metaText,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.recordings_encrypted_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(LockIconSize)
                )
                if (formatLabel.isNotEmpty()) {
                    Text(
                        text = formatLabel,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (trimmedNote.isNotEmpty()) {
                Text(
                    text = trimmedNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isLargeFontScale) 3 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onToggleStar,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = if (recording.isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                contentDescription = stringResource(
                    if (recording.isStarred) R.string.recordings_unstar else R.string.recordings_star
                ),
                tint = if (recording.isStarred) {
                    PharosTheme.colors.warning
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(TrailingIconSize)
            )
        }

        IconButton(
            onClick = onRequestDelete,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.recordings_delete_action),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(TrailingIconSize)
            )
        }

        val hasContactAction = onOpenContact != null && recording.phoneNumber.isNotBlank()
        val hasEventAction = onCreateCalendarEvent != null
        if (hasContactAction || hasEventAction) {
            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = if (isRu) "Ещё действия" else "More options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    if (hasContactAction) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isRu) "Открыть в PharosContacts" else "Open in PharosContacts",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(TrailingIconSize)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onOpenContact?.invoke(recording)
                            }
                        )
                    }
                    if (hasEventAction) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isRu) "Событие в PharosCalendar" else "Event in PharosCalendar",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Event,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(TrailingIconSize)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onCreateCalendarEvent?.invoke(displayTitle)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeleteRecordingConfirmDialog(
    recording: CallRecordingEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val unknownLabel = stringResource(R.string.recents_unknown)
    val displayTitle = remember(recording.contactName, recording.phoneNumber, unknownLabel) {
        recordingDisplayTitle(recording, unknownLabel)
    }
    var actionCommitted by remember(recording.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            if (!actionCommitted) onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.recordings_delete_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Text(
                text = stringResource(R.string.recordings_delete_dialog_desc, displayTitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                enabled = !actionCommitted,
                onClick = {
                    if (actionCommitted) return@Button
                    actionCommitted = true
                    onConfirm()
                },
                shape = ControlShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.recordings_delete_confirm),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !actionCommitted,
                onClick = {
                    if (!actionCommitted) onDismiss()
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

private suspend fun exportRecordingsVaultToUri(
    appContext: Context,
    recordings: List<CallRecordingEntity>,
    destinationUri: Uri,
    passphrase: CharArray
): Result<Int> = runCatchingCancellable {
    val passphraseCopy = passphrase.copyOf()
    passphrase.fill('\u0000')
    val store = EncryptedRecordingStore(appContext)
    val stagingDir = File(appContext.cacheDir, VAULT_EXPORT_TEMP_DIR_NAME)
    var stagingZip: File? = null
    var stagingEncrypted: File? = null
    try {
        withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            if (!stagingDir.exists() && !stagingDir.mkdirs() && !stagingDir.isDirectory) {
                error("Unable to create export staging directory")
            }
            val token = UUID.randomUUID().toString()
            val zipFile = File(stagingDir, "export_$token.zip").also { stagingZip = it }
            val encryptedFile = File(stagingDir, "export_$token.$VAULT_EXPORT_EXTENSION").also {
                stagingEncrypted = it
            }

            var exportedCount = 0
            val exportedEntities = ArrayList<CallRecordingEntity>(recordings.size)
            val copyBuffer = ByteArray(VAULT_EXPORT_BUFFER_BYTES)

            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile), VAULT_EXPORT_BUFFER_BYTES)).use { zip ->
                recordings.forEach { recording ->
                    coroutineContext.ensureActive()
                    val decryptedResult = store.decryptToTempFile(recording, stagingDir)
                    val tempAudio = decryptedResult.getOrNull() ?: return@forEach
                    try {
                        val entryName = buildVaultAudioEntryName(recording, exportedEntities.size)
                        zip.putNextEntry(ZipEntry(entryName))
                        BufferedInputStream(FileInputStream(tempAudio), VAULT_EXPORT_BUFFER_BYTES).use { input ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(copyBuffer)
                                if (read <= 0) break
                                zip.write(copyBuffer, 0, read)
                            }
                        }
                        zip.closeEntry()
                        exportedEntities.add(recording)
                        exportedCount += 1
                    } finally {
                        EncryptedRecordingStore.wipeFileBlocking(tempAudio)
                    }
                }
                if (exportedCount <= 0) {
                    error("No readable recordings available for export")
                }
                val manifestBytes = encodeRecordingVaultManifestJson(exportedEntities).toByteArray(Charsets.UTF_8)
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifestBytes)
                zip.closeEntry()
            }

            coroutineContext.ensureActive()

            BufferedInputStream(FileInputStream(zipFile), VAULT_EXPORT_BUFFER_BYTES).use { plainIn ->
                BufferedOutputStream(FileOutputStream(encryptedFile), VAULT_EXPORT_BUFFER_BYTES).use { encOut ->
                    PharosVaultStream.encryptStream(
                        input = plainIn,
                        output = encOut,
                        password = passphraseCopy
                    )
                }
            }
            EncryptedRecordingStore.wipeFileBlocking(zipFile)
            stagingZip = null

            coroutineContext.ensureActive()

            SafFileHelper.openTruncatedOutputStream(appContext.contentResolver, destinationUri).use { out ->
                BufferedInputStream(FileInputStream(encryptedFile), VAULT_EXPORT_BUFFER_BYTES).use { encIn ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = encIn.read(copyBuffer)
                        if (read <= 0) break
                        out.write(copyBuffer, 0, read)
                    }
                }
                out.flush()
            }
            exportedCount
        }
    } finally {
        passphraseCopy.fill('\u0000')
        withContext(NonCancellable + Dispatchers.IO) {
            stagingZip?.let { EncryptedRecordingStore.wipeFileBlocking(it) }
            stagingEncrypted?.let { EncryptedRecordingStore.wipeFileBlocking(it) }
        }
    }
}

@Composable
private fun recordingDirectionVisuals(direction: String): Pair<ImageVector, Color> = when {
    direction.equals(DIRECTION_INCOMING, ignoreCase = true) ->
        Icons.AutoMirrored.Rounded.CallReceived to PharosTheme.colors.success
    direction.equals(DIRECTION_OUTGOING, ignoreCase = true) ->
        Icons.AutoMirrored.Rounded.CallMade to MaterialTheme.colorScheme.onSurfaceVariant
    else ->
        Icons.Rounded.Call to MaterialTheme.colorScheme.onSurfaceVariant
}

private fun recordingDirectionLabelRes(direction: String): Int = when {
    direction.equals(DIRECTION_INCOMING, ignoreCase = true) ->
        R.string.recording_player_direction_incoming
    direction.equals(DIRECTION_OUTGOING, ignoreCase = true) ->
        R.string.recording_player_direction_outgoing
    else ->
        R.string.recording_player_direction_call
}

private fun sortLabel(sort: RecordingsSort, isRu: Boolean): String = when (sort) {
    RecordingsSort.NEWEST -> if (isRu) "По дате" else "By date"
    RecordingsSort.LONGEST -> if (isRu) "По длительности" else "By duration"
    RecordingsSort.LARGEST -> if (isRu) "По размеру" else "By size"
}

private fun filterAndSortRecordings(
    recordings: List<CallRecordingEntity>,
    query: String,
    filter: RecordingsFilter,
    sort: RecordingsSort,
    filterPhone: String? = null,
    locale: Locale = Locale.getDefault()
): List<CallRecordingEntity> {
    val trimmedQuery = query.trim()
    val lowercaseQuery = trimmedQuery.lowercase(locale)
    val queryDigits = PhoneNormalizer.searchableDigits(trimmedQuery)
    val trimmedFilterPhone = filterPhone?.trim().orEmpty()
    val filterPhoneLower = trimmedFilterPhone.lowercase(locale)
    val filterPhoneKey = if (trimmedFilterPhone.isNotEmpty()) {
        PhoneNormalizer.canonicalComparisonKey(trimmedFilterPhone)
    } else {
        null
    }
    val filterPhoneDigits = if (trimmedFilterPhone.isNotEmpty()) {
        PhoneNormalizer.searchableDigits(trimmedFilterPhone)
    } else {
        ""
    }

    val filtered = recordings.filter { recording ->
        matchesRecordingPhoneFilter(recording.phoneNumber, filterPhoneKey, filterPhoneDigits, filterPhoneLower) &&
            matchesRecordingFilter(recording, filter) &&
            (trimmedQuery.isEmpty() || matchesRecordingQuery(recording, lowercaseQuery, queryDigits, locale))
    }

    val comparator = when (sort) {
        RecordingsSort.NEWEST ->
            compareByDescending<CallRecordingEntity> { it.startedAtMillis }
                .thenByDescending { it.id }
        RecordingsSort.LONGEST ->
            compareByDescending<CallRecordingEntity> { it.durationMs }
                .thenByDescending { it.startedAtMillis }
                .thenByDescending { it.id }
        RecordingsSort.LARGEST ->
            compareByDescending<CallRecordingEntity> { it.fileSizeBytes }
                .thenByDescending { it.startedAtMillis }
                .thenByDescending { it.id }
    }
    return filtered.sortedWith(comparator)
}

private fun matchesRecordingPhoneFilter(
    recordingPhone: String,
    filterKey: String?,
    filterDigits: String,
    trimmedFilterLower: String
): Boolean {
    if (trimmedFilterLower.isEmpty()) return true
    val recordingKey = PhoneNormalizer.canonicalComparisonKey(recordingPhone)
    if (filterKey != null && recordingKey != null) {
        return recordingKey == filterKey
    }
    val recordingDigits = PhoneNormalizer.searchableDigits(recordingPhone)
    if (filterDigits.isNotEmpty() && recordingDigits.isNotEmpty()) {
        if (recordingDigits == filterDigits) return true
        if (filterDigits.length >= PHONE_CANONICAL_SUFFIX_LENGTH &&
            recordingDigits.length >= PHONE_CANONICAL_SUFFIX_LENGTH
        ) {
            return recordingDigits.takeLast(PHONE_CANONICAL_SUFFIX_LENGTH) ==
                filterDigits.takeLast(PHONE_CANONICAL_SUFFIX_LENGTH)
        }
    }
    return recordingPhone.trim().equals(trimmedFilterLower, ignoreCase = true)
}

private fun matchesRecordingFilter(
    recording: CallRecordingEntity,
    filter: RecordingsFilter
): Boolean = when (filter) {
    RecordingsFilter.ALL -> true
    RecordingsFilter.STARRED -> recording.isStarred
    RecordingsFilter.WITH_NOTES -> recording.note.isNotBlank()
    RecordingsFilter.INCOMING -> recording.direction.equals(DIRECTION_INCOMING, ignoreCase = true)
    RecordingsFilter.OUTGOING -> recording.direction.equals(DIRECTION_OUTGOING, ignoreCase = true)
}

private fun matchesRecordingQuery(
    recording: CallRecordingEntity,
    lowercaseQuery: String,
    queryDigits: String,
    locale: Locale
): Boolean {
    if (recording.contactName.lowercase(locale).contains(lowercaseQuery)) return true
    if (recording.phoneNumber.lowercase(locale).contains(lowercaseQuery)) return true
    if (recording.note.lowercase(locale).contains(lowercaseQuery)) return true
    if (queryDigits.isNotEmpty() && PhoneNormalizer.searchableDigits(recording.phoneNumber).contains(queryDigits)) {
        return true
    }
    return false
}

private fun recordingDisplayTitle(
    recording: CallRecordingEntity,
    unknownLabel: String
): String {
    val name = recording.contactName.trim()
    if (name.isNotEmpty()) return name
    val phone = recording.phoneNumber.trim()
    if (phone.isNotEmpty()) return PhoneNormalizer.format(phone)
    return unknownLabel
}

private fun buildRecordingMeta(
    startedAtMillis: Long,
    durationMs: Long,
    locale: Locale,
    zone: ZoneId,
    today: LocalDate
): String {
    val timeText = formatRecordingTimestamp(startedAtMillis, locale, zone, today)
    val durationText = formatRecordingDuration(durationMs)
    return if (timeText.isEmpty()) durationText else "$timeText · $durationText"
}

private fun formatRecordingDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / MILLIS_PER_SECOND
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}

private fun formatRecordingTimestamp(
    timestampMillis: Long,
    locale: Locale,
    zone: ZoneId,
    today: LocalDate
): String {
    if (timestampMillis <= 0L) return ""
    val zoned = Instant.ofEpochMilli(timestampMillis).atZone(zone)
    val date = zoned.toLocalDate()
    val formatters = recordingFormattersFor(locale)
    val timeText = formatters.time.format(zoned.toLocalTime())
    return when (date) {
        today -> timeText
        today.minusDays(1) -> "${DateTimeFormatters.formatRelativeDay(date, today, locale)}, $timeText"
        else -> {
            val formatter = if (date.year == today.year) formatters.monthDayTime else formatters.fullDate
            formatter.format(zoned)
        }
    }
}

private fun formatStorageSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    val isRu = locale.language.equals("ru", ignoreCase = true)
    val mbUnit = if (isRu) "МБ" else "MB"
    val kbUnit = if (isRu) "КБ" else "KB"
    return when {
        safeBytes >= BYTES_PER_MB -> String.format(
            locale,
            "%.1f %s",
            safeBytes.toDouble() / BYTES_PER_MB,
            mbUnit
        )
        safeBytes >= BYTES_PER_KB -> String.format(
            locale,
            "%.1f %s",
            safeBytes.toDouble() / BYTES_PER_KB,
            kbUnit
        )
        else -> String.format(locale, "%d %s", if (safeBytes == 0L) 0L else 1L, kbUnit)
    }
}
