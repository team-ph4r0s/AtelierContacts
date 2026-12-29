package team.pharos.dialer.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import team.pharos.common.runCatchingCancellable
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.recording.PrivilegedTierDetector
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.recording.RecordingFallbackPolicy
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.recording.RecordingSilenceDetector
import team.pharos.dialer.recording.TierCapabilities

internal const val DIAGNOSTIC_DETAILS_DEFAULT_EXPANDED = false
internal const val DIAGNOSTIC_DETAILS_TITLE_RU = "Подробности диагностики"
internal const val DIAGNOSTIC_DETAILS_TITLE_EN = "Diagnostic details"

internal const val PROBE_BYTES_PER_SAMPLE = 2
internal const val PROBE_CHUNKS_PER_SECOND = 20
internal const val PROBE_MIN_CHUNK_SHORTS = 400
internal const val PROBE_TOTAL_DURATION_MS = 10_000L
internal const val PROBE_BAR_COUNT = 28
internal const val PROBE_UI_EMIT_INTERVAL_MS = 100L
internal const val PROBE_POLL_IDLE_DELAY_MS = 15L
internal const val PROBE_MIN_RMS_THRESHOLD = 0.012f
internal const val PROBE_MIN_PEAK_THRESHOLD = 0.035f
private const val MIME_OPUS = "audio/opus"
private const val MIME_AAC = "audio/mp4a-latm"
private const val PCM_MAX_FLOAT = 32_768f
private const val PCM_MAX_DOUBLE = 32_768.0
private const val PCM_MIN_SHORT_ABS = 32_768

@Immutable
internal data class DiagnosticTechItem(val label: String, val value: String)

internal fun isDiagnosticDetailsRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun diagnosticDetailsTitle(isRu: Boolean): String =
    if (isRu) DIAGNOSTIC_DETAILS_TITLE_RU else DIAGNOSTIC_DETAILS_TITLE_EN

internal fun diagnosticDetailsSubtitle(expanded: Boolean, isRu: Boolean): String = when {
    expanded && isRu -> "Скрыть кодеки, аудиоисточники и уровни сигнала"
    expanded -> "Hide codecs, audio sources, and signal metrics"
    isRu -> "Кодеки, аудиоисточники Android и технические показатели"
    else -> "Codecs, Android audio sources, and signal metrics"
}

internal fun probeOutcomeTitle(
    hasWinner: Boolean,
    isRu: Boolean = isDiagnosticDetailsRussianLocale()
): String = when {
    hasWinner && isRu -> "Выбранные параметры (проверка вне звонка)"
    hasWinner -> "Selected setup (outside a call)"
    isRu -> "Рабочий сигнал не обнаружен"
    else -> "No usable signal detected"
}

internal fun probeFormatOutcomeLabel(
    formatOutcome: FormatProbeOutcome,
    isRu: Boolean = isDiagnosticDetailsRussianLocale()
): String {
    val resolved = formatDisplayLabel(formatOutcome.resolvedFormat)
    val suffix = if (formatOutcome.fallbackApplied) {
        val requested = formatDisplayLabel(formatOutcome.requestedFormat)
        if (isRu) " (вместо $requested)" else " (instead of $requested)"
    } else {
        ""
    }
    return (if (isRu) "Выбранный формат: " else "Selected format: ") + "$resolved$suffix"
}

internal fun audioSourceEnumLabel(audioSource: Int): String = when (audioSource) {
    RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_CALL -> "VOICE_CALL (4)"
    RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_RECOGNITION -> "VOICE_RECOGNITION (6)"
    RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_COMMUNICATION -> "VOICE_COMMUNICATION (7)"
    RecordingFallbackPolicy.AUDIO_SOURCE_MIC -> "MIC (1)"
    RecordingFallbackPolicy.AUDIO_SOURCE_DEFAULT -> "DEFAULT (0)"
    else -> "AUDIO_SOURCE ($audioSource)"
}

internal fun codecBitrateSpec(
    format: RecordingFormat,
    isRu: Boolean = isDiagnosticDetailsRussianLocale()
): String = when (format) {
    RecordingFormat.M4A -> if (isRu) "M4A · AAC-LC · audio/mp4a-latm · ~64 кбит/с" else "M4A · AAC-LC · audio/mp4a-latm · ~64 kbps"
    RecordingFormat.OPUS -> if (isRu) "Opus · OGG · audio/opus · ~32 кбит/с" else "Opus · OGG · audio/opus · ~32 kbps"
    RecordingFormat.WAV -> if (isRu) "WAV · PCM 16 бит моно · audio/wav · ~768 кбит/с (48 кГц)" else "WAV · PCM 16-bit mono · audio/wav · ~768 kbps (48 kHz)"
}

internal fun formatLevel(value: Float): String = String.format(Locale.ROOT, "%.3f", value.coerceIn(0f, 1f))

internal fun formatSampleRate(sampleRateHz: Int, isRu: Boolean): String =
    if (isRu) "$sampleRateHz Гц" else "$sampleRateHz Hz"

internal fun formatDisplayLabel(format: RecordingFormat): String = when (format) {
    RecordingFormat.OPUS -> "Opus (OGG)"
    RecordingFormat.M4A -> "M4A (AAC)"
    RecordingFormat.WAV -> "WAV (PCM)"
}

internal fun buildDiagnosticTechItems(
    capabilities: TierCapabilities,
    config: RecordingConfig,
    probeState: AudioProbeUiState,
    isRu: Boolean
): List<DiagnosticTechItem> {
    val effectiveTier = PrivilegedTierDetector.resolveEffectiveTier(config.preferredTier, capabilities)
    val recommendedSource = PrivilegedTierDetector.recommendedAudioSource(effectiveTier)
    val resolvedFormat = probeState.formatOutcome?.resolvedFormat ?: config.preferredFormat
    val fallbackChain = RecordingFallbackPolicy.DEFAULT_SOURCE_PRIORITY.joinToString(" -> ") { audioSourceEnumLabel(it) }
    val sampleRates = RecordingFallbackPolicy.SAMPLE_RATE_PRIORITY.joinToString(" / ") { formatSampleRate(it, isRu) }
    val minRms = formatLevel(PROBE_MIN_RMS_THRESHOLD)
    val minPeak = formatLevel(PROBE_MIN_PEAK_THRESHOLD)
    val silenceFloor = formatLevel(RecordingSilenceDetector.DEFAULT_SILENCE_THRESHOLD)

    return listOf(
        DiagnosticTechItem(
            if (isRu) "Режим движка" else "Engine tier",
            if (isRu) "активный: ${effectiveTier.name} · выбранный: ${config.preferredTier.name}"
            else "effective=${effectiveTier.name} · preferred=${config.preferredTier.name}"
        ),
        DiagnosticTechItem(
            if (isRu) "Флаг моста Shizuku" else "Shizuku bridge flag",
            if (isRu) {
                "SHIZUKU_BRIDGE_BUNDLED=${capabilities.tier2BridgeBundled} · статус: ${capabilities.shizukuStatus.name} · установлен: ${if (capabilities.tier2ShizukuInstalled) "да" else "нет"}"
            } else {
                "SHIZUKU_BRIDGE_BUNDLED=${capabilities.tier2BridgeBundled} · status=${capabilities.shizukuStatus.name} · installed=${capabilities.tier2ShizukuInstalled}"
            }
        ),
        DiagnosticTechItem(
            if (isRu) "Статус root-захвата" else "Root capture status",
            if (isRu) {
                "статус: ${capabilities.rootCaptureStatus.name} · su: ${if (capabilities.tier3RootBinaryPresent) "найден" else "нет"}"
            } else {
                "status=${capabilities.rootCaptureStatus.name} · su=${capabilities.tier3RootBinaryPresent}"
            }
        ),
        DiagnosticTechItem(
            if (isRu) "Аудиоисточник Android" else "Android audio source",
            "${audioSourceEnumLabel(recommendedSource)} · ${if (isRu) "цепочка" else "chain"}: $fallbackChain"
        ),
        DiagnosticTechItem(if (isRu) "Кодек и битрейт" else "Codec & bitrate", codecBitrateSpec(resolvedFormat, isRu)),
        DiagnosticTechItem(
            if (isRu) "Частоты и пороги" else "Sample rates & thresholds",
            if (isRu) "$sampleRates · RMS >= $minRms · пик >= $minPeak · тишина >= $silenceFloor"
            else "$sampleRates · RMS >= $minRms · Peak >= $minPeak · silence >= $silenceFloor"
        ),
        DiagnosticTechItem(if (isRu) "Сводка детектора" else "Detector summary", capabilities.detailSummary)
    )
}

@Composable
internal fun DiagnosticDetailsSection(
    config: RecordingConfig,
    capabilities: TierCapabilities,
    probeState: AudioProbeUiState,
    isRu: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val activeLocale = if (configuration.locales.isEmpty) {
        Locale.getDefault()
    } else {
        configuration.locales[0] ?: Locale.getDefault()
    }
    val effectiveIsRu = if (activeLocale.language.isNotBlank()) {
        isDiagnosticDetailsRussianLocale(activeLocale)
    } else {
        isRu
    }
    val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "diagnostic_details_chevron")
    val stateLabel = when {
        expanded && effectiveIsRu -> "Развёрнуто"
        expanded -> "Expanded"
        effectiveIsRu -> "Свёрнуто"
        else -> "Collapsed"
    }
    val techItems = remember(capabilities, config, probeState.formatOutcome, effectiveIsRu) {
        buildDiagnosticTechItems(capabilities, config, probeState, effectiveIsRu)
    }

    PharosGroupedSection {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                .semantics { stateDescription = stateLabel }
                .clickable(role = Role.Button, onClick = onToggleExpanded)
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(
                    text = diagnosticDetailsTitle(effectiveIsRu),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = diagnosticDetailsSubtitle(expanded, effectiveIsRu),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(DiagStatusIconSize).graphicsLayer { rotationZ = chevronRotation }
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    techItems.forEach { item ->
                        Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(item.value, style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (probeState.hasCompletedRun && !probeState.isRunning) {
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    ProbeTechnicalOutcomeCard(probeState.winner, probeState.formatOutcome, effectiveIsRu)
                }

                PharosInsetDivider(startIndent = PharosSpacing.md)
                ProbeSource.entries.forEachIndexed { index, source ->
                    ProbeSourceRow(probeState.results[source] ?: SourceProbeResult(source = source), effectiveIsRu)
                    if (index < ProbeSource.entries.lastIndex) PharosInsetDivider(startIndent = PharosSpacing.md)
                }
            }
        }
    }
}

@Composable
private fun ProbeTechnicalOutcomeCard(
    winner: ProbeWinner?,
    formatOutcome: FormatProbeOutcome?,
    isRu: Boolean
) {
    val accentTint = if (winner != null) PharosTheme.colors.success else PharosTheme.colors.warning
    val containerColor = accentTint.copy(alpha = if (winner != null) DIAG_SUCCESS_CONTAINER_ALPHA else DIAG_WARNING_CONTAINER_ALPHA)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
            .clip(DiagControlShape)
            .background(containerColor)
            .padding(PharosSpacing.sm)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            Icon(
                imageVector = if (winner != null) Icons.Rounded.CheckCircleOutline else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = accentTint,
                modifier = Modifier.size(DiagButtonIconSize)
            )
            Text(
                text = probeOutcomeTitle(hasWinner = winner != null, isRu = isRu),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (winner != null) {
            val sourceSuffix = if (winner.isFallbackSource) (if (isRu) " (резервный)" else " (fallback)") else ""
            val formatSuffix = if (winner.isFallbackFormat) {
                val req = formatDisplayLabel(winner.requestedFormat)
                if (isRu) " (вместо $req)" else " (instead of $req)"
            } else ""
            val rateSuffix = if (winner.isFallbackSampleRate) (if (isRu) " (резервная)" else " (fallback)") else ""
            val rateText = remember(winner.sampleRateHz, isRu) { formatSampleRate(winner.sampleRateHz, isRu) }
            val rmsText = remember(winner.rms) { formatLevel(winner.rms) }
            val peakText = remember(winner.peak) { formatLevel(winner.peak) }

            Text(
                text = (if (isRu) "Источник: " else "Source: ") +
                    "${sourceLabel(winner.source)} · ${audioSourceEnumLabel(winner.source.audioSource)}$sourceSuffix",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = (if (isRu) "Формат и кодек: " else "Format and codec: ") + "${formatDisplayLabel(winner.format)}$formatSuffix",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = (if (isRu) "Частота дискретизации: " else "Sample rate: ") + "$rateText$rateSuffix",
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.rec_diag_probe_metrics, rmsText, peakText),
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val rmsFloor = remember { formatLevel(PROBE_MIN_RMS_THRESHOLD) }
            val peakFloor = remember { formatLevel(PROBE_MIN_PEAK_THRESHOLD) }
            Text(
                text = if (isRu) "Ни один источник не превысил порог сигнала (RMS >= $rmsFloor, пик >= $peakFloor)."
                else "No source exceeded the signal threshold (RMS >= $rmsFloor, Peak >= $peakFloor).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (formatOutcome != null) {
                Text(
                    text = probeFormatOutcomeLabel(formatOutcome, isRu),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProbeSourceRow(result: SourceProbeResult, isRu: Boolean) {
    val isSilent = result.totalSamples == 0L || result.peak <= 0f
    val statusText = when (result.status) {
        ProbeSourceStatus.IDLE -> stringResource(R.string.rec_diag_probe_status_idle)
        ProbeSourceStatus.TESTING -> stringResource(R.string.rec_diag_probe_status_testing)
        ProbeSourceStatus.DONE -> stringResource(R.string.rec_diag_probe_status_done)
        ProbeSourceStatus.LOW_SIGNAL -> when {
            isSilent -> stringResource(R.string.rec_diag_probe_status_silent)
            isRu -> "Тихий сигнал"
            else -> "Low signal"
        }
        ProbeSourceStatus.UNAVAILABLE -> stringResource(R.string.rec_diag_probe_status_unavailable)
        ProbeSourceStatus.ERROR -> stringResource(R.string.rec_diag_probe_status_error)
        ProbeSourceStatus.CANCELLED -> stringResource(R.string.rec_diag_probe_status_cancelled)
    }
    val statusColor = when (result.status) {
        ProbeSourceStatus.TESTING -> PharosTheme.colors.accentInk
        ProbeSourceStatus.DONE -> PharosTheme.colors.success
        ProbeSourceStatus.LOW_SIGNAL -> PharosTheme.colors.warning
        ProbeSourceStatus.UNAVAILABLE, ProbeSourceStatus.ERROR -> PharosTheme.colors.danger
        ProbeSourceStatus.IDLE, ProbeSourceStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val barColor = when (result.status) {
        ProbeSourceStatus.TESTING -> MaterialTheme.colorScheme.primary
        ProbeSourceStatus.DONE -> PharosTheme.colors.success
        ProbeSourceStatus.LOW_SIGNAL -> PharosTheme.colors.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val formattedRate = remember(result.sampleRateHz, isRu) {
        if (result.sampleRateHz > 0) formatSampleRate(result.sampleRateHz, isRu) else ""
    }
    val rateSuffix = if (formattedRate.isNotEmpty()) " · $formattedRate" else ""
    val rmsText = remember(result.rms) { formatLevel(result.rms) }
    val peakText = remember(result.peak) { formatLevel(result.peak) }
    val floorText = remember { formatLevel(PROBE_MIN_RMS_THRESHOLD) }
    val metricsText = when {
        result.totalSamples > 0L -> {
            val base = stringResource(R.string.rec_diag_probe_metrics, rmsText, peakText)
            val floorNote = if (result.status == ProbeSourceStatus.LOW_SIGNAL) {
                if (isRu) " · ниже порога $floorText" else " · below $floorText threshold"
            } else ""
            base + rateSuffix + floorNote
        }
        result.status == ProbeSourceStatus.LOW_SIGNAL -> stringResource(R.string.rec_diag_probe_no_samples) + rateSuffix
        result.status == ProbeSourceStatus.TESTING && formattedRate.isNotEmpty() -> formattedRate
        else -> stringResource(R.string.rec_diag_probe_no_signal_yet)
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = if (result.status == ProbeSourceStatus.TESTING) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(DiagButtonIconSize)
                )
                Text(
                    text = "${sourceLabel(result.source)} · ${audioSourceEnumLabel(result.source.audioSource)}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (result.status == ProbeSourceStatus.TESTING) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(PharosSpacing.xs))
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = statusColor,
                maxLines = 1,
                softWrap = false
            )
        }

        MeasuredRmsBarStrip(
            bars = result.rmsBars,
            sampledCount = result.sampledBarCount,
            activeColor = barColor,
            baselineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DIAG_BASELINE_ALPHA),
            modifier = Modifier.fillMaxWidth().height(DiagProbeBarStripHeight)
        )

        Text(
            text = metricsText,
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun sourceLabel(source: ProbeSource): String = when (source) {
    ProbeSource.VOICE_COMMUNICATION -> stringResource(R.string.rec_diag_source_voice_comm)
    ProbeSource.VOICE_RECOGNITION -> stringResource(R.string.rec_diag_source_voice_rec)
    ProbeSource.MIC -> stringResource(R.string.rec_diag_source_mic)
}

internal fun hasUsableSignal(totalSamples: Long, rms: Float, peak: Float): Boolean {
    val minRms = maxOf(PROBE_MIN_RMS_THRESHOLD, RecordingSilenceDetector.DEFAULT_SILENCE_THRESHOLD)
    return totalSamples > 0L && rms.isFinite() && peak.isFinite() && rms >= minRms && peak >= PROBE_MIN_PEAK_THRESHOLD
}

internal fun selectWinningSource(results: Collection<SourceProbeResult>): SourceProbeResult? =
    results
        .filter { it.status == ProbeSourceStatus.DONE && hasUsableSignal(it.totalSamples, it.rms, it.peak) }
        .maxWithOrNull(
            compareBy<SourceProbeResult> { it.rms }
                .thenBy { it.peak }
                .thenByDescending { ProbeSource.entries.indexOf(it.source) }
        )

internal fun computeCumulativeRms(sumSquares: Double, sampleCount: Long): Float =
    if (sampleCount <= 0L) 0f else (sqrt(sumSquares / sampleCount) / PCM_MAX_DOUBLE).toFloat().coerceIn(0f, 1f)

private fun isEncoderAvailable(mimeType: String, minApi: Int): Boolean = runCatching {
    if (Build.VERSION.SDK_INT < minApi) return@runCatching false
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
    }
}.getOrDefault(false)

private fun resolveFormatProbeOutcome(preferredFormat: RecordingFormat): FormatProbeOutcome {
    val opusSupported = isEncoderAvailable(MIME_OPUS, minApi = Build.VERSION_CODES.Q)
    val aacSupported = isEncoderAvailable(MIME_AAC, minApi = Build.VERSION_CODES.BASE)
    val chain = RecordingFallbackPolicy.buildFormatFallbackChain(preferredFormat, Build.VERSION.SDK_INT, opusSupported)
    val resolved = chain.firstOrNull { candidate ->
        when (candidate) {
            RecordingFormat.OPUS -> opusSupported
            RecordingFormat.M4A -> aacSupported
            RecordingFormat.WAV -> true
        }
    } ?: RecordingFormat.WAV
    return FormatProbeOutcome(preferredFormat, resolved, fallbackApplied = resolved != preferredFormat)
}

internal suspend fun runFullAudioProbe(
    context: Context,
    runId: Long,
    preferredFormat: RecordingFormat,
    recorderGuard: ProbeRecorderGuard,
    isCurrentRun: () -> Boolean,
    onStateUpdate: (AudioProbeUiState) -> Unit
) {
    val resultsMap = ProbeSource.entries.associateWith { SourceProbeResult(source = it) }.toMutableMap()
    val probeStartMs = SystemClock.elapsedRealtime()
    fun elapsedClamped(): Long = (SystemClock.elapsedRealtime() - probeStartMs).coerceIn(0L, PROBE_TOTAL_DURATION_MS)
    fun emitRunning(active: ProbeSource) {
        if (isCurrentRun()) {
            onStateUpdate(
                AudioProbeUiState(isRunning = true, activeSource = active, elapsedMs = elapsedClamped(), results = resultsMap.toMap())
            )
        }
    }

    val supportedRates = withContext(Dispatchers.IO) {
        RecordingFallbackPolicy.selectSupportedSampleRates(RecordingFallbackPolicy.SAMPLE_RATE_PRIORITY) { rate ->
            AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        }
    }
    val formatOutcome = withContext(Dispatchers.IO) { resolveFormatProbeOutcome(preferredFormat) }

    try {
        for (source in ProbeSource.entries) {
            if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) break
            resultsMap[source] = SourceProbeResult(source = source, status = ProbeSourceStatus.TESTING)
            emitRunning(source)

            val sourceResult = withContext(Dispatchers.IO) {
                measureAudioSource(context, source, runId, supportedRates, recorderGuard) { partial ->
                    resultsMap[source] = partial
                    emitRunning(source)
                }
            }
            resultsMap[source] = sourceResult
            emitRunning(source)
        }

        if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) {
            throw CancellationException("Audio probe cancelled")
        }

        val winning = selectWinningSource(resultsMap.values)
        val topSource = ProbeSource.entries.first()
        val topRate = RecordingFallbackPolicy.SAMPLE_RATE_PRIORITY.first()
        val winner = winning?.let { r ->
            ProbeWinner(
                source = r.source, format = formatOutcome.resolvedFormat, requestedFormat = formatOutcome.requestedFormat,
                sampleRateHz = r.sampleRateHz, rms = r.rms, peak = r.peak,
                isFallbackSource = r.source != topSource, isFallbackFormat = formatOutcome.fallbackApplied,
                isFallbackSampleRate = r.sampleRateHz != topRate
            )
        }
        if (isCurrentRun()) {
            onStateUpdate(
                AudioProbeUiState(
                    isRunning = false, activeSource = null, elapsedMs = elapsedClamped(),
                    results = resultsMap.toMap(), hasCompletedRun = true, formatOutcome = formatOutcome, winner = winner
                )
            )
        }
    } catch (ce: CancellationException) {
        if (isCurrentRun()) {
            val cancelledMap = resultsMap.mapValues { (_, r) ->
                if (r.status == ProbeSourceStatus.TESTING) r.copy(status = ProbeSourceStatus.CANCELLED) else r
            }
            onStateUpdate(
                AudioProbeUiState(isRunning = false, activeSource = null, elapsedMs = elapsedClamped(), results = cancelledMap)
            )
        }
        throw ce
    }
}

@SuppressLint("MissingPermission")
private suspend fun openAudioRecordForProbe(
    source: ProbeSource,
    runId: Long,
    supportedSampleRates: List<Int>,
    recorderGuard: ProbeRecorderGuard
): Pair<AudioRecord, Int>? {
    for (candidateRate in supportedSampleRates) {
        if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) return null
        val minBytes = AudioRecord.getMinBufferSize(candidateRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBytes <= 0) continue
        val rawBytes = maxOf(minBytes * 2, (candidateRate / 5) * PROBE_BYTES_PER_SAMPLE)
        val alignedBytes = if (rawBytes % 2 == 0) rawBytes else rawBytes + 1

        val candidate = runCatchingCancellable {
            AudioRecord(source.audioSource, candidateRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, alignedBytes)
        }.getOrNull() ?: continue

        if (candidate.state != AudioRecord.STATE_INITIALIZED) {
            recorderGuard.releaseUnattached(candidate)
            continue
        }
        val attached = recorderGuard.attach(runId, candidate) ?: return null
        val started = runCatchingCancellable {
            attached.startRecording()
            attached.recordingState == AudioRecord.RECORDSTATE_RECORDING
        }.getOrDefault(false)
        if (!started) {
            recorderGuard.detachAndRelease(attached)
            continue
        }
        return attached to (attached.sampleRate.takeIf { it > 0 } ?: candidateRate)
    }
    return null
}

@SuppressLint("MissingPermission")
private suspend fun measureAudioSource(
    context: Context,
    source: ProbeSource,
    runId: Long,
    supportedSampleRates: List<Int>,
    recorderGuard: ProbeRecorderGuard,
    onProgress: suspend (SourceProbeResult) -> Unit
): SourceProbeResult {
    val hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    if (!hasPermission || supportedSampleRates.isEmpty()) {
        return SourceProbeResult(source = source, status = ProbeSourceStatus.UNAVAILABLE)
    }
    val opened = openAudioRecordForProbe(source, runId, supportedSampleRates, recorderGuard)
        ?: return SourceProbeResult(
            source = source,
            status = if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) {
                ProbeSourceStatus.CANCELLED
            } else {
                ProbeSourceStatus.UNAVAILABLE
            }
        )

    val (activeRecord, actualSampleRateHz) = opened
    val shortBuffer = ShortArray((actualSampleRateHz / PROBE_CHUNKS_PER_SECOND).coerceAtLeast(PROBE_MIN_CHUNK_SHORTS))
    val barPeaks = FloatArray(PROBE_BAR_COUNT)
    var sampledBarCount = 0
    var totalSamples = 0L
    var totalSumSquares = 0.0
    var overallPeak = 0f
    var encounteredReadError = false

    fun buildResult(status: ProbeSourceStatus): SourceProbeResult = SourceProbeResult(
        source = source,
        status = status,
        rms = computeCumulativeRms(totalSumSquares, totalSamples),
        peak = overallPeak.coerceIn(0f, 1f),
        sampleRateHz = actualSampleRateHz,
        totalSamples = totalSamples,
        rmsBars = barPeaks.toList(),
        sampledBarCount = sampledBarCount
    )

    try {
        if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) {
            return buildResult(ProbeSourceStatus.CANCELLED)
        }
        val startMs = SystemClock.elapsedRealtime()
        var lastEmitMs = startMs

        while (currentCoroutineContext().isActive && !recorderGuard.isCancelled(runId)) {
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            if (elapsedMs >= source.durationMs) break

            val readCount = activeRecord.read(shortBuffer, 0, shortBuffer.size, AudioRecord.READ_NON_BLOCKING)
            if (readCount < 0) {
                encounteredReadError = true
                break
            }
            if (readCount == 0) {
                delay(PROBE_POLL_IDLE_DELAY_MS)
            } else {
                var chunkSumSquares = 0.0
                for (i in 0 until readCount) {
                    val sample = shortBuffer[i].toInt()
                    val absSample = if (sample == Short.MIN_VALUE.toInt()) PCM_MIN_SHORT_ABS else abs(sample)
                    val normalized = absSample / PCM_MAX_FLOAT
                    if (normalized > overallPeak) overallPeak = normalized
                    val d = sample.toDouble()
                    chunkSumSquares += d * d
                }
                totalSamples += readCount.toLong()
                totalSumSquares += chunkSumSquares
                val chunkRms = (sqrt(chunkSumSquares / readCount) / PCM_MAX_DOUBLE).toFloat().coerceIn(0f, 1f)
                val bucket = ((elapsedMs * PROBE_BAR_COUNT) / source.durationMs).toInt().coerceIn(0, PROBE_BAR_COUNT - 1)
                if (chunkRms > barPeaks[bucket]) barPeaks[bucket] = chunkRms
                if (bucket + 1 > sampledBarCount) sampledBarCount = bucket + 1
            }

            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastEmitMs >= PROBE_UI_EMIT_INTERVAL_MS) {
                lastEmitMs = nowMs
                val snapshot = buildResult(ProbeSourceStatus.TESTING)
                withContext(Dispatchers.Main) { onProgress(snapshot) }
            }
        }

        val finalRms = computeCumulativeRms(totalSumSquares, totalSamples)
        val finalPeak = overallPeak.coerceIn(0f, 1f)
        val finalStatus = when {
            !currentCoroutineContext().isActive || recorderGuard.isCancelled(runId) -> ProbeSourceStatus.CANCELLED
            encounteredReadError -> ProbeSourceStatus.ERROR
            hasUsableSignal(totalSamples, finalRms, finalPeak) -> ProbeSourceStatus.DONE
            else -> ProbeSourceStatus.LOW_SIGNAL
        }
        return buildResult(finalStatus)
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        return buildResult(ProbeSourceStatus.ERROR)
    } finally {
        recorderGuard.detachAndRelease(activeRecord)
    }
}
