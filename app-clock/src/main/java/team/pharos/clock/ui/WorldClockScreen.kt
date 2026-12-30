package team.pharos.clock.ui

import android.os.SystemClock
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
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
private const val ACTION_COOLDOWN_MS = 500L
private const val MILLIS_PER_SECOND = 1_000L
private const val MILLIS_PER_MINUTE = 60_000L
private const val MIN_TICK_DELAY_MS = 50L
private const val TABULAR_NUMBERS = "tnum"
private val LIST_BOTTOM_PADDING = 96.dp
private val BORDER_WIDTH = 0.5.dp

internal const val WORLD_CLOCK_SCRUB_MIN_MINUTES = -720
internal const val WORLD_CLOCK_SCRUB_MAX_MINUTES = 720
internal const val WORLD_CLOCK_SCRUB_STEP_MINUTES = 15

private class WorldClockFormatters(
    val withSeconds24: DateTimeFormatter,
    val withSeconds12: DateTimeFormatter,
    val short24: DateTimeFormatter,
    val short12: DateTimeFormatter
)

private val FORMATTERS_BY_LOCALE = ConcurrentHashMap<Locale, WorldClockFormatters>()
private val ZONE_CACHE = ConcurrentHashMap<String, ZoneId>()
private val UTC_ZONE: ZoneId = ZoneId.of("UTC")

private data class LocalClockSnapshot(val date: LocalDate, val time: LocalTime, val offsetSeconds: Int)

internal data class WorldClockRowSnapshot(val diffDays: Long, val offsetDiffSeconds: Int, val timeText: String)

data class OfflineWorldCityOption(val zoneId: String, val nameEn: String, val nameRu: String)

private data class IndexedWorldCityOption(
    val option: OfflineWorldCityOption,
    val nameEnLower: String,
    val nameRuLower: String,
    val zoneIdLower: String
)

private fun cityOpt(zoneId: String, en: String, ru: String) = OfflineWorldCityOption(zoneId, en, ru)

// Unique IANA zone IDs matching the unique index on world_clocks.zoneId.
private val CURATED_WORLD_CITIES: List<OfflineWorldCityOption> = listOf(
    cityOpt("Europe/Kaliningrad", "Kaliningrad", "Калининград"), cityOpt("Europe/Moscow", "Moscow", "Москва"), cityOpt("Europe/Samara", "Samara", "Самара"),
    cityOpt("Asia/Yekaterinburg", "Yekaterinburg", "Екатеринбург"), cityOpt("Asia/Omsk", "Omsk", "Омск"), cityOpt("Asia/Novosibirsk", "Novosibirsk", "Новосибирск"),
    cityOpt("Asia/Krasnoyarsk", "Krasnoyarsk", "Красноярск"), cityOpt("Asia/Irkutsk", "Irkutsk", "Иркутск"), cityOpt("Asia/Yakutsk", "Yakutsk", "Якутск"),
    cityOpt("Asia/Vladivostok", "Vladivostok", "Владивосток"), cityOpt("Asia/Kamchatka", "Petropavlovsk-Kamchatsky", "Петропавловск-Камчатский"), cityOpt("Europe/Minsk", "Minsk", "Минск"),
    cityOpt("Europe/Kyiv", "Kyiv", "Киев"), cityOpt("Asia/Almaty", "Almaty", "Алматы"), cityOpt("Asia/Tashkent", "Tashkent", "Ташкент"),
    cityOpt("Asia/Tbilisi", "Tbilisi", "Тбилиси"), cityOpt("Asia/Yerevan", "Yerevan", "Ереван"), cityOpt("Asia/Baku", "Baku", "Баку"),
    cityOpt("Europe/London", "London", "Лондон"), cityOpt("Europe/Dublin", "Dublin", "Дублин"), cityOpt("Europe/Lisbon", "Lisbon", "Лиссабон"),
    cityOpt("Europe/Paris", "Paris", "Париж"), cityOpt("Europe/Berlin", "Berlin", "Берлин"), cityOpt("Europe/Amsterdam", "Amsterdam", "Амстердам"),
    cityOpt("Europe/Zurich", "Zurich", "Цюрих"), cityOpt("Europe/Madrid", "Madrid", "Мадрид"), cityOpt("Europe/Rome", "Rome", "Рим"),
    cityOpt("Europe/Warsaw", "Warsaw", "Варшава"), cityOpt("Europe/Prague", "Prague", "Прага"), cityOpt("Europe/Vienna", "Vienna", "Вена"),
    cityOpt("Europe/Stockholm", "Stockholm", "Стокгольм"), cityOpt("Europe/Helsinki", "Helsinki", "Хельсинки"), cityOpt("Europe/Athens", "Athens", "Афины"),
    cityOpt("Europe/Istanbul", "Istanbul", "Стамбул"), cityOpt("Asia/Jerusalem", "Jerusalem", "Иерусалим"), cityOpt("Asia/Dubai", "Dubai", "Дубай"),
    cityOpt("Africa/Cairo", "Cairo", "Каир"), cityOpt("Africa/Johannesburg", "Johannesburg", "Йоханнесбург"), cityOpt("Asia/Kolkata", "Mumbai", "Мумбаи"),
    cityOpt("Asia/Bangkok", "Bangkok", "Бангкок"), cityOpt("Asia/Singapore", "Singapore", "Сингапур"), cityOpt("Asia/Hong_Kong", "Hong Kong", "Гонконг"),
    cityOpt("Asia/Shanghai", "Beijing", "Пекин"), cityOpt("Asia/Taipei", "Taipei", "Тайбэй"), cityOpt("Asia/Seoul", "Seoul", "Сеул"),
    cityOpt("Asia/Tokyo", "Tokyo", "Токио"), cityOpt("Australia/Sydney", "Sydney", "Сидней"), cityOpt("Australia/Melbourne", "Melbourne", "Мельбурн"),
    cityOpt("Pacific/Auckland", "Auckland", "Окленд"), cityOpt("America/Sao_Paulo", "Sao Paulo", "Сан-Паулу"), cityOpt("America/Argentina/Buenos_Aires", "Buenos Aires", "Буэнос-Айрес"),
    cityOpt("America/Mexico_City", "Mexico City", "Мехико"), cityOpt("America/New_York", "New York", "Нью-Йорк"), cityOpt("America/Toronto", "Toronto", "Торонто"),
    cityOpt("America/Chicago", "Chicago", "Чикаго"), cityOpt("America/Denver", "Denver", "Денвер"), cityOpt("America/Los_Angeles", "Los Angeles", "Лос-Анджелес"),
    cityOpt("America/Vancouver", "Vancouver", "Ванкувер"), cityOpt("Pacific/Honolulu", "Honolulu", "Гонолулу"), cityOpt("UTC", "UTC", "UTC")
)

private val INDEXED_WORLD_CITIES: List<IndexedWorldCityOption> = CURATED_WORLD_CITIES.map { opt ->
    IndexedWorldCityOption(
        option = opt,
        nameEnLower = opt.nameEn.lowercase(Locale.ROOT),
        nameRuLower = opt.nameRu.lowercase(Locale.ROOT),
        zoneIdLower = opt.zoneId.lowercase(Locale.ROOT)
    )
}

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
    val configuration = LocalConfiguration.current
    val haptics = rememberPharosHaptics()
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val localZone = ZoneId.systemDefault()
    val isRu = locale.language.equals("ru", ignoreCase = true)

    val lastActionAtMs = remember { HashMap<String, Long>() }
    val canRunAction: (String) -> Boolean = remember {
        { actionKey ->
            val now = SystemClock.elapsedRealtime()
            val last = lastActionAtMs[actionKey]
            if (last == null || now - last >= ACTION_COOLDOWN_MS) {
                lastActionAtMs[actionKey] = now
                true
            } else {
                false
            }
        }
    }

    var scrubOffsetMinutes by remember { mutableIntStateOf(0) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(worldClocks.isEmpty()) {
        if (worldClocks.isEmpty()) {
            scrubOffsetMinutes = 0
            sliderPosition = 0f
        }
    }

    val isScrubbing = scrubOffsetMinutes != 0
    val shouldTick = (worldClocks.isNotEmpty() && !isScrubbing) || showPicker
    var nowEpochMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(shouldTick) {
        if (!shouldTick) return@LaunchedEffect
        while (isActive) {
            val current = System.currentTimeMillis()
            nowEpochMillis = current
            delay((MILLIS_PER_SECOND - (current % MILLIS_PER_SECOND)).coerceIn(MIN_TICK_DELAY_MS, MILLIS_PER_SECOND))
        }
    }

    val liveMinuteBucket = nowEpochMillis / MILLIS_PER_MINUTE
    val use24Hour = remember(context, configuration, liveMinuteBucket) { DateFormat.is24HourFormat(context) }
    val displayEpochMillis = remember(nowEpochMillis, scrubOffsetMinutes) {
        computeWorldClockScrubbedEpochMillis(nowEpochMillis, scrubOffsetMinutes)
    }
    val displayInstant = remember(displayEpochMillis) { Instant.ofEpochMilli(displayEpochMillis) }
    val localClock = remember(displayInstant, localZone) {
        val localZoned = displayInstant.atZone(localZone)
        LocalClockSnapshot(localZoned.toLocalDate(), localZoned.toLocalTime(), localZoned.offset.totalSeconds)
    }
    val localTimeText = remember(localClock.time, use24Hour, isScrubbing, locale) {
        formatWorldClockTime(localClock.time, use24Hour, includeSeconds = !isScrubbing, locale = locale)
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (worldClocks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(horizontal = PharosSpacing.screenHorizontal),
                contentAlignment = Alignment.Center
            ) {
                PharosEmptyState(
                    icon = Icons.Rounded.Public,
                    title = stringResource(R.string.clock_world_empty_title),
                    description = stringResource(R.string.clock_world_empty_description),
                    actionLabel = stringResource(R.string.clock_world_add_action),
                    onAction = { if (canRunAction("open_picker")) onOpenPicker() }
                )
            }
        } else {
            val cardBorder = if (!PharosTheme.colors.isDark) BorderStroke(BORDER_WIDTH, PharosTheme.colors.hairline) else null
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = PharosSpacing.sm,
                    bottom = LIST_BOTTOM_PADDING
                ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                item(key = "local_time_header", contentType = "local_time_header") {
                    LocalTimeHeaderRow(
                        timeText = localTimeText,
                        zoneLabel = localZone.id,
                        isRu = isRu,
                        scrubOffsetMinutes = scrubOffsetMinutes,
                        sliderPosition = sliderPosition,
                        border = cardBorder,
                        onSliderChange = { raw ->
                            sliderPosition = raw
                            val snapped = snapWorldClockScrubMinutes(raw)
                            if (snapped != scrubOffsetMinutes) {
                                scrubOffsetMinutes = snapped
                                if (snapped % 60 == 0) haptics.tick()
                            }
                        },
                        onSliderFinish = { sliderPosition = scrubOffsetMinutes.toFloat() },
                        onResetScrub = {
                            haptics.tick()
                            scrubOffsetMinutes = 0
                            sliderPosition = 0f
                            nowEpochMillis = System.currentTimeMillis()
                        }
                    )
                }

                itemsIndexed(
                    items = worldClocks,
                    key = { _, city -> worldClockItemKey(city) },
                    contentType = { _, _ -> "world_clock_row" }
                ) { _, city ->
                    val snapshot = remember(
                        displayInstant, city.zoneId, localClock.date,
                        localClock.offsetSeconds, use24Hour, isScrubbing, locale
                    ) {
                        computeWorldClockSnapshot(
                            displayInstant, city.zoneId, localClock.date,
                            localClock.offsetSeconds, use24Hour, includeSeconds = !isScrubbing, locale = locale
                        )
                    }
                    WorldClockCard(border = cardBorder) {
                        WorldClockRow(
                            cityName = if (isRu) city.displayNameRu else city.displayNameEn,
                            dayRelation = dayRelationLabel(snapshot.diffDays),
                            offsetText = formatRelativeOffset(snapshot.offsetDiffSeconds),
                            timeText = snapshot.timeText,
                            onRemove = {
                                if (canRunAction("remove:${city.id}")) {
                                    haptics.warning()
                                    onRemoveCity(city.id)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showPicker) {
        val addedZoneIds = remember(worldClocks) { worldClocks.mapTo(HashSet()) { it.zoneId } }
        WorldCityPickerSheet(
            isRu = isRu, use24Hour = use24Hour, locale = locale, localZone = localZone,
            nowEpochMillis = nowEpochMillis, addedZoneIds = addedZoneIds,
            onSelectCity = { option ->
                if (canRunAction("add_city")) {
                    haptics.confirm()
                    onAddCity(option.zoneId, option.nameEn, option.nameRu)
                    onDismissPicker()
                }
            },
            onDismiss = onDismissPicker
        )
    }
}

@Composable
private fun WorldClockCard(border: BorderStroke?, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border,
        content = content
    )
}

@Composable
private fun WorldTimeReadout(timeText: String, modifier: Modifier = Modifier) {
    Text(
        text = timeText,
        style = PharosTextStyles.tabularNumberLarge.copy(
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = TABULAR_NUMBERS
        ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun WorldOffsetChip(text: String, accent: Boolean = false) {
    Surface(shape = RoundedCornerShape(PharosCornerRadius.chip), color = PharosTheme.colors.surfaceSubtle) {
        Text(
            text = text,
            style = PharosTextStyles.tabularNumberCaption.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = TABULAR_NUMBERS
            ),
            color = if (accent) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 2.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalTimeHeaderRow(
    timeText: String,
    zoneLabel: String,
    isRu: Boolean,
    scrubOffsetMinutes: Int,
    sliderPosition: Float,
    border: BorderStroke?,
    onSliderChange: (Float) -> Unit,
    onSliderFinish: () -> Unit,
    onResetScrub: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val shiftLabel = if (isRu) "Сдвиг времени" else "Time shift"
    val nowLabel = if (isRu) "Сейчас" else "Now"
    val scrubBadge = if (scrubOffsetMinutes == 0) nowLabel else formatRelativeOffset(scrubOffsetMinutes * 60)

    val labelBlock: @Composable (Modifier) -> Unit = { colModifier ->
        Column(modifier = colModifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.clock_world_local_time),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = zoneLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    WorldClockCard(border = border) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            if (isLargeFontScale) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                    labelBlock(Modifier.fillMaxWidth())
                    WorldTimeReadout(timeText)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    labelBlock(Modifier.weight(1f))
                    WorldTimeReadout(timeText)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Text(
                        text = shiftLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    WorldOffsetChip(text = scrubBadge, accent = scrubOffsetMinutes != 0)
                }
                if (scrubOffsetMinutes != 0) {
                    TextButton(
                        onClick = onResetScrub,
                        modifier = Modifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = nowLabel, style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.accentInk, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Slider(
                value = sliderPosition,
                onValueChange = onSliderChange,
                onValueChangeFinished = onSliderFinish,
                valueRange = WORLD_CLOCK_SCRUB_MIN_MINUTES.toFloat()..WORLD_CLOCK_SCRUB_MAX_MINUTES.toFloat(),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .semantics { contentDescription = shiftLabel; stateDescription = scrubBadge },
                colors = SliderDefaults.colors(
                    thumbColor = PharosTheme.colors.accentInk,
                    activeTrackColor = PharosTheme.colors.accentInk,
                    inactiveTrackColor = PharosTheme.colors.surfaceSubtle
                )
            )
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
        Column(modifier = colModifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = cityName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                WorldOffsetChip(text = offsetText)
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = PharosSpacing.sm, bottom = PharosSpacing.sm),
        verticalAlignment = if (isLargeFontScale) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        if (isLargeFontScale) {
            Column(
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                cityMetaContent(Modifier.fillMaxWidth())
                WorldTimeReadout(timeText, Modifier.padding(end = PharosSpacing.sm))
            }
        } else {
            Row(
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                cityMetaContent(Modifier.weight(1f))
                WorldTimeReadout(timeText)
            }
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.clock_world_remove_cd, cityName),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorldCityPickerSheet(
    isRu: Boolean,
    use24Hour: Boolean,
    locale: Locale,
    localZone: ZoneId,
    nowEpochMillis: Long,
    addedZoneIds: Set<String>,
    onSelectCity: (OfflineWorldCityOption) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var cityPicked by remember { mutableStateOf(false) }
    val minuteEpoch = nowEpochMillis / MILLIS_PER_MINUTE
    val minuteInstant = remember(minuteEpoch) { Instant.ofEpochMilli(minuteEpoch * MILLIS_PER_MINUTE) }
    val localSnapshot = remember(minuteInstant, localZone) {
        val zoned = minuteInstant.atZone(localZone)
        LocalClockSnapshot(zoned.toLocalDate(), zoned.toLocalTime(), zoned.offset.totalSeconds)
    }
    val filteredCities = remember(query, isRu) { filterWorldCityOptions(query, isRu) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = PharosSpacing.screenHorizontal),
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
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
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
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = PharosSpacing.xl),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.clock_world_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = PharosSpacing.lg)
                ) {
                    itemsIndexed(
                        items = filteredCities,
                        key = { _, item -> "${item.zoneId}|${item.nameEn}" },
                        contentType = { _, _ -> "world_city_option" }
                    ) { index, option ->
                        val isAdded = option.zoneId in addedZoneIds
                        val pickerClock = remember(
                            minuteInstant, option.zoneId, localSnapshot.date,
                            localSnapshot.offsetSeconds, use24Hour, locale
                        ) {
                            computeWorldClockSnapshot(
                                minuteInstant, option.zoneId, localSnapshot.date,
                                localSnapshot.offsetSeconds, use24Hour, includeSeconds = false, locale = locale
                            )
                        }
                        PharosListRow(
                            title = if (isRu) option.nameRu else option.nameEn,
                            subtitle = option.zoneId,
                            meta = "${pickerClock.timeText}  ${formatRelativeOffset(pickerClock.offsetDiffSeconds)}",
                            subtitleMaxLines = 2,
                            trailing = if (!isAdded) null else {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = stringResource(R.string.clock_world_already_added),
                                        tint = PharosTheme.colors.accentInk,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            onClick = if (isAdded || cityPicked) null else {
                                { if (!cityPicked) { cityPicked = true; onSelectCity(option) } }
                            }
                        )
                        if (index < filteredCities.lastIndex) PharosInsetDivider(startIndent = PharosSpacing.md)
                    }
                }
            }
        }
    }
}

@Composable
private fun dayRelationLabel(diffDays: Long): String = when {
    diffDays == 0L -> stringResource(R.string.clock_world_today)
    diffDays == 1L -> stringResource(R.string.clock_world_tomorrow)
    diffDays == -1L -> stringResource(R.string.clock_world_yesterday)
    diffDays > 1L -> stringResource(R.string.clock_world_plus_days, diffDays.toInt())
    else -> stringResource(R.string.clock_world_minus_days, abs(diffDays).toInt())
}

@Composable
private fun formatRelativeOffset(diffSeconds: Int): String {
    if (diffSeconds == 0) return stringResource(R.string.clock_world_same_time)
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

internal fun snapWorldClockScrubMinutes(rawMinutes: Float): Int {
    if (!rawMinutes.isFinite()) return 0
    val clamped = rawMinutes.coerceIn(WORLD_CLOCK_SCRUB_MIN_MINUTES.toFloat(), WORLD_CLOCK_SCRUB_MAX_MINUTES.toFloat())
    val steps = (clamped / WORLD_CLOCK_SCRUB_STEP_MINUTES).roundToInt()
    return (steps * WORLD_CLOCK_SCRUB_STEP_MINUTES).coerceIn(WORLD_CLOCK_SCRUB_MIN_MINUTES, WORLD_CLOCK_SCRUB_MAX_MINUTES)
}

internal fun computeWorldClockScrubbedEpochMillis(baseEpochMillis: Long, scrubOffsetMinutes: Int): Long {
    val clampedOffset = scrubOffsetMinutes.coerceIn(WORLD_CLOCK_SCRUB_MIN_MINUTES, WORLD_CLOCK_SCRUB_MAX_MINUTES)
    if (clampedOffset == 0) return baseEpochMillis
    val rem = Math.floorMod(baseEpochMillis, MILLIS_PER_MINUTE)
    val minuteAligned = if (baseEpochMillis < Long.MIN_VALUE + rem) Long.MIN_VALUE else baseEpochMillis - rem
    val deltaMillis = clampedOffset.toLong() * MILLIS_PER_MINUTE
    return when {
        deltaMillis > 0L && Long.MAX_VALUE - minuteAligned < deltaMillis -> Long.MAX_VALUE
        deltaMillis < 0L && Long.MIN_VALUE - minuteAligned > deltaMillis -> Long.MIN_VALUE
        else -> minuteAligned + deltaMillis
    }
}

internal fun worldClockItemKey(city: WorldClockCity): String =
    if (city.id > 0L) "id:${city.id}" else "zone:${city.zoneId}"

internal fun computeWorldClockSnapshot(
    instant: Instant,
    cityZoneId: String,
    localDate: LocalDate,
    localOffsetSeconds: Int,
    use24Hour: Boolean,
    includeSeconds: Boolean,
    locale: Locale = Locale.getDefault()
): WorldClockRowSnapshot {
    val cityZoned = instant.atZone(resolveWorldZoneId(cityZoneId))
    return WorldClockRowSnapshot(
        diffDays = ChronoUnit.DAYS.between(localDate, cityZoned.toLocalDate()),
        offsetDiffSeconds = cityZoned.offset.totalSeconds - localOffsetSeconds,
        timeText = formatWorldClockTime(cityZoned.toLocalTime(), use24Hour, includeSeconds, locale)
    )
}

internal fun filterWorldCityOptions(query: String, isRu: Boolean): List<OfflineWorldCityOption> {
    val normalized = query.trim().lowercase(Locale.ROOT)
    val matched = if (normalized.isEmpty()) {
        CURATED_WORLD_CITIES
    } else {
        INDEXED_WORLD_CITIES.mapNotNull { entry ->
            val ok = entry.nameEnLower.contains(normalized) ||
                entry.nameRuLower.contains(normalized) ||
                entry.zoneIdLower.contains(normalized)
            if (ok) entry.option else null
        }
    }
    return matched.sortedBy { if (isRu) it.nameRu else it.nameEn }
}

private fun formattersFor(locale: Locale): WorldClockFormatters {
    FORMATTERS_BY_LOCALE[locale]?.let { return it }
    val created = WorldClockFormatters(
        withSeconds24 = DateTimeFormatter.ofPattern("HH:mm:ss", locale),
        withSeconds12 = DateTimeFormatter.ofPattern("h:mm:ss a", locale),
        short24 = DateTimeFormatter.ofPattern("HH:mm", locale),
        short12 = DateTimeFormatter.ofPattern("h:mm a", locale)
    )
    return FORMATTERS_BY_LOCALE.putIfAbsent(locale, created) ?: created
}

internal fun resolveWorldZoneId(zoneId: String): ZoneId {
    if (zoneId.isBlank()) return UTC_ZONE
    ZONE_CACHE[zoneId]?.let { return it }
    val resolved = runCatching { ZoneId.of(zoneId) }.getOrNull() ?: return UTC_ZONE
    return ZONE_CACHE.putIfAbsent(zoneId, resolved) ?: resolved
}

internal fun formatWorldClockTime(
    time: LocalTime,
    use24Hour: Boolean,
    includeSeconds: Boolean,
    locale: Locale = Locale.getDefault()
): String {
    val formatters = formattersFor(locale)
    val formatter = when {
        includeSeconds && use24Hour -> formatters.withSeconds24
        includeSeconds -> formatters.withSeconds12
        use24Hour -> formatters.short24
        else -> formatters.short12
    }
    return formatter.format(time)
}
