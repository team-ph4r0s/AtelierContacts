package team.pharos.clock.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import team.pharos.clock.R
import team.pharos.clock.core.ALL_DAYS_MASK
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.core.formatRemainingUntil
import team.pharos.clock.core.generateMathChallenge
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val DEFAULT_MAX_MATH_ANSWER_LENGTH = 8
private const val CHALLENGE_BUTTON_COOLDOWN_MS = 250L
private const val MINUTES_PER_HOUR = 60L
private const val MINUTES_PER_DAY = 24L * MINUTES_PER_HOUR
private const val MAX_RINGTONE_URI_LENGTH = 512
private const val MIN_SNOOZE_MINUTES = 1
private const val MAX_SNOOZE_MINUTES = 60
private const val MIN_GRADUAL_VOLUME_SECONDS = 0
private const val MAX_GRADUAL_VOLUME_SECONDS = 180
private val ALLOWED_RINGTONE_SCHEMES = setOf("content", "android.resource")
private val FORMAT_24H_BY_LOCALE = ConcurrentHashMap<Locale, DateTimeFormatter>()
private val FORMAT_12H_BY_LOCALE = ConcurrentHashMap<Locale, DateTimeFormatter>()

internal const val ALARM_ACTION_COOLDOWN_MS = 450L
internal const val ALARM_LARGE_FONT_SCALE_THRESHOLD = 1.3f
internal const val ALARM_TABULAR_NUMBERS = "tnum"
internal const val ALARM_LABEL_MAX_LENGTH = 120

internal val AlarmSurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
internal val AlarmControlShape = RoundedCornerShape(PharosCornerRadius.control)
internal val AlarmChipShape = RoundedCornerShape(PharosCornerRadius.chip)
internal val AlarmHairlineWidth: Dp = 0.5.dp
internal val AlarmBadgeIconSize: Dp = 14.dp

internal val ALARM_SNOOZE_OPTIONS_MINUTES = listOf(5, 10, 15, 20, 30)
internal val ALARM_GRADUAL_VOLUME_OPTIONS_SECONDS = listOf(0, 15, 30, 60)
internal val ALARM_MATH_DIFFICULTIES = listOf(
    DismissMode.MATH_EASY,
    DismissMode.MATH_MEDIUM,
    DismissMode.MATH_HARD
)
internal val ALARM_PREVIEW_CHALLENGE_MODES = listOf(
    DismissMode.MATH_EASY,
    DismissMode.MATH_MEDIUM,
    DismissMode.MATH_HARD,
    DismissMode.SHAKE
)

internal data class NextAlarmSummary(
    val alarm: AlarmItem,
    val triggerEpochMillis: Long,
    val hoursRemaining: Int,
    val minutesRemaining: Int
)

internal enum class AlarmChallengeFeedback {
    NONE,
    CORRECT,
    INCORRECT
}

internal fun alarmIsRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun alarmListItemKey(alarm: AlarmItem, index: Int): String = when {
    alarm.id > 0L -> "alarm:id:${alarm.id}"
    alarm.uid.isNotBlank() -> "alarm:uid:${alarm.uid.trim()}"
    else -> "alarm:idx:$index"
}

internal fun alarmShouldRunDebouncedAction(
    lastTimestampMs: Long?,
    nowElapsedMs: Long,
    cooldownMs: Long = ALARM_ACTION_COOLDOWN_MS
): Boolean {
    if (lastTimestampMs == null || nowElapsedMs < lastTimestampMs) return true
    return (nowElapsedMs - lastTimestampMs) >= cooldownMs.coerceAtLeast(0L)
}

internal fun formatAlarmRingsInBanner(
    hours: Int,
    minutes: Int,
    locale: Locale = Locale.getDefault()
): String {
    val isRu = alarmIsRussianLocale(locale)
    val totalMinutes = hours.coerceAtLeast(0).toLong() * MINUTES_PER_HOUR +
        minutes.coerceAtLeast(0).toLong()
    if (totalMinutes <= 0L) {
        return if (isRu) "Звонок меньше чем через минуту" else "Rings in less than a minute"
    }
    val days = (totalMinutes / MINUTES_PER_DAY).toInt()
    val remHours = ((totalMinutes % MINUTES_PER_DAY) / MINUTES_PER_HOUR).toInt()
    val remMinutes = (totalMinutes % MINUTES_PER_HOUR).toInt()
    val parts = ArrayList<String>(3)
    if (days > 0) parts.add(if (isRu) "$days дн." else "$days d")
    if (remHours > 0) parts.add(if (isRu) "$remHours ч" else "$remHours h")
    if (remMinutes > 0) parts.add(if (isRu) "$remMinutes мин" else "$remMinutes m")
    val prefix = if (isRu) "Звонок через" else "Rings in"
    return "$prefix ${parts.joinToString(separator = " ")}"
}

internal fun computeNextAlarmSummary(
    alarms: List<AlarmItem>,
    nowEpochMillis: Long,
    zone: ZoneId
): NextAlarmSummary? = alarms.asSequence()
    .filter { it.isEnabled }
    .mapNotNull { alarm ->
        val trigger = computeNextTriggerMillis(alarm, nowEpochMillis, zone) ?: return@mapNotNull null
        val (hours, minutes) = formatRemainingUntil(trigger, nowEpochMillis)
        NextAlarmSummary(alarm, trigger, hours, minutes)
    }
    .minByOrNull { it.triggerEpochMillis }

internal fun formatAlarmLocalTime(
    hour: Int,
    minute: Int,
    use24Hour: Boolean,
    locale: Locale = Locale.getDefault()
): String {
    val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    val formatter = if (use24Hour) {
        cachedAlarmFormatter(FORMAT_24H_BY_LOCALE, "HH:mm", locale)
    } else {
        cachedAlarmFormatter(FORMAT_12H_BY_LOCALE, "h:mm a", locale)
    }
    return formatter.format(time)
}

internal fun computeAlarmTargetEpochDay(
    alarm: AlarmItem,
    nowEpochMillis: Long,
    zone: ZoneId
): Long {
    val nextTrigger = computeNextTriggerMillis(alarm.copy(isEnabled = true), nowEpochMillis, zone)
    return Instant.ofEpochMilli(nextTrigger ?: nowEpochMillis)
        .atZone(zone)
        .toLocalDate()
        .toEpochDay()
}

internal fun alarmSanitizeLabel(raw: String): String =
    raw.replace('\r', ' ').replace('\n', ' ').trim().take(ALARM_LABEL_MAX_LENGTH)

internal fun alarmSanitizeRingtoneUri(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed.length > MAX_RINGTONE_URI_LENGTH) return null
    val colonIndex = trimmed.indexOf(':')
    if (colonIndex <= 0) return null
    val scheme = trimmed.substring(0, colonIndex).lowercase(Locale.ROOT)
    return if (scheme in ALLOWED_RINGTONE_SCHEMES) trimmed else null
}

internal fun alarmBuildSnoozeOptions(currentMinutes: Int): List<Int> {
    val normalized = currentMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)
    return if (normalized in ALARM_SNOOZE_OPTIONS_MINUTES) {
        ALARM_SNOOZE_OPTIONS_MINUTES
    } else {
        (ALARM_SNOOZE_OPTIONS_MINUTES + normalized).sorted()
    }
}

internal fun alarmBuildGradualVolumeOptions(currentSeconds: Int): List<Int> {
    val normalized = currentSeconds.coerceIn(MIN_GRADUAL_VOLUME_SECONDS, MAX_GRADUAL_VOLUME_SECONDS)
    return if (normalized in ALARM_GRADUAL_VOLUME_OPTIONS_SECONDS) {
        ALARM_GRADUAL_VOLUME_OPTIONS_SECONDS
    } else {
        (ALARM_GRADUAL_VOLUME_OPTIONS_SECONDS + normalized).sorted()
    }
}

internal fun alarmToggleRepeatDay(mask: Int, dayBit: Int): Int =
    (mask xor dayBit) and ALL_DAYS_MASK

internal fun formatAlarmGradualVolumeHint(
    seconds: Int,
    locale: Locale = Locale.getDefault()
): String {
    val isRu = alarmIsRussianLocale(locale)
    val safeSeconds = seconds.coerceAtLeast(0)
    return if (safeSeconds == 0) {
        if (isRu) "Сигнал сразу на полной громкости" else "Starts at full alarm volume"
    } else if (isRu) {
        "Громкость плавно нарастает за $safeSeconds с"
    } else {
        "Rises gently over $safeSeconds s"
    }
}

internal fun alarmBuildEditedDraft(
    initialAlarm: AlarmItem,
    hour: Int,
    minute: Int,
    label: String,
    repeatDaysMask: Int,
    snoozeMinutes: Int,
    gradualVolumeSeconds: Int,
    dismissMode: DismissMode,
    vibrate: Boolean,
    ringtoneUri: String?,
    fallbackUid: String = UUID.randomUUID().toString()
): AlarmItem {
    val safeHour = hour.coerceIn(0, 23)
    val safeMinute = minute.coerceIn(0, 59)
    val safeMask = repeatDaysMask and ALL_DAYS_MASK
    val isExistingAlarm = initialAlarm.id > 0L
    val scheduleChanged = initialAlarm.hour != safeHour ||
        initialAlarm.minute != safeMinute ||
        (initialAlarm.repeatDaysMask and ALL_DAYS_MASK) != safeMask

    return initialAlarm.copy(
        uid = initialAlarm.uid.trim().ifBlank { fallbackUid },
        hour = safeHour,
        minute = safeMinute,
        label = alarmSanitizeLabel(label),
        repeatDaysMask = safeMask,
        isEnabled = if (isExistingAlarm) initialAlarm.isEnabled else true,
        vibrate = vibrate,
        gradualVolumeSeconds = gradualVolumeSeconds.coerceIn(MIN_GRADUAL_VOLUME_SECONDS, MAX_GRADUAL_VOLUME_SECONDS),
        snoozeMinutes = snoozeMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES),
        dismissMode = dismissMode,
        skipNextTriggerEpochMillis = if (scheduleChanged) null else initialAlarm.skipNextTriggerEpochMillis,
        ringtoneUri = alarmSanitizeRingtoneUri(ringtoneUri)
    )
}

internal fun alarmNormalizePreviewMode(mode: DismissMode): DismissMode = when (mode) {
    DismissMode.MATH_EASY,
    DismissMode.MATH_MEDIUM,
    DismissMode.MATH_HARD,
    DismissMode.SHAKE -> mode
    DismissMode.NONE -> DismissMode.MATH_EASY
}

internal fun alarmSanitizeMathAnswerInput(
    raw: String,
    maxLength: Int = DEFAULT_MAX_MATH_ANSWER_LENGTH
): String {
    val safeLimit = maxLength.coerceAtLeast(1)
    val builder = StringBuilder(safeLimit)
    for (ch in raw) {
        if (builder.length >= safeLimit) break
        when {
            ch == '-' && builder.isEmpty() -> builder.append(ch)
            ch.isDigit() -> builder.append(ch)
        }
    }
    return builder.toString()
}

internal fun alarmEvaluateMathAnswer(
    input: String,
    expectedAnswer: Int
): AlarmChallengeFeedback {
    val parsed = input.trim().toIntOrNull()
    return if (parsed != null && parsed == expectedAnswer) {
        AlarmChallengeFeedback.CORRECT
    } else {
        AlarmChallengeFeedback.INCORRECT
    }
}

private fun cachedAlarmFormatter(
    cache: ConcurrentHashMap<Locale, DateTimeFormatter>,
    pattern: String,
    locale: Locale
): DateTimeFormatter {
    cache[locale]?.let { return it }
    val created = DateTimeFormatter.ofPattern(pattern, locale)
    return cache.putIfAbsent(locale, created) ?: created
}

@Composable
internal fun alarmFilterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = PharosTheme.colors.accentSoft,
    selectedLabelColor = PharosTheme.colors.accentInk
)

@Composable
internal fun alarmDismissModeLabel(mode: DismissMode): String = when (mode) {
    DismissMode.NONE -> stringResource(R.string.clock_dismiss_none)
    DismissMode.MATH_EASY -> stringResource(R.string.clock_dismiss_math_easy)
    DismissMode.MATH_MEDIUM -> stringResource(R.string.clock_dismiss_math_medium)
    DismissMode.MATH_HARD -> stringResource(R.string.clock_dismiss_math_hard)
    DismissMode.SHAKE -> stringResource(R.string.clock_dismiss_shake)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlarmChallengePreviewDialog(
    initialMode: DismissMode = DismissMode.MATH_EASY,
    onDismiss: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val isRu = alarmIsRussianLocale(locale)

    var mode by remember(initialMode) { mutableStateOf(alarmNormalizePreviewMode(initialMode)) }
    var seed by remember { mutableLongStateOf(System.nanoTime()) }
    var answerText by remember(mode, seed) { mutableStateOf("") }
    var feedbackState by remember(mode, seed) { mutableStateOf(AlarmChallengeFeedback.NONE) }
    var solvedCount by remember { mutableIntStateOf(0) }
    var lastCheckAtMs by remember { mutableLongStateOf(0L) }
    var lastRefreshAtMs by remember { mutableLongStateOf(0L) }

    val challenge = remember(mode, seed) {
        if (mode == DismissMode.SHAKE) null else generateMathChallenge(mode, seed)
    }

    val checkAnswer: () -> Unit = {
        val currentChallenge = challenge
        val now = SystemClock.elapsedRealtime()
        if (currentChallenge != null &&
            alarmShouldRunDebouncedAction(lastCheckAtMs.takeIf { it > 0L }, now, CHALLENGE_BUTTON_COOLDOWN_MS)
        ) {
            lastCheckAtMs = now
            val nextFeedback = alarmEvaluateMathAnswer(answerText, currentChallenge.answer)
            if (nextFeedback == AlarmChallengeFeedback.CORRECT) {
                haptics.confirm()
                if (feedbackState != AlarmChallengeFeedback.CORRECT) solvedCount++
            } else {
                haptics.warning()
            }
            feedbackState = nextFeedback
        }
    }

    val refreshProblem: () -> Unit = {
        val now = SystemClock.elapsedRealtime()
        if (alarmShouldRunDebouncedAction(lastRefreshAtMs.takeIf { it > 0L }, now, CHALLENGE_BUTTON_COOLDOWN_MS)) {
            lastRefreshAtMs = now
            haptics.tick()
            seed = System.nanoTime()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.clock_math_tester_title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    ALARM_PREVIEW_CHALLENGE_MODES.forEach { option ->
                        FilterChip(
                            selected = mode == option,
                            onClick = {
                                haptics.tick()
                                mode = option
                            },
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                            label = { Text(alarmDismissModeLabel(option), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            colors = alarmFilterChipColors()
                        )
                    }
                }

                if (mode == DismissMode.SHAKE) {
                    ShakeChallengePreviewCard(isRu = isRu)
                } else if (challenge != null) {
                    MathChallengePreviewSection(
                        prompt = challenge.prompt,
                        answerText = answerText,
                        feedbackState = feedbackState,
                        solvedCount = solvedCount,
                        isRu = isRu,
                        onAnswerChange = { raw ->
                            answerText = alarmSanitizeMathAnswerInput(raw)
                            if (feedbackState != AlarmChallengeFeedback.NONE) {
                                feedbackState = AlarmChallengeFeedback.NONE
                            }
                        },
                        onCheck = checkAnswer,
                        onRefresh = refreshProblem
                    )
                }
            }
        },
        confirmButton = {
            if (mode != DismissMode.SHAKE) {
                Button(
                    onClick = checkAnswer,
                    modifier = Modifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
                ) {
                    Text(stringResource(R.string.clock_math_tester_check), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(R.string.clock_action_close), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

@Composable
private fun MathChallengePreviewSection(
    prompt: String,
    answerText: String,
    feedbackState: AlarmChallengeFeedback,
    solvedCount: Int,
    isRu: Boolean,
    onAnswerChange: (String) -> Unit,
    onCheck: () -> Unit,
    onRefresh: () -> Unit
) {
    val promptSemantics = if (isRu) "Пример: $prompt" else "Math problem: $prompt"

    Surface(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = promptSemantics },
        shape = AlarmControlShape,
        color = PharosTheme.colors.surfaceSubtle
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = "$prompt = ?",
                style = PharosTextStyles.tabularNumberLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = ALARM_TABULAR_NUMBERS
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRefresh, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.clock_math_tester_new),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    OutlinedTextField(
        value = answerText,
        onValueChange = onAnswerChange,
        label = { Text(stringResource(R.string.clock_math_tester_answer_label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onCheck() }),
        isError = feedbackState == AlarmChallengeFeedback.INCORRECT,
        supportingText = when (feedbackState) {
            AlarmChallengeFeedback.CORRECT -> {
                { Text(stringResource(R.string.clock_math_tester_correct), color = PharosTheme.colors.success, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            AlarmChallengeFeedback.INCORRECT -> {
                { Text(stringResource(R.string.clock_math_tester_incorrect), color = PharosTheme.colors.danger, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            AlarmChallengeFeedback.NONE -> null
        },
        shape = AlarmControlShape,
        modifier = Modifier.fillMaxWidth()
    )

    if (solvedCount > 0) {
        Text(
            text = if (isRu) "Решено подряд: $solvedCount" else "Solved in preview: $solvedCount",
            style = PharosTextStyles.tabularNumberCaption.copy(fontFeatureSettings = ALARM_TABULAR_NUMBERS),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ShakeChallengePreviewCard(isRu: Boolean) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = AlarmControlShape, color = PharosTheme.colors.surfaceSubtle) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.md),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(Icons.Rounded.Vibration, contentDescription = null, tint = PharosTheme.colors.accentInk, modifier = Modifier.size(22.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(
                    text = if (isRu) "Встряхните телефон 5 раз" else "Shake phone 5 times",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isRu) {
                        "Во время звонка встряхивания отключат будильник. Если датчик недоступен, через 15 с появится кнопка ручного выключения."
                    } else {
                        "While ringing, shake your device to dismiss the alarm. If no motion sensor is available, manual dismiss unlocks after 15 s."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
