package team.pharos.clock.ui

import androidx.compose.runtime.Immutable
import team.pharos.clock.core.ActiveTimer
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.StopwatchLap
import team.pharos.clock.core.TimerPreset
import team.pharos.clock.core.WorldClockCity
import team.pharos.sync.model.SyncConflict

enum class PharosClockTab {
    CLOCK,
    TIMERS,
    STOPWATCH,
    SETTINGS
}

enum class ClockSubTab {
    ALARMS,
    WORLD
}

@Immutable
data class ClockUiState(
    val activeTab: PharosClockTab = PharosClockTab.CLOCK,
    val clockSubTab: ClockSubTab = ClockSubTab.ALARMS,
    val alarms: List<AlarmItem> = emptyList(),
    val worldClocks: List<WorldClockCity> = emptyList(),
    val timerPresets: List<TimerPreset> = emptyList(),
    val activeTimers: List<ActiveTimer> = emptyList(),
    val stopwatchElapsedMillis: Long = 0L,
    val stopwatchRunning: Boolean = false,
    val stopwatchLaps: List<StopwatchLap> = emptyList(),
    val defaultSnoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
    val defaultGradualVolumeSeconds: Int = DEFAULT_GRADUAL_VOLUME_SECONDS,
    val syncConflicts: List<SyncConflict> = emptyList(),
    val pendingSnackbarMessage: String? = null
) {
    companion object {
        const val DEFAULT_SNOOZE_MINUTES: Int = 10
        const val DEFAULT_GRADUAL_VOLUME_SECONDS: Int = 30
    }
}
