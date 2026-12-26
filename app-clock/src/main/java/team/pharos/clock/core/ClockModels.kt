package team.pharos.clock.core

enum class DismissMode {
    NONE,
    MATH_EASY,
    MATH_MEDIUM,
    MATH_HARD,
    SHAKE
}

data class AlarmItem(
    val id: Long = 0L,
    val uid: String,
    val hour: Int,
    val minute: Int,
    val label: String = "",
    val repeatDaysMask: Int = 0,
    val isEnabled: Boolean = true,
    val vibrate: Boolean = true,
    val gradualVolumeSeconds: Int = 30,
    val snoozeMinutes: Int = 10,
    val dismissMode: DismissMode = DismissMode.NONE,
    val skipNextTriggerEpochMillis: Long? = null,
    val updatedAtMillis: Long = 0L,
    val ringtoneUri: String? = null
)

data class WorldClockCity(
    val id: Long = 0L,
    val zoneId: String,
    val displayNameEn: String,
    val displayNameRu: String,
    val sortOrder: Int = 0
)

data class TimerPreset(
    val id: Long = 0L,
    val label: String,
    val durationSeconds: Long,
    val uid: String = ""
)

data class ActiveTimer(
    val id: Long,
    val label: String,
    val totalMillis: Long,
    val remainingMillis: Long,
    val isRunning: Boolean,
    val endElapsedRealtimeMillis: Long = 0L
)

data class ActiveTimerState(
    val timerId: String,
    val label: String = "",
    val durationMillis: Long,
    val remainingMillis: Long,
    val targetEndEpochMillis: Long = 0L,
    val isRunning: Boolean = false,
    val updatedAtMillis: Long = 0L
)

data class StopwatchLap(
    val number: Int,
    val lapMillis: Long,
    val totalMillis: Long
)

data class StopwatchState(
    val isRunning: Boolean = false,
    val accumulatedMillis: Long = 0L,
    val startedAtElapsedMillis: Long = 0L,
    val startedAtEpochMillis: Long = 0L,
    val laps: List<StopwatchLap> = emptyList(),
    val updatedAtMillis: Long = 0L
)

data class MathChallenge(
    val prompt: String,
    val answer: Int
)
