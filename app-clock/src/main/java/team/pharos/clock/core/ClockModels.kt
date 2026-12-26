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
    val updatedAtMillis: Long = 0L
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
    val durationSeconds: Long
)

data class ActiveTimer(
    val id: Long,
    val label: String,
    val totalMillis: Long,
    val remainingMillis: Long,
    val isRunning: Boolean,
    val endElapsedRealtimeMillis: Long = 0L
)

data class StopwatchLap(
    val number: Int,
    val lapMillis: Long,
    val totalMillis: Long
)

data class MathChallenge(
    val prompt: String,
    val answer: Int
)
