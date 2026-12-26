package team.pharos.dialer

import java.io.File
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.dialer.data.CallDirection
import team.pharos.dialer.data.CallLogEntry
import team.pharos.dialer.data.CallLogFilter
import team.pharos.dialer.data.CallLogGrouper
import team.pharos.dialer.data.DialerContactInfo
import team.pharos.dialer.ui.DialerT9Engine
import team.pharos.dialer.ui.DialerUiState
import team.pharos.dialer.ui.PharosDialerTab

class DialerPerformanceAndTabTest {

    @Test
    fun pharosDialerNav_usesPharosTabContainer() {
        val navFile = resolveSourceFile("ui/PharosDialerNav.kt")
        val sanitized = stripCommentsAndStrings(navFile.readText(Charsets.UTF_8))

        assertTrue(
            "PharosDialerNav.kt must call PharosTabContainer for animated tab transitions and state retention",
            Regex("""\bPharosTabContainer\s*\(""").containsMatchIn(sanitized)
        )
    }

    @Test
    fun recentsScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/RecentsScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun recordingsScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/RecordingsScreen.kt",
            requireCollectionCall = false
        )
    }

    @Test
    fun dialerUiState_defaultsMatchExpectedInitialState() {
        val state = DialerUiState()

        assertEquals(PharosDialerTab.KEYPAD, state.activeTab)
        assertEquals("", state.dialInput)
        assertTrue(state.t9Matches.isEmpty())
        assertTrue(state.contacts.isEmpty())
        assertTrue(state.callLog.isEmpty())
        assertTrue(state.groupedCallLog.isEmpty())
        assertEquals(CallLogFilter.ALL, state.callLogFilter)
        assertEquals("", state.callLogQuery)
        assertTrue(state.speedDials.isEmpty())
        assertTrue(state.simAccounts.isEmpty())
        assertEquals(0, state.selectedSimIndex)
        assertEquals(0, state.recordingsCount)
        assertNull(state.recordingsFilterPhone)
        assertEquals(0, state.missedCount)
        assertEquals(0, state.unreadRejectedCount)
        assertFalse(state.isDefaultDialer)
        assertFalse(state.hasCallLogPermission)
        assertFalse(state.hasContactsPermission)
        assertFalse(state.isLoading)
        assertNull(state.pendingSnackbarMessage)
    }

    @Test
    fun dialerUiState_immutableTabSwitchingPreservesOriginalAndData() {
        assertEquals(
            listOf(
                PharosDialerTab.KEYPAD,
                PharosDialerTab.RECENTS,
                PharosDialerTab.RECORDINGS,
                PharosDialerTab.SETTINGS
            ),
            PharosDialerTab.entries
        )

        val contacts = listOf(
            DialerContactInfo(
                contactId = 1L,
                displayName = "Anna Smirnova",
                phones = listOf("+79991234567")
            )
        )
        val t9Results = DialerT9Engine.matchContacts("2662", contacts)
        val grouped = CallLogGrouper.group(
            entries = listOf(
                CallLogEntry(
                    id = 10L,
                    number = "+79991234567",
                    contactName = "Anna Smirnova",
                    contactId = 1L,
                    direction = CallDirection.MISSED,
                    timestampMillis = Instant.parse("2026-12-26T10:00:00Z").toEpochMilli(),
                    durationSeconds = 0L,
                    isRead = false
                )
            ),
            dayKey = { CallLogGrouper.localDayKey(it, ZoneId.of("UTC")) }
        )

        val initial = DialerUiState(
            activeTab = PharosDialerTab.KEYPAD,
            dialInput = "2662",
            t9Matches = t9Results,
            contacts = contacts,
            groupedCallLog = grouped,
            callLogFilter = CallLogFilter.MISSED,
            callLogQuery = "anna",
            recordingsFilterPhone = "+79991234567",
            missedCount = 1
        )

        for (tab in PharosDialerTab.entries) {
            val switched = initial.copy(activeTab = tab)
            assertEquals(tab, switched.activeTab)
            assertEquals(PharosDialerTab.KEYPAD, initial.activeTab)
            assertEquals("2662", switched.dialInput)
            assertEquals(t9Results, switched.t9Matches)
            assertEquals(grouped, switched.groupedCallLog)
            assertEquals(CallLogFilter.MISSED, switched.callLogFilter)
            assertEquals("anna", switched.callLogQuery)
            assertEquals("+79991234567", switched.recordingsFilterPhone)
            assertEquals(1, switched.missedCount)
        }
    }

    @Test
    fun t9Engine_repeatedQueriesProduceDeterministicOrderedResults() {
        val contacts = listOf(
            DialerContactInfo(3L, "Иван Яковлев", listOf("+7 (900) 333-22-11")),
            DialerContactInfo(1L, "Иван Абрамов", listOf("+7 (900) 111-22-33")),
            DialerContactInfo(2L, "ivan borisov", listOf("+7 (900) 222-33-44")),
            DialerContactInfo(4L, "Олег Петров", listOf("+7 (901) 422-50-00"))
        )
        val snapshot = contacts.toList()

        val firstRun = DialerT9Engine.matchContacts("4225", contacts)
        val secondRun = DialerT9Engine.matchContacts("4225", contacts)

        assertEquals(snapshot, contacts)
        assertEquals(firstRun, secondRun)
        assertEquals(listOf(1L, 3L, 4L), firstRun.map { it.contact.contactId })
        assertTrue(firstRun.first().score > firstRun.last().score)

        val latinFirst = DialerT9Engine.matchContacts("4826", contacts)
        val latinSecond = DialerT9Engine.matchContacts("4826", contacts)
        assertEquals(latinFirst, latinSecond)
        assertEquals(listOf(2L), latinFirst.map { it.contact.contactId })
    }

    @Test
    fun callLogGrouper_keysAreUniqueAndStableAcrossRepeatedGrouping() {
        val utc = ZoneId.of("UTC")
        val dayOneMorning = Instant.parse("2026-12-25T09:00:00Z").toEpochMilli()
        val dayOneEvening = Instant.parse("2026-12-25T18:30:00Z").toEpochMilli()
        val dayTwoMorning = Instant.parse("2026-12-26T08:15:00Z").toEpochMilli()

        val entries = listOf(
            CallLogEntry(
                id = 5L,
                number = "+7 (999) 123-45-67",
                contactName = "Anna",
                contactId = 1L,
                direction = CallDirection.INCOMING,
                timestampMillis = dayTwoMorning,
                durationSeconds = 45L
            ),
            CallLogEntry(
                id = 4L,
                number = "8 (999) 123-45-67",
                contactName = "Anna",
                contactId = 1L,
                direction = CallDirection.INCOMING,
                timestampMillis = dayOneEvening,
                durationSeconds = 12L
            ),
            CallLogEntry(
                id = 3L,
                number = "+79991234567",
                contactName = "Anna",
                contactId = 1L,
                direction = CallDirection.INCOMING,
                timestampMillis = dayOneMorning,
                durationSeconds = 30L
            ),
            CallLogEntry(
                id = 2L,
                number = "+79991234567",
                contactName = "Anna",
                contactId = 1L,
                direction = CallDirection.MISSED,
                timestampMillis = dayOneMorning - 60_000L,
                durationSeconds = 0L,
                isRead = false
            )
        )
        val snapshot = entries.toList()

        val firstGroup = CallLogGrouper.group(
            entries = entries,
            dayKey = { CallLogGrouper.localDayKey(it, utc) }
        )
        val secondGroup = CallLogGrouper.group(
            entries = entries,
            dayKey = { CallLogGrouper.localDayKey(it, utc) }
        )

        assertEquals(snapshot, entries)
        assertEquals(firstGroup, secondGroup)
        assertEquals(3, firstGroup.size)

        val keys = firstGroup.map { it.key }
        assertEquals(
            "GroupedCallLogItem keys must be unique for Compose lazy list stability",
            keys.size,
            keys.toSet().size
        )
        assertEquals(listOf(5L, 4L, 2L), firstGroup.map { it.primary.id })
        assertEquals(listOf(1, 2, 1), firstGroup.map { it.count })
        assertEquals(listOf(4L, 3L), firstGroup[1].entryIds)

        val missedOnly = CallLogGrouper.group(
            entries = entries,
            filter = CallLogFilter.MISSED,
            dayKey = { CallLogGrouper.localDayKey(it, utc) }
        )
        assertEquals(listOf(2L), missedOnly.map { it.primary.id })
        assertEquals(3, firstGroup.size)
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
                (it.name == "items" || it.name == "itemsIndexed") && it.hasExplicitKey
            }
            assertTrue(
                "$relativePath must use keyed items(...) or itemsIndexed(...) calls",
                hasKeyedCollection
            )
        }
    }

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/dialer/$relativeUnderPackage"),
            File("app-dialer/src/main/java/team/pharos/dialer/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private fun findLazyDslCalls(source: String): List<LazyDslCall> {
        val sanitized = stripCommentsAndStrings(source)
        val matcher = Regex("""(?<!\.)\b(item|items|itemsIndexed|stickyHeader)\s*\(""")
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
