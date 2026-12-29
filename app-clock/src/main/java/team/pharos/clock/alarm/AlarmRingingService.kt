package team.pharos.clock.alarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_RING_DURATION_MS = 10L * 60L * 1000L
private const val WAKE_LOCK_TIMEOUT_MS = 10L * 60L * 1000L
private const val WAKE_LOCK_TAG = "pharos_clock:alarm_ringing"

private const val DEFAULT_SNOOZE_MINUTES = 10
private const val MIN_SNOOZE_MINUTES = 1
private const val MAX_SNOOZE_MINUTES = 60
private const val MAX_LABEL_LENGTH = 120

private const val MAX_RINGTONE_URI_LENGTH = 512
private const val INITIAL_GRADUAL_VOLUME = 0.08f
private const val MAX_VOLUME = 1.0f
private const val GRADUAL_VOLUME_DURATION_MS = 30_000L
private const val GRADUAL_VOLUME_STEPS = 30

private const val FALLBACK_NOTIFICATION_ID = 39_999
private const val RC_FULLSCREEN_OFFSET = 10
private const val RC_SNOOZE_ACTION_OFFSET = 11
private const val RC_DISMISS_ACTION_OFFSET = 12

private val ALLOWED_RINGTONE_SCHEMES = setOf("content", "android.resource")
private val VIBRATION_PATTERN_MS = longArrayOf(0L, 500L, 500L, 500L, 700L)
private val VIBRATION_AMPLITUDES = intArrayOf(0, 220, 0, 255, 0)

internal data class RingingNotificationCopy(
    val privateTitle: String,
    val publicTitle: String,
    val contentText: String,
    val snoozeActionLabel: String,
    val dismissActionLabel: String
)

class AlarmRingingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaPlayer: MediaPlayer? = null
    private var activeVibrator: Vibrator? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var volumeRampJob: Job? = null
    private var autoStopJob: Job? = null
    private var audioStartJob: Job? = null

    private var isForegroundActive: Boolean = false
    private var playbackGeneration: Int = 0
    private var currentAlarmId: Long = -1L
    private var currentLabel: String = ""
    private var currentRingtoneUri: String? = null
    private var currentSnoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES
    private var currentVibrate: Boolean = true
    private var currentGradualVolume: Boolean = false
    private var currentChallengeType: String = CHALLENGE_NONE
    private var currentRawChallengeType: String = CHALLENGE_NONE

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_SNOOZE -> handleSnooze(intent)
            ACTION_DISMISS -> handleDismiss(intent)
            else -> if (currentAlarmId <= 0L && mediaPlayer == null && !isForegroundActive) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopAlertingResources()
        activeAlarmIdFlow.value = null
        currentAlarmId = -1L
        stopForegroundSafely()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleStart(intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val label = sanitizeAlarmLabel(intent.getStringExtra(EXTRA_LABEL))
        val ringtoneUri = intent.getStringExtra(EXTRA_RINGTONE_URI)
        val snoozeMinutes = clampSnoozeMinutes(intent.getIntExtra(EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES))
        val vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, true)
        val gradualVolume = intent.getBooleanExtra(EXTRA_GRADUAL_VOLUME, false)
        val rawChallenge = intent.getStringExtra(EXTRA_CHALLENGE_TYPE)
        val challengeType = normalizeChallengeType(rawChallenge)
        val rawChallengeMode = preserveChallengeMode(rawChallenge)

        val previousAlarmId = currentAlarmId
        stopAlertingResources()
        if (previousAlarmId > 0L && previousAlarmId != alarmId) {
            cancelNotificationSafely(previousAlarmId)
        }

        currentAlarmId = alarmId
        currentLabel = label
        currentRingtoneUri = ringtoneUri
        currentSnoozeMinutes = snoozeMinutes
        currentVibrate = vibrate
        currentGradualVolume = gradualVolume
        currentChallengeType = challengeType
        currentRawChallengeType = rawChallengeMode

        val notification = buildRingingNotification(
            alarmId = alarmId,
            label = label,
            ringtoneUri = ringtoneUri,
            snoozeMinutes = snoozeMinutes,
            vibrate = vibrate,
            gradualVolume = gradualVolume,
            challengeType = rawChallengeMode
        )

        if (!promoteToForeground(notificationIdFor(alarmId), notification)) {
            currentAlarmId = -1L
            activeAlarmIdFlow.value = null
            stopAlertingResources()
            stopSelf()
            return
        }

        activeAlarmIdFlow.value = alarmId
        acquireWakeLock()
        startAlarmAudio(ringtoneUri = ringtoneUri, gradualVolume = gradualVolume)
        if (vibrate) startVibration()
        scheduleAutoStopTimeout()
    }

    private fun handleSnooze(intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, currentAlarmId)
        val label = sanitizeAlarmLabel(intent.getStringExtra(EXTRA_LABEL)).ifEmpty { currentLabel }
        val snoozeMinutes = clampSnoozeMinutes(intent.getIntExtra(EXTRA_SNOOZE_MINUTES, currentSnoozeMinutes))
        val ringtoneUri = intent.getStringExtra(EXTRA_RINGTONE_URI) ?: currentRingtoneUri
        val vibrate = if (intent.hasExtra(EXTRA_VIBRATE)) intent.getBooleanExtra(EXTRA_VIBRATE, currentVibrate) else currentVibrate
        val gradualVolume = if (intent.hasExtra(EXTRA_GRADUAL_VOLUME)) {
            intent.getBooleanExtra(EXTRA_GRADUAL_VOLUME, currentGradualVolume)
        } else {
            currentGradualVolume
        }
        val challengeType = resolveSnoozeChallengeMode(
            incomingChallenge = intent.getStringExtra(EXTRA_CHALLENGE_TYPE),
            hasChallengeExtra = intent.hasExtra(EXTRA_CHALLENGE_TYPE),
            incomingAlarmId = alarmId,
            currentAlarmId = currentAlarmId,
            currentRawChallengeType = currentRawChallengeType
        )

        if (alarmId > 0L) {
            runCatching {
                AlarmScheduler.scheduleSnooze(
                    context = applicationContext,
                    alarmId = alarmId,
                    label = label,
                    snoozeMinutes = snoozeMinutes,
                    vibrate = vibrate,
                    gradualVolume = gradualVolume,
                    challengeType = challengeType,
                    ringtoneUri = ringtoneUri
                )
            }
        }
        stopAndFinish(alarmId)
    }

    private fun handleDismiss(intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, currentAlarmId)
        if (alarmId > 0L) {
            runCatching { AlarmScheduler.clearPersistedSnooze(applicationContext, alarmId) }
        }
        stopAndFinish(alarmId)
    }

    private fun stopAndFinish(alarmId: Long) {
        val previousAlarmId = currentAlarmId
        stopAlertingResources()
        activeAlarmIdFlow.value = null
        currentAlarmId = -1L
        cancelNotificationSafely(alarmId)
        if (previousAlarmId != alarmId) cancelNotificationSafely(previousAlarmId)
        stopForegroundSafely()
        stopSelf()
    }

    private fun cancelNotificationSafely(alarmId: Long) {
        try {
            NotificationManagerCompat.from(this).cancel(notificationIdFor(alarmId))
        } catch (_: SecurityException) {
            // Ignore notification manager denials during teardown.
        } catch (_: RuntimeException) {
            // Keep shutdown resilient on vendor notification service failures.
        }
    }

    private fun promoteToForeground(notificationId: Int, notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(notificationId, notification)
            }
            isForegroundActive = true
            true
        } catch (_: SecurityException) {
            isForegroundActive = false
            false
        } catch (_: IllegalStateException) {
            isForegroundActive = false
            false
        } catch (_: IllegalArgumentException) {
            isForegroundActive = false
            false
        }
    }

    private fun stopForegroundSafely() {
        if (!isForegroundActive) return
        isForegroundActive = false
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: SecurityException) {
            // Ignore platform state denials during teardown.
        } catch (_: IllegalStateException) {
            // Service may already be detached from foreground state.
        }
    }

    private fun buildRingingNotification(
        alarmId: Long,
        label: String,
        ringtoneUri: String?,
        snoozeMinutes: Int,
        vibrate: Boolean,
        gradualVolume: Boolean,
        challengeType: String
    ): Notification {
        AlarmScheduler.ensureNotificationChannel(this)
        val copy = buildRingingNotificationCopy(label, snoozeMinutes, Locale.getDefault())

        val activityIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_LABEL, label)
            putExtra(EXTRA_RINGTONE_URI, ringtoneUri)
            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(EXTRA_VIBRATE, vibrate)
            putExtra(EXTRA_GRADUAL_VOLUME, gradualVolume)
            putExtra(EXTRA_CHALLENGE_TYPE, challengeType)
        }
        val activityPendingIntent = PendingIntent.getActivity(
            this,
            AlarmScheduler.requestCodeFor(safeId(alarmId), RC_FULLSCREEN_OFFSET),
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(this, AlarmRingingService::class.java).apply {
            action = ACTION_SNOOZE
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_LABEL, label)
            putExtra(EXTRA_RINGTONE_URI, ringtoneUri)
            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(EXTRA_VIBRATE, vibrate)
            putExtra(EXTRA_GRADUAL_VOLUME, gradualVolume)
            putExtra(EXTRA_CHALLENGE_TYPE, challengeType)
        }
        val snoozePendingIntent = PendingIntent.getService(
            this,
            AlarmScheduler.requestCodeFor(safeId(alarmId), RC_SNOOZE_ACTION_OFFSET),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(this, AlarmRingingService::class.java).apply {
            action = ACTION_DISMISS
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        val dismissPendingIntent = PendingIntent.getService(
            this,
            AlarmScheduler.requestCodeFor(safeId(alarmId), RC_DISMISS_ACTION_OFFSET),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val publicVersion = NotificationCompat.Builder(this, AlarmScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(copy.publicTitle)
            .setContentText(copy.contentText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .setSound(null)
            .build()

        val builder = NotificationCompat.Builder(this, AlarmScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(copy.privateTitle)
            .setContentText(copy.contentText)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setSound(null)
            .setContentIntent(activityPendingIntent)
            .setFullScreenIntent(activityPendingIntent, true)
            .addAction(android.R.drawable.ic_popup_reminder, copy.snoozeActionLabel, snoozePendingIntent)
        if (shouldShowQuickDismissAction(challengeType)) {
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, copy.dismissActionLabel, dismissPendingIntent)
        }
        return builder.build()
    }

    private fun acquireWakeLock() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            releaseWakeLock()
            val lock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
            wakeLock = lock
        } catch (_: SecurityException) {
            wakeLock = null
        } catch (_: RuntimeException) {
            wakeLock = null
        }
    }

    private fun releaseWakeLock() {
        val existing = wakeLock
        wakeLock = null
        if (existing == null) return
        try {
            if (existing.isHeld) existing.release()
        } catch (_: RuntimeException) {
            // WakeLock may already have expired or been released.
        }
    }

    private fun startAlarmAudio(ringtoneUri: String?, gradualVolume: Boolean) {
        val generation = ++playbackGeneration
        val candidates = buildRingtoneCandidates(ringtoneUri)
        if (candidates.isEmpty()) return

        requestAlarmAudioFocus()

        audioStartJob = serviceScope.launch(Dispatchers.IO) {
            val prepared = prepareFirstPlayablePlayer(candidates)
            if (prepared == null) {
                withContext(Dispatchers.Main.immediate) {
                    if (generation == playbackGeneration) abandonAlarmAudioFocus()
                }
                return@launch
            }
            var handoffComplete = false
            try {
                withContext(Dispatchers.Main.immediate) {
                    if (generation != playbackGeneration || !isActive) return@withContext
                    mediaPlayer = prepared
                    handoffComplete = true
                    val startVolume = if (gradualVolume) INITIAL_GRADUAL_VOLUME else MAX_VOLUME
                    runCatching {
                        prepared.setVolume(startVolume, startVolume)
                        prepared.start()
                    }.onFailure {
                        stopMediaPlayer()
                        abandonAlarmAudioFocus()
                        return@withContext
                    }
                    if (gradualVolume) startGradualVolumeRamp(generation)
                }
            } finally {
                if (!handoffComplete) runCatching { prepared.release() }
            }
        }
    }

    private suspend fun prepareFirstPlayablePlayer(candidates: List<Uri>): MediaPlayer? {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in candidates) {
            if (!currentCoroutineContext().isActive) return null
            var player: MediaPlayer? = null
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(attributes)
                    setDataSource(applicationContext, uri)
                    isLooping = true
                    setOnErrorListener { failedPlayer, _, _ ->
                        serviceScope.launch(Dispatchers.Main.immediate) {
                            if (mediaPlayer === failedPlayer) {
                                volumeRampJob?.cancel()
                                volumeRampJob = null
                                stopMediaPlayer()
                                abandonAlarmAudioFocus()
                            } else {
                                runCatching { failedPlayer.release() }
                            }
                        }
                        true
                    }
                    prepare()
                }
                return player
            } catch (_: SecurityException) {
                runCatching { player?.release() }
            } catch (_: Exception) {
                runCatching { player?.release() }
            }
        }
        return null
    }

    private fun buildRingtoneCandidates(rawUri: String?): List<Uri> {
        val candidates = ArrayList<Uri>(4)
        sanitizeRingtoneUri(rawUri)?.let { candidates.add(it) }
        runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) }.getOrNull()?.let { candidates.add(it) }
        runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) }.getOrNull()?.let { candidates.add(it) }
        runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) }.getOrNull()?.let { candidates.add(it) }
        return candidates.distinct()
    }

    private fun sanitizeRingtoneUri(rawUri: String?): Uri? {
        if (!isAllowedRingtoneUriString(rawUri)) return null
        return runCatching { Uri.parse(rawUri?.trim().orEmpty()) }.getOrNull()
    }

    private fun startGradualVolumeRamp(generation: Int) {
        volumeRampJob?.cancel()
        volumeRampJob = serviceScope.launch {
            val stepDelayMs = GRADUAL_VOLUME_DURATION_MS / GRADUAL_VOLUME_STEPS
            for (step in 1..GRADUAL_VOLUME_STEPS) {
                delay(stepDelayMs)
                if (!isActive || generation != playbackGeneration) return@launch
                val volume = computeGradualVolumeForStep(step, GRADUAL_VOLUME_STEPS)
                val activePlayer = mediaPlayer ?: return@launch
                runCatching { activePlayer.setVolume(volume, volume) }
            }
        }
    }

    private fun requestAlarmAudioFocus() {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { }
                .build()
            audioManager.requestAudioFocus(request)
            audioFocusRequest = request
        } catch (_: SecurityException) {
            audioFocusRequest = null
        } catch (_: RuntimeException) {
            audioFocusRequest = null
        }
    }

    private fun abandonAlarmAudioFocus() {
        val request = audioFocusRequest ?: return
        audioFocusRequest = null
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audioManager.abandonAudioFocusRequest(request)
        } catch (_: RuntimeException) {
            // AudioManager may fail transiently during shutdown.
        }
    }

    private fun startVibration() {
        try {
            val vibrator = resolveVibrator(this) ?: return
            if (!vibrator.hasVibrator()) return
            activeVibrator = vibrator
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(VIBRATION_PATTERN_MS, VIBRATION_AMPLITUDES, 0)
            } else {
                VibrationEffect.createWaveform(VIBRATION_PATTERN_MS, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build()
                vibrator.vibrate(effect, attrs)
            } else {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, attrs)
            }
        } catch (_: SecurityException) {
            activeVibrator = null
        } catch (_: RuntimeException) {
            activeVibrator = null
        }
    }

    private fun stopVibration() {
        val tracked = activeVibrator
        activeVibrator = null
        try {
            tracked?.cancel()
            val fallback = resolveVibrator(this)
            if (fallback != null && fallback !== tracked) fallback.cancel()
        } catch (_: SecurityException) {
            // Ignore vibrate permission revocation during teardown.
        } catch (_: RuntimeException) {
            // Ignore hardware service errors during teardown.
        }
    }

    private fun scheduleAutoStopTimeout() {
        autoStopJob?.cancel()
        autoStopJob = serviceScope.launch {
            delay(MAX_RING_DURATION_MS)
            if (isActive) stopAndFinish(currentAlarmId)
        }
    }

    private fun stopMediaPlayer() {
        val activePlayer = mediaPlayer ?: return
        mediaPlayer = null
        runCatching { if (activePlayer.isPlaying) activePlayer.stop() }
        runCatching { activePlayer.release() }
    }

    private fun stopAlertingResources() {
        playbackGeneration++
        audioStartJob?.cancel()
        audioStartJob = null
        volumeRampJob?.cancel()
        volumeRampJob = null
        autoStopJob?.cancel()
        autoStopJob = null
        stopMediaPlayer()
        stopVibration()
        abandonAlarmAudioFocus()
        releaseWakeLock()
    }

    private fun resolveVibrator(context: Context): Vibrator? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun notificationIdFor(alarmId: Long): Int =
        if (alarmId > 0L) AlarmScheduler.notificationIdFor(alarmId) else FALLBACK_NOTIFICATION_ID

    private fun safeId(alarmId: Long): Long = if (alarmId > 0L) alarmId else 1L

    companion object {
        const val ACTION_START = "team.pharos.clock.action.START_ALARM_RINGING"
        const val ACTION_SNOOZE = "team.pharos.clock.action.SNOOZE_ALARM_RINGING"
        const val ACTION_DISMISS = "team.pharos.clock.action.DISMISS_ALARM_RINGING"

        const val EXTRA_ALARM_ID = "extra_alarm_id"
        const val EXTRA_LABEL = "extra_alarm_label"
        const val EXTRA_RINGTONE_URI = "extra_ringtone_uri"
        const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
        const val EXTRA_VIBRATE = "extra_vibrate"
        const val EXTRA_GRADUAL_VOLUME = "extra_gradual_volume"
        const val EXTRA_CHALLENGE_TYPE = "extra_challenge_type"

        const val CHALLENGE_NONE = "NONE"
        const val CHALLENGE_MATH = "MATH"
        const val CHALLENGE_SHAKE = "SHAKE"

        private val activeAlarmIdFlow = MutableStateFlow<Long?>(null)
        val activeAlarmId: StateFlow<Long?> = activeAlarmIdFlow.asStateFlow()

        internal fun normalizeChallengeType(raw: String?): String = when (raw?.trim()?.uppercase(Locale.US)) {
            CHALLENGE_SHAKE -> CHALLENGE_SHAKE
            CHALLENGE_MATH, "MATH_EASY", "MATH_MEDIUM", "MATH_HARD" -> CHALLENGE_MATH
            else -> CHALLENGE_NONE
        }

        internal fun preserveChallengeMode(raw: String?): String = when (raw?.trim()?.uppercase(Locale.US)) {
            CHALLENGE_SHAKE -> CHALLENGE_SHAKE
            "MATH_EASY" -> "MATH_EASY"
            "MATH_MEDIUM" -> "MATH_MEDIUM"
            "MATH_HARD" -> "MATH_HARD"
            CHALLENGE_MATH -> CHALLENGE_MATH
            else -> CHALLENGE_NONE
        }

        internal fun sanitizeAlarmLabel(raw: String?): String = raw.orEmpty()
            .replace('\r', ' ').replace('\n', ' ')
            .filterNot { it.isISOControl() }.trim().take(MAX_LABEL_LENGTH)

        internal fun clampSnoozeMinutes(minutes: Int): Int =
            minutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)

        internal fun isAllowedRingtoneUriString(rawUri: String?): Boolean {
            val trimmed = rawUri?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.length > MAX_RINGTONE_URI_LENGTH) return false
            if (trimmed.any { it.isISOControl() }) return false
            val colonIndex = trimmed.indexOf(':')
            if (colonIndex <= 0) return false
            return trimmed.substring(0, colonIndex).lowercase(Locale.ROOT) in ALLOWED_RINGTONE_SCHEMES
        }

        internal fun buildRingingNotificationCopy(
            label: String?,
            snoozeMinutes: Int,
            locale: Locale = Locale.getDefault()
        ): RingingNotificationCopy {
            val isRu = locale.language.equals("ru", ignoreCase = true)
            val safeSnooze = clampSnoozeMinutes(snoozeMinutes)
            val publicTitle = if (isRu) "Будильник" else "Alarm"
            val sanitizedLabel = sanitizeAlarmLabel(label)
            return RingingNotificationCopy(
                privateTitle = sanitizedLabel.ifEmpty { publicTitle },
                publicTitle = publicTitle,
                contentText = if (isRu) "Будильник звонит" else "Alarm ringing",
                snoozeActionLabel = if (isRu) "Отложить ($safeSnooze мин)" else "Snooze ($safeSnooze min)",
                dismissActionLabel = if (isRu) "Выключить" else "Dismiss"
            )
        }

        internal fun shouldShowQuickDismissAction(challengeType: String?): Boolean =
            normalizeChallengeType(challengeType) == CHALLENGE_NONE

        internal fun resolveSnoozeChallengeMode(
            incomingChallenge: String?,
            hasChallengeExtra: Boolean,
            incomingAlarmId: Long,
            currentAlarmId: Long,
            currentRawChallengeType: String
        ): String {
            if (!hasChallengeExtra) return preserveChallengeMode(currentRawChallengeType)
            val incoming = preserveChallengeMode(incomingChallenge)
            return if (incoming == CHALLENGE_MATH &&
                incomingAlarmId == currentAlarmId &&
                normalizeChallengeType(currentRawChallengeType) == CHALLENGE_MATH
            ) {
                preserveChallengeMode(currentRawChallengeType)
            } else {
                incoming
            }
        }

        internal fun computeGradualVolumeForStep(step: Int, totalSteps: Int = GRADUAL_VOLUME_STEPS): Float {
            if (totalSteps <= 0) return MAX_VOLUME
            val fraction = step.coerceIn(0, totalSteps).toFloat() / totalSteps.toFloat()
            return (INITIAL_GRADUAL_VOLUME + (MAX_VOLUME - INITIAL_GRADUAL_VOLUME) * fraction)
                .coerceIn(INITIAL_GRADUAL_VOLUME, MAX_VOLUME)
        }
    }
}
