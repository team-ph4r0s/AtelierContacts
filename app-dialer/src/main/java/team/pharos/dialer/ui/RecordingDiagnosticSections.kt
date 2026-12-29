package team.pharos.dialer.ui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.PrivilegedTierDetector
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.recording.RecordingTier
import team.pharos.dialer.recording.RecordingTierAvailability
import team.pharos.dialer.recording.TierCapabilities

private const val DISABLED_SEGMENT_ALPHA = 0.45f
internal const val DIAG_BASELINE_ALPHA = 0.28f
internal const val DIAG_WARNING_CONTAINER_ALPHA = 0.12f
internal const val DIAG_WARNING_BORDER_ALPHA = 0.32f
internal const val DIAG_SUCCESS_CONTAINER_ALPHA = 0.12f
private const val SILENT_TICK_HEIGHT_PX = 3f
internal const val DIAGNOSTIC_SUBTITLE_MAX_LINES = 6

internal val DiagControlShape = RoundedCornerShape(PharosCornerRadius.control)
internal val DiagChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val DiagPillShape = RoundedCornerShape(PharosCornerRadius.pill)
internal val DiagStatusIconSize = 20.dp
internal val DiagButtonIconSize = 18.dp
private val DiagProbeProgressHeight = 6.dp
internal val DiagProbeBarStripHeight = 28.dp

private val RETENTION_OPTIONS_DAYS = listOf(0, 30, 90, 180)

@Immutable
internal data class DiagnosticTierCardCopy(val subtitle: String, val statusLabel: String)

@Immutable
internal data class PrimaryProbeSummaryCopy(val title: String, val body: String)

@Immutable
private data class CapabilityRowUi(
    val icon: ImageVector,
    val tint: Color,
    val title: String,
    val subtitle: String,
    val statusLabel: String,
    val onClick: (() -> Unit)? = null
)

@Immutable
private data class SegmentOption<T>(val value: T, val label: String, val enabled: Boolean = true)

@Immutable
private data class RadioOption<T>(val value: T, val title: String, val subtitle: String? = null)

internal fun isShizukuBridgeBundledInBuild(): Boolean = PrivilegedTierDetector.SHIZUKU_BRIDGE_BUNDLED

internal fun resolveTierStatusBadge(availability: RecordingTierAvailability, isRu: Boolean): String =
    when (availability) {
        RecordingTierAvailability.READY -> if (isRu) "Готово" else "Ready"
        RecordingTierAvailability.BRIDGE_NOT_BUNDLED -> if (isRu) "Не встроен" else "Not bundled"
        RecordingTierAvailability.PERMISSION_NEEDED -> if (isRu) "Нет прав" else "No grant"
        RecordingTierAvailability.NOT_DETECTED,
        RecordingTierAvailability.UNAVAILABLE -> if (isRu) "Недоступно" else "Unavailable"
    }

internal fun resolveShizukuTierCardCopy(
    capabilities: TierCapabilities,
    isRu: Boolean
): DiagnosticTierCardCopy {
    val availability = PrivilegedTierDetector.resolveTierAvailability(RecordingTier.TIER_2_SHIZUKU, capabilities)
    val subtitle = PrivilegedTierDetector.describeTierStatusHonest(RecordingTier.TIER_2_SHIZUKU, capabilities, isRu)
    return DiagnosticTierCardCopy(
        subtitle = subtitle,
        statusLabel = resolveTierStatusBadge(availability, isRu)
    )
}

internal fun resolveRootTierCardCopy(
    capabilities: TierCapabilities,
    isRu: Boolean
): DiagnosticTierCardCopy {
    val availability = PrivilegedTierDetector.resolveTierAvailability(RecordingTier.TIER_3_ROOT_VOICE_CALL, capabilities)
    val subtitle = PrivilegedTierDetector.describeTierStatusHonest(RecordingTier.TIER_3_ROOT_VOICE_CALL, capabilities, isRu)
    return DiagnosticTierCardCopy(
        subtitle = subtitle,
        statusLabel = resolveTierStatusBadge(availability, isRu)
    )
}

internal fun resolveEngineTierNote(
    preferredTier: RecordingTier,
    effectiveTier: RecordingTier,
    capabilities: TierCapabilities,
    effectiveTierLabel: String,
    isRu: Boolean
): String? {
    val tier2Ready = PrivilegedTierDetector.resolveTierAvailability(
        RecordingTier.TIER_2_SHIZUKU,
        capabilities
    ) == RecordingTierAvailability.READY
    val tier3Ready = capabilities.tier3CaptureAudioOutputGranted
    return when {
        preferredTier != effectiveTier -> if (isRu) {
            "Выбранный режим недоступен в этой сборке. Используется «$effectiveTierLabel»."
        } else {
            "Selected mode is unavailable in this build. Using $effectiveTierLabel instead."
        }
        !capabilities.tier2BridgeBundled && !tier3Ready -> if (isRu) {
            "Мост Shizuku не встроен в эту сборку, а запись через root недоступна. Стандартная запись работает без root и Shizuku."
        } else {
            "Shizuku bridge is not bundled in this build and root capture is unavailable. Standard recording still works without root or Shizuku."
        }
        !capabilities.tier2BridgeBundled -> if (isRu) {
            "Мост Shizuku не встроен в эту сборку. Стандартная запись работает без root и Shizuku."
        } else {
            "Shizuku bridge is not bundled in this build. Standard recording still works without root or Shizuku."
        }
        !tier2Ready || !tier3Ready -> if (isRu) {
            "Дополнительные режимы отключены без системных прав. Стандартная запись работает без root и Shizuku."
        } else {
            "Optional privileged modes remain disabled without authorization. Standard recording still works without root or Shizuku."
        }
        else -> null
    }
}

internal fun resolvePrimaryProbeSummary(winner: ProbeWinner?, isRu: Boolean): PrimaryProbeSummaryCopy =
    if (winner != null) {
        PrimaryProbeSummaryCopy(
            title = if (isRu) "Микрофон готов к записи" else "Microphone is ready for recording",
            body = if (isRu) {
                "Голос уверенно улавливается. Чтобы проверить слышимость собеседника, сделайте короткий тестовый звонок."
            } else {
                "Your voice was captured clearly. Make a short test call to verify how clearly the other person is heard."
            }
        )
    } else {
        PrimaryProbeSummaryCopy(
            title = if (isRu) "Голос почти не слышен" else "Voice signal was too quiet",
            body = if (isRu) {
                "Говорите немного ближе к микрофону и повторите проверку. Технические показатели доступны в подробностях диагностики ниже."
            } else {
                "Try speaking closer to the microphone and run the check again. Technical readings are available in Diagnostic details below."
            }
        )
    }

@Composable
internal fun CapabilitiesSection(
    capabilities: TierCapabilities,
    isRu: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val tier2Avail = remember(capabilities) {
        PrivilegedTierDetector.resolveTierAvailability(RecordingTier.TIER_2_SHIZUKU, capabilities)
    }
    val tier3Avail = remember(capabilities) {
        PrivilegedTierDetector.resolveTierAvailability(RecordingTier.TIER_3_ROOT_VOICE_CALL, capabilities)
    }
    val shizukuCopy = remember(capabilities, isRu) { resolveShizukuTierCardCopy(capabilities, isRu) }
    val rootCopy = remember(capabilities, isRu) { resolveRootTierCardCopy(capabilities, isRu) }
    val (tier2Icon, tier2Tint) = tierAvailabilityVisual(tier2Avail, capabilities.tier2ShizukuInstalled)
    val (tier3Icon, tier3Tint) = tierAvailabilityVisual(tier3Avail, capabilities.tier3RootBinaryPresent)

    val rows = listOf(
        CapabilityRowUi(
            icon = if (capabilities.tier1NativeAvailable) Icons.Rounded.CheckCircleOutline else Icons.Rounded.MicOff,
            tint = if (capabilities.tier1NativeAvailable) PharosTheme.colors.success else PharosTheme.colors.warning,
            title = stringResource(R.string.rec_diag_tier1_title),
            subtitle = stringResource(
                if (capabilities.tier1NativeAvailable) R.string.rec_diag_tier1_ready
                else R.string.rec_diag_tier1_permission_needed
            ),
            statusLabel = stringResource(
                if (capabilities.tier1NativeAvailable) R.string.rec_diag_status_ready
                else R.string.rec_diag_status_permission
            ),
            onClick = if (!capabilities.tier1NativeAvailable) onRequestMicPermission else null
        ),
        CapabilityRowUi(tier2Icon, tier2Tint, stringResource(R.string.rec_diag_tier2_title), shizukuCopy.subtitle, shizukuCopy.statusLabel),
        CapabilityRowUi(tier3Icon, tier3Tint, stringResource(R.string.rec_diag_tier3_title), rootCopy.subtitle, rootCopy.statusLabel)
    )

    PharosGroupedSection(
        title = stringResource(R.string.rec_diag_section_capabilities),
        footer = stringResource(R.string.rec_diag_capabilities_footer)
    ) {
        rows.forEachIndexed { index, row ->
            PharosListRow(
                title = row.title,
                subtitle = row.subtitle,
                meta = row.statusLabel,
                leading = { Icon(row.icon, contentDescription = null, tint = row.tint, modifier = Modifier.size(DiagStatusIconSize)) },
                onClick = row.onClick,
                subtitleMaxLines = DIAGNOSTIC_SUBTITLE_MAX_LINES
            )
            if (index < rows.lastIndex) PharosInsetDivider(startIndent = PharosSpacing.md)
        }
    }
}

@Composable
private fun tierAvailabilityVisual(
    availability: RecordingTierAvailability,
    highlightInstalled: Boolean
): Pair<ImageVector, Color> = when {
    availability == RecordingTierAvailability.READY -> Icons.Rounded.CheckCircleOutline to PharosTheme.colors.success
    availability == RecordingTierAvailability.PERMISSION_NEEDED ||
        (availability == RecordingTierAvailability.BRIDGE_NOT_BUNDLED && highlightInstalled) ->
        Icons.Rounded.WarningAmber to PharosTheme.colors.warning
    else -> Icons.Rounded.ErrorOutline to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
internal fun AudioSourceProbeSection(
    probeState: AudioProbeUiState,
    isRu: Boolean,
    permissionDenied: Boolean,
    onStartProbe: () -> Unit,
    onStopProbe: () -> Unit
) {
    val activeResult = probeState.activeSource?.let { probeState.results[it] }

    PharosGroupedSection(
        title = stringResource(R.string.rec_diag_section_probe),
        footer = stringResource(R.string.rec_diag_probe_footer)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Text(
                text = if (isRu) {
                    "Короткая 10-секундная проверка микрофона на этом устройстве. Во время теста ничего не сохраняется."
                } else {
                    "Runs a 10-second microphone check on this device. Nothing is saved during the test."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            IdleVsInCallLimitationNotice(isRu = isRu)

            if (probeState.isRunning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isRu) "Идёт проверка микрофона…" else "Checking microphone…",
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                        Text(
                            text = stringResource(R.string.rec_diag_probe_remaining, probeState.remainingSeconds),
                            style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    LinearProgressIndicator(
                        progress = { probeState.overallProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(DiagProbeProgressHeight)
                            .clip(DiagPillShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = PharosTheme.colors.surfaceSubtle,
                        strokeCap = StrokeCap.Round
                    )
                    if (activeResult != null) {
                        MeasuredRmsBarStrip(
                            bars = activeResult.rmsBars,
                            sampledCount = activeResult.sampledBarCount,
                            activeColor = MaterialTheme.colorScheme.primary,
                            baselineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DIAG_BASELINE_ALPHA),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(DiagProbeBarStripHeight)
                        )
                    }
                    Text(
                        text = stringResource(R.string.rec_diag_probe_hint_speak),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (permissionDenied) {
                Row(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Icon(Icons.Rounded.MicOff, contentDescription = null, tint = PharosTheme.colors.warning, modifier = Modifier.size(DiagButtonIconSize))
                    Text(
                        text = stringResource(R.string.rec_diag_probe_permission_denied),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.warning
                    )
                }
            }

            val buttonModifier = Modifier.fillMaxWidth().heightIn(min = PharosSpacing.minTouchTarget)
            if (probeState.isRunning) {
                OutlinedButton(onClick = onStopProbe, shape = DiagControlShape, modifier = buttonModifier) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(DiagButtonIconSize))
                    Spacer(Modifier.width(PharosSpacing.xs))
                    Text(stringResource(R.string.rec_diag_probe_stop), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Button(onClick = onStartProbe, shape = DiagControlShape, modifier = buttonModifier) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(DiagButtonIconSize))
                    Spacer(Modifier.width(PharosSpacing.xs))
                    Text(stringResource(R.string.rec_diag_probe_run), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (probeState.hasCompletedRun && !probeState.isRunning) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            ProbeHumanSummaryCard(winner = probeState.winner, isRu = isRu)
        }
    }
}

@Composable
private fun IdleVsInCallLimitationNotice(isRu: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DiagControlShape)
            .background(PharosTheme.colors.warning.copy(alpha = DIAG_WARNING_CONTAINER_ALPHA))
            .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = PharosTheme.colors.warning,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(DiagButtonIconSize)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (isRu) "Проверка микрофона вне звонка" else "Microphone test outside a call",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isRu) {
                    "Этот тест проверяет только работу микрофона. Во время реального вызова Android может ограничивать запись голоса собеседника — убедитесь коротким тестовым звонком."
                } else {
                    "This check tests your microphone only. During a real call, Android may limit recording the other person's voice — verify with a short test call."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProbeHumanSummaryCard(winner: ProbeWinner?, isRu: Boolean) {
    val summary = remember(winner, isRu) { resolvePrimaryProbeSummary(winner, isRu) }
    val hasSignal = winner != null
    val accentTint = if (hasSignal) PharosTheme.colors.success else PharosTheme.colors.warning
    val containerColor = accentTint.copy(
        alpha = if (hasSignal) DIAG_SUCCESS_CONTAINER_ALPHA else DIAG_WARNING_CONTAINER_ALPHA
    )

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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = if (hasSignal) Icons.Rounded.CheckCircleOutline else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = accentTint,
                modifier = Modifier.size(DiagButtonIconSize)
            )
            Text(
                text = summary.title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = summary.body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun MeasuredRmsBarStrip(
    bars: List<Float>,
    sampledCount: Int,
    activeColor: Color,
    baselineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = PROBE_BAR_COUNT
        if (size.width <= 0f || size.height <= 0f || count <= 0) return@Canvas
        val slotWidth = size.width / count
        val gap = (slotWidth * 0.3f).coerceAtLeast(2f)
        val barWidth = (slotWidth - gap).coerceAtLeast(2f)
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (i in 0 until count) {
            val left = i * slotWidth + (slotWidth - barWidth) / 2f
            val isSampled = i < sampledCount
            val measured = if (isSampled && i < bars.size) bars[i].coerceIn(0f, 1f) else 0f
            val barHeight = if (isSampled) {
                (measured * size.height).coerceIn(SILENT_TICK_HEIGHT_PX, size.height)
            } else {
                SILENT_TICK_HEIGHT_PX
            }
            drawRoundRect(
                color = if (isSampled) activeColor else baselineColor,
                topLeft = Offset(left, size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = radius
            )
        }
    }
}

@Composable
internal fun EngineAndFormatSection(
    config: RecordingConfig,
    capabilities: TierCapabilities,
    isRu: Boolean,
    onSelectTier: (RecordingTier) -> Unit,
    onSelectFormat: (RecordingFormat) -> Unit
) {
    val tier2Supported = PrivilegedTierDetector.resolveTierAvailability(
        RecordingTier.TIER_2_SHIZUKU,
        capabilities
    ) == RecordingTierAvailability.READY
    val tier3Supported = capabilities.tier3CaptureAudioOutputGranted
    val effectiveTier = remember(config.preferredTier, capabilities) {
        PrivilegedTierDetector.resolveEffectiveTier(config.preferredTier, capabilities)
    }

    val tierOptions = listOf(
        SegmentOption(RecordingTier.TIER_1_NATIVE, stringResource(R.string.rec_diag_tier_short_1), enabled = true),
        SegmentOption(RecordingTier.TIER_2_SHIZUKU, stringResource(R.string.rec_diag_tier_short_2), enabled = tier2Supported),
        SegmentOption(RecordingTier.TIER_3_ROOT_VOICE_CALL, stringResource(R.string.rec_diag_tier_short_3), enabled = tier3Supported)
    )
    val formatOptions = listOf(
        SegmentOption(RecordingFormat.M4A, stringResource(R.string.rec_diag_format_m4a)),
        SegmentOption(RecordingFormat.OPUS, stringResource(R.string.rec_diag_format_opus)),
        SegmentOption(RecordingFormat.WAV, stringResource(R.string.rec_diag_format_wav))
    )

    val effectiveTierLabel = tierShortLabel(effectiveTier)
    val tierNote = remember(config.preferredTier, effectiveTier, capabilities, effectiveTierLabel, isRu) {
        resolveEngineTierNote(config.preferredTier, effectiveTier, capabilities, effectiveTierLabel, isRu)
    }
    val formatHint = stringResource(
        when (config.preferredFormat) {
            RecordingFormat.M4A -> R.string.rec_diag_format_hint_m4a
            RecordingFormat.OPUS -> R.string.rec_diag_format_hint_opus
            RecordingFormat.WAV -> R.string.rec_diag_format_hint_wav
        }
    )
    val showOpusFallbackNote = config.preferredFormat == RecordingFormat.OPUS && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    PharosGroupedSection(title = stringResource(R.string.rec_diag_section_engine)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.rec_diag_preferred_tier_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            SegmentedSelectorRow(options = tierOptions, selected = effectiveTier, onSelect = onSelectTier)
            if (tierNote != null) {
                Text(
                    text = tierNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (config.preferredTier != effectiveTier) PharosTheme.colors.warning
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)

        Column(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.rec_diag_format_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            SegmentedSelectorRow(options = formatOptions, selected = config.preferredFormat, onSelect = onSelectFormat)
            Text(formatHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (showOpusFallbackNote) {
                Text(
                    text = stringResource(R.string.rec_diag_format_opus_fallback_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = PharosTheme.colors.warning
                )
            }
        }
    }
}

@Composable
internal fun CaptureOptionsSection(
    config: RecordingConfig,
    onToggleSpeakerphone: (Boolean) -> Unit,
    onToggleComplianceTone: (Boolean) -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.rec_diag_section_capture)) {
        PharosListRow(
            title = stringResource(R.string.rec_diag_speakerphone_title),
            subtitle = stringResource(R.string.rec_diag_speakerphone_desc),
            trailing = { Switch(checked = config.speakerphoneAssist, onCheckedChange = onToggleSpeakerphone) },
            onClick = { onToggleSpeakerphone(!config.speakerphoneAssist) },
            subtitleMaxLines = DIAGNOSTIC_SUBTITLE_MAX_LINES
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.rec_diag_compliance_tone_title),
            subtitle = stringResource(R.string.rec_diag_compliance_tone_desc),
            trailing = { Switch(checked = config.playComplianceTone, onCheckedChange = onToggleComplianceTone) },
            onClick = { onToggleComplianceTone(!config.playComplianceTone) },
            subtitleMaxLines = DIAGNOSTIC_SUBTITLE_MAX_LINES
        )
    }
}

@Composable
internal fun AutoRecordModeSection(
    selectedMode: AutoRecordMode,
    onSelectMode: (AutoRecordMode) -> Unit
) {
    val options = listOf(
        RadioOption(AutoRecordMode.OFF, stringResource(R.string.rec_diag_auto_off), stringResource(R.string.rec_diag_auto_off_desc)),
        RadioOption(AutoRecordMode.ALL_CALLS, stringResource(R.string.rec_diag_auto_all), stringResource(R.string.rec_diag_auto_all_desc)),
        RadioOption(AutoRecordMode.UNKNOWN_ONLY, stringResource(R.string.rec_diag_auto_unknown), stringResource(R.string.rec_diag_auto_unknown_desc)),
        RadioOption(AutoRecordMode.ALLOWLIST_ONLY, stringResource(R.string.rec_diag_auto_allowlist), stringResource(R.string.rec_diag_auto_allowlist_desc)),
        RadioOption(AutoRecordMode.EXCEPT_DENYLIST, stringResource(R.string.rec_diag_auto_except_denylist), stringResource(R.string.rec_diag_auto_except_denylist_desc))
    )
    PharosGroupedSection(title = stringResource(R.string.rec_diag_section_auto_record)) {
        RadioOptionList(options = options, selected = selectedMode, onSelect = onSelectMode)
    }
}

@Composable
internal fun RetentionSection(selectedDays: Int, onSelectDays: (Int) -> Unit) {
    val options = RETENTION_OPTIONS_DAYS.map { days ->
        val resId = when (days) {
            0 -> R.string.rec_diag_retention_forever
            30 -> R.string.rec_diag_retention_30_days
            90 -> R.string.rec_diag_retention_90_days
            else -> R.string.rec_diag_retention_180_days
        }
        RadioOption(value = days, title = stringResource(resId))
    }
    PharosGroupedSection(title = stringResource(R.string.rec_diag_section_retention)) {
        RadioOptionList(options = options, selected = selectedDays, onSelect = onSelectDays)
    }
}

@Composable
private fun <T> SegmentedSelectorRow(
    options: List<SegmentOption<T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(DiagControlShape)
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { option ->
            val isSelected = option.value == selected && option.enabled
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(DiagChipShape)
                    .background(if (isSelected) PharosTheme.colors.accentSoft else Color.Transparent)
                    .alpha(if (option.enabled) 1f else DISABLED_SEGMENT_ALPHA)
                    .selectable(selected = isSelected, enabled = option.enabled, role = Role.RadioButton) {
                        if (!isSelected) onSelect(option.value)
                    }
                    .padding(horizontal = PharosSpacing.xxs, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun <T> RadioOptionList(
    options: List<RadioOption<T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Column(modifier = Modifier.selectableGroup()) {
        options.forEachIndexed { index, option ->
            val isSelected = option.value == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                    .selectable(selected = isSelected, role = Role.RadioButton) {
                        if (!isSelected) onSelect(option.value)
                    }
                    .padding(horizontal = PharosSpacing.md, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = option.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!option.subtitle.isNullOrBlank()) {
                        Text(
                            text = option.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(PharosSpacing.sm))
                RadioButton(selected = isSelected, onClick = null)
            }
            if (index < options.lastIndex) PharosInsetDivider(startIndent = PharosSpacing.md)
        }
    }
}

@Composable
private fun tierShortLabel(tier: RecordingTier): String = when (tier) {
    RecordingTier.TIER_1_NATIVE -> stringResource(R.string.rec_diag_tier_short_1)
    RecordingTier.TIER_2_SHIZUKU -> stringResource(R.string.rec_diag_tier_short_2)
    RecordingTier.TIER_3_ROOT_VOICE_CALL -> stringResource(R.string.rec_diag_tier_short_3)
}
