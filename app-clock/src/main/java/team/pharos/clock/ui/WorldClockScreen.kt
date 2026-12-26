package team.pharos.clock.ui

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import team.pharos.clock.R
import team.pharos.clock.core.WorldClockCity
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private val LIST_BOTTOM_PADDING = 96.dp
private val BORDER_WIDTH = 0.5.dp
private val TIME_FORMAT_24H_SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
private val TIME_FORMAT_12H_SECONDS = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.US)
private val TIME_FORMAT_24H_SHORT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val TIME_FORMAT_12H_SHORT = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

data class OfflineWorldCityOption(
    val zoneId: String,
    val nameEn: String,
    val nameRu: String
)

// Unique IANA zone IDs matching the unique index on world_clocks.zoneId.
private val CURATED_WORLD_CITIES: List<OfflineWorldCityOption> = listOf(
    OfflineWorldCityOption("Europe/Kaliningrad", "Kaliningrad", "Калининград"),
    OfflineWorldCityOption("Europe/Moscow", "Moscow", "Москва"),
    OfflineWorldCityOption("Europe/Samara", "Samara", "Самара"),
    OfflineWorldCityOption("Asia/Yekaterinburg", "Yekaterinburg", "Екатеринбург"),
    OfflineWorldCityOption("Asia/Omsk", "Omsk", "Омск"),
    OfflineWorldCityOption("Asia/Novosibirsk", "Novosibirsk", "Новосибирск"),
    OfflineWorldCityOption("Asia/Krasnoyarsk", "Krasnoyarsk", "Красноярск"),
    OfflineWorldCityOption("Asia/Irkutsk", "Irkutsk", "Иркутск"),
    OfflineWorldCityOption("Asia/Yakutsk", "Yakutsk", "Якутск"),
    OfflineWorldCityOption("Asia/Vladivostok", "Vladivostok", "Владивосток"),
    OfflineWorldCityOption("Asia/Kamchatka", "Petropavlovsk-Kamchatsky", "Петропавловск-Камчатский"),
    OfflineWorldCityOption("Europe/Minsk", "Minsk", "Минск"),
    OfflineWorldCityOption("Europe/Kyiv", "Kyiv", "Киев"),
    OfflineWorldCityOption("Asia/Almaty", "Almaty", "Алматы"),
    OfflineWorldCityOption("Asia/Tashkent", "Tashkent", "Ташкент"),
    OfflineWorldCityOption("Asia/Tbilisi", "Tbilisi", "Тбилиси"),
    OfflineWorldCityOption("Asia/Yerevan", "Yerevan", "Ереван"),
    OfflineWorldCityOption("Asia/Baku", "Baku", "Баку"),
    OfflineWorldCityOption("Europe/London", "London", "Лондон"),
    OfflineWorldCityOption("Europe/Dublin", "Dublin", "Дублин"),
    OfflineWorldCityOption("Europe/Lisbon", "Lisbon", "Лиссабон"),
    OfflineWorldCityOption("Europe/Paris", "Paris", "Париж"),
    OfflineWorldCityOption("Europe/Berlin", "Berlin", "Берлин"),
    OfflineWorldCityOption("Europe/Amsterdam", "Amsterdam", "Амстердам"),
    OfflineWorldCityOption("Europe/Zurich", "Zurich", "Цюрих"),
    OfflineWorldCityOption("Europe/Madrid", "Madrid", "Мадрид"),
    OfflineWorldCityOption("Europe/Rome", "Rome", "Рим"),
    OfflineWorldCityOption("Europe/Warsaw", "Warsaw", "Варшава"),
    OfflineWorldCityOption("Europe/Prague", "Prague", "Прага"),
    OfflineWorldCityOption("Europe/Vienna", "Vienna", "Вена"),
    OfflineWorldCityOption("Europe/Stockholm", "Stockholm", "Стокгольм"),
    OfflineWorldCityOption("Europe/Helsinki", "Helsinki", "Хельсинки"),
    OfflineWorldCityOption("Europe/Athens", "Athens", "Афины"),
    OfflineWorldCityOption("Europe/Istanbul", "Istanbul", "Стамбул"),
    OfflineWorldCityOption("Asia/Jerusalem", "Jerusalem", "Иерусалим"),
    OfflineWorldCityOption("Asia/Dubai", "Dubai", "Дубай"),
    OfflineWorldCityOption("Africa/Cairo", "Cairo", "Каир"),
    OfflineWorldCityOption("Africa/Johannesburg", "Johannesburg", "Йоханнесбург"),
    OfflineWorldCityOption("Asia/Kolkata", "Mumbai", "Мумбаи"),
    OfflineWorldCityOption("Asia/Bangkok", "Bangkok", "Бангкок"),
    OfflineWorldCityOption("Asia/Singapore", "Singapore", "Сингапур"),
    OfflineWorldCityOption("Asia/Hong_Kong", "Hong Kong", "Гонконг"),
    OfflineWorldCityOption("Asia/Shanghai", "Beijing", "Пекин"),
    OfflineWorldCityOption("Asia/Taipei", "Taipei", "Тайбэй"),
    OfflineWorldCityOption("Asia/Seoul", "Seoul", "Сеул"),
    OfflineWorldCityOption("Asia/Tokyo", "Tokyo", "Токио"),
    OfflineWorldCityOption("Australia/Sydney", "Sydney", "Сидней"),
    OfflineWorldCityOption("Australia/Melbourne", "Melbourne", "Мельбурн"),
    OfflineWorldCityOption("Pacific/Auckland", "Auckland", "Окленд"),
    OfflineWorldCityOption("America/Sao_Paulo", "Sao Paulo", "Сан-Паулу"),
    OfflineWorldCityOption("America/Argentina/Buenos_Aires", "Buenos Aires", "Буэнос-Айрес"),
    OfflineWorldCityOption("America/Mexico_City", "Mexico City", "Мехико"),
    OfflineWorldCityOption("America/New_York", "New York", "Нью-Йорк"),
    OfflineWorldCityOption("America/Toronto", "Toronto", "Торонто"),
    OfflineWorldCityOption("America/Chicago", "Chicago", "Чикаго"),
    OfflineWorldCityOption("America/Denver", "Denver", "Денвер"),
    OfflineWorldCityOption("America/Los_Angeles", "Los Angeles", "Лос-Анджелес"),
    OfflineWorldCityOption("America/Vancouver", "Vancouver", "Ванкувер"),
    OfflineWorldCityOption("Pacific/Honolulu", "Honolulu", "Гонолулу"),
    OfflineWorldCityOption("UTC", "UTC", "UTC")
)

@Composable
fun WorldClockScreen(
    worldClocks: List<WorldClockCity>,
    onAddCity: (zoneId: String, nameEn: String, nameRu: String) -> Unit,
    onRemoveCity: (Long) -> Unit,
    showPicker: Boolean,
    onOpenPicker: () -> Unit,
    onDismissPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val isRu = remember { Locale.getDefault().language.equals("ru", ignoreCase = true) }
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    var nowEpochMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowEpochMillis = System.currentTimeMillis()
            val delayUntilNextSecond = (1_000L - (nowEpochMillis % 1_000L)).coerceIn(50L, 1_000L)
            delay(delayUntilNextSecond)
        }
    }

    val instant = Instant.ofEpochMilli(nowEpochMillis)
    val localZone = ZoneId.systemDefault()
    val localZoned = instant.atZone(localZone)
    val localDate = localZoned.toLocalDate()
    val localOffsetSeconds = localZoned.offset.totalSeconds

    Column(modifier = modifier.fillMaxSize()) {
        if (worldClocks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = PharosSpacing.screenHorizontal),
                contentAlignment = Alignment.Center
            ) {
                PharosEmptyState(
                    icon = Icons.Rounded.Public,
                    title = stringResource(R.string.clock_world_empty_title),
                    description = stringResource(R.string.clock_world_empty_description),
                    actionLabel = stringResource(R.string.clock_world_add_action),
                    onAction = onOpenPicker
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = PharosSpacing.sm,
                    bottom = LIST_BOTTOM_PADDING
                ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                item(key = "local_time_header") {
                    LocalTimeHeaderRow(
                        timeText = formatClockWithSeconds(localZoned.toLocalTime(), use24Hour),
                        zoneLabel = localZone.id
                    )
                }

                item(key = "world_cities_list") {
                    val isDark = PharosTheme.colors.isDark
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(PharosCornerRadius.surface),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        border = if (!isDark) BorderStroke(BORDER_WIDTH, PharosTheme.colors.hairline) else null
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            worldClocks.forEachIndexed { index, city ->
                                val zone = remember(city.zoneId) {
                                    runCatching { ZoneId.of(city.zoneId) }.getOrNull() ?: ZoneId.of("UTC")
                                }
                                val cityZoned = instant.atZone(zone)
                                val cityDate = cityZoned.toLocalDate()
                                val dayRelation = dayRelationLabel(cityDate, localDate)
                                val offsetText = formatRelativeOffset(
                                    cityOffsetSeconds = cityZoned.offset.totalSeconds,
                                    localOffsetSeconds = localOffsetSeconds
                                )
                                WorldClockRow(
                                    cityName = if (isRu) city.displayNameRu else city.displayNameEn,
                                    dayRelation = dayRelation,
                                    offsetText = offsetText,
                                    timeText = formatClockWithSeconds(cityZoned.toLocalTime(), use24Hour),
                                    onRemove = {
                                        haptics.warning()
                                        onRemoveCity(city.id)
                                    }
                                )
                                if (index < worldClocks.lastIndex) {
                                    PharosInsetDivider(startIndent = PharosSpacing.md)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        val addedZoneIds = remember(worldClocks) {
            worldClocks.mapTo(HashSet()) { it.zoneId }
        }
        WorldCityPickerSheet(
            isRu = isRu,
            use24Hour = use24Hour,
            nowEpochMillis = nowEpochMillis,
            addedZoneIds = addedZoneIds,
            onSelectCity = { option ->
                haptics.confirm()
                onAddCity(option.zoneId, option.nameEn, option.nameRu)
                onDismissPicker()
            },
            onDismiss = onDismissPicker
        )
    }
}

@Composable
private fun LocalTimeHeaderRow(
    timeText: String,
    zoneLabel: String
) {
    val isDark = PharosTheme.colors.isDark
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = if (!isDark) BorderStroke(BORDER_WIDTH, PharosTheme.colors.hairline) else null
    ) {
        if (isLargeFontScale) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Text(
                    text = stringResource(R.string.clock_world_local_time),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = zoneLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = timeText,
                    style = PharosTextStyles.tabularNumberLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.clock_world_local_time),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = zoneLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = timeText,
                    style = PharosTextStyles.tabularNumberLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorldClockRow(
    cityName: String,
    dayRelation: String,
    offsetText: String,
    timeText: String,
    onRemove: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val cityMetaContent: @Composable (Modifier) -> Unit = { colModifier ->
        Column(
            modifier = colModifier,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = cityName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (isLargeFontScale) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Text(
                    text = dayRelation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = PharosTheme.colors.surfaceSubtle
                ) {
                    Text(
                        text = offsetText,
                        style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 2.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    val removeButton: @Composable () -> Unit = {
        IconButton(
            onClick = onRemove,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.clock_world_remove_cd, cityName),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    if (isLargeFontScale) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .padding(
                    start = PharosSpacing.md,
                    end = PharosSpacing.xxs,
                    top = PharosSpacing.sm,
                    bottom = PharosSpacing.sm
                ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                cityMetaContent(Modifier.weight(1f))
                removeButton()
            }
            Text(
                text = timeText,
                style = PharosTextStyles.tabularNumberLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = PharosSpacing.md)
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .padding(
                    start = PharosSpacing.md,
                    end = PharosSpacing.xxs,
                    top = PharosSpacing.sm,
                    bottom = PharosSpacing.sm
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            cityMetaContent(Modifier.weight(1f))

            Text(
                text = timeText,
                style = PharosTextStyles.tabularNumberLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )

            removeButton()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorldCityPickerSheet(
    isRu: Boolean,
    use24Hour: Boolean,
    nowEpochMillis: Long,
    addedZoneIds: Set<String>,
    onSelectCity: (OfflineWorldCityOption) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val instant = Instant.ofEpochMilli(nowEpochMillis)
    val localOffsetSeconds = instant.atZone(ZoneId.systemDefault()).offset.totalSeconds

    val filteredCities = remember(query, isRu) {
        val normalized = query.trim().lowercase(Locale.ROOT)
        val base = if (normalized.isEmpty()) {
            CURATED_WORLD_CITIES
        } else {
            CURATED_WORLD_CITIES.filter { option ->
                option.nameEn.lowercase(Locale.ROOT).contains(normalized) ||
                    option.nameRu.lowercase(Locale.ROOT).contains(normalized) ||
                    option.zoneId.lowercase(Locale.ROOT).contains(normalized)
            }
        }
        base.sortedBy { if (isRu) it.nameRu else it.nameEn }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = PharosSpacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.clock_world_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clock_action_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            PharosSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = stringResource(R.string.clock_world_search_placeholder),
                clearContentDescription = stringResource(R.string.clock_action_clear_search)
            )

            if (filteredCities.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = PharosSpacing.xl),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.clock_world_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = PharosSpacing.lg)
                ) {
                    itemsIndexed(
                        items = filteredCities,
                        key = { _, item -> "${item.zoneId}|${item.nameEn}" }
                    ) { index, option ->
                        val isAdded = option.zoneId in addedZoneIds
                        val zone = remember(option.zoneId) {
                            runCatching { ZoneId.of(option.zoneId) }.getOrNull() ?: ZoneId.of("UTC")
                        }
                        val zoned = instant.atZone(zone)
                        val offsetText = formatRelativeOffset(
                            cityOffsetSeconds = zoned.offset.totalSeconds,
                            localOffsetSeconds = localOffsetSeconds
                        )
                        val previewTime = formatClockShort(zoned.toLocalTime(), use24Hour)
                        PharosListRow(
                            title = if (isRu) option.nameRu else option.nameEn,
                            subtitle = option.zoneId,
                            meta = "$previewTime  $offsetText",
                            trailing = if (isAdded) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = stringResource(R.string.clock_world_already_added),
                                        tint = PharosTheme.colors.accentInk,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = if (isAdded) null else {
                                { onSelectCity(option) }
                            }
                        )
                        if (index < filteredCities.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun dayRelationLabel(cityDate: LocalDate, localDate: LocalDate): String {
    val diffDays = ChronoUnit.DAYS.between(localDate, cityDate)
    return when {
        diffDays == 0L -> stringResource(R.string.clock_world_today)
        diffDays == 1L -> stringResource(R.string.clock_world_tomorrow)
        diffDays == -1L -> stringResource(R.string.clock_world_yesterday)
        diffDays > 1L -> stringResource(R.string.clock_world_plus_days, diffDays.toInt())
        else -> stringResource(R.string.clock_world_minus_days, abs(diffDays).toInt())
    }
}

@Composable
private fun formatRelativeOffset(cityOffsetSeconds: Int, localOffsetSeconds: Int): String {
    val diffSeconds = cityOffsetSeconds - localOffsetSeconds
    if (diffSeconds == 0) {
        return stringResource(R.string.clock_world_same_time)
    }
    val sign = if (diffSeconds > 0) "+" else "-"
    val totalMinutes = abs(diffSeconds) / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (minutes == 0) {
        stringResource(R.string.clock_world_offset_hours, sign, hours)
    } else {
        stringResource(R.string.clock_world_offset_hours_minutes, sign, hours, minutes)
    }
}

private fun formatClockWithSeconds(time: java.time.LocalTime, use24Hour: Boolean): String =
    if (use24Hour) TIME_FORMAT_24H_SECONDS.format(time) else TIME_FORMAT_12H_SECONDS.format(time)

private fun formatClockShort(time: java.time.LocalTime, use24Hour: Boolean): String =
    if (use24Hour) TIME_FORMAT_24H_SHORT.format(time) else TIME_FORMAT_12H_SHORT.format(time)
