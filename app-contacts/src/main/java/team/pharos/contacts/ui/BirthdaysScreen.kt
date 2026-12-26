package team.pharos.contacts.ui

import android.os.SystemClock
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
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.common.ContactRecord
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

private val BirthdayAvatarSize = 42.dp
private val RowSlotSpacing = 14.dp
private val BirthdayDividerIndent = PharosSpacing.md + BirthdayAvatarSize + RowSlotSpacing
private val SyncIconSize = 22.dp
private val ChevronSize = 20.dp
private val ActionIconSize = 20.dp
private val GroupedBorderWidth = 0.5.dp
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

@Composable
fun BirthdaysScreen(
    contacts: List<ContactRecord>,
    onContactClick: (ContactRecord) -> Unit,
    onCallClick: (String) -> Unit,
    onSmsClick: (String) -> Unit,
    onSyncToCalendar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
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

    val grouped = remember(contacts, today) {
        val upcoming = BirthdaysHelper.computeUpcoming(contacts, today)
        if (upcoming.isEmpty()) {
            emptyList()
        } else {
            val byBucket = upcoming.groupBy { it.bucket }
            BirthdayBucket.entries.mapNotNull { bucket ->
                val items = byBucket[bucket]
                if (items.isNullOrEmpty()) null else bucket to items
            }
        }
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

    val syncCalendarLabel = stringResource(R.string.birthdays_sync_calendar)
    val todayTitle = stringResource(R.string.birthdays_bucket_today)
    val thisWeekTitle = stringResource(R.string.birthdays_bucket_this_week)
    val thisMonthTitle = stringResource(R.string.birthdays_bucket_this_month)
    val laterTitle = stringResource(R.string.birthdays_bucket_later)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            horizontal = PharosSpacing.screenHorizontal,
            vertical = PharosSpacing.md
        )
    ) {
        item(key = "birthdays_sync_action", contentType = "sync_action") {
            PharosGroupedSection {
                PharosListRow(
                    title = syncCalendarLabel,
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
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(ChevronSize)
                        )
                    },
                    onClick = {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastActionAtMs >= ACTION_COOLDOWN_MS) {
                            lastActionAtMs = now
                            haptics.tick()
                            onSyncToCalendar()
                        }
                    }
                )
            }
        }

        grouped.forEach { (bucket, items) ->
            val headerTitle = when (bucket) {
                BirthdayBucket.TODAY -> todayTitle
                BirthdayBucket.THIS_WEEK -> thisWeekTitle
                BirthdayBucket.THIS_MONTH -> thisMonthTitle
                BirthdayBucket.LATER -> laterTitle
            }
            item(key = "bucket_header_${bucket.name}", contentType = "bucket_header") {
                Spacer(modifier = Modifier.height(PharosSpacing.lg))
                PharosSectionHeader(title = headerTitle)
            }

            itemsIndexed(
                items = items,
                key = { _, item -> "birthday_${bucket.name}_${item.contact.id}" },
                contentType = { _, _ -> "birthday_row" }
            ) { index, item ->
                val isFirst = index == 0
                val isLast = index == items.lastIndex
                BirthdayGroupedItemSurface(isFirst = isFirst, isLast = isLast) {
                    UpcomingBirthdayRow(
                        item = item,
                        today = today,
                        dateFormatter = dateFormatter,
                        unnamedLabel = unnamedLabel,
                        onContactClick = { onContactClick(item.contact) },
                        onCallClick = { phone ->
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastActionAtMs >= ACTION_COOLDOWN_MS) {
                                lastActionAtMs = now
                                haptics.tick()
                                onCallClick(phone)
                            }
                        },
                        onSmsClick = { phone ->
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastActionAtMs >= ACTION_COOLDOWN_MS) {
                                lastActionAtMs = now
                                haptics.tick()
                                onSmsClick(phone)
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
    onContactClick: () -> Unit,
    onCallClick: (String) -> Unit,
    onSmsClick: (String) -> Unit
) {
    val displayName = item.contact.displayName.trim().ifBlank { unnamedLabel }
    val photo = rememberContactPhotoBitmap(item.contact.photoUri)
    val primaryPhone = remember(item.contact.phoneEntries, item.contact.phones) {
        resolvePrimaryPhone(item.contact)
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
    val countdownLabel = formatDaysUntil(item.daysUntil)
    val isToday = item.daysUntil == 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onContactClick)
            .padding(
                start = PharosSpacing.md,
                end = if (primaryPhone != null) PharosSpacing.xxs else PharosSpacing.md,
                top = 10.dp,
                bottom = 10.dp
            ),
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = PharosTextStyles.tabularNumberBody,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xs))

        Text(
            text = countdownLabel,
            style = PharosTextStyles.tabularNumberCaption.copy(
                fontWeight = if (isToday) FontWeight.Medium else FontWeight.Normal
            ),
            color = if (isToday) {
                PharosTheme.colors.accentInk
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false
        )

        if (primaryPhone != null) {
            IconButton(
                onClick = { onCallClick(primaryPhone) },
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = stringResource(R.string.action_call),
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ActionIconSize)
                )
            }
            IconButton(
                onClick = { onSmsClick(primaryPhone) },
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sms,
                    contentDescription = stringResource(R.string.action_message),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(ActionIconSize)
                )
            }
        }
    }
}

@Composable
private fun formatDaysUntil(daysUntil: Int): String = when (daysUntil) {
    0 -> stringResource(R.string.birthdays_bucket_today)
    1 -> stringResource(R.string.birthdays_tomorrow)
    else -> stringResource(R.string.birthdays_in_days, daysUntil)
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
