package team.pharos.dialer.ui

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.DateTimeFormatters
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.KeystoreKeyInvalidatedException
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.data.CallRecordingEntity
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.EncryptedRecordingStore
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.recording.WaveformSampler

private const val WAVEFORM_BAR_COUNT = 64
private const val SKIP_INTERVAL_MS = 10_000L
private const val POLL_INTERVAL_MS = 80L
private const val SHARED_DIR_NAME = EncryptedRecordingStore.SHARED_DIR_NAME
private const val SHARED_CLEANUP_AGE_MS = 300_000L
private const val IO_COPY_BUFFER_BYTES = 32 * 1024
private const val MIN_BAR_FRACTION = 0.08f
private const val BAR_GAP_RATIO = 0.36f
private const val UNPLAYED_BAR_ALPHA = 0.28f

private val PlaybackSpeeds = listOf(0.5f, 1.0f, 1.5f, 2.0f)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val SurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val SpeedChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val WaveformHeight = 64.dp
private val PlayButtonSize = 60.dp
private val SkipIconSize = 26.dp
private val ActionIconSize = 18.dp
private val HairlineWidth = 0.5.dp
private val SpinnerSize = 24.dp
private val SpinnerStroke = 2.5.dp
private val ScrubberCursorWidth = 2.dp
private val SpeedChipMinHeight = 40.dp

private val PlaybackAudioAttributes: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

private val SharedCacheCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private sealed interface PlayerLoadState {
    data object Decrypting : PlayerLoadState
    data class Ready(val file: File) : PlayerLoadState
    data class Error(val keyInvalidated: Boolean = false) : PlayerLoadState
}

private class PlaybackAudioFocusController(
    context: Context,
    private val onFocusLost: (transient: Boolean) -> Unit,
    private val onFocusGained: () -> Unit
) {
    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus: Boolean = false

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val dispatch = {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    hasFocus = true
                    onFocusGained()
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    hasFocus = false
                    onFocusLost(false)
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    hasFocus = false
                    onFocusLost(true)
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatch()
        } else {
            mainHandler.post(dispatch)
        }
    }

    fun requestFocus(): Boolean {
        val manager = audioManager ?: return true
        if (hasFocus) return true
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = focusRequest ?: AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
                    .setAudioAttributes(PlaybackAudioAttributes)
                    .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
                    .build()
                    .also { focusRequest = it }
                manager.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                manager.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasFocus
    }

    fun abandonFocus() {
        val manager = audioManager
        val request = focusRequest
        focusRequest = null
        hasFocus = false
        if (manager == null) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (request != null) {
                    manager.abandonAudioFocusRequest(request)
                }
            } else {
                @Suppress("DEPRECATION")
                manager.abandonAudioFocus(focusChangeListener)
            }
        }
    }
}

@Composable
fun RecordingPlayerSheetContent(
    recording: CallRecordingEntity,
    onSaveNote: (recordingId: Long, note: String) -> Unit,
    onToggleStar: (CallRecordingEntity) -> Unit,
    onDelete: (CallRecordingEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenContact: (() -> Unit)? = null,
    onCreateCalendarEvent: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }
    val appContext = context.applicationContext ?: context
    val store = remember(appContext) { EncryptedRecordingStore(appContext) }
    val haptics = rememberPharosHaptics()
    val scope = rememberCoroutineScope()

    val peaks = remember(recording.waveformPeaks) {
        WaveformSampler.decodePeaks(recording.waveformPeaks, WAVEFORM_BAR_COUNT)
    }

    var loadState by remember(recording.id) { mutableStateOf<PlayerLoadState>(PlayerLoadState.Decrypting) }
    var decryptAttempt by remember(recording.id) { mutableIntStateOf(0) }
    var isPlayerPrepared by remember(recording.id) { mutableStateOf(false) }
    var isPlaying by remember(recording.id) { mutableStateOf(false) }
    var positionMs by remember(recording.id) { mutableLongStateOf(0L) }
    var durationMs by remember(recording.id) { mutableLongStateOf(recording.durationMs.coerceAtLeast(0L)) }
    var playbackSpeed by remember(recording.id) { mutableFloatStateOf(1.0f) }
    var playbackError by remember(recording.id) { mutableStateOf<String?>(null) }
    var isScrubbing by remember(recording.id) { mutableStateOf(false) }
    var scrubFraction by remember(recording.id) { mutableFloatStateOf(0f) }
    var isSharing by remember(recording.id) { mutableStateOf(false) }
    var shareError by remember(recording.id) { mutableStateOf<String?>(null) }
    var noteText by remember(recording.id) { mutableStateOf(recording.note) }
    var noteJustSaved by remember(recording.id) { mutableStateOf(false) }
    var showDeleteDialog by remember(recording.id) { mutableStateOf(false) }

    val activeFileRef = remember(recording.id) { arrayOfNulls<File>(1) }
    val activePlayerRef = remember(recording.id) { arrayOfNulls<MediaPlayer>(1) }
    val resumeOnFocusGainRef = remember(recording.id) { booleanArrayOf(false) }
    val currentSpeed by rememberUpdatedState(playbackSpeed)
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val currentIsPrepared by rememberUpdatedState(isPlayerPrepared)
    val playbackErrorMessage = stringResource(R.string.recording_player_playback_error)
    val shareErrorMessage = stringResource(R.string.recording_player_share_error)
    val shareChooserTitle = stringResource(R.string.recording_player_share_chooser)

    val onFocusLostCallback: (Boolean) -> Unit = { transient ->
        val wasPlaying = currentIsPlaying
        resumeOnFocusGainRef[0] = transient && wasPlaying
        activePlayerRef[0]?.let { player ->
            if (wasPlaying) {
                runCatching { player.pause() }
            }
        }
        isPlaying = false
    }
    val handleFocusLost by rememberUpdatedState(onFocusLostCallback)

    val onFocusGainedCallback: () -> Unit = {
        val shouldResume = resumeOnFocusGainRef[0]
        resumeOnFocusGainRef[0] = false
        val player = activePlayerRef[0]
        if (shouldResume && player != null && currentIsPrepared && !currentIsPlaying) {
            val started = runCatching {
                player.start()
                applyPlaybackSpeed(player, currentSpeed)
            }.isSuccess
            if (started) {
                isPlaying = true
            } else {
                playbackError = playbackErrorMessage
            }
        }
    }
    val handleFocusGained by rememberUpdatedState(onFocusGainedCallback)

    val audioFocusController = remember(appContext, recording.id) {
        PlaybackAudioFocusController(
            context = appContext,
            onFocusLost = { transient -> handleFocusLost(transient) },
            onFocusGained = { handleFocusGained() }
        )
    }

    DisposableEffect(appContext, recording.id, isPlaying) {
        if (!isPlaying) return@DisposableEffect onDispose {}
        val noisyReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
                resumeOnFocusGainRef[0] = false
                activePlayerRef[0]?.let { player ->
                    runCatching { player.pause() }
                }
                isPlaying = false
                audioFocusController.abandonFocus()
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        val registered = runCatching {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            true
        }.getOrDefault(false)
        onDispose {
            if (registered) {
                runCatching { appContext.unregisterReceiver(noisyReceiver) }
            }
        }
    }

    DisposableEffect(recording.id, store, audioFocusController) {
        onDispose {
            resumeOnFocusGainRef[0] = false
            audioFocusController.abandonFocus()
            releasePlayer(activePlayerRef[0])
            activePlayerRef[0] = null
            val fileToWipe = activeFileRef[0]
            activeFileRef[0] = null
            store.wipeTempFile(fileToWipe)
            scheduleSharedCacheCleanup(File(appContext.cacheDir, SHARED_DIR_NAME))
        }
    }

    LaunchedEffect(recording.id, decryptAttempt) {
        resumeOnFocusGainRef[0] = false
        audioFocusController.abandonFocus()
        releasePlayer(activePlayerRef[0])
        activePlayerRef[0] = null
        activeFileRef[0]?.let { previous ->
            activeFileRef[0] = null
            withContext(NonCancellable + Dispatchers.IO) {
                store.wipeTempFile(previous)
            }
        }

        isPlayerPrepared = false
        isPlaying = false
        positionMs = 0L
        durationMs = recording.durationMs.coerceAtLeast(0L)
        playbackError = null
        shareError = null
        loadState = PlayerLoadState.Decrypting

        val playbackDir = File(appContext.cacheDir, EncryptedRecordingStore.DEFAULT_PLAYBACK_DIR_NAME)
        val result = store.decryptToTempFile(recording, playbackDir)
        if (result.isFailure) {
            loadState = PlayerLoadState.Error(
                keyInvalidated = result.exceptionOrNull() is KeystoreKeyInvalidatedException
            )
            return@LaunchedEffect
        }

        val decryptedFile = result.getOrThrow()
        if (!coroutineContext.isActive) {
            withContext(NonCancellable + Dispatchers.IO) {
                store.wipeTempFile(decryptedFile)
            }
            return@LaunchedEffect
        }

        activeFileRef[0] = decryptedFile
        loadState = PlayerLoadState.Ready(decryptedFile)

        val player = MediaPlayer()
        activePlayerRef[0] = player
        val preparedStarted = configureAndPrepareMediaPlayer(
            player = player,
            file = decryptedFile,
            onPrepared = { prepared ->
                if (activePlayerRef[0] !== prepared) {
                    releasePlayer(prepared)
                    return@configureAndPrepareMediaPlayer
                }
                val detectedDuration = runCatching { prepared.duration.toLong() }.getOrDefault(0L)
                if (detectedDuration > 0L) {
                    durationMs = detectedDuration
                }
                isPlayerPrepared = true
            },
            onCompletion = { completed ->
                if (activePlayerRef[0] === completed) {
                    resumeOnFocusGainRef[0] = false
                    isPlaying = false
                    positionMs = durationMs
                    audioFocusController.abandonFocus()
                }
            },
            onError = { errored ->
                if (activePlayerRef[0] === errored) {
                    resumeOnFocusGainRef[0] = false
                    isPlaying = false
                    isPlayerPrepared = false
                    playbackError = playbackErrorMessage
                    audioFocusController.abandonFocus()
                }
            }
        )

        if (!preparedStarted) {
            if (activePlayerRef[0] === player) {
                activePlayerRef[0] = null
            }
            playbackError = playbackErrorMessage
        }
    }

    LaunchedEffect(recording.id, isPlaying, isPlayerPrepared, isScrubbing) {
        if (!isPlaying || !isPlayerPrepared) return@LaunchedEffect
        while (isActive && isPlaying) {
            delay(POLL_INTERVAL_MS)
            if (!isScrubbing) {
                val player = activePlayerRef[0]
                if (player != null) {
                    val currentPos = runCatching { player.currentPosition.toLong() }.getOrNull()
                    if (currentPos != null) {
                        positionMs = currentPos.coerceIn(0L, durationMs.coerceAtLeast(currentPos))
                    }
                }
            }
        }
    }

    val effectiveDurationMs = durationMs.coerceAtLeast(0L)
    val playbackProgress = when {
        isScrubbing -> scrubFraction.coerceIn(0f, 1f)
        effectiveDurationMs > 0L -> (positionMs.toFloat() / effectiveDurationMs).coerceIn(0f, 1f)
        else -> 0f
    }
    val displayedPositionMs = if (isScrubbing && effectiveDurationMs > 0L) {
        (scrubFraction * effectiveDurationMs).toLong().coerceIn(0L, effectiveDurationMs)
    } else {
        positionMs.coerceIn(0L, effectiveDurationMs.coerceAtLeast(positionMs))
    }

    val seekToMillis: (Long) -> Unit = { targetMs ->
        val clamped = if (effectiveDurationMs > 0L) {
            targetMs.coerceIn(0L, effectiveDurationMs)
        } else {
            0L
        }
        positionMs = clamped
        val player = activePlayerRef[0]
        if (player != null && isPlayerPrepared) {
            runCatching { player.seekTo(clamped.toInt()) }
        }
    }

    val togglePlayPause: () -> Unit = {
        val player = activePlayerRef[0]
        if (player != null && isPlayerPrepared) {
            if (isPlaying) {
                resumeOnFocusGainRef[0] = false
                runCatching { player.pause() }
                isPlaying = false
                audioFocusController.abandonFocus()
            } else {
                playbackError = null
                if (audioFocusController.requestFocus()) {
                    if (effectiveDurationMs > 0L && positionMs >= effectiveDurationMs) {
                        runCatching { player.seekTo(0) }
                        positionMs = 0L
                    }
                    val started = runCatching {
                        player.start()
                        applyPlaybackSpeed(player, currentSpeed)
                    }.isSuccess
                    if (started) {
                        isPlaying = true
                    } else {
                        audioFocusController.abandonFocus()
                        playbackError = playbackErrorMessage
                    }
                }
            }
            haptics.tick()
        }
    }

    val selectSpeed: (Float) -> Unit = { speed ->
        playbackSpeed = speed
        haptics.tick()
        val player = activePlayerRef[0]
        if (player != null && isPlayerPrepared && isPlaying) {
            applyPlaybackSpeed(player, speed)
        }
    }

    val readyFile = (loadState as? PlayerLoadState.Ready)?.file
    val canShare = readyFile != null && !isSharing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        RecordingHeader(
            recording = recording,
            onToggleStar = {
                haptics.tick()
                onToggleStar(recording)
            },
            onDismiss = onDismiss
        )

        PlayerCard(
            loadState = loadState,
            peaks = peaks,
            progress = playbackProgress,
            displayedPositionMs = displayedPositionMs,
            totalDurationMs = effectiveDurationMs,
            formatLabel = resolveRecordingFormat(recording.format).name,
            isPlayerPrepared = isPlayerPrepared,
            isPlaying = isPlaying,
            playbackSpeed = playbackSpeed,
            playbackError = playbackError,
            onRetryDecrypt = {
                haptics.tick()
                decryptAttempt += 1
            },
            onScrubStart = { fraction ->
                isScrubbing = true
                scrubFraction = fraction.coerceIn(0f, 1f)
            },
            onScrubChange = { fraction ->
                scrubFraction = fraction.coerceIn(0f, 1f)
            },
            onScrubEnd = { fraction ->
                val clamped = fraction.coerceIn(0f, 1f)
                isScrubbing = false
                scrubFraction = clamped
                seekToMillis((clamped * effectiveDurationMs).toLong())
            },
            onSeekFraction = { fraction ->
                val clamped = fraction.coerceIn(0f, 1f)
                scrubFraction = clamped
                seekToMillis((clamped * effectiveDurationMs).toLong())
                haptics.dragDetent()
            },
            onRewind = {
                seekToMillis(positionMs - SKIP_INTERVAL_MS)
                haptics.tick()
            },
            onForward = {
                seekToMillis(positionMs + SKIP_INTERVAL_MS)
                haptics.tick()
            },
            onTogglePlayPause = togglePlayPause,
            onSelectSpeed = selectSpeed
        )

        NoteEditorSection(
            noteText = noteText,
            hasUnsavedChanges = noteText != recording.note,
            showSavedConfirmation = noteJustSaved && noteText == recording.note,
            onNoteChange = { updated ->
                noteText = updated
                noteJustSaved = false
            },
            onSave = {
                haptics.confirm()
                onSaveNote(recording.id, noteText)
                noteJustSaved = true
            }
        )

        if (onOpenContact != null || onCreateCalendarEvent != null) {
            InteropActionsRow(
                isRu = isRu,
                onOpenContact = onOpenContact?.let { callback ->
                    {
                        haptics.tick()
                        callback()
                    }
                },
                onCreateCalendarEvent = onCreateCalendarEvent?.let { callback ->
                    {
                        haptics.tick()
                        callback()
                    }
                }
            )
        }

        if (shareError != null) {
            Text(
                text = shareError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = PharosTheme.colors.danger
            )
        }

        BottomActionsRow(
            canShare = canShare,
            isSharing = isSharing,
            onShare = {
                val source = activeFileRef[0] ?: return@BottomActionsRow
                haptics.tick()
                shareError = null
                isSharing = true
                scope.launch {
                    val shareResult = shareDecryptedRecording(
                        context = context,
                        sourceFile = source,
                        recording = recording,
                        chooserTitle = shareChooserTitle
                    )
                    isSharing = false
                    if (shareResult.isFailure) {
                        shareError = shareErrorMessage
                    }
                }
            },
            onDeleteClick = {
                haptics.warning()
                showDeleteDialog = true
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.recording_player_delete_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.recording_player_delete_confirm_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        haptics.warning()
                        onDelete(recording)
                    },
                    shape = ControlShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.recording_player_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun RecordingHeader(
    recording: CallRecordingEntity,
    onToggleStar: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val formattedPhone = remember(recording.phoneNumber) {
        if (recording.phoneNumber.isBlank()) "" else PhoneNormalizer.format(recording.phoneNumber)
    }
    val displayTitle = recording.contactName.trim()
        .ifEmpty { formattedPhone }
        .ifEmpty { stringResource(R.string.recents_unknown) }

    val directionLabel = when (recording.direction.uppercase(Locale.ROOT)) {
        "INCOMING" -> stringResource(R.string.recording_player_direction_incoming)
        "OUTGOING" -> stringResource(R.string.recording_player_direction_outgoing)
        else -> stringResource(R.string.recording_player_direction_call)
    }
    val timestampLabel = remember(context, recording.startedAtMillis) {
        DateUtils.formatDateTime(
            context,
            recording.startedAtMillis,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
        )
    }
    val sizeLabel = remember(context, recording.fileSizeBytes) {
        Formatter.formatShortFileSize(context, recording.fileSizeBytes.coerceAtLeast(0L))
    }
    val metadataLine = remember(directionLabel, timestampLabel, sizeLabel) {
        listOf(directionLabel, timestampLabel, sizeLabel).joinToString(" · ")
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (recording.contactName.isNotBlank() && formattedPhone.isNotBlank()) {
                Text(
                    text = formattedPhone,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = metadataLine,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onToggleStar,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = if (recording.isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                contentDescription = stringResource(
                    if (recording.isStarred) R.string.recording_player_unstar else R.string.recording_player_star
                ),
                tint = if (recording.isStarred) {
                    PharosTheme.colors.warning
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.action_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PlayerCard(
    loadState: PlayerLoadState,
    peaks: List<Float>,
    progress: Float,
    displayedPositionMs: Long,
    totalDurationMs: Long,
    formatLabel: String,
    isPlayerPrepared: Boolean,
    isPlaying: Boolean,
    playbackSpeed: Float,
    playbackError: String?,
    onRetryDecrypt: () -> Unit,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onSeekFraction: (Float) -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSelectSpeed: (Float) -> Unit
) {
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = SurfaceShape,
        color = PharosTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        when (loadState) {
            PlayerLoadState.Decrypting -> DecryptingContent()
            is PlayerLoadState.Error -> DecryptErrorContent(onRetry = onRetryDecrypt)
            is PlayerLoadState.Ready -> ReadyPlayerContent(
                peaks = peaks,
                progress = progress,
                displayedPositionMs = displayedPositionMs,
                totalDurationMs = totalDurationMs,
                formatLabel = formatLabel,
                isPlayerPrepared = isPlayerPrepared,
                isPlaying = isPlaying,
                playbackSpeed = playbackSpeed,
                playbackError = playbackError,
                onScrubStart = onScrubStart,
                onScrubChange = onScrubChange,
                onScrubEnd = onScrubEnd,
                onSeekFraction = onSeekFraction,
                onRewind = onRewind,
                onForward = onForward,
                onTogglePlayPause = onTogglePlayPause,
                onSelectSpeed = onSelectSpeed
            )
        }
    }
}

@Composable
private fun DecryptingContent() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xxl),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(SpinnerSize),
            strokeWidth = SpinnerStroke,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Text(
            text = stringResource(R.string.recording_player_decrypting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DecryptErrorContent(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(PharosSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = PharosTheme.colors.danger,
            modifier = Modifier.size(28.dp)
        )
        Text(
            text = stringResource(R.string.recording_player_decrypt_error_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.recording_player_decrypt_error_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        OutlinedButton(
            onClick = onRetry,
            shape = ControlShape,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(stringResource(R.string.recording_player_retry))
        }
    }
}

@Composable
private fun ReadyPlayerContent(
    peaks: List<Float>,
    progress: Float,
    displayedPositionMs: Long,
    totalDurationMs: Long,
    formatLabel: String,
    isPlayerPrepared: Boolean,
    isPlaying: Boolean,
    playbackSpeed: Float,
    playbackError: String?,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onSeekFraction: (Float) -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSelectSpeed: (Float) -> Unit
) {
    val currentTimeText = DateTimeFormatters.formatDuration(displayedPositionMs)
    val totalTimeText = DateTimeFormatters.formatDuration(totalDurationMs)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        WaveformScrubber(
            peaks = peaks,
            progress = progress,
            enabled = isPlayerPrepared && totalDurationMs > 0L,
            onScrubStart = onScrubStart,
            onScrubChange = onScrubChange,
            onScrubEnd = onScrubEnd,
            onSeekFraction = onSeekFraction
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$currentTimeText / $totalTimeText",
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = formatLabel,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = PharosSpacing.xxs),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onRewind,
                enabled = isPlayerPrepared,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Replay10,
                    contentDescription = stringResource(R.string.recording_player_rewind_10),
                    tint = if (isPlayerPrepared) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
                    modifier = Modifier.size(SkipIconSize)
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.lg))

            FilledIconButton(
                onClick = onTogglePlayPause,
                enabled = isPlayerPrepared,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                    disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
                ),
                modifier = Modifier.size(PlayButtonSize)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.recording_player_pause else R.string.recording_player_play
                    ),
                    modifier = Modifier.size(30.dp)
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.lg))

            IconButton(
                onClick = onForward,
                enabled = isPlayerPrepared,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Forward10,
                    contentDescription = stringResource(R.string.recording_player_forward_10),
                    tint = if (isPlayerPrepared) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
                    modifier = Modifier.size(SkipIconSize)
                )
            }
        }

        SpeedSelectorRow(
            selectedSpeed = playbackSpeed,
            enabled = isPlayerPrepared,
            onSelectSpeed = onSelectSpeed
        )

        if (!playbackError.isNullOrBlank()) {
            Text(
                text = playbackError,
                style = MaterialTheme.typography.bodySmall,
                color = PharosTheme.colors.danger,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun WaveformScrubber(
    peaks: List<Float>,
    progress: Float,
    enabled: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onSeekFraction: (Float) -> Unit
) {
    val playedColor = MaterialTheme.colorScheme.primary
    val unplayedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = UNPLAYED_BAR_ALPHA)
    val cursorColor = MaterialTheme.colorScheme.primary
    val waveformDescription = stringResource(R.string.recording_player_waveform_desc)

    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrubChange by rememberUpdatedState(onScrubChange)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val currentOnSeekFraction by rememberUpdatedState(onSeekFraction)

    var latestDragFraction by remember { mutableFloatStateOf(progress) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(WaveformHeight)
            .semantics {
                contentDescription = waveformDescription
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = progress.coerceIn(0f, 1f),
                    range = 0f..1f
                )
                if (enabled) {
                    setProgress { target ->
                        currentOnSeekFraction(target.coerceIn(0f, 1f))
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    currentOnSeekFraction((offset.x / width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val fraction = (offset.x / width).coerceIn(0f, 1f)
                        latestDragFraction = fraction
                        currentOnScrubStart(fraction)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val fraction = (change.position.x / width).coerceIn(0f, 1f)
                        latestDragFraction = fraction
                        currentOnScrubChange(fraction)
                    },
                    onDragEnd = {
                        currentOnScrubEnd(latestDragFraction)
                    },
                    onDragCancel = {
                        currentOnScrubEnd(latestDragFraction)
                    }
                )
            }
    ) {
        val count = WAVEFORM_BAR_COUNT
        if (size.width <= 0f || size.height <= 0f) return@Canvas

        val slotWidth = size.width / count
        val barWidth = (slotWidth * (1f - BAR_GAP_RATIO)).coerceAtLeast(2f)
        val horizontalOffset = (slotWidth - barWidth) / 2f
        val maxBarHeight = size.height * 0.88f
        val centerY = size.height / 2f
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val clampedProgress = progress.coerceIn(0f, 1f)

        for (index in 0 until count) {
            val rawPeak = peaks.getOrElse(index) { 0f }.coerceIn(0f, 1f)
            val amplitude = rawPeak.coerceAtLeast(MIN_BAR_FRACTION)
            val barHeight = (maxBarHeight * amplitude).coerceAtLeast(barWidth)
            val barCenterFraction = (index + 0.5f) / count
            val barColor = if (barCenterFraction <= clampedProgress && clampedProgress > 0f) {
                playedColor
            } else {
                unplayedColor
            }

            drawRoundRect(
                color = barColor,
                topLeft = Offset(
                    x = index * slotWidth + horizontalOffset,
                    y = centerY - barHeight / 2f
                ),
                size = Size(width = barWidth, height = barHeight),
                cornerRadius = corner
            )
        }

        if (enabled && clampedProgress > 0f && clampedProgress < 1f) {
            val cursorWidthPx = ScrubberCursorWidth.toPx()
            val cursorX = (clampedProgress * size.width - cursorWidthPx / 2f)
                .coerceIn(0f, (size.width - cursorWidthPx).coerceAtLeast(0f))
            drawRoundRect(
                color = cursorColor,
                topLeft = Offset(x = cursorX, y = 0f),
                size = Size(width = cursorWidthPx, height = size.height),
                cornerRadius = CornerRadius(cursorWidthPx / 2f, cursorWidthPx / 2f)
            )
        }
    }
}

@Composable
private fun SpeedSelectorRow(
    selectedSpeed: Float,
    enabled: Boolean,
    onSelectSpeed: (Float) -> Unit
) {
    val groupLabel = stringResource(R.string.recording_player_speed_label)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = groupLabel },
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaybackSpeeds.forEach { speed ->
            val isSelected = selectedSpeed == speed
            val formattedNumber = if (speed == speed.toInt().toFloat()) {
                speed.toInt().toString()
            } else {
                speed.toString()
            }
            val label = stringResource(R.string.recording_player_speed_value, formattedNumber)
            val containerColor = if (isSelected) {
                PharosTheme.colors.accentSoft
            } else {
                Color.Transparent
            }
            val textColor = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                isSelected -> PharosTheme.colors.accentInk
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = SpeedChipMinHeight)
                    .clip(SpeedChipShape)
                    .background(containerColor)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = { onSelectSpeed(speed) }
                    )
                    .semantics { selected = isSelected }
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = PharosTextStyles.tabularNumberCaption.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = textColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun NoteEditorSection(
    noteText: String,
    hasUnsavedChanges: Boolean,
    showSavedConfirmation: Boolean,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        OutlinedTextField(
            value = noteText,
            onValueChange = onNoteChange,
            label = { Text(stringResource(R.string.recording_player_note_label)) },
            placeholder = { Text(stringResource(R.string.recording_player_note_placeholder)) },
            minLines = 2,
            maxLines = 4,
            shape = ControlShape,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showSavedConfirmation) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = PharosTheme.colors.success,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.recording_player_note_saved),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.success
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }

            Button(
                onClick = onSave,
                enabled = hasUnsavedChanges,
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InteropActionsRow(
    isRu: Boolean,
    onOpenContact: (() -> Unit)?,
    onCreateCalendarEvent: (() -> Unit)?
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        if (onOpenContact != null) {
            AssistChip(
                onClick = onOpenContact,
                label = {
                    Text(
                        text = if (isRu) "Открыть в PharosContacts" else "Open in PharosContacts",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                },
                shape = SpeedChipShape,
                colors = AssistChipDefaults.assistChipColors(
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    leadingIconContentColor = PharosTheme.colors.accentInk
                ),
                border = AssistChipDefaults.assistChipBorder(
                    enabled = true,
                    borderColor = PharosTheme.colors.hairline
                ),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            )
        }
        if (onCreateCalendarEvent != null) {
            AssistChip(
                onClick = onCreateCalendarEvent,
                label = {
                    Text(
                        text = if (isRu) "Событие в PharosCalendar" else "Event in PharosCalendar",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Event,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                },
                shape = SpeedChipShape,
                colors = AssistChipDefaults.assistChipColors(
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    leadingIconContentColor = PharosTheme.colors.accentInk
                ),
                border = AssistChipDefaults.assistChipBorder(
                    enabled = true,
                    borderColor = PharosTheme.colors.hairline
                ),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            )
        }
    }
}

@Composable
private fun BottomActionsRow(
    canShare: Boolean,
    isSharing: Boolean,
    onShare: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onShare,
            enabled = canShare,
            shape = ControlShape,
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            if (isSharing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(ActionIconSize),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(ActionIconSize)
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.recording_player_share),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        TextButton(
            onClick = onDeleteClick,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = PharosTheme.colors.danger,
                modifier = Modifier.size(ActionIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.recording_player_delete),
                color = PharosTheme.colors.danger,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun configureAndPrepareMediaPlayer(
    player: MediaPlayer,
    file: File,
    onPrepared: (MediaPlayer) -> Unit,
    onCompletion: (MediaPlayer) -> Unit,
    onError: (MediaPlayer) -> Unit
): Boolean {
    return try {
        player.setAudioAttributes(PlaybackAudioAttributes)
        player.setDataSource(file.absolutePath)
        player.setOnPreparedListener(onPrepared)
        player.setOnCompletionListener(onCompletion)
        player.setOnErrorListener { mp, _, _ ->
            onError(mp)
            true
        }
        player.prepareAsync()
        true
    } catch (_: Exception) {
        releasePlayer(player)
        false
    }
}

private fun applyPlaybackSpeed(player: MediaPlayer, speed: Float) {
    runCatching {
        val params = PlaybackParams().setSpeed(speed)
        player.playbackParams = params
    }
}

private fun releasePlayer(player: MediaPlayer?) {
    if (player == null) return
    runCatching {
        if (player.isPlaying) {
            player.stop()
        }
    }
    runCatching { player.reset() }
    runCatching { player.release() }
}

private suspend fun shareDecryptedRecording(
    context: Context,
    sourceFile: File,
    recording: CallRecordingEntity,
    chooserTitle: String
): Result<Unit> = runCatchingCancellable {
    val appContext = context.applicationContext ?: context
    val format = resolveRecordingFormat(recording.format)
    val createdShareFile = AtomicReference<File?>(null)
    var handedOffToChooser = false
    try {
        val shareFile = withContext(Dispatchers.IO) {
            val sharedDir = File(appContext.cacheDir, SHARED_DIR_NAME)
            if (!sharedDir.exists() && !sharedDir.mkdirs() && !sharedDir.isDirectory) {
                error("Unable to create shared cache directory")
            }
            SafFileHelper.cleanupSharedCache(sharedDir, SHARED_CLEANUP_AGE_MS)

            val target = File(sharedDir, "pharos_recording_${recording.id}.${format.extension}")
            createdShareFile.set(target)
            BufferedInputStream(FileInputStream(sourceFile), IO_COPY_BUFFER_BYTES).use { input ->
                BufferedOutputStream(FileOutputStream(target), IO_COPY_BUFFER_BYTES).use { output ->
                    input.copyTo(output, IO_COPY_BUFFER_BYTES)
                }
            }
            target
        }

        coroutineContext.ensureActive()

        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            shareFile
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(shareFile.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        coroutineContext.ensureActive()
        context.startActivity(chooser)
        handedOffToChooser = true
        CallRecordingManager.getInstance(appContext).scheduleSharedCopyCleanup(shareFile)
    } finally {
        if (!handedOffToChooser) {
            val orphan = createdShareFile.getAndSet(null)
            if (orphan != null) {
                withContext(NonCancellable + Dispatchers.IO) {
                    EncryptedRecordingStore.wipeFileBlocking(orphan)
                }
            }
        }
    }
}

private fun scheduleSharedCacheCleanup(sharedDir: File) {
    SharedCacheCleanupScope.launch {
        runCatching {
            SafFileHelper.cleanupSharedCache(sharedDir, SHARED_CLEANUP_AGE_MS)
        }
    }
}

private fun resolveRecordingFormat(rawFormat: String): RecordingFormat {
    val trimmed = rawFormat.trim()
    return RecordingFormat.entries.firstOrNull {
        it.name.equals(trimmed, ignoreCase = true) ||
            it.extension.equals(trimmed, ignoreCase = true)
    } ?: RecordingFormat.M4A
}
