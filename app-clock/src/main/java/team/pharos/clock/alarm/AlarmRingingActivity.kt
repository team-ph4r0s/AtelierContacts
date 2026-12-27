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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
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
private const val CLOCK_TICK_MS = 1_000L
private const val REQUIRED_SHAKES = 5
private const val SHAKE_THRESHOLD_G = 2.2f
private const val SHAKE_DEBOUNCE_MS = 450L
private const val SHAKE_FALLBACK_DELAY_SECONDS = 15
private const val PULSE_DURATION_MS = 950
private const val BORDER_WIDTH_DP = 0.5f

private val TIME_FORMAT_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val TIME_FORMAT_12H: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm", Locale.US)
private val AM_PM_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("a", Locale.US)

private data class RingingAlarmPayload(
    val alarmId: Long,
    val label: String,
    val ringtoneUri: String?,
    val snoozeMinutes: Int,
    val vibrate: Boolean,
    val gradualVolume: Boolean,
    val challengeType: String,
    val rawDismissMode: String?
)

class AlarmRingingActivity : ComponentActivity() {
    private var payloadState by mutableStateOf(emptyPayload())

    override fun onCreate(savedInstanceState: Bundle?) {
        configureLockScreenWindow()
        super.onCreate(savedInstanceState)
        payloadState = parsePayload(intent)
        enableEdgeToEdge()

        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            val payload = payloadState

            LaunchedEffect(payload.alarmId) {
                var observedActive = false
                AlarmRingingService.activeAlarmId.collectLatest { activeId ->
                    if (activeId == payload.alarmId) {
                        observedActive = true
                    } else if (observedActive && activeId == null) {
                        finish()
                    }
                }
            }

            PharosTheme(
                accent = PharosAppAccent.INDIGO,
                mode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor,
                hapticsEnabled = prefs.hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = prefs.screenProtectionEnabled)
                AlarmRingingScreen(
                    payload = payload,
                    onSnooze = { sendSnoozeAndFinish(payload) },
                    onDismissComplete = { sendDismissAndFinish(payload) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        payloadState = parsePayload(intent)
    }

    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun parsePayload(intent: Intent?): RingingAlarmPayload {
        val rawChallenge = intent?.getStringExtra(AlarmRingingService.EXTRA_CHALLENGE_TYPE)
        return RingingAlarmPayload(
            alarmId = intent?.getLongExtra(AlarmRingingService.EXTRA_ALARM_ID, -1L) ?: -1L,
            label = intent?.getStringExtra(AlarmRingingService.EXTRA_LABEL).orEmpty().trim(),
            ringtoneUri = intent?.getStringExtra(AlarmRingingService.EXTRA_RINGTONE_URI),
            snoozeMinutes = (intent?.getIntExtra(
                AlarmRingingService.EXTRA_SNOOZE_MINUTES,
                DEFAULT_SNOOZE_MINUTES
            ) ?: DEFAULT_SNOOZE_MINUTES).coerceIn(1, 60),
            vibrate = intent?.getBooleanExtra(AlarmRingingService.EXTRA_VIBRATE, true) ?: true,
            gradualVolume = intent?.getBooleanExtra(
                AlarmRingingService.EXTRA_GRADUAL_VOLUME,
                false
            ) ?: false,
            challengeType = AlarmRingingService.normalizeChallengeType(rawChallenge),
            rawDismissMode = rawChallenge
        )
    }

    private fun sendSnoozeAndFinish(payload: RingingAlarmPayload) {
        val intent = Intent(this, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_SNOOZE
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, payload.alarmId)
            putExtra(AlarmRingingService.EXTRA_LABEL, payload.label)
            putExtra(AlarmRingingService.EXTRA_RINGTONE_URI, payload.ringtoneUri)
            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, payload.snoozeMinutes)
            putExtra(AlarmRingingService.EXTRA_VIBRATE, payload.vibrate)
            putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, payload.gradualVolume)
            putExtra(AlarmRingingService.EXTRA_CHALLENGE_TYPE, payload.challengeType)
        }
        runCatching { startService(intent) }
        finish()
    }

    private fun sendDismissAndFinish(payload: RingingAlarmPayload) {
        val intent = Intent(this, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_DISMISS
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, payload.alarmId)
        }
        runCatching { startService(intent) }

        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguardManager != null &&
            keyguardManager.isKeyguardLocked &&
            !keyguardManager.isKeyguardSecure
        ) {
            keyguardManager.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = finish()
                    override fun onDismissCancelled() = finish()
                    override fun onDismissError() = finish()
                }
            )
        } else {
            finish()
        }
    }

    private fun emptyPayload(): RingingAlarmPayload = RingingAlarmPayload(
        alarmId = -1L,
        label = "",
        ringtoneUri = null,
        snoozeMinutes = DEFAULT_SNOOZE_MINUTES,
        vibrate = true,
        gradualVolume = false,
        challengeType = AlarmRingingService.CHALLENGE_NONE,
        rawDismissMode = null
    )
}

@Composable
private fun AlarmRingingScreen(
    payload: RingingAlarmPayload,
    onSnooze: () -> Unit,
    onDismissComplete: () -> Unit
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        if (!configuration.locales.isEmpty) configuration.locales[0] else Locale.getDefault()
    }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    var nowEpochMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowEpochMillis = System.currentTimeMillis()
            delay(CLOCK_TICK_MS)
        }
    }

    val zonedNow = remember(nowEpochMillis) {
        Instant.ofEpochMilli(nowEpochMillis).atZone(ZoneId.systemDefault())
    }
    val timeText = remember(zonedNow, use24Hour) {
        if (use24Hour) zonedNow.format(TIME_FORMAT_24H) else zonedNow.format(TIME_FORMAT_12H)
    }
    val periodText = remember(zonedNow, use24Hour) {
        if (use24Hour) null else zonedNow.format(AM_PM_FORMAT)
    }
    val dateFormatter = remember(locale) {
        DateTimeFormatter.ofPattern("EEEE, d MMMM", locale)
    }
    val dateText = remember(zonedNow, dateFormatter) {
        zonedNow.format(dateFormatter).replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
        }
    }

    val alarmTitle = payload.label.ifEmpty { if (isRu) "Будильник" else "Alarm" }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.xl, vertical = PharosSpacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RingingPulseBadge()
                Spacer(modifier = Modifier.height(PharosSpacing.xl))
                Text(
                    text = timeText,
                    style = PharosTextStyles.tabularNumberLarge.copy(
                        fontSize = 68.sp,
                        lineHeight = 74.sp,
                        letterSpacing = (-1.5).sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                if (periodText != null) {
                    Text(
                        text = periodText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(PharosSpacing.xs))
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(PharosSpacing.lg))
                Text(
                    text = alarmTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xxl))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                when (payload.challengeType) {
                    AlarmRingingService.CHALLENGE_MATH -> MathDismissCard(
                        rawDismissMode = payload.rawDismissMode,
                        isRu = isRu,
                        onSolved = {
                            haptics.confirm()
                            onDismissComplete()
                        },
                        onWrongAnswer = { haptics.warning() }
                    )
                    AlarmRingingService.CHALLENGE_SHAKE -> ShakeDismissCard(
                        isRu = isRu,
                        onShakeStep = { haptics.tick() },
                        onComplete = {
                            haptics.confirm()
                            onDismissComplete()
                        }
                    )
                    else -> Button(
                        onClick = {
                            haptics.confirm()
                            onDismissComplete()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(PharosCornerRadius.pill),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AlarmOff,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                        Text(
                            text = if (isRu) "Выключить" else "Dismiss",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        haptics.tick()
                        onSnooze()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(PharosCornerRadius.pill),
                    border = BorderStroke(BORDER_WIDTH_DP.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsPaused,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = if (isRu) {
                            "Отложить · ${payload.snoozeMinutes} мин"
                        } else {
                            "Snooze · ${payload.snoozeMinutes} min"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun RingingPulseBadge() {
    val transition = rememberInfiniteTransition(label = "alarm_ring_pulse")
    val haloScale by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = PULSE_DURATION_MS),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alarm_halo_scale"
    )

    Box(
        modifier = Modifier.size(96.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .scale(haloScale)
                .background(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = CircleShape
                )
        )
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Alarm,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
private fun MathDismissCard(
    rawDismissMode: String?,
    isRu: Boolean,
    onSolved: () -> Unit,
    onWrongAnswer: () -> Unit
) {
    var seed by remember { mutableLongStateOf(System.nanoTime()) }
    var answerInput by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    val challenge = remember(rawDismissMode, seed) {
        buildDismissMathChallenge(rawDismissMode = rawDismissMode, seed = seed)
    }

    fun submitAnswer() {
        val parsed = answerInput.trim().toIntOrNull()
        if (parsed == challenge.answer) {
            showError = false
            onSolved()
        } else {
            showError = true
            answerInput = ""
            onWrongAnswer()
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(BORDER_WIDTH_DP.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = Icons.Rounded.Calculate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(22.dp)
                        .align(Alignment.CenterStart)
                )
                Text(
                    text = if (isRu) "Решите пример" else "Solve to dismiss",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.Center)
                )
                IconButton(
                    onClick = {
                        seed = System.nanoTime()
                        answerInput = ""
                        showError = false
                    },
                    modifier = Modifier
                        .size(PharosSpacing.minTouchTarget)
                        .align(Alignment.CenterEnd)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = if (isRu) "Другой пример" else "New problem",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = "${challenge.prompt} = ?",
                style = PharosTextStyles.tabularNumberLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 32.sp,
                    lineHeight = 38.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            OutlinedTextField(
                value = answerInput,
                onValueChange = { raw ->
                    val filtered = raw.filter { ch -> ch.isDigit() || ch == '-' }.take(6)
                    answerInput = filtered
                    if (showError) showError = false
                },
                label = { Text(if (isRu) "Ответ" else "Answer") },
                isError = showError,
                supportingText = if (showError) {
                    { Text(if (isRu) "Неверный ответ" else "Incorrect answer") }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submitAnswer() }),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { submitAnswer() },
                enabled = answerInput.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(PharosCornerRadius.pill)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AlarmOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(
                    text = if (isRu) "Выключить" else "Dismiss",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}

@Composable
private fun ShakeDismissCard(
    isRu: Boolean,
    onShakeStep: () -> Unit,
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    val sensorManager = remember(context) {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    val accelerometer = remember(sensorManager) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }
    val hasAccelerometer = accelerometer != null

    var shakeCount by remember { mutableIntStateOf(0) }
    var lastShakeTimeMs by remember { mutableLongStateOf(0L) }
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
        if (sensorManager == null || accelerometer == null) {
            return@DisposableEffect onDispose {}
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val values = event?.values ?: return
                if (values.size < 3 || completed) return
                val gx = values[0] / SensorManager.GRAVITY_EARTH
                val gy = values[1] / SensorManager.GRAVITY_EARTH
                val gz = values[2] / SensorManager.GRAVITY_EARTH
                val gForce = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
                if (gForce < SHAKE_THRESHOLD_G) return

                val nowMs = System.currentTimeMillis()
                if (nowMs - lastShakeTimeMs < SHAKE_DEBOUNCE_MS) return
                lastShakeTimeMs = nowMs

                val nextCount = (shakeCount + 1).coerceAtMost(REQUIRED_SHAKES)
                shakeCount = nextCount
                if (nextCount >= REQUIRED_SHAKES) {
                    completed = true
                    onComplete()
                } else {
                    onShakeStep()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)
        onDispose {
            runCatching { sensorManager.unregisterListener(listener) }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(BORDER_WIDTH_DP.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Rounded.Vibration,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = if (hasAccelerometer) {
                    if (isRu) "Встряхните телефон" else "Shake to dismiss"
                } else {
                    if (isRu) "Датчик движения недоступен" else "Motion sensor unavailable"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            if (hasAccelerometer) {
                Text(
                    text = "$shakeCount / $REQUIRED_SHAKES",
                    style = PharosTextStyles.tabularNumberLarge.copy(
                        fontSize = 30.sp,
                        lineHeight = 36.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                LinearProgressIndicator(
                    progress = { shakeCount.toFloat() / REQUIRED_SHAKES.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                )
            }

            if (fallbackRemainingSeconds <= 0) {
                Button(
                    onClick = {
                        if (!completed) {
                            completed = true
                            onComplete()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(PharosCornerRadius.pill)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AlarmOff,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = if (isRu) "Выключить вручную" else "Dismiss manually",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            } else {
                TextButton(
                    onClick = {},
                    enabled = false
                ) {
                    Text(
                        text = if (isRu) {
                            "Ручное выключение через $fallbackRemainingSeconds с"
                        } else {
                            "Manual dismiss in ${fallbackRemainingSeconds}s"
                        },
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun buildDismissMathChallenge(rawDismissMode: String?, seed: Long): MathChallenge {
    return when (rawDismissMode?.trim()?.uppercase(Locale.US)) {
        DismissMode.MATH_MEDIUM.name -> generateMathChallenge(DismissMode.MATH_MEDIUM, seed)
        DismissMode.MATH_HARD.name -> generateMathChallenge(DismissMode.MATH_HARD, seed)
        else -> {
            val rng = Random(seed)
            when (rng.nextInt(3)) {
                0 -> {
                    val a = rng.nextInt(6, 29)
                    val b = rng.nextInt(4, 25)
                    MathChallenge(prompt = "$a + $b", answer = a + b)
                }
                1 -> {
                    val a = rng.nextInt(15, 50)
                    val b = rng.nextInt(4, a - 1)
                    MathChallenge(prompt = "$a − $b", answer = a - b)
                }
                else -> {
                    val a = rng.nextInt(2, 10)
                    val b = rng.nextInt(2, 10)
                    MathChallenge(prompt = "$a × $b", answer = a * b)
                }
            }
        }
    }
}
