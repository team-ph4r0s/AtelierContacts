package team.pharos.clock

import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.clock.core.ActiveTimer
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.StopwatchLap
import team.pharos.clock.core.StopwatchState
import team.pharos.clock.core.TimerPreset
import team.pharos.clock.core.WEEKDAYS_MASK
import team.pharos.clock.core.WorldClockCity
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.core.formatRemainingUntil
import team.pharos.clock.ui.ClockSubTab
import team.pharos.clock.ui.ClockUiState
import team.pharos.clock.ui.PharosClockTab

class ClockPerformanceAndTabTest {

    @Test
    fun pharosClockNav_usesPharosTabContainer() {
        val navFile = resolveSourceFile("ui/PharosClockNav.kt")
        val sanitized = stripCommentsAndStrings(navFile.readText(Charsets.UTF_8))

        assertTrue(
            "PharosClockNav.kt must call PharosTabContainer for animated tab transitions and state retention",
            Regex("""\bPharosTabContainer\s*\(""").containsMatchIn(sanitized)
        )
    }

    @Test
    fun alarmsScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/AlarmsScreen.kt",
            requireCollectionCall = false
        )
    }

    @Test
    fun timersScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/TimersScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun worldClockScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/WorldClockScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun stopwatchScreen_usesTabularNumerals() {
        val stopwatchSource = stripCommentsAndStrings(
            resolveSourceFile("ui/StopwatchScreen.kt").readText(Charsets.UTF_8)
        )

        assertTrue(
            "StopwatchScreen.kt must render the main timer readout with PharosTextStyles.tabularNumberLarge",
            stopwatchSource.contains("PharosTextStyles.tabularNumberLarge")
        )
        assertTrue(
            "StopwatchScreen.kt must render lap times with PharosTextStyles.tabularNumberBody",
            stopwatchSource.contains("PharosTextStyles.tabularNumberBody")
        )

        val typographyRaw = resolveDesignFile("tokens/PharosTypography.kt").readText(Charsets.UTF_8)
        assertTrue(
            "PharosTypography.kt must define TABULAR_NUMBERS = \"tnum\"",
            Regex("""TABULAR_NUMBERS\s*=\s*"tnum"""").containsMatchIn(typographyRaw)
        )
        val typographySanitized = stripCommentsAndStrings(typographyRaw)
        assertTrue(
            "PharosTextStyles.tabularNumberLarge must enable TABULAR_NUMBERS fontFeatureSettings",
            Regex("""val\s+tabularNumberLarge\b[^}]*fontFeatureSettings\s*=\s*TABULAR_NUMBERS""")
                .containsMatchIn(typographySanitized)
        )
        assertTrue(
            "PharosTextStyles.tabularNumberBody must enable TABULAR_NUMBERS fontFeatureSettings",
            Regex("""val\s+tabularNumberBody\b[^}]*fontFeatureSettings\s*=\s*TABULAR_NUMBERS""")
                .containsMatchIn(typographySanitized)
        )
    }

    @Test
    fun clockUiState_isImmutableAndTabSwitchPreservesState() {
        val uiStateSource = stripCommentsAndStrings(
            resolveSourceFile("ui/ClockUiState.kt").readText(Charsets.UTF_8)
        )
        assertTrue(
            "ClockUiState must be annotated with @Immutable",
            Regex("""@Immutable\s+data\s+class\s+ClockUiState\b""").containsMatchIn(uiStateSource)
        )

        assertEquals(
            listOf(
                PharosClockTab.CLOCK,
                PharosClockTab.TIMERS,
                PharosClockTab.STOPWATCH,
                PharosClockTab.SETTINGS
            ),
            PharosClockTab.entries
        )
        assertEquals(
            listOf(ClockSubTab.ALARMS, ClockSubTab.WORLD),
            ClockSubTab.entries
        )

        val defaults = ClockUiState()
        assertEquals(PharosClockTab.CLOCK, defaults.activeTab)
        assertEquals(ClockSubTab.ALARMS, defaults.clockSubTab)
        assertTrue(defaults.alarms.isEmpty())
        assertTrue(defaults.worldClocks.isEmpty())
        assertTrue(defaults.timerPresets.isEmpty())
        assertTrue(defaults.activeTimers.isEmpty())
        assertEquals(0L, defaults.stopwatchElapsedMillis)
        assertFalse(defaults.stopwatchRunning)
        assertTrue(defaults.stopwatchLaps.isEmpty())
        assertEquals(ClockUiState.DEFAULT_SNOOZE_MINUTES, defaults.defaultSnoozeMinutes)
        assertEquals(ClockUiState.DEFAULT_GRADUAL_VOLUME_SECONDS, defaults.defaultGradualVolumeSeconds)
        assertNull(defaults.pendingSnackbarMessage)

        val alarm = AlarmItem(
            id = 1L,
            uid = "alarm-1",
            hour = 7,
            minute = 15,
            label = "Morning",
            repeatDaysMask = WEEKDAYS_MASK,
            dismissMode = DismissMode.MATH_EASY
        )
        val city = WorldClockCity(
            id = 2L,
            zoneId = "Europe/London",
            displayNameEn = "London",
            displayNameRu = "Лондон",
            sortOrder = 0
        )
        val preset = TimerPreset(id = 3L, label = "Tea", durationSeconds = 180L, uid = "preset-3")
        val activeTimer = ActiveTimer(
            id = 4L,
            label = "Focus",
            totalMillis = 1_500_000L,
            remainingMillis = 900_000L,
            isRunning = true,
            endElapsedRealtimeMillis = 950_000L
        )
        val lap = StopwatchLap(number = 1, lapMillis = 12_340L, totalMillis = 12_340L)

        val initial = ClockUiState(
            activeTab = PharosClockTab.CLOCK,
            clockSubTab = ClockSubTab.WORLD,
            alarms = listOf(alarm),
            worldClocks = listOf(city),
            timerPresets = listOf(preset),
            activeTimers = listOf(activeTimer),
            stopwatchElapsedMillis = 12_340L,
            stopwatchRunning = true,
            stopwatchLaps = listOf(lap),
            defaultSnoozeMinutes = 15,
            defaultGradualVolumeSeconds = 45,
            pendingSnackbarMessage = "Updated"
        )

        val switchedTabs = PharosClockTab.entries.map { tab -> initial.copy(activeTab = tab) }
        assertEquals(PharosClockTab.CLOCK, initial.activeTab)
        for ((index, tab) in PharosClockTab.entries.withIndex()) {
            val next = switchedTabs[index]
            assertEquals(tab, next.activeTab)
            assertEquals(ClockSubTab.WORLD, next.clockSubTab)
            assertEquals(listOf(alarm), next.alarms)
            assertEquals(listOf(city), next.worldClocks)
            assertEquals(listOf(preset), next.timerPresets)
            assertEquals(listOf(activeTimer), next.activeTimers)
            assertEquals(12_340L, next.stopwatchElapsedMillis)
            assertTrue(next.stopwatchRunning)
            assertEquals(listOf(lap), next.stopwatchLaps)
            assertEquals(15, next.defaultSnoozeMinutes)
            assertEquals(45, next.defaultGradualVolumeSeconds)
            assertEquals("Updated", next.pendingSnackbarMessage)
            assertEquals(initial.copy(activeTab = tab), next)
        }

        val flippedSubTab = initial.copy(clockSubTab = ClockSubTab.ALARMS)
        assertEquals(ClockSubTab.WORLD, initial.clockSubTab)
        assertEquals(ClockSubTab.ALARMS, flippedSubTab.clockSubTab)
        assertEquals(initial.alarms, flippedSubTab.alarms)
        assertEquals(initial.worldClocks, flippedSubTab.worldClocks)
    }

    @Test
    fun stopwatchStateAndClockMath_areDeterministicAndImmutable() {
        val base = StopwatchState(
            isRunning = true,
            accumulatedMillis = 5_000L,
            startedAtElapsedMillis = 10_000L,
            startedAtEpochMillis = 1_700_000_000_000L
        )

        val firstElapsed = computeElapsed(base, nowElapsedMillis = 17_345L)
        val secondElapsed = computeElapsed(base, nowElapsedMillis = 17_345L)
        assertEquals(12_345L, firstElapsed)
        assertEquals(firstElapsed, secondElapsed)

        // Monotonic guard: backward elapsed reading clamps to accumulatedMillis.
        assertEquals(5_000L, computeElapsed(base, nowElapsedMillis = 9_500L))

        val lap1 = recordNextLap(base.laps, totalMillis = firstElapsed)
        val afterLap1 = base.copy(laps = listOf(lap1) + base.laps)
        assertTrue(base.laps.isEmpty())
        assertEquals(1, lap1.number)
        assertEquals(12_345L, lap1.lapMillis)
        assertEquals(12_345L, lap1.totalMillis)

        val secondTotal = computeElapsed(base, nowElapsedMillis = 27_345L)
        val lap2 = recordNextLap(afterLap1.laps, totalMillis = secondTotal)
        val afterLap2 = afterLap1.copy(laps = listOf(lap2) + afterLap1.laps)
        assertEquals(1, afterLap1.laps.size)
        assertEquals(2, lap2.number)
        assertEquals(10_000L, lap2.lapMillis)
        assertEquals(22_345L, lap2.totalMillis)
        assertEquals(afterLap2.laps.first().totalMillis, afterLap2.laps.sumOf { it.lapMillis })

        // Verify alarm scheduling math remains deterministic across repeated calls.
        val utc = ZoneId.of("UTC")
        val now = ZonedDateTime.of(2026, 6, 1, 6, 0, 0, 0, utc).toInstant().toEpochMilli()
        val alarm = AlarmItem(
            id = 7L,
            uid = "det-alarm",
            hour = 7,
            minute = 30,
            repeatDaysMask = WEEKDAYS_MASK
        )
        val triggerFirst = computeNextTriggerMillis(alarm, now, utc)
        repeat(5) {
            assertEquals(triggerFirst, computeNextTriggerMillis(alarm, now, utc))
        }
        assertEquals(1 to 30, formatRemainingUntil(triggerFirst!!, now))
    }

    private fun computeElapsed(state: StopwatchState, nowElapsedMillis: Long): Long =
        if (!state.isRunning) {
            state.accumulatedMillis.coerceAtLeast(0L)
        } else {
            val delta = (nowElapsedMillis - state.startedAtElapsedMillis).coerceAtLeast(0L)
            state.accumulatedMillis.coerceAtLeast(0L) + delta
        }

    private fun recordNextLap(existingLaps: List<StopwatchLap>, totalMillis: Long): StopwatchLap {
        val previousTotal = existingLaps.firstOrNull()?.totalMillis ?: 0L
        return StopwatchLap(
            number = existingLaps.size + 1,
            lapMillis = (totalMillis - previousTotal).coerceAtLeast(0L),
            totalMillis = totalMillis
        )
    }

    private fun assertScreenUsesKeyedLazyItems(
        relativePath: String,
        requireCollectionCall: Boolean
    ) {
        val file = resolveSourceFile(relativePath)
        val calls = findLazyDslCalls(file.readText(Charsets.UTF_8))

        assertTrue(
            "$relativePath must define at least one keyed lazy list entry",
            calls.isNotEmpty()
        )
        val unkeyed = calls.filterNot { it.hasExplicitKey }
        assertTrue(
            "$relativePath contains unkeyed lazy list calls: " +
                unkeyed.joinToString { "${it.name} (line ${it.lineNumber})" },
            unkeyed.isEmpty()
        )
        if (requireCollectionCall) {
            val hasKeyedCollection = calls.any {
                (it.name == "items" || it.name == "itemsIndexed" || it.name == "staggeredItems") &&
                    it.hasExplicitKey
            }
            assertTrue(
                "$relativePath must use keyed items(...), itemsIndexed(...), or staggeredItems(...) calls",
                hasKeyedCollection
            )
        }
    }

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/clock/$relativeUnderPackage"),
            File("app-clock/src/main/java/team/pharos/clock/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private fun resolveDesignFile(relativeUnderDesign: String): File {
        val candidates = listOf(
            File("../core/design/src/main/java/team/pharos/design/$relativeUnderDesign"),
            File("core/design/src/main/java/team/pharos/design/$relativeUnderDesign")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private fun findLazyDslCalls(source: String): List<LazyDslCall> {
        val sanitized = stripCommentsAndStrings(source)
        val matcher = Regex("""(?<!\.)\b(item|items|itemsIndexed|stickyHeader|staggeredItems)\s*\(""")
        val calls = mutableListOf<LazyDslCall>()
        for (match in matcher.findAll(sanitized)) {
            val name = match.groupValues[1]
            val openParen = match.range.last
            val closeParen = findMatchingCloseParen(sanitized, openParen)
            val args = if (closeParen > openParen) {
                sanitized.substring(openParen + 1, closeParen)
            } else {
                ""
            }
            val lineNumber = sanitized.substring(0, match.range.first).count { it == '\n' } + 1
            calls.add(
                LazyDslCall(
                    name = name,
                    lineNumber = lineNumber,
                    hasExplicitKey = hasTopLevelKeyArgument(args)
                )
            )
        }
        return calls
    }

    private fun findMatchingCloseParen(text: String, openIndex: Int): Int {
        var depth = 0
        for (i in openIndex until text.length) {
            when (text[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun hasTopLevelKeyArgument(args: String): Boolean {
        var parenDepth = 0
        var braceDepth = 0
        var bracketDepth = 0
        var i = 0
        while (i < args.length) {
            val ch = args[i]
            when (ch) {
                '(' -> parenDepth++
                ')' -> if (parenDepth > 0) parenDepth--
                '{' -> braceDepth++
                '}' -> if (braceDepth > 0) braceDepth--
                '[' -> bracketDepth++
                ']' -> if (bracketDepth > 0) bracketDepth--
                else -> if (parenDepth == 0 && braceDepth == 0 && bracketDepth == 0 && ch == 'k') {
                    val prevOk = i == 0 || !isIdentPart(args[i - 1])
                    if (prevOk && args.startsWith("key", i)) {
                        val afterKey = i + 3
                        val nextOk = afterKey >= args.length || !isIdentPart(args[afterKey])
                        if (nextOk) {
                            var j = afterKey
                            while (j < args.length && args[j].isWhitespace()) j++
                            if (j < args.length && args[j] == '=' &&
                                (j + 1 >= args.length || args[j + 1] != '=')
                            ) {
                                return true
                            }
                        }
                    }
                }
            }
            i++
        }
        return false
    }

    private fun isIdentPart(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    private fun stripCommentsAndStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    out.append("  ")
                    i += 2
                    while (i < source.length && source[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }

                ch == '/' && next == '*' -> {
                    out.append("  ")
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            out.append("  ")
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (cur == '\n') '\n' else ' ')
                            i++
                        }
                    }
                }

                source.startsWith("\"\"\"", i) -> {
                    out.append("   ")
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(if (source[i] == '\n') '\n' else ' ')
                        i++
                    }
                    if (i < source.length) {
                        out.append("   ")
                        i += 3
                    }
                }

                ch == '"' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (source[i] == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                ch == '\'' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '\'') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }

    private data class LazyDslCall(
        val name: String,
        val lineNumber: Int,
        val hasExplicitKey: Boolean
    )
}
