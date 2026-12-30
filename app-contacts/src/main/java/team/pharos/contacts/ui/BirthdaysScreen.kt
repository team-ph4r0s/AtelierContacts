package team.pharos.contacts.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.CalendarContract
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.R
import team.pharos.contacts.data.BirthdayBucket
import team.pharos.contacts.data.BirthdaysHelper
import team.pharos.contacts.data.UpcomingBirthday
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.interop.PharosInteropRouter

internal const val BIRTHDAYS_MIN_TOUCH_TARGET_DP = 48
internal const val BIRTHDAY_UPCOMING_MAX_DAYS = 30
internal const val BIRTHDAY_MONTHS_THRESHOLD_DAYS = 60
internal const val CONTENT_TYPE_BIRTHDAY_SYNC_ACTION = "birthday_sync_action"
internal const val CONTENT_TYPE_BIRTHDAY_GROUP_HEADER = "birthday_group_header"
internal const val CONTENT_TYPE_BIRTHDAY_ROW = "birthday_row"

private val BirthdayAvatarSize = 42.dp
private val RowSlotSpacing = 14.dp
private val BirthdayDividerIndent = PharosSpacing.md
private val SyncIconSize = 22.dp
private val ChevronSize = 20.dp
private val ActionIconSize = 18.dp
private val GroupedBorderWidth = 0.5.dp
private val ActionButtonShape = RoundedCornerShape(PharosCornerRadius.control)
private val TodayBadgeShape = RoundedCornerShape(PharosCornerRadius.chip)
private val FullCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val TopCardShape = RoundedCornerShape(
    topStart = PharosCornerRadius.surface,
    topEnd = PharosCornerRadius.surface
)
private val BottomCardShape = RoundedCornerShape(
    bottomStart = PharosCornerRadius.surface,
    bottomEnd = PharosCornerRadius.surface
)
private const val MAX_PLAUSIBLE_AGE_YEARS = 120
private const val ACTION_COOLDOWN_MS = 650L
private const val DISABLED_ACTION_ALPHA = 0.42f
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val CALENDAR_RRULE_YEARLY = "FREQ=YEARLY"
private const val DEFAULT_BIRTHDAY_TITLE = "Birthday"

internal enum class BirthdayDisplayGroup {
    TODAY,
    UPCOMING,
    LATER
}

internal enum class BirthdayCountdownKind {
    TODAY,
    TOMORROW,
    DAYS,
    MONTHS
}

internal data class BirthdayCountdown(
    val kind: BirthdayCountdownKind,
    val value: Int
)

internal data class BirthdayGroupSection(
    val group: BirthdayDisplayGroup,
    val items: List<UpcomingBirthday>
)

internal enum class BirthdayQuickAction {
    CALL,
    SMS,
    OPEN_CONTACT,
    ADD_TO_CALENDAR
}

internal data class BirthdayQuickActionState(
    val action: BirthdayQuickAction,
    val enabled: Boolean
)

internal fun birthdayDisplayGroupFor(daysUntil: Int): BirthdayDisplayGroup = when {
    daysUntil <= 0 -> BirthdayDisplayGroup.TODAY
    daysUntil <= BIRTHDAY_UPCOMING_MAX_DAYS -> BirthdayDisplayGroup.UPCOMING
    else -> BirthdayDisplayGroup.LATER
}

internal fun birthdayDisplayGroupFor(bucket: BirthdayBucket): BirthdayDisplayGroup = when (bucket) {
    BirthdayBucket.TODAY -> BirthdayDisplayGroup.TODAY
    BirthdayBucket.THIS_WEEK, BirthdayBucket.THIS_MONTH -> BirthdayDisplayGroup.UPCOMING
    BirthdayBucket.LATER -> BirthdayDisplayGroup.LATER
}

internal fun groupUpcomingBirthdays(
    upcoming: List<UpcomingBirthday>
): List<BirthdayGroupSection> {
    if (upcoming.isEmpty()) return emptyList()
    val byGroup = upcoming.groupBy { birthdayDisplayGroupFor(it.daysUntil) }
    return BirthdayDisplayGroup.entries.mapNotNull { group ->
        val items = byGroup[group]
        if (items.isNullOrEmpty()) null else BirthdayGroupSection(group = group, items = items)
    }
}

internal fun classifyBirthdayCountdown(daysUntil: Int): BirthdayCountdown = when {
    daysUntil <= 0 -> BirthdayCountdown(BirthdayCountdownKind.TODAY, 0)
    daysUntil == 1 -> BirthdayCountdown(BirthdayCountdownKind.TOMORROW, 1)
    daysUntil < BIRTHDAY_MONTHS_THRESHOLD_DAYS -> BirthdayCountdown(BirthdayCountdownKind.DAYS, daysUntil)
    else -> BirthdayCountdown(
        kind = BirthdayCountdownKind.MONTHS,
        value = ((daysUntil + 15) / 30).coerceIn(2, 12)
    )
}

internal fun buildBirthdayQuickActionStates(hasPhone: Boolean): List<BirthdayQuickActionState> =
    listOf(
        BirthdayQuickActionState(BirthdayQuickAction.CALL, enabled = hasPhone),
        BirthdayQuickActionState(BirthdayQuickAction.SMS, enabled = hasPhone),
        BirthdayQuickActionState(BirthdayQuickAction.OPEN_CONTACT, enabled = true),
        BirthdayQuickActionState(BirthdayQuickAction.ADD_TO_CALENDAR, enabled = true)
    )

internal fun birthdayRowItemKey(
    group: BirthdayDisplayGroup,
    contactId: Long,
    index: Int
): String = if (contactId > 0L) {
    "birthday_${group.name}_$contactId"
} else {
    "birthday_${group.name}_idx_$index"
}

internal fun formatBirthdayPrimaryPhone(contact: ContactRecord): String? {
    val raw = resolvePrimaryPhone(contact) ?: return null
    return PhoneNormalizer.format(raw).takeIf(String::isNotBlank)
}

internal fun birthdayCalendarEventBoundsUtc(date: LocalDate): Pair<Long, Long> {
    val startUtcMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val endUtcMillis = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    return startUtcMillis to endUtcMillis
}

@Composable
fun BirthdaysScreen(
    contacts: List<ContactRecord>,
    onContactClick: (ContactRecord) -> Unit,
    onCallClick: (String) -> Unit,
    onSmsClick: (String) -> Unit,
    onSyncToCalendar: () -> Unit,
    modifier: Modifier = Modifier,
    onAddToCalendar: ((UpcomingBirthday) -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val isRussian = locale.language == "ru"
    var today by remember { mutableStateOf(LocalDate.now()) }
    var lastActionAtMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowDate = LocalDate.now()
                if (nowDate != today) {
                    today = nowDate
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val upcoming = remember(contacts, today) {
        BirthdaysHelper.computeUpcoming(contacts, today)
    }
    val grouped = remember(upcoming) {
        groupUpcomingBirthdays(upcoming)
    }

    if (grouped.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            PharosEmptyState(
                icon = Icons.Rounded.Cake,
                title = stringResource(R.string.birthdays_empty_title),
                description = stringResource(R.string.birthdays_empty_desc)
            )
        }
        return
    }

    val dateFormatter = remember(locale) {
        DateTimeFormatter.ofPattern("d MMMM", locale)
    }
    val unnamedLabel = stringResource(R.string.contacts_unnamed)
    val birthdayEventPrefix = stringResource(R.string.detail_section_birthday)
    val syncCalendarLabel = stringResource(R.string.birthdays_sync_calendar)
    val syncCalendarSubtitle = remember(upcoming.size, isRussian) {
        if (isRussian) {
            "Добавить все даты рождения (${upcoming.size})"
        } else {
            "Add all birthdays (${upcoming.size})"
        }
    }
    val todayTitle = stringResource(R.string.birthdays_bucket_today)
    val upcomingTitle = if (isRussian) "Ближайшие" else "Upcoming"
    val laterTitle = stringResource(R.string.birthdays_bucket_later)

    val runGuardedAction: (() -> Unit) -> Unit = { action ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionAtMs >= ACTION_COOLDOWN_MS) {
            lastActionAtMs = now
            haptics.tick()
            action()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            horizontal = PharosSpacing.screenHorizontal,
            vertical = PharosSpacing.md
        )
    ) {
        item(
            key = "birthdays_sync_action",
            contentType = CONTENT_TYPE_BIRTHDAY_SYNC_ACTION
        ) {
            PharosGroupedSection {
                PharosListRow(
                    title = syncCalendarLabel,
                    subtitle = syncCalendarSubtitle,
                    subtitleMaxLines = 2,
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.CalendarToday,
                            contentDescription = null,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(SyncIconSize)
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(ChevronSize)
                        )
                    },
                    onClick = { runGuardedAction(onSyncToCalendar) }
                )
            }
        }

        grouped.forEach { section ->
            val headerTitle = when (section.group) {
                BirthdayDisplayGroup.TODAY -> todayTitle
                BirthdayDisplayGroup.UPCOMING -> upcomingTitle
                BirthdayDisplayGroup.LATER -> laterTitle
            }
            item(
                key = "group_header_${section.group.name}",
                contentType = CONTENT_TYPE_BIRTHDAY_GROUP_HEADER
            ) {
                Spacer(modifier = Modifier.height(PharosSpacing.lg))
                PharosSectionHeader(title = headerTitle)
            }

            itemsIndexed(
                items = section.items,
                key = { index, birthday -> birthdayRowItemKey(section.group, birthday.contact.id, index) },
                contentType = { _, _ -> CONTENT_TYPE_BIRTHDAY_ROW }
            ) { index, birthday ->
                val isFirst = index == 0
                val isLast = index == section.items.lastIndex
                BirthdayGroupedItemSurface(isFirst = isFirst, isLast = isLast) {
                    UpcomingBirthdayRow(
                        item = birthday,
                        today = today,
                        dateFormatter = dateFormatter,
                        unnamedLabel = unnamedLabel,
                        isRussian = isRussian,
                        onContactClick = {
                            runGuardedAction { onContactClick(birthday.contact) }
                        },
                        onCallClick = { phone ->
                            runGuardedAction { onCallClick(phone) }
                        },
                        onSmsClick = { phone ->
                            runGuardedAction { onSmsClick(phone) }
                        },
                        onAddToCalendarClick = {
                            runGuardedAction {
                                if (onAddToCalendar != null) {
                                    onAddToCalendar(birthday)
                                } else {
                                    val contactName = birthday.contact.displayName.trim().ifBlank { unnamedLabel }
                                    val eventTitle = "$birthdayEventPrefix: $contactName"
                                    val launched = launchAddBirthdayToCalendar(
                                        context = context,
                                        title = eventTitle,
                                        date = birthday.nextDate
                                    )
                                    if (!launched) {
                                        onSyncToCalendar()
                                    }
                                }
                            }
                        }
                    )
                    if (!isLast) {
                        PharosInsetDivider(startIndent = BirthdayDividerIndent)
                    }
                }
            }
        }
    }
}

@Composable
private fun BirthdayGroupedItemSurface(
    isFirst: Boolean,
    isLast: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = PharosTheme.colors
    val isDark = colors.isDark
    val hairline = colors.hairline
    val itemShape = remember(isFirst, isLast) {
        when {
            isFirst && isLast -> FullCardShape
            isFirst -> TopCardShape
            isLast -> BottomCardShape
            else -> RectangleShape
        }
    }
    val borderModifier = if (isDark) {
        Modifier
    } else if (isFirst && isLast) {
        Modifier.border(GroupedBorderWidth, hairline, itemShape)
    } else {
        Modifier
            .clipToBounds()
            .drawWithContent {
                drawContent()
                val strokePx = GroupedBorderWidth.toPx()
                val halfStroke = strokePx / 2f
                val cornerPx = PharosCornerRadius.surface.toPx()
                when {
                    isFirst -> drawRoundRect(
                        color = hairline,
                        topLeft = Offset(halfStroke, halfStroke),
                        size = Size(size.width - strokePx, size.height + cornerPx),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = strokePx)
                    )
                    isLast -> drawRoundRect(
                        color = hairline,
                        topLeft = Offset(halfStroke, -cornerPx),
                        size = Size(size.width - strokePx, size.height + cornerPx - halfStroke),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = strokePx)
                    )
                    else -> {
                        drawLine(
                            color = hairline,
                            start = Offset(halfStroke, 0f),
                            end = Offset(halfStroke, size.height),
                            strokeWidth = strokePx
                        )
                        drawLine(
                            color = hairline,
                            start = Offset(size.width - halfStroke, 0f),
                            end = Offset(size.width - halfStroke, size.height),
                            strokeWidth = strokePx
                        )
                    }
                }
            }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(borderModifier),
        shape = itemShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun UpcomingBirthdayRow(
    item: UpcomingBirthday,
    today: LocalDate,
    dateFormatter: DateTimeFormatter,
    unnamedLabel: String,
    isRussian: Boolean,
    onContactClick: () -> Unit,
    onCallClick: (String) -> Unit,
    onSmsClick: (String) -> Unit,
    onAddToCalendarClick: () -> Unit
) {
    val displayName = item.contact.displayName.trim().ifBlank { unnamedLabel }
    val photo = rememberContactPhotoBitmap(item.contact.photoUri)
    val primaryPhone = remember(item.contact.phoneEntries, item.contact.phones) {
        resolvePrimaryPhone(item.contact)
    }
    val formattedPrimaryPhone = remember(item.contact.phoneEntries, item.contact.phones) {
        formatBirthdayPrimaryPhone(item.contact)
    }
    val formattedDate = remember(item.nextDate, dateFormatter) {
        dateFormatter.format(item.nextDate)
    }
    val validTurningAge = remember(item.birthYear, item.month, item.day, item.nextDate, today) {
        resolveValidTurningAge(item, today)
    }
    val subtitle = if (validTurningAge != null) {
        "$formattedDate · ${stringResource(R.string.birthdays_turning_age, validTurningAge)}"
    } else {
        formattedDate
    }
    val countdown = remember(item.daysUntil) {
        classifyBirthdayCountdown(item.daysUntil)
    }
    val countdownLabel = formatBirthdayCountdown(countdown, isRussian)
    val isToday = countdown.kind == BirthdayCountdownKind.TODAY
    val actionStates = remember(primaryPhone) {
        buildBirthdayQuickActionStates(hasPhone = primaryPhone != null)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = PharosSpacing.md,
                vertical = PharosSpacing.sm
            ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .clickable(role = Role.Button, onClick = onContactClick),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PharosAvatar(
                name = displayName,
                size = BirthdayAvatarSize,
                photo = photo,
                isStarred = item.contact.favorite
            )

            Spacer(modifier = Modifier.width(RowSlotSpacing))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = PharosTextStyles.tabularNumberBody,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.xs))

            CountdownBadge(
                label = countdownLabel,
                emphasized = isToday
            )
        }

        BirthdayQuickActionsBar(
            actionStates = actionStates,
            displayName = displayName,
            formattedPhone = formattedPrimaryPhone,
            formattedDate = formattedDate,
            isToday = isToday,
            isRussian = isRussian,
            onCall = { primaryPhone?.let(onCallClick) },
            onSms = { primaryPhone?.let(onSmsClick) },
            onOpenContact = onContactClick,
            onAddToCalendar = onAddToCalendarClick
        )
    }
}

@Composable
private fun CountdownBadge(
    label: String,
    emphasized: Boolean
) {
    if (emphasized) {
        Box(
            modifier = Modifier
                .clip(TodayBadgeShape)
                .background(PharosTheme.colors.accentSoft)
                .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Text(
            text = label,
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BirthdayQuickActionsBar(
    actionStates: List<BirthdayQuickActionState>,
    displayName: String,
    formattedPhone: String?,
    formattedDate: String,
    isToday: Boolean,
    isRussian: Boolean,
    onCall: () -> Unit,
    onSms: () -> Unit,
    onOpenContact: () -> Unit,
    onAddToCalendar: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val callLabel = stringResource(R.string.action_call)
    val smsLabel = stringResource(R.string.action_message)
    val openContactLabel = if (isRussian) "Контакт" else "Contact"
    val addToCalendarLabel = if (isRussian) "В календарь" else "Calendar"

    val callDescription = buildPhoneActionDescription(callLabel, displayName, formattedPhone)
    val smsDescription = buildPhoneActionDescription(smsLabel, displayName, formattedPhone)
    val openContactDescription = if (isRussian) {
        "Открыть контакт, $displayName"
    } else {
        "Open contact, $displayName"
    }
    val calendarDescription = if (isRussian) {
        "Добавить в календарь, $displayName, $formattedDate"
    } else {
        "Add to calendar, $displayName, $formattedDate"
    }

    val renderAction: @Composable (BirthdayQuickActionState, Modifier) -> Unit = { state, itemModifier ->
        when (state.action) {
            BirthdayQuickAction.CALL -> BirthdayQuickActionButton(
                icon = Icons.Rounded.Call,
                label = callLabel,
                actionContentDescription = callDescription,
                enabled = state.enabled,
                emphasized = isToday && state.enabled,
                onClick = onCall,
                modifier = itemModifier
            )

            BirthdayQuickAction.SMS -> BirthdayQuickActionButton(
                icon = Icons.Rounded.Sms,
                label = smsLabel,
                actionContentDescription = smsDescription,
                enabled = state.enabled,
                emphasized = false,
                onClick = onSms,
                modifier = itemModifier
            )

            BirthdayQuickAction.OPEN_CONTACT -> BirthdayQuickActionButton(
                icon = Icons.Rounded.PersonOutline,
                label = openContactLabel,
                actionContentDescription = openContactDescription,
                enabled = state.enabled,
                emphasized = false,
                onClick = onOpenContact,
                modifier = itemModifier
            )

            BirthdayQuickAction.ADD_TO_CALENDAR -> BirthdayQuickActionButton(
                icon = Icons.Rounded.Event,
                label = addToCalendarLabel,
                actionContentDescription = calendarDescription,
                enabled = state.enabled,
                emphasized = false,
                onClick = onAddToCalendar,
                modifier = itemModifier
            )
        }
    }

    if (isLargeFontScale) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            actionStates.chunked(2).forEach { rowStates ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    rowStates.forEach { state ->
                        renderAction(state, Modifier.weight(1f))
                    }
                }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            actionStates.forEach { state ->
                renderAction(state, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BirthdayQuickActionButton(
    icon: ImageVector,
    label: String,
    actionContentDescription: String,
    enabled: Boolean,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val containerColor = if (emphasized && enabled) {
        colors.accentSoft
    } else {
        colors.surfaceSubtle
    }
    val iconTint = if (emphasized && enabled) {
        colors.accentInk
    } else if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val labelColor = if (emphasized && enabled) {
        colors.accentInk
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
            .semantics(mergeDescendants = true) {
                contentDescription = actionContentDescription
            }
            .alpha(if (enabled) 1f else DISABLED_ACTION_ALPHA),
        shape = ActionButtonShape,
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.xxs, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(ActionIconSize)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun formatBirthdayCountdown(
    countdown: BirthdayCountdown,
    isRussian: Boolean
): String = when (countdown.kind) {
    BirthdayCountdownKind.TODAY -> stringResource(R.string.birthdays_bucket_today)
    BirthdayCountdownKind.TOMORROW -> stringResource(R.string.birthdays_tomorrow)
    BirthdayCountdownKind.DAYS -> stringResource(R.string.birthdays_in_days, countdown.value)
    BirthdayCountdownKind.MONTHS -> if (isRussian) {
        "Через ${countdown.value} мес."
    } else {
        "In ${countdown.value} mo."
    }
}

private fun buildPhoneActionDescription(
    actionLabel: String,
    displayName: String,
    formattedPhone: String?
): String = if (formattedPhone != null) {
    "$actionLabel, $displayName, $formattedPhone"
} else {
    "$actionLabel, $displayName"
}

private fun launchAddBirthdayToCalendar(
    context: Context,
    title: String,
    date: LocalDate
): Boolean {
    val cleanTitle = title.trim().ifEmpty { DEFAULT_BIRTHDAY_TITLE }
    if (PharosInteropRouter.createCalendarEvent(
            context = context,
            title = cleanTitle,
            epochDay = date.toEpochDay()
        )
    ) {
        return true
    }
    val (startUtcMillis, endUtcMillis) = birthdayCalendarEventBoundsUtc(date)
    val insertIntent = Intent(Intent.ACTION_INSERT).apply {
        data = CalendarContract.Events.CONTENT_URI
        putExtra(CalendarContract.Events.TITLE, cleanTitle)
        putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startUtcMillis)
        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endUtcMillis)
        putExtra(CalendarContract.Events.RRULE, CALENDAR_RRULE_YEARLY)
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return runCatching {
        context.startActivity(insertIntent)
        true
    }.getOrDefault(false)
}

private fun resolveValidTurningAge(item: UpcomingBirthday, today: LocalDate): Int? {
    val birthYear = item.birthYear ?: return null
    val birthDate = runCatching {
        BirthdaysHelper.resolveDateInYear(item.month, item.day, birthYear)
    }.getOrNull() ?: return null
    if (birthDate.isAfter(today)) return null
    val age = item.nextDate.year - birthYear
    return age.takeIf { it in 1..MAX_PLAUSIBLE_AGE_YEARS }
}

private fun resolvePrimaryPhone(contact: ContactRecord): String? {
    val entries = contact.effectivePhones()
    val preferred = entries.firstOrNull { it.isPrimary && it.number.isNotBlank() }
        ?: entries.firstOrNull { it.number.isNotBlank() }
    return preferred?.number?.trim()?.takeIf(String::isNotEmpty)
}
