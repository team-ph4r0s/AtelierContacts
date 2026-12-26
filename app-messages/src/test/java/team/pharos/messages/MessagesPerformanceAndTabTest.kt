package team.pharos.messages

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.messages.core.OtpExtractor
import team.pharos.messages.core.SmsCategory
import team.pharos.messages.core.SmsEncoding
import team.pharos.messages.core.SmsSegmentCalculator
import team.pharos.messages.core.SmsThreadSummary
import team.pharos.messages.ui.MessagesTab
import team.pharos.messages.ui.MessagesUiState

class MessagesPerformanceAndTabTest {

    @Test
    fun pharosMessagesNav_usesPharosTabContainer() {
        val navFile = resolveSourceFile("ui/PharosMessagesNav.kt")
        val sanitized = stripCommentsAndStrings(navFile.readText(Charsets.UTF_8))

        assertTrue(
            "PharosMessagesNav.kt must call PharosTabContainer for animated tab transitions and state retention",
            Regex("""\bPharosTabContainer\s*\(""").containsMatchIn(sanitized)
        )
    }

    @Test
    fun conversationsScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/ConversationsScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun conversationDetailScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/ConversationDetailScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun blockedMessagesScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/BlockedMessagesScreen.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun messagesUiState_defaultsMatchExpectedInitialState() {
        val state = MessagesUiState()

        assertEquals(
            listOf(
                MessagesTab.CONVERSATIONS,
                MessagesTab.BLOCKED,
                MessagesTab.SETTINGS
            ),
            MessagesTab.entries
        )
        assertFalse(state.isLoading)
        assertFalse(state.isDefaultSmsApp)
        assertFalse(state.hasReadSmsPermission)
        assertFalse(state.hasSendSmsPermission)
        assertFalse(state.hasReadContactsPermission)
        assertEquals(SmsCategory.ALL, state.selectedCategory)
        assertEquals("", state.searchQuery)
        assertTrue(state.threads.isEmpty())
        assertTrue(state.filteredThreads.isEmpty())
        assertTrue(state.selectedThreadIds.isEmpty())
        assertNull(state.activeThreadId)
        assertEquals("", state.activeThreadAddress)
        assertNull(state.activeThreadDisplayName)
        assertTrue(state.activeMessages.isEmpty())
        assertEquals("", state.activeComposerText)
        assertEquals(SmsSegmentCalculator.calculate(""), state.activeSegmentInfo)
        assertTrue(state.simSlots.isEmpty())
        assertEquals(-1, state.selectedSubscriptionId)
        assertTrue(state.spamRules.isEmpty())
        assertTrue(state.quarantinedMessages.isEmpty())
        assertTrue(state.contactSuggestions.isEmpty())
        assertTrue(state.flagSecureEnabled)
        assertTrue(state.lockScreenRedactionEnabled)
        assertNull(state.syncSetupState)
        assertTrue(state.auditEntries.isEmpty())
        assertFalse(state.isBusy)
        assertNull(state.noticeMessage)
        assertNull(state.errorMessage)
        assertNull(state.pendingSendResultThreadId)
    }

    @Test
    fun messagesUiState_immutableCategorySwitchPreservesOriginalAndData() {
        val threads = listOf(
            SmsThreadSummary(
                threadId = 101L,
                address = "+79991112233",
                displayName = "Anna Orlova",
                snippet = "See you at 18:00",
                timestampMillis = 1_770_000_000_000L,
                unreadCount = 2,
                messageCount = 14,
                isPinned = true
            ),
            SmsThreadSummary(
                threadId = 102L,
                address = "Bank",
                snippet = "Code: 482910",
                timestampMillis = 1_770_000_060_000L,
                unreadCount = 1,
                messageCount = 5,
                lastOtpCode = "482910"
            )
        )
        val composerText = "Draft reply"
        val segmentInfo = SmsSegmentCalculator.calculate(composerText)
        val initial = MessagesUiState(
            isDefaultSmsApp = true,
            hasReadSmsPermission = true,
            hasSendSmsPermission = true,
            hasReadContactsPermission = true,
            selectedCategory = SmsCategory.ALL,
            searchQuery = "Anna",
            threads = threads,
            filteredThreads = threads,
            selectedThreadIds = setOf(101L),
            activeThreadId = 101L,
            activeThreadAddress = "+79991112233",
            activeThreadDisplayName = "Anna Orlova",
            activeComposerText = composerText,
            activeSegmentInfo = segmentInfo,
            selectedSubscriptionId = 7
        )

        val switchedStates = SmsCategory.entries.map { category ->
            initial.copy(selectedCategory = category)
        }

        assertEquals(SmsCategory.ALL, initial.selectedCategory)
        for ((index, category) in SmsCategory.entries.withIndex()) {
            val next = switchedStates[index]
            assertEquals(category, next.selectedCategory)
            assertEquals("Anna", next.searchQuery)
            assertEquals(threads, next.threads)
            assertEquals(threads, next.filteredThreads)
            assertEquals(setOf(101L), next.selectedThreadIds)
            assertEquals(101L, next.activeThreadId)
            assertEquals("+79991112233", next.activeThreadAddress)
            assertEquals("Anna Orlova", next.activeThreadDisplayName)
            assertEquals(composerText, next.activeComposerText)
            assertEquals(segmentInfo, next.activeSegmentInfo)
            assertEquals(7, next.selectedSubscriptionId)
            assertTrue(next.isDefaultSmsApp)
            assertEquals(initial.copy(selectedCategory = category), next)
        }
    }

    @Test
    fun otpExtractor_isDeterministicAcrossRepeatedCalls() {
        val positiveSamples = listOf(
            "Никому не сообщайте код подтверждения: 482910" to "482910",
            "Код для входа в банк: 123-456. Не передавайте третьим лицам." to "123456",
            "Your verification code is 829104. Do not share." to "829104",
            "SMS code: 987-654" to "987654"
        )
        for ((body, expectedCode) in positiveSamples) {
            val first = OtpExtractor.extract(body)
            val second = OtpExtractor.extract(body)
            assertNotNull("Expected OTP match for: $body", first)
            assertEquals(first, second)
            assertEquals(expectedCode, first!!.code)
            assertEquals(expectedCode, OtpExtractor.extractCode(body))
        }

        val negativeSamples = listOf(
            "",
            "Заказ оформлен 26.12.2026 в 14:30. Сумма 1500 руб.",
            "Покупка 1500 ₽ по карте *1234. Поддержка: +79991234567"
        )
        for (body in negativeSamples) {
            assertNull(OtpExtractor.extract(body))
            assertNull(OtpExtractor.extract(body))
        }
    }

    @Test
    fun smsSegmentCalculator_isDeterministicAcrossGsm7AndUcs2() {
        val samples = listOf(
            "",
            "Hello world",
            "Price: 10€",
            "a".repeat(160),
            "a".repeat(161),
            "Привет",
            "Я".repeat(70),
            "Я".repeat(71)
        )
        for (text in samples) {
            val first = SmsSegmentCalculator.calculate(text)
            val second = SmsSegmentCalculator.calculate(text)
            assertEquals("Segment calculation must be deterministic for length=${text.length}", first, second)
        }

        val extended = SmsSegmentCalculator.calculate("€")
        assertEquals(SmsEncoding.GSM_7, extended.encoding)
        assertEquals(1, extended.charCount)
        assertEquals(2, extended.unitCount)
        assertEquals(1, extended.segments)
        assertEquals(158, extended.remainingInSegment)

        val gsmBoundary = SmsSegmentCalculator.calculate("a".repeat(161))
        assertEquals(SmsEncoding.GSM_7, gsmBoundary.encoding)
        assertEquals(2, gsmBoundary.segments)
        assertEquals(145, gsmBoundary.remainingInSegment)

        val ucsBoundary = SmsSegmentCalculator.calculate("Я".repeat(71))
        assertEquals(SmsEncoding.UCS_2, ucsBoundary.encoding)
        assertEquals(2, ucsBoundary.segments)
        assertEquals(63, ucsBoundary.remainingInSegment)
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
            File("src/main/java/team/pharos/messages/$relativeUnderPackage"),
            File("app-messages/src/main/java/team/pharos/messages/$relativeUnderPackage")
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
