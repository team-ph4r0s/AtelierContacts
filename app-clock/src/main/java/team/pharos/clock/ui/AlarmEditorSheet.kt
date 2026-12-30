package team.pharos.clock.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.core.os.ConfigurationCompat
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.clock.R
import team.pharos.clock.core.ALL_DAYS_MASK
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.FRI_BIT
import team.pharos.clock.core.MON_BIT
import team.pharos.clock.core.SAT_BIT
import team.pharos.clock.core.SUN_BIT
import team.pharos.clock.core.THU_BIT
import team.pharos.clock.core.TUE_BIT
import team.pharos.clock.core.WED_BIT
import team.pharos.clock.core.WEEKDAYS_MASK
import team.pharos.clock.core.WEEKENDS_MASK
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.core.formatRemainingUntil
import team.pharos.clock.core.formatRepeatSummary
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val ALARM_DAY_BITS_ORDER = listOf(MON_BIT, TUE_BIT, WED_BIT, THU_BIT, FRI_BIT, SAT_BIT, SUN_BIT)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AlarmEditorSheet(
    initialAlarm: AlarmItem,
    defaultSnoozeMinutes: Int,
    defaultGradualVolumeSeconds: Int,
    use24Hour: Boolean,
    nowEpochMillis: Long,
    systemZone: ZoneId,
    onDismiss: () -> Unit,
    onSave: (AlarmItem) -> Unit,
    onDelete: (() -> Unit)?,
    onOpenChallengePreview: (DismissMode) -> Unit,
    createCalendarEventLabel: String,
    createNoteLabel: String,
    onCreateCalendarEvent: (AlarmItem) -> Unit,
    onCreateNote: (AlarmItem) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val isRu = alarmIsRussianLocale(locale)
    val isLargeFontScale = LocalDensity.current.fontScale >= ALARM_LARGE_FONT_SCALE_THRESHOLD
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val timePickerState = rememberTimePickerState(
        initialHour = initialAlarm.hour.coerceIn(0, 23),
        initialMinute = initialAlarm.minute.coerceIn(0, 59),
        is24Hour = use24Hour
    )

    var useKeyboardInput by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(false) }
    var label by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(initialAlarm.label) }
    var repeatDaysMask by remember(initialAlarm.id, initialAlarm.uid) {
        mutableIntStateOf(initialAlarm.repeatDaysMask and ALL_DAYS_MASK)
    }
    var snoozeMinutes by remember(initialAlarm.id, initialAlarm.uid) {
        mutableIntStateOf(if (initialAlarm.id > 0L) initialAlarm.snoozeMinutes else defaultSnoozeMinutes)
    }
    var gradualVolumeSeconds by remember(initialAlarm.id, initialAlarm.uid) {
        mutableIntStateOf(if (initialAlarm.id > 0L) initialAlarm.gradualVolumeSeconds else defaultGradualVolumeSeconds)
    }
    var dismissMode by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(initialAlarm.dismissMode) }
    var vibrate by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(initialAlarm.vibrate) }
    var ringtoneUri by remember(initialAlarm.id, initialAlarm.uid) {
        mutableStateOf(alarmSanitizeRingtoneUri(initialAlarm.ringtoneUri))
    }
    var ringtoneTitle by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf<String?>(null) }
    var actionCommitted by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(false) }

    LaunchedEffect(ringtoneUri, context, locale) {
        val currentUri = ringtoneUri
        ringtoneTitle = if (currentUri == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    RingtoneManager.getRingtone(context, currentUri.toUri())
                        ?.getTitle(context)?.trim()?.takeIf { it.isNotEmpty() }
                }.getOrNull()
            }
        }
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val pickedUri = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            val defaultUri = runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) }.getOrNull()
            ringtoneUri = if (pickedUri == null || pickedUri == defaultUri) null else alarmSanitizeRingtoneUri(pickedUri.toString())
        }
    }

    val snoozeOptions = remember(snoozeMinutes) { alarmBuildSnoozeOptions(snoozeMinutes) }
    val gradualOptions = remember(gradualVolumeSeconds) { alarmBuildGradualVolumeOptions(gradualVolumeSeconds) }
    val previewBannerText = remember(
        timePickerState.hour,
        timePickerState.minute,
        repeatDaysMask,
        nowEpochMillis,
        systemZone,
        locale
    ) {
        val probe = AlarmItem(
            uid = "editor_preview",
            hour = timePickerState.hour,
            minute = timePickerState.minute,
            repeatDaysMask = repeatDaysMask,
            isEnabled = true
        )
        computeNextTriggerMillis(probe, nowEpochMillis, systemZone)?.let { trigger ->
            val (hours, minutes) = formatRemainingUntil(trigger, nowEpochMillis)
            formatAlarmRingsInBanner(hours, minutes, locale)
        }
    }
    val gradualVolumeHint = remember(gradualVolumeSeconds, locale) {
        formatAlarmGradualVolumeHint(gradualVolumeSeconds, locale)
    }

    val buildDraftAlarm: () -> AlarmItem = {
        alarmBuildEditedDraft(
            initialAlarm = initialAlarm,
            hour = timePickerState.hour,
            minute = timePickerState.minute,
            label = label,
            repeatDaysMask = repeatDaysMask,
            snoozeMinutes = snoozeMinutes,
            gradualVolumeSeconds = gradualVolumeSeconds,
            dismissMode = dismissMode,
            vibrate = vibrate,
            ringtoneUri = ringtoneUri
        )
    }

    val commitSave: () -> Unit = {
        if (!actionCommitted) {
            actionCommitted = true
            onSave(buildDraftAlarm())
        }
    }
    val commitDelete: (() -> Unit)? = onDelete?.let { deleteCallback ->
        {
            if (!actionCommitted) {
                actionCommitted = true
                deleteCallback()
            }
        }
    }

    val openSoundPicker: () -> Unit = {
        haptics.tick()
        val existingUri = ringtoneUri?.let { runCatching { it.toUri() }.getOrNull() }
            ?: runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) }.getOrNull()
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, if (isRu) "Звук будильника" else "Alarm sound")
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
        }
        val pickerUnavailable = if (isRu) "Не удалось открыть выбор мелодии" else "Could not open sound picker"
        try {
            ringtonePickerLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            onShowMessage(pickerUnavailable)
        } catch (_: SecurityException) {
            onShowMessage(pickerUnavailable)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal)
                .padding(bottom = PharosSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(if (initialAlarm.id > 0L) R.string.clock_editor_title_edit else R.string.clock_editor_title_new),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clock_action_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (previewBannerText != null) {
                AlarmEditorSchedulePreviewBar(
                    previewText = previewBannerText,
                    useKeyboardInput = useKeyboardInput,
                    isRu = isRu,
                    onToggleInputMode = {
                        haptics.tick()
                        useKeyboardInput = !useKeyboardInput
                    }
                )
            }

            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (useKeyboardInput) TimeInput(state = timePickerState) else TimePicker(state = timePickerState)
            }

            OutlinedTextField(
                value = label,
                onValueChange = { label = it.take(ALARM_LABEL_MAX_LENGTH) },
                label = { Text(stringResource(R.string.clock_editor_label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                placeholder = { Text(stringResource(R.string.clock_editor_label_placeholder), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                trailingIcon = if (label.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = {
                                haptics.tick()
                                label = ""
                            },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = if (isRu) "Очистить название" else "Clear label",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = false,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
                shape = AlarmControlShape
            )

            AlarmRepeatDaysSection(
                repeatDaysMask = repeatDaysMask,
                isRu = isRu,
                onToggleDay = { bit ->
                    haptics.tick()
                    repeatDaysMask = alarmToggleRepeatDay(repeatDaysMask, bit)
                },
                onSelectPreset = { presetMask ->
                    haptics.tick()
                    repeatDaysMask = presetMask
                }
            )

            AlarmSoundAndVibrateSection(
                ringtoneTitle = ringtoneTitle,
                vibrate = vibrate,
                isRu = isRu,
                onPickSound = openSoundPicker,
                onToggleVibrate = { enabled ->
                    haptics.tick()
                    vibrate = enabled
                }
            )

            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.clock_editor_gradual_volume),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = gradualVolumeHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    gradualOptions.forEach { seconds ->
                        val chipLabel = if (seconds == 0) {
                            stringResource(R.string.clock_option_off)
                        } else {
                            stringResource(R.string.clock_seconds_short, seconds)
                        }
                        AlarmPresetFilterChip(chipLabel, gradualVolumeSeconds == seconds) {
                            haptics.tick()
                            gradualVolumeSeconds = seconds
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                Text(
                    text = stringResource(R.string.clock_editor_snooze),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    snoozeOptions.forEach { minutes ->
                        AlarmPresetFilterChip(stringResource(R.string.clock_minutes_short, minutes), snoozeMinutes == minutes) {
                            haptics.tick()
                            snoozeMinutes = minutes
                        }
                    }
                }
            }

            AlarmDismissChallengeSection(
                dismissMode = dismissMode,
                isLargeFontScale = isLargeFontScale,
                onSelectMode = { mode ->
                    haptics.tick()
                    dismissMode = mode
                },
                onOpenPreview = {
                    haptics.tick()
                    onOpenChallengePreview(dismissMode)
                }
            )

            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                AlarmInteropShortcutButton(Icons.Rounded.CalendarMonth, createCalendarEventLabel) {
                    onCreateCalendarEvent(buildDraftAlarm())
                }
                AlarmInteropShortcutButton(Icons.AutoMirrored.Rounded.Notes, createNoteLabel) {
                    onCreateNote(buildDraftAlarm())
                }
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xs))

            AlarmEditorActionButtons(
                isLargeFontScale = isLargeFontScale,
                actionCommitted = actionCommitted,
                onSave = commitSave,
                onDelete = commitDelete
            )
        }
    }
}

@Composable
private fun AlarmEditorSchedulePreviewBar(
    previewText: String,
    useKeyboardInput: Boolean,
    isRu: Boolean,
    onToggleInputMode: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = AlarmControlShape, color = PharosTheme.colors.accentSoft) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = PharosSpacing.sm, end = PharosSpacing.xxs, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(Icons.Rounded.Alarm, contentDescription = null, tint = PharosTheme.colors.accentInk, modifier = Modifier.size(18.dp))
            Text(
                text = previewText,
                style = PharosTextStyles.tabularNumberBody.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = ALARM_TABULAR_NUMBERS
                ),
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onToggleInputMode, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                Icon(
                    imageVector = if (useKeyboardInput) Icons.Rounded.Schedule else Icons.Rounded.Keyboard,
                    contentDescription = if (useKeyboardInput) {
                        if (isRu) "Выбор на циферблате" else "Switch to clock dial"
                    } else {
                        if (isRu) "Ввод с клавиатуры" else "Switch to keyboard input"
                    },
                    tint = PharosTheme.colors.accentInk
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmRepeatDaysSection(
    repeatDaysMask: Int,
    isRu: Boolean,
    onToggleDay: (Int) -> Unit,
    onSelectPreset: (Int) -> Unit
) {
    val dayLabels = listOf(
        stringResource(R.string.clock_day_mon_short),
        stringResource(R.string.clock_day_tue_short),
        stringResource(R.string.clock_day_wed_short),
        stringResource(R.string.clock_day_thu_short),
        stringResource(R.string.clock_day_fri_short),
        stringResource(R.string.clock_day_sat_short),
        stringResource(R.string.clock_day_sun_short)
    )
    val repeatSummary = remember(repeatDaysMask, isRu) { formatRepeatSummary(repeatDaysMask, isRu) }

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.clock_editor_repeat),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = repeatSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            ALARM_DAY_BITS_ORDER.forEachIndexed { index, bit ->
                val selected = (repeatDaysMask and bit) != 0
                val dayLabel = dayLabels[index]
                Box(
                    modifier = Modifier
                        .defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
                        .clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.primary else PharosTheme.colors.surfaceSubtle)
                        .semantics { contentDescription = dayLabel }
                        .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggleDay(bit) })
                        .padding(horizontal = PharosSpacing.xxs),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            AlarmPresetFilterChip(stringResource(R.string.clock_editor_repeat_once), repeatDaysMask == 0) { onSelectPreset(0) }
            AlarmPresetFilterChip(stringResource(R.string.clock_editor_repeat_weekdays), repeatDaysMask == WEEKDAYS_MASK) { onSelectPreset(WEEKDAYS_MASK) }
            AlarmPresetFilterChip(if (isRu) "По выходным" else "Weekends", repeatDaysMask == WEEKENDS_MASK) { onSelectPreset(WEEKENDS_MASK) }
            AlarmPresetFilterChip(stringResource(R.string.clock_editor_repeat_everyday), repeatDaysMask == ALL_DAYS_MASK) { onSelectPreset(ALL_DAYS_MASK) }
        }
    }
}

@Composable
private fun AlarmSoundAndVibrateSection(
    ringtoneTitle: String?,
    vibrate: Boolean,
    isRu: Boolean,
    onPickSound: () -> Unit,
    onToggleVibrate: (Boolean) -> Unit
) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = AlarmControlShape, color = PharosTheme.colors.surfaceSubtle) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .clip(AlarmControlShape)
                    .clickable(role = Role.Button, onClick = onPickSound)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (isRu) "Мелодия" else "Sound", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = ringtoneTitle ?: if (isRu) "Звук будильника по умолчанию" else "Default alarm sound",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .clip(AlarmControlShape)
                    .toggleable(value = vibrate, role = Role.Switch, onValueChange = onToggleVibrate)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.clock_editor_vibrate),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Switch(checked = vibrate, onCheckedChange = null)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmDismissChallengeSection(
    dismissMode: DismissMode,
    isLargeFontScale: Boolean,
    onSelectMode: (DismissMode) -> Unit,
    onOpenPreview: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
        val previewAction: @Composable () -> Unit = {
            TextButton(
                onClick = onOpenPreview,
                modifier = Modifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.clock_alarms_test_math),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        val titleText = stringResource(R.string.clock_editor_dismiss_mode)
        if (isLargeFontScale) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(titleText, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                previewAction()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(titleText, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                previewAction()
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            DismissMode.entries.forEach { mode ->
                AlarmPresetFilterChip(alarmDismissModeLabel(mode), dismissMode == mode) { onSelectMode(mode) }
            }
        }
    }
}

@Composable
private fun AlarmInteropShortcutButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
        shape = AlarmControlShape
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AlarmPresetFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        colors = alarmFilterChipColors()
    )
}

@Composable
private fun AlarmEditorActionButtons(
    isLargeFontScale: Boolean,
    actionCommitted: Boolean,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val dangerColor = PharosTheme.colors.danger
    val dangerBorder = remember(dangerColor) { BorderStroke(1.dp, dangerColor.copy(alpha = 0.5f)) }

    val saveButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        Button(
            onClick = onSave,
            enabled = !actionCommitted,
            modifier = buttonModifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
            shape = AlarmControlShape
        ) {
            Text(stringResource(R.string.clock_action_save), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    val deleteButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        if (onDelete != null) {
            OutlinedButton(
                onClick = onDelete,
                enabled = !actionCommitted,
                modifier = buttonModifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                shape = AlarmControlShape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = dangerColor),
                border = dangerBorder
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.clock_action_delete), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    if (isLargeFontScale) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            saveButton(Modifier.fillMaxWidth())
            deleteButton(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
            deleteButton(Modifier)
            saveButton(Modifier.weight(1f))
        }
    }
}
