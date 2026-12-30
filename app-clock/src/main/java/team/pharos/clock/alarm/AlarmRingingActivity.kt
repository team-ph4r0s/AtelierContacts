package team.pharos.clock.alarm

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AlarmOff
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.MathChallenge
import team.pharos.clock.core.generateMathChallenge
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val DEFAULT_SNOOZE_MINUTES = 10
private const val MIN_SNOOZE_MINUTES = 1
private const val MAX_SNOOZE_MINUTES = 60
private const val MAX_RINGING_LABEL_LENGTH = 120
private const val CLOCK_TICK_MS = 1_000L
private const val MILLIS_PER_MINUTE = 60_000L
private const val REQUIRED_SHAKES = 5
private const val SHAKE_THRESHOLD_G = 2.2f
private const val SHAKE_DEBOUNCE_MS = 450L
private const val SHAKE_FALLBACK_DELAY_SECONDS = 15
private const val PULSE_DURATION_MS = 950
private const val RINGING_BUTTON_COOLDOWN_MS = 300L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val STANDARD_GRAVITY = 9.80665f
private const val TABULAR_NUMBERS = "tnum"
internal const val RINGING_ACTION_DEBOUNCE_MS = 600L

private val RingingPillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val RingingCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val RingingButtonPadding = PaddingValues(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
private val PrimaryActionMinHeight = 56.dp
private val CardActionMinHeight = 52.dp
private val RingingTimeNormalStyle = PharosTextStyles.tabularNumberLarge.copy(
    fontSize = 68.sp, lineHeight = 74.sp, letterSpacing = (-1.5).sp,
    fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMBERS
)
private val RingingTimeLargeStyle = PharosTextStyles.tabularNumberLarge.copy(
    fontSize = 50.sp, lineHeight = 56.sp, letterSpacing = (-1.0).sp,
    fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR_NUMBERS
)
private val ChallengeValueStyle = PharosTextStyles.tabularNumberLarge.copy(
    fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 36.sp, fontFeatureSettings = TABULAR_NUMBERS
)
private val FORMATTER_CACHE = ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

internal data class RingingClockSnapshot(val timeText: String, val periodText: String?, val dateText: String)

internal fun isRussianRingingLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun shouldAcceptRingingAction(
    lastActionElapsedMs: Long?,
    nowElapsedMs: Long,
    actionDispatched: Boolean,
    cooldownMs: Long = RINGING_ACTION_DEBOUNCE_MS
): Boolean {
    if (actionDispatched) return false
    if (lastActionElapsedMs == null || nowElapsedMs < lastActionElapsedMs) return true
    return (nowElapsedMs - lastActionElapsedMs) >= cooldownMs.coerceAtLeast(0L)
}

internal fun formatRingingClockSnapshot(
    epochMillis: Long,
    zoneId: ZoneId,
    use24Hour: Boolean,
    locale: Locale = Locale.getDefault()
): RingingClockSnapshot {
    val zoned = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
    val timeText = zoned.format(cachedFormatter(if (use24Hour) "HH:mm" else "h:mm", locale))
    val periodText = if (use24Hour) null else zoned.format(cachedFormatter("a", locale))
    val dateText = zoned.format(cachedFormatter("EEEE, d MMMM", locale))
        .replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString() }
    return RingingClockSnapshot(timeText, periodText, dateText)
}

internal fun formatRingingAlarmTitle(rawLabel: String?, locale: Locale = Locale.getDefault()): String {
    val sanitized = rawLabel.orEmpty()
        .replace('\r', ' ').replace('\n', ' ')
        .filterNot { it.isISOControl() }.trim().take(MAX_RINGING_LABEL_LENGTH)
    return sanitized.ifEmpty { if (isRussianRingingLocale(locale)) "Будильник" else "Alarm" }
}

internal fun formatRingingSnoozeLabel(snoozeMinutes: Int, locale: Locale = Locale.getDefault()): String {
    val minutes = snoozeMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)
    return if (isRussianRingingLocale(locale)) "Отложить · $minutes мин" else "Snooze · $minutes min"
}

internal fun sanitizeRingingMathInput(raw: String, maxLength: Int = 6): String {
    val limit = maxLength.coerceAtLeast(1)
    val out = StringBuilder(limit)
    for (ch in raw) {
        if (out.length >= limit) break
        if ((ch == '-' && out.isEmpty()) || ch.isDigit()) out.append(ch)
    }
    return out.toString()
}

internal fun computeShakeGForce(ax: Float, ay: Float, az: Float): Float {
    val gx = ax / STANDARD_GRAVITY
    val gy = ay / STANDARD_GRAVITY
    val gz = az / STANDARD_GRAVITY
    return sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
}

internal fun buildRingingMathChallenge(rawDismissMode: String?, seed: Long): MathChallenge =
    when (rawDismissMode?.trim()?.uppercase(Locale.US)) {
        DismissMode.MATH_MEDIUM.name -> generateMathChallenge(DismissMode.MATH_MEDIUM, seed)
        DismissMode.MATH_HARD.name -> generateMathChallenge(DismissMode.MATH_HARD, seed)
        else -> {
            val rng = Random(seed)
            when (rng.nextInt(3)) {
                0 -> { val a = rng.nextInt(6, 29); val b = rng.nextInt(4, 25); MathChallenge("$a + $b", a + b) }
                1 -> { val a = rng.nextInt(15, 50); val b = rng.nextInt(4, a - 1); MathChallenge("$a − $b", a - b) }
                else -> { val a = rng.nextInt(2, 10); val b = rng.nextInt(2, 10); MathChallenge("$a × $b", a * b) }
            }
        }
    }

private fun cachedFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = pattern to locale
    FORMATTER_CACHE[key]?.let { return it }
    val created = DateTimeFormatter.ofPattern(pattern, locale)
    return FORMATTER_CACHE.putIfAbsent(key, created) ?: created
}

private data class RingingAlarmPayload(
    val alarmId: Long = -1L,
    val label: String = "",
    val ringtoneUri: String? = null,
    val snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
    val vibrate: Boolean = true,
    val gradualVolume: Boolean = false,
    val challengeType: String = AlarmRingingService.CHALLENGE_NONE,
    val rawDismissMode: String? = null
)

class AlarmRingingActivity : ComponentActivity() {
    private var payloadState by mutableStateOf(RingingAlarmPayload())
    private var actionDispatched by mutableStateOf(false)
    private var lastActionAtElapsedMs: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        configureLockScreenWindow()
        super.onCreate(savedInstanceState)
        payloadState = parsePayload(intent)
        actionDispatched = false
        lastActionAtElapsedMs = null
        enableEdgeToEdge()

        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            val payload = payloadState
            val isActionPending = actionDispatched

            LaunchedEffect(payload.alarmId) {
                var observedActive = false
                AlarmRingingService.activeAlarmId.collectLatest { activeId ->
                    if (activeId == payload.alarmId) observedActive = true
                    else if (observedActive && activeId == null) finishSafely()
                }
            }

            PharosTheme(
                accent = PharosAppAccent.INDIGO,
                mode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor,
                hapticsEnabled = prefs.hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = prefs.screenProtectionEnabled)
                AlarmRingingScreen(payload, isActionPending, { sendSnoozeAndFinish(payload) }, { sendDismissAndFinish(payload) })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        payloadState = parsePayload(intent)
        actionDispatched = false
        lastActionAtElapsedMs = null
    }

    override fun onDestroy() {
        runCatching { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching { setShowWhenLocked(false); setTurnScreenOn(false) }
        }
        actionDispatched = false
        lastActionAtElapsedMs = null
        super.onDestroy()
    }

    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching { setShowWhenLocked(true); setTurnScreenOn(true) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            }
        }
        runCatching { window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    private fun parsePayload(intent: Intent?): RingingAlarmPayload {
        val rawChallenge = intent?.getStringExtra(AlarmRingingService.EXTRA_CHALLENGE_TYPE)
        return RingingAlarmPayload(
            alarmId = intent?.getLongExtra(AlarmRingingService.EXTRA_ALARM_ID, -1L) ?: -1L,
            label = intent?.getStringExtra(AlarmRingingService.EXTRA_LABEL).orEmpty().trim(),
            ringtoneUri = intent?.getStringExtra(AlarmRingingService.EXTRA_RINGTONE_URI),
            snoozeMinutes = (intent?.getIntExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES)
                ?: DEFAULT_SNOOZE_MINUTES).coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES),
            vibrate = intent?.getBooleanExtra(AlarmRingingService.EXTRA_VIBRATE, true) ?: true,
            gradualVolume = intent?.getBooleanExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, false) ?: false,
            challengeType = AlarmRingingService.normalizeChallengeType(rawChallenge),
            rawDismissMode = rawChallenge
        )
    }

    private fun claimSingleAction(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!shouldAcceptRingingAction(lastActionAtElapsedMs, now, actionDispatched)) return false
        actionDispatched = true
        lastActionAtElapsedMs = now
        return true
    }

    private fun sendSnoozeAndFinish(payload: RingingAlarmPayload) {
        if (!claimSingleAction()) return
        val preservedChallenge = AlarmRingingService.preserveChallengeMode(payload.rawDismissMode ?: payload.challengeType)
        val intent = Intent(this, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_SNOOZE
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, payload.alarmId)
            putExtra(AlarmRingingService.EXTRA_LABEL, payload.label)
            putExtra(AlarmRingingService.EXTRA_RINGTONE_URI, payload.ringtoneUri)
            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, payload.snoozeMinutes)
            putExtra(AlarmRingingService.EXTRA_VIBRATE, payload.vibrate)
            putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, payload.gradualVolume)
            putExtra(AlarmRingingService.EXTRA_CHALLENGE_TYPE, preservedChallenge)
        }
        runCatching { startService(intent) }
        finishSafely()
    }

    private fun sendDismissAndFinish(payload: RingingAlarmPayload) {
        if (!claimSingleAction()) return
        val intent = Intent(this, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_DISMISS
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, payload.alarmId)
        }
        runCatching { startService(intent) }

        val keyguard = runCatching { getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }.getOrNull()
        if (keyguard != null && keyguard.isKeyguardLocked && !keyguard.isKeyguardSecure) {
            runCatching {
                keyguard.requestDismissKeyguard(
                    this,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() = finishSafely()
                        override fun onDismissCancelled() = finishSafely()
                        override fun onDismissError() = finishSafely()
                    }
                )
            }.onFailure { finishSafely() }
        } else {
            finishSafely()
        }
    }

    private fun finishSafely() {
        if (!isFinishing && !isDestroyed) finish()
    }
}

@Composable
private fun AlarmRingingScreen(
    payload: RingingAlarmPayload,
    isActionPending: Boolean,
    onSnooze: () -> Unit,
    onDismissComplete: () -> Unit
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val zoneId = ZoneId.systemDefault()
    val isRu = isRussianRingingLocale(locale)

    var nowEpochMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowEpochMillis = System.currentTimeMillis()
            delay(CLOCK_TICK_MS)
        }
    }

    val minuteBucket = nowEpochMillis / MILLIS_PER_MINUTE
    val use24Hour = remember(context, configuration, minuteBucket) { DateFormat.is24HourFormat(context) }
    val clockSnapshot = remember(minuteBucket, zoneId, use24Hour, locale) {
        formatRingingClockSnapshot(nowEpochMillis, zoneId, use24Hour, locale)
    }
    val alarmTitle = remember(payload.label, locale) { formatRingingAlarmTitle(payload.label, locale) }
    val snoozeText = remember(payload.snoozeMinutes, locale) { formatRingingSnoozeLabel(payload.snoozeMinutes, locale) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xl,
                    vertical = if (isLargeFontScale) PharosSpacing.lg else PharosSpacing.xxl
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                RingingPulseBadge(compact = isLargeFontScale)
                Spacer(Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xl))
                Text(
                    text = clockSnapshot.timeText,
                    style = if (isLargeFontScale) RingingTimeLargeStyle else RingingTimeNormalStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                clockSnapshot.periodText?.let { period ->
                    Text(period, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(PharosSpacing.xs))
                Text(clockSnapshot.dateText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.lg))
                Text(
                    text = alarmTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
            }

            Spacer(Modifier.height(if (isLargeFontScale) PharosSpacing.lg else PharosSpacing.xxl))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                when (payload.challengeType) {
                    AlarmRingingService.CHALLENGE_MATH -> MathDismissCard(
                        rawDismissMode = payload.rawDismissMode, isRu = isRu, isActionPending = isActionPending,
                        onSolved = { haptics.confirm(); onDismissComplete() }, onWrongAnswer = { haptics.warning() }
                    )
                    AlarmRingingService.CHALLENGE_SHAKE -> ShakeDismissCard(
                        isRu = isRu, isActionPending = isActionPending,
                        onShakeStep = { haptics.tick() }, onComplete = { haptics.confirm(); onDismissComplete() }
                    )
                    else -> RingingDismissButton(
                        label = if (isRu) "Выключить" else "Dismiss", enabled = !isActionPending,
                        minHeight = PrimaryActionMinHeight, iconSize = 20.dp, onClick = { haptics.confirm(); onDismissComplete() }
                    )
                }

                OutlinedButton(
                    onClick = { haptics.tick(); onSnooze() },
                    enabled = !isActionPending,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(PharosSpacing.minTouchTarget, PrimaryActionMinHeight),
                    shape = RingingPillShape,
                    contentPadding = RingingButtonPadding,
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Icon(Icons.Rounded.NotificationsPaused, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(PharosSpacing.xs))
                    Text(snoozeText, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun RingingChallengeCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RingingCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            content = content
        )
    }
}

@Composable
private fun RingingDismissButton(label: String, enabled: Boolean, minHeight: Dp, iconSize: Dp, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().defaultMinSize(PharosSpacing.minTouchTarget, minHeight),
        shape = RingingPillShape,
        contentPadding = RingingButtonPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) {
        Icon(Icons.Rounded.AlarmOff, contentDescription = null, modifier = Modifier.size(iconSize))
        Spacer(Modifier.width(PharosSpacing.xs))
        Text(label, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RingingPulseBadge(compact: Boolean) {
    val transition = rememberInfiniteTransition(label = "alarm_ring_pulse")
    val haloScale = transition.animateFloat(
        initialValue = 1.0f, targetValue = 1.20f,
        animationSpec = infiniteRepeatable(tween(PULSE_DURATION_MS), RepeatMode.Reverse), label = "alarm_halo_scale"
    )
    Box(modifier = Modifier.size(if (compact) 76.dp else 96.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.size(if (compact) 64.dp else 84.dp)
                .graphicsLayer { val s = haloScale.value; scaleX = s; scaleY = s }
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f), CircleShape)
        )
        Box(
            modifier = Modifier.size(if (compact) 52.dp else 64.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(if (compact) 26.dp else 30.dp))
        }
    }
}

@Composable
private fun MathDismissCard(
    rawDismissMode: String?,
    isRu: Boolean,
    isActionPending: Boolean,
    onSolved: () -> Unit,
    onWrongAnswer: () -> Unit
) {
    var seed by remember { mutableLongStateOf(System.nanoTime()) }
    var answerInput by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }
    var lastSubmitAtMs by remember { mutableLongStateOf(0L) }
    var lastRefreshAtMs by remember { mutableLongStateOf(0L) }
    val challenge = remember(rawDismissMode, seed) { buildRingingMathChallenge(rawDismissMode, seed) }

    fun submitAnswer() {
        val now = SystemClock.elapsedRealtime()
        if (!shouldAcceptRingingAction(lastSubmitAtMs.takeIf { it > 0L }, now, isActionPending, RINGING_BUTTON_COOLDOWN_MS)) return
        lastSubmitAtMs = now
        if (answerInput.trim().toIntOrNull() == challenge.answer) {
            showError = false
            onSolved()
        } else {
            showError = true
            answerInput = ""
            onWrongAnswer()
        }
    }

    RingingChallengeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(Icons.Rounded.Calculate, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Text(
                text = if (isRu) "Решите пример" else "Solve to dismiss",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            IconButton(
                onClick = {
                    val now = SystemClock.elapsedRealtime()
                    if (shouldAcceptRingingAction(lastRefreshAtMs.takeIf { it > 0L }, now, isActionPending, RINGING_BUTTON_COOLDOWN_MS)) {
                        lastRefreshAtMs = now
                        seed = System.nanoTime()
                        answerInput = ""
                        showError = false
                    }
                },
                enabled = !isActionPending,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = if (isRu) "Другой пример" else "New problem",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text("${challenge.prompt} = ?", style = ChallengeValueStyle, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)

        OutlinedTextField(
            value = answerInput,
            onValueChange = { raw -> answerInput = sanitizeRingingMathInput(raw); if (showError) showError = false },
            enabled = !isActionPending,
            label = { Text(if (isRu) "Ответ" else "Answer", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            isError = showError,
            supportingText = if (showError) {
                {
                    Text(
                        text = if (isRu) "Неверный ответ" else "Incorrect answer",
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            } else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submitAnswer() }),
            modifier = Modifier.fillMaxWidth()
        )

        RingingDismissButton(
            label = if (isRu) "Выключить" else "Dismiss",
            enabled = answerInput.isNotBlank() && !isActionPending,
            minHeight = CardActionMinHeight,
            iconSize = 18.dp,
            onClick = { submitAnswer() }
        )
    }
}

@Composable
private fun ShakeDismissCard(
    isRu: Boolean,
    isActionPending: Boolean,
    onShakeStep: () -> Unit,
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    val sensorManager = remember(context) {
        runCatching { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }.getOrNull()
    }
    val accelerometer = remember(sensorManager) {
        runCatching { sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }.getOrNull()
    }
    val hasAccelerometer = accelerometer != null
    val latestOnShakeStep by rememberUpdatedState(onShakeStep)
    val latestOnComplete by rememberUpdatedState(onComplete)

    var shakeCount by remember { mutableIntStateOf(0) }
    var lastShakeElapsedMs by remember { mutableLongStateOf(0L) }
    var completed by remember { mutableStateOf(false) }
    var fallbackRemainingSeconds by remember(hasAccelerometer) {
        mutableIntStateOf(if (hasAccelerometer) SHAKE_FALLBACK_DELAY_SECONDS else 0)
    }

    LaunchedEffect(hasAccelerometer) {
        if (!hasAccelerometer) return@LaunchedEffect
        while (isActive && fallbackRemainingSeconds > 0) {
            delay(CLOCK_TICK_MS)
            fallbackRemainingSeconds--
        }
    }

    DisposableEffect(sensorManager, accelerometer) {
        if (sensorManager == null || accelerometer == null) return@DisposableEffect onDispose {}
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val values = event?.values ?: return
                if (values.size < 3 || completed) return
                if (computeShakeGForce(values[0], values[1], values[2]) < SHAKE_THRESHOLD_G) return
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs >= lastShakeElapsedMs && nowMs - lastShakeElapsedMs < SHAKE_DEBOUNCE_MS) return
                lastShakeElapsedMs = nowMs
                val nextCount = (shakeCount + 1).coerceAtMost(REQUIRED_SHAKES)
                shakeCount = nextCount
                if (nextCount >= REQUIRED_SHAKES) {
                    completed = true
                    latestOnComplete()
                } else {
                    latestOnShakeStep()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val registered = runCatching {
            sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)
        }.getOrDefault(false)
        if (!registered) fallbackRemainingSeconds = 0
        onDispose { runCatching { sensorManager.unregisterListener(listener) } }
    }

    val progressCd = if (isRu) "Выполнено $shakeCount из $REQUIRED_SHAKES встряхиваний"
    else "$shakeCount of $REQUIRED_SHAKES shakes completed"

    RingingChallengeCard {
        Icon(Icons.Rounded.Vibration, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Text(
            text = if (hasAccelerometer) { if (isRu) "Встряхните телефон" else "Shake to dismiss" }
            else { if (isRu) "Датчик движения недоступен" else "Motion sensor unavailable" },
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }
        )
        if (hasAccelerometer) {
            Text("$shakeCount / $REQUIRED_SHAKES", style = ChallengeValueStyle, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(
                progress = { shakeCount.toFloat() / REQUIRED_SHAKES.toFloat() },
                modifier = Modifier.fillMaxWidth().height(8.dp).semantics { contentDescription = progressCd }
            )
        }
        if (fallbackRemainingSeconds <= 0) {
            RingingDismissButton(
                label = if (isRu) "Выключить вручную" else "Dismiss manually",
                enabled = !completed && !isActionPending,
                minHeight = CardActionMinHeight, iconSize = 18.dp,
                onClick = { if (!completed && !isActionPending) { completed = true; onComplete() } }
            )
        } else {
            Text(
                text = if (isRu) "Ручное выключение через $fallbackRemainingSeconds с" else "Manual dismiss in ${fallbackRemainingSeconds}s",
                style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = PharosSpacing.xs)
            )
        }
    }
}
