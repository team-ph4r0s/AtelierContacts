package team.pharos.clock.alarm

import android.app.AlarmManager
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val MAX_RING_DURATION_MS = 10L * 60L * 1000L
private const val WAKE_LOCK_TIMEOUT_MS = 10L * 60L * 1000L
private const val WAKE_LOCK_TAG = "pharos_clock:alarm_ringing"

private const val DEFAULT_SNOOZE_MINUTES = 10
private const val MIN_SNOOZE_MINUTES = 1
private const val MAX_SNOOZE_MINUTES = 60
private const val MILLIS_PER_MINUTE = 60_000L

private const val MAX_RINGTONE_URI_LENGTH = 512
private const val INITIAL_GRADUAL_VOLUME = 0.08f
private const val MAX_VOLUME = 1.0f
private const val GRADUAL_VOLUME_DURATION_MS = 30_000L
private const val GRADUAL_VOLUME_STEPS = 30

private const val FALLBACK_NOTIFICATION_ID = 39_999
private const val RC_FULLSCREEN_OFFSET = 10
private const val RC_SNOOZE_ACTION_OFFSET = 11
private const val RC_DISMISS_ACTION_OFFSET = 12
private const val RC_SNOOZE_ALARM_OFFSET = 13

private val ALLOWED_RINGTONE_SCHEMES = setOf("content", "android.resource")
private val VIBRATION_PATTERN_MS = longArrayOf(0L, 500L, 500L, 500L, 700L)
private val VIBRATION_AMPLITUDES = intArrayOf(0, 220, 0, 255, 0)

class AlarmRingingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaPlayer: MediaPlayer? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var volumeRampJob: Job? = null
    private var autoStopJob: Job? = null
    private var audioStartJob: Job? = null

    private var playbackGeneration: Int = 0
    private var currentAlarmId: Long = -1L
    private var currentLabel: String = ""
    private var currentRingtoneUri: String? = null
    private var currentSnoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES
    private var currentVibrate: Boolean = true
    private var currentGradualVolume: Boolean = false
    private var currentChallengeType: String = CHALLENGE_NONE

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_SNOOZE -> handleSnooze(intent)
            ACTION_DISMISS -> handleDismiss(intent)
            else -> {
                if (currentAlarmId <= 0L && mediaPlayer == null) {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopAlertingResources()
        activeAlarmIdFlow.value = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleStart(intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val label = intent.getStringExtra(EXTRA_LABEL).orEmpty().trim()
        val ringtoneUri = intent.getStringExtra(EXTRA_RINGTONE_URI)
        val snoozeMinutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES)
            .coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)
        val vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, true)
        val gradualVolume = intent.getBooleanExtra(EXTRA_GRADUAL_VOLUME, false)
        val challengeType = normalizeChallengeType(intent.getStringExtra(EXTRA_CHALLENGE_TYPE))

        stopAlertingResources()

        currentAlarmId = alarmId
        currentLabel = label
        currentRingtoneUri = ringtoneUri
        currentSnoozeMinutes = snoozeMinutes
        currentVibrate = vibrate
        currentGradualVolume = gradualVolume
        currentChallengeType = challengeType

        val notificationId = notificationIdFor(alarmId)
        val notification = buildRingingNotification(
            alarmId = alarmId,
            label = label,
            ringtoneUri = ringtoneUri,
            snoozeMinutes = snoozeMinutes,
            vibrate = vibrate,
            gradualVolume = gradualVolume,
            challengeType = challengeType
        )

        if (!promoteToForeground(notificationId, notification)) {
            activeAlarmIdFlow.value = null
            stopSelf()
            return
        }

        activeAlarmIdFlow.value = alarmId
        acquireWakeLock()
        startAlarmAudio(ringtoneUri = ringtoneUri, gradualVolume = gradualVolume)
        if (vibrate) {
            startVibration()
        }
        scheduleAutoStopTimeout()
    }

    private fun handleSnooze(intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, currentAlarmId)
        val label = intent.getStringExtra(EXTRA_LABEL)?.trim().orEmpty().ifEmpty { currentLabel }
        val snoozeMinutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, currentSnoozeMinutes)
            .coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)
        val ringtoneUri = intent.getStringExtra(EXTRA_RINGTONE_URI) ?: currentRingtoneUri
        val vibrate = if (intent.hasExtra(EXTRA_VIBRATE)) {
            intent.getBooleanExtra(EXTRA_VIBRATE, currentVibrate)
        } else {
            currentVibrate
        }
        val gradualVolume = if (intent.hasExtra(EXTRA_GRADUAL_VOLUME)) {
            intent.getBooleanExtra(EXTRA_GRADUAL_VOLUME, currentGradualVolume)
        } else {
            currentGradualVolume
        }
        val challengeType = if (intent.hasExtra(EXTRA_CHALLENGE_TYPE)) {
            normalizeChallengeType(intent.getStringExtra(EXTRA_CHALLENGE_TYPE))
        } else {
            currentChallengeType
        }

        if (alarmId > 0L) {
            scheduleSnoozeAlarm(
                alarmId = alarmId,
                label = label,
                snoozeMinutes = snoozeMinutes,
                ringtoneUri = ringtoneUri,
                vibrate = vibrate,
                gradualVolume = gradualVolume,
                challengeType = challengeType
            )
        }

        stopAndFinish(alarmId)
    }

    private fun handleDismiss(intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, currentAlarmId)
        stopAndFinish(alarmId)
    }

    private fun stopAndFinish(alarmId: Long) {
        stopAlertingResources()
        activeAlarmIdFlow.value = null
        currentAlarmId = -1L
        if (alarmId > 0L) {
            runCatching {
                NotificationManagerCompat.from(this).cancel(AlarmScheduler.notificationIdFor(alarmId))
            }
        }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun promoteToForeground(notificationId: Int, notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    notificationId,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(notificationId, notification)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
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
        val isRu = Locale.getDefault().language.equals("ru", ignoreCase = true)
        val fallbackTitle = if (isRu) "Будильник" else "Alarm"
        val title = label.ifEmpty { fallbackTitle }
        val contentText = if (isRu) "Будильник звонит" else "Alarm ringing"
        val snoozeLabel = if (isRu) "Отложить ($snoozeMinutes мин)" else "Snooze ($snoozeMinutes min)"
        val dismissLabel = if (isRu) "Выключить" else "Dismiss"

        val activityIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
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
            .setContentTitle(fallbackTitle)
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .build()

        return NotificationCompat.Builder(this, AlarmScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setSound(null)
            .setContentIntent(activityPendingIntent)
            .setFullScreenIntent(activityPendingIntent, true)
            .addAction(android.R.drawable.ic_popup_reminder, snoozeLabel, snoozePendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, dismissLabel, dismissPendingIntent)
            .build()
    }

    private fun acquireWakeLock() {
        runCatching {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val existing = wakeLock
            if (existing?.isHeld == true) {
                existing.release()
            }
            val lock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
            wakeLock = lock
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release()
                }
            }
        }
        wakeLock = null
    }

    private fun startAlarmAudio(ringtoneUri: String?, gradualVolume: Boolean) {
        val generation = ++playbackGeneration
        val candidates = buildRingtoneCandidates(ringtoneUri)
        if (candidates.isEmpty()) return

        requestAlarmAudioFocus()

        audioStartJob = serviceScope.launch(Dispatchers.IO) {
            val prepared = prepareFirstPlayablePlayer(candidates) ?: return@launch
            launch(Dispatchers.Main.immediate) {
                if (generation != playbackGeneration || !isActive) {
                    runCatching { prepared.release() }
                    return@launch
                }
                mediaPlayer = prepared
                val startVolume = if (gradualVolume) INITIAL_GRADUAL_VOLUME else MAX_VOLUME
                runCatching {
                    prepared.setVolume(startVolume, startVolume)
                    prepared.start()
                }.onFailure {
                    stopMediaPlayer()
                    return@launch
                }
                if (gradualVolume) {
                    startGradualVolumeRamp(generation)
                }
            }
        }
    }

    private fun prepareFirstPlayablePlayer(candidates: List<Uri>): MediaPlayer? {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in candidates) {
            var player: MediaPlayer? = null
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(attributes)
                    setDataSource(applicationContext, uri)
                    isLooping = true
                    setOnErrorListener { _, _, _ ->
                        stopMediaPlayer()
                        true
                    }
                    prepare()
                }
                return player
            } catch (_: Exception) {
                runCatching { player?.release() }
            }
        }
        return null
    }

    private fun buildRingtoneCandidates(rawUri: String?): List<Uri> {
        val candidates = ArrayList<Uri>(4)
        sanitizeRingtoneUri(rawUri)?.let { candidates.add(it) }
        runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) }
            .getOrNull()
            ?.let { candidates.add(it) }
        runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) }
            .getOrNull()
            ?.let { candidates.add(it) }
        runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) }
            .getOrNull()
            ?.let { candidates.add(it) }
        return candidates.distinct()
    }

    private fun sanitizeRingtoneUri(rawUri: String?): Uri? {
        val trimmed = rawUri?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_RINGTONE_URI_LENGTH) return null
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase(Locale.US) ?: return null
        return if (scheme in ALLOWED_RINGTONE_SCHEMES) parsed else null
    }

    private fun startGradualVolumeRamp(generation: Int) {
        volumeRampJob?.cancel()
        volumeRampJob = serviceScope.launch {
            val stepDelayMs = GRADUAL_VOLUME_DURATION_MS / GRADUAL_VOLUME_STEPS
            for (step in 1..GRADUAL_VOLUME_STEPS) {
                delay(stepDelayMs)
                if (!isActive || generation != playbackGeneration) return@launch
                val fraction = step.toFloat() / GRADUAL_VOLUME_STEPS.toFloat()
                val volume = INITIAL_GRADUAL_VOLUME + (MAX_VOLUME - INITIAL_GRADUAL_VOLUME) * fraction
                val activePlayer = mediaPlayer ?: return@launch
                runCatching { activePlayer.setVolume(volume, volume) }
            }
        }
    }

    private fun requestAlarmAudioFocus() {
        runCatching {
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
        }
    }

    private fun abandonAlarmAudioFocus() {
        val request = audioFocusRequest ?: return
        audioFocusRequest = null
        runCatching {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audioManager.abandonAudioFocusRequest(request)
        }
    }

    private fun startVibration() {
        runCatching {
            val vibrator = resolveVibrator(this) ?: return
            if (!vibrator.hasVibrator()) return
            val effect = VibrationEffect.createWaveform(
                VIBRATION_PATTERN_MS,
                VIBRATION_AMPLITUDES,
                0
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val vibrationAttributes = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vibrator.vibrate(effect, vibrationAttributes)
            } else {
                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttributes)
            }
        }
    }

    private fun stopVibration() {
        runCatching {
            resolveVibrator(this)?.cancel()
        }
    }

    private fun scheduleAutoStopTimeout() {
        autoStopJob?.cancel()
        autoStopJob = serviceScope.launch {
            delay(MAX_RING_DURATION_MS)
            if (isActive) {
                stopAndFinish(currentAlarmId)
            }
        }
    }

    private fun stopMediaPlayer() {
        val activePlayer = mediaPlayer ?: return
        mediaPlayer = null
        runCatching {
            if (activePlayer.isPlaying) {
                activePlayer.stop()
            }
        }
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

    private fun scheduleSnoozeAlarm(
        alarmId: Long,
        label: String,
        snoozeMinutes: Int,
        ringtoneUri: String?,
        vibrate: Boolean,
        gradualVolume: Boolean,
        challengeType: String
    ) {
        val appContext = applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAtMillis = System.currentTimeMillis() + snoozeMinutes * MILLIS_PER_MINUTE
        val triggerIntent = Intent(appContext, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_ALARM_TRIGGER
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, label)
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_LABEL, label)
            putExtra(EXTRA_RINGTONE_URI, ringtoneUri)
            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(EXTRA_VIBRATE, vibrate)
            putExtra(EXTRA_GRADUAL_VOLUME, gradualVolume)
            putExtra(EXTRA_CHALLENGE_TYPE, challengeType)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            AlarmScheduler.requestCodeFor(alarmId, RC_SNOOZE_ALARM_OFFSET),
            triggerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (AlarmScheduler.canScheduleExact(appContext)) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                return
            } catch (_: SecurityException) {
                // Fall back to inexact alarm if exact alarm permission is unavailable.
            }
        }

        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        } catch (_: SecurityException) {
            // Ignored when scheduling is restricted by the system.
        }
    }

    private fun resolveVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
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
    }
}
