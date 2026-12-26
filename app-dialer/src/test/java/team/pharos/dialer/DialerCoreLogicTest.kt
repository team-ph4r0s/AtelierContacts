package team.pharos.dialer

import java.io.File
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.dialer.data.CallDirection
import team.pharos.dialer.data.CallLogEntry
import team.pharos.dialer.data.CallLogFilter
import team.pharos.dialer.data.CallLogGrouper
import team.pharos.dialer.telecom.ActiveCallUi
import team.pharos.dialer.telecom.AudioRoute
import team.pharos.dialer.telecom.BlockMatchType
import team.pharos.dialer.telecom.BlockRule
import team.pharos.dialer.telecom.BlocklistMatcher
import team.pharos.dialer.telecom.CallStateReducer
import team.pharos.dialer.telecom.CallStatus
import team.pharos.dialer.telecom.CallUiState

class DialerCoreLogicTest {

    // ---- BlocklistMatcher ----

    @Test
    fun blocklistMatcher_exactRussianPhoneMatch() {
        val rule = BlockRule(
            id = 1L,
            pattern = "8 (999) 123-45-67",
            matchType = BlockMatchType.EXACT,
            label = "Spam"
        )

        val matched = BlocklistMatcher.evaluate("+79991234567", listOf(rule))
        assertTrue(matched.blocked)
        assertEquals(rule, matched.matchedRule)

        val notMatched = BlocklistMatcher.evaluate("+79991234568", listOf(rule))
        assertFalse(notMatched.blocked)
        assertNull(notMatched.matchedRule)
    }

    @Test
    fun blocklistMatcher_prefixMatchNormalizedAndTrunk() {
        val e164Prefix = BlockRule(
            id = 1L,
            pattern = "+7495",
            matchType = BlockMatchType.PREFIX
        )
        val trunkPrefix = BlockRule(
            id = 2L,
            pattern = "8495",
            matchType = BlockMatchType.PREFIX
        )

        val matchedE164 = BlocklistMatcher.evaluate("+74951234567", listOf(e164Prefix))
        assertTrue(matchedE164.blocked)
        assertEquals(e164Prefix.id, matchedE164.matchedRule?.id)

        val matchedTrunk = BlocklistMatcher.evaluate("+74951234567", listOf(trunkPrefix))
        assertTrue(matchedTrunk.blocked)
        assertEquals(trunkPrefix.id, matchedTrunk.matchedRule?.id)

        val notMatched = BlocklistMatcher.evaluate("+78121234567", listOf(e164Prefix, trunkPrefix))
        assertFalse(notMatched.blocked)
    }

    @Test
    fun blocklistMatcher_wildcardMaskMatch() {
        val starRule = BlockRule(
            id = 1L,
            pattern = "+7999*42",
            matchType = BlockMatchType.MASK
        )
        val questionRule = BlockRule(
            id = 2L,
            pattern = "+799912300??",
            matchType = BlockMatchType.MASK
        )

        assertTrue(BlocklistMatcher.evaluate("+79991230042", listOf(starRule)).blocked)
        assertFalse(BlocklistMatcher.evaluate("+79991230043", listOf(starRule)).blocked)

        assertTrue(BlocklistMatcher.evaluate("+79991230042", listOf(questionRule)).blocked)
        assertFalse(BlocklistMatcher.evaluate("+7999123004", listOf(questionRule)).blocked)
        assertFalse(BlocklistMatcher.evaluate("+799912300421", listOf(questionRule)).blocked)
    }

    @Test
    fun blocklistMatcher_specialRegexCharsInMaskAreLiteralAndSafe() {
        val rule = BlockRule(
            id = 1L,
            pattern = "(495)123.45+67",
            matchType = BlockMatchType.MASK
        )

        val exactLiteral = BlocklistMatcher.evaluate("(495)123.45+67", listOf(rule))
        assertTrue(exactLiteral.blocked)

        val dotMustNotMatchAnyChar = BlocklistMatcher.evaluate("(495)123X45+67", listOf(rule))
        assertFalse(dotMustNotMatchAnyChar.blocked)

        val plusMustNotActAsQuantifier = BlocklistMatcher.evaluate("(495)123.45567", listOf(rule))
        assertFalse(plusMustNotActAsQuantifier.blocked)
    }

    @Test
    fun blocklistMatcher_allowlistOverridesBlocklist() {
        val blockRule = BlockRule(
            id = 1L,
            pattern = "+7495",
            matchType = BlockMatchType.PREFIX,
            label = "Area block",
            isAllowlist = false
        )
        val allowRule = BlockRule(
            id = 2L,
            pattern = "8 (495) 000-11-22",
            matchType = BlockMatchType.EXACT,
            label = "Office",
            isAllowlist = true
        )

        val decision = BlocklistMatcher.evaluate("+74950001122", listOf(blockRule, allowRule))
        assertFalse(decision.blocked)
        assertEquals(allowRule, decision.matchedRule)
        assertEquals("allowlist", decision.reason)
    }

    @Test
    fun blocklistMatcher_hiddenAndBlankNumbersRespectFlag() {
        val samples = listOf(null, "", "   ", "private", "Unknown")
        for (sample in samples) {
            val allowedDecision = BlocklistMatcher.evaluate(
                incomingNumber = sample,
                rules = emptyList(),
                blockHiddenNumbers = false
            )
            assertFalse("Expected hidden sample '$sample' to be allowed", allowedDecision.blocked)

            val blockedDecision = BlocklistMatcher.evaluate(
                incomingNumber = sample,
                rules = emptyList(),
                blockHiddenNumbers = true
            )
            assertTrue("Expected hidden sample '$sample' to be blocked", blockedDecision.blocked)
            assertEquals("hidden", blockedDecision.reason)
        }
    }

    // ---- CallLogGrouper ----

    @Test
    fun callLogGrouper_collapsesConsecutiveSameNumberDirectionAndDay() {
        val dayStart = 1_700_000_000_000L - (1_700_000_000_000L % DAY_MS)
        val entries = listOf(
            callEntry(id = 1L, number = "+79991234567", direction = CallDirection.MISSED, ts = dayStart + 30_000L),
            callEntry(id = 2L, number = "8 (999) 123-45-67", direction = CallDirection.MISSED, ts = dayStart + 20_000L),
            callEntry(id = 3L, number = "+7 (999) 123-45-67", direction = CallDirection.MISSED, ts = dayStart + 10_000L)
        )

        val grouped = CallLogGrouper.group(entries)
        assertEquals(1, grouped.size)
        assertEquals(3, grouped.first().count)
        assertEquals(1L, grouped.first().primary.id)
        assertEquals(listOf(1L, 2L, 3L), grouped.first().entryIds)
    }

    @Test
    fun callLogGrouper_doesNotCollapseAcrossDirectionOrDay() {
        val dayStart = 1_700_000_000_000L - (1_700_000_000_000L % DAY_MS)
        val differentDirections = listOf(
            callEntry(id = 1L, number = "+79991234567", direction = CallDirection.INCOMING, ts = dayStart + 30_000L),
            callEntry(id = 2L, number = "+79991234567", direction = CallDirection.MISSED, ts = dayStart + 20_000L),
            callEntry(id = 3L, number = "+79991234567", direction = CallDirection.OUTGOING, ts = dayStart + 10_000L)
        )
        assertEquals(3, CallLogGrouper.group(differentDirections).size)

        val differentDays = listOf(
            callEntry(id = 10L, number = "+79991234567", direction = CallDirection.INCOMING, ts = dayStart + DAY_MS + 1_000L),
            callEntry(id = 11L, number = "+79991234567", direction = CallDirection.INCOMING, ts = dayStart + 1_000L)
        )
        assertEquals(2, CallLogGrouper.group(differentDays).size)
    }

    @Test
    fun callLogGrouper_filtersByDirectionAndRecordedFlag() {
        val dayStart = 1_700_000_000_000L - (1_700_000_000_000L % DAY_MS)
        val entries = listOf(
            callEntry(id = 1L, number = "+79990000001", direction = CallDirection.INCOMING, ts = dayStart + 50_000L, hasRecording = true),
            callEntry(id = 2L, number = "+79990000002", direction = CallDirection.OUTGOING, ts = dayStart + 40_000L, hasRecording = false),
            callEntry(id = 3L, number = "+79990000003", direction = CallDirection.MISSED, ts = dayStart + 30_000L, hasRecording = false),
            callEntry(id = 4L, number = "+79990000004", direction = CallDirection.REJECTED, ts = dayStart + 20_000L, hasRecording = true)
        )

        val missed = CallLogGrouper.group(entries, filter = CallLogFilter.MISSED)
        assertEquals(listOf(3L, 4L), missed.map { it.primary.id })

        val incoming = CallLogGrouper.group(entries, filter = CallLogFilter.INCOMING)
        assertEquals(listOf(1L), incoming.map { it.primary.id })

        val outgoing = CallLogGrouper.group(entries, filter = CallLogFilter.OUTGOING)
        assertEquals(listOf(2L), outgoing.map { it.primary.id })

        val recorded = CallLogGrouper.group(entries, filter = CallLogFilter.RECORDED)
        assertEquals(listOf(1L, 4L), recorded.map { it.primary.id })
    }

    @Test
    fun callLogGrouper_filtersByNameNumberAndT9Query() {
        val dayStart = 1_700_000_000_000L - (1_700_000_000_000L % DAY_MS)
        val entries = listOf(
            callEntry(id = 1L, number = "+7 (999) 123-45-67", name = "Анна Смирнова", direction = CallDirection.INCOMING, ts = dayStart + 30_000L),
            callEntry(id = 2L, number = "+7 (495) 765-43-21", name = "Ivan Petrov", direction = CallDirection.OUTGOING, ts = dayStart + 20_000L),
            callEntry(id = 3L, number = "+7 (812) 555-00-00", name = "Борис Волков", direction = CallDirection.MISSED, ts = dayStart + 10_000L)
        )

        assertEquals(
            listOf(1L),
            CallLogGrouper.group(entries, query = "анна").map { it.primary.id }
        )
        assertEquals(
            listOf(2L),
            CallLogGrouper.group(entries, query = "43-21").map { it.primary.id }
        )
        // Cyrillic T9: А(2) Н(5) Н(5) А(2) -> 2552
        assertEquals(
            listOf(1L),
            CallLogGrouper.group(entries, query = "2552").map { it.primary.id }
        )
        // Latin T9: I(4) V(8) A(2) N(6) -> 4826
        assertEquals(
            listOf(2L),
            CallLogGrouper.group(entries, query = "4826").map { it.primary.id }
        )
    }

    // ---- CallStateReducer ----

    @Test
    fun callStateReducer_upsertPrefersActiveOverRingingAndHolding() {
        val holding = activeCall(id = "c-hold", status = CallStatus.HOLDING)
        val ringing = activeCall(id = "c-ring", status = CallStatus.RINGING)
        val active = activeCall(id = "c-act", status = CallStatus.ACTIVE)

        var state = CallUiState()
        state = CallStateReducer.upsertCall(state, holding)
        assertEquals("c-hold", state.primaryCall?.callId)
        assertEquals("c-hold", state.activeCallId)

        state = CallStateReducer.upsertCall(state, ringing)
        assertEquals("c-ring", state.primaryCall?.callId)
        assertEquals("c-ring", state.activeCallId)

        state = CallStateReducer.upsertCall(state, active)
        assertEquals("c-act", state.primaryCall?.callId)
        assertEquals("c-act", state.activeCallId)

        // Updating existing active call to holding promotes ringing without duplicating the call.
        state = CallStateReducer.upsertCall(state, active.copy(status = CallStatus.HOLDING))
        assertEquals(3, state.calls.size)
        assertEquals("c-ring", state.primaryCall?.callId)
        assertEquals("c-ring", state.activeCallId)
    }

    @Test
    fun callStateReducer_canMergeConferenceRules() {
        val singleActive = CallStateReducer.upsertCall(
            CallUiState(),
            activeCall(id = "c1", status = CallStatus.ACTIVE)
        )
        assertFalse(CallStateReducer.canMergeConference(singleActive))

        val twoActive = CallStateReducer.upsertCall(
            singleActive,
            activeCall(id = "c2", status = CallStatus.ACTIVE)
        )
        assertFalse(CallStateReducer.canMergeConference(twoActive))

        val activeAndHolding = CallStateReducer.upsertCall(
            singleActive,
            activeCall(id = "c2", status = CallStatus.HOLDING)
        )
        assertTrue(CallStateReducer.canMergeConference(activeAndHolding))
    }

    @Test
    fun callStateReducer_removeCallCleansUpActiveCallId() {
        var state = CallUiState(audioRoute = AudioRoute.EARPIECE)
        state = CallStateReducer.upsertCall(state, activeCall(id = "c-hold", status = CallStatus.HOLDING))
        state = CallStateReducer.upsertCall(state, activeCall(id = "c-act", status = CallStatus.ACTIVE))
        assertEquals("c-act", state.activeCallId)

        // Removing an unknown ID leaves state unchanged.
        assertEquals(state, CallStateReducer.removeCall(state, "c-missing"))

        state = CallStateReducer.removeCall(state, "c-act")
        assertEquals("c-hold", state.activeCallId)
        assertEquals("c-hold", state.primaryCall?.callId)

        state = CallStateReducer.removeCall(state, "c-hold")
        assertTrue(state.calls.isEmpty())
        assertNull(state.primaryCall)
        assertNull(state.activeCallId)
    }

    @Test
    fun callLogGrouper_groupsByLocalDayAcrossTimezoneBoundary() {
        val beforeMoscowMidnight = Instant.parse("2026-12-25T20:55:00Z").toEpochMilli()
        val afterMoscowMidnight = Instant.parse("2026-12-25T21:05:00Z").toEpochMilli()
        val moscow = ZoneId.of("Europe/Moscow")
        val utc = ZoneId.of("UTC")

        assertEquals(
            CallLogGrouper.localDayKey(beforeMoscowMidnight, utc),
            CallLogGrouper.localDayKey(afterMoscowMidnight, utc)
        )
        assertTrue(
            CallLogGrouper.localDayKey(beforeMoscowMidnight, moscow) !=
                CallLogGrouper.localDayKey(afterMoscowMidnight, moscow)
        )

        val entries = listOf(
            callEntry(id = 2L, number = "+79991234567", direction = CallDirection.INCOMING, ts = afterMoscowMidnight),
            callEntry(id = 1L, number = "8 (999) 123-45-67", direction = CallDirection.INCOMING, ts = beforeMoscowMidnight)
        )

        assertEquals(
            1,
            CallLogGrouper.group(entries, dayKey = { CallLogGrouper.localDayKey(it, utc) }).size
        )
        assertEquals(
            2,
            CallLogGrouper.group(entries, dayKey = { CallLogGrouper.localDayKey(it, moscow) }).size
        )
    }

    @Test
    fun callLogGrouper_normalizesRuPlusSevenAndEightAndMatchesPrefixes() {
        assertEquals("+79991234567", CallLogGrouper.phoneGroupKey("+7 (999) 123-45-67"))
        assertEquals("+79991234567", CallLogGrouper.phoneGroupKey("8 (999) 123-45-67"))
        assertEquals("+79991234567", CallLogGrouper.phoneGroupKey("9991234567"))
        assertEquals("+79991234567", CallLogGrouper.phoneGroupKey("+79991234567 ext. 104"))

        assertEquals("7999", CallLogGrouper.canonicalRuPrefixDigits("8999"))
        assertEquals("7495", CallLogGrouper.canonicalRuPrefixDigits("+7 (495)"))
        assertNull(CallLogGrouper.canonicalRuPrefixDigits("+8999"))
        assertNull(CallLogGrouper.canonicalRuPrefixDigits("*100#"))

        assertTrue(CallLogGrouper.matchesRuPhonePrefix("+79991234567", "8999", "8999"))
        assertTrue(CallLogGrouper.matchesRuPhonePrefix("8 (495) 000-11-22", "+7495", "7495"))
        assertFalse(CallLogGrouper.matchesRuPhonePrefix("+79991234567", "+8999", "8999"))

        val dayStart = 1_700_000_000_000L - (1_700_000_000_000L % DAY_MS)
        val entries = listOf(
            callEntry(id = 1L, number = "+7 (999) 123-45-67", direction = CallDirection.INCOMING, ts = dayStart + 20_000L),
            callEntry(id = 2L, number = "8 (495) 765-43-21", direction = CallDirection.OUTGOING, ts = dayStart + 10_000L)
        )
        assertEquals(
            listOf(1L),
            CallLogGrouper.group(entries, query = "8999").map { it.primary.id }
        )
        assertEquals(
            listOf(2L),
            CallLogGrouper.group(entries, query = "+7495").map { it.primary.id }
        )
    }

    @Test
    fun callLogGrouper_missedFilterIncludesRejectedAndExcludesBlocked() {
        val dayStart = 1_700_000_000_000L - (1_700_000_000_000L % DAY_MS)
        val entries = listOf(
            callEntry(id = 1L, number = "+79990000001", direction = CallDirection.MISSED, ts = dayStart + 40_000L).copy(isRead = false),
            callEntry(id = 2L, number = "+79990000002", direction = CallDirection.REJECTED, ts = dayStart + 30_000L).copy(isRead = false),
            callEntry(id = 3L, number = "+79990000003", direction = CallDirection.REJECTED, ts = dayStart + 20_000L).copy(isRead = true),
            callEntry(id = 4L, number = "+79990000004", direction = CallDirection.BLOCKED, ts = dayStart + 10_000L).copy(isRead = false)
        )

        val missed = CallLogGrouper.group(entries, filter = CallLogFilter.MISSED)
        assertEquals(listOf(1L, 2L, 3L), missed.map { it.primary.id })
        assertEquals(1, entries.count { it.direction == CallDirection.MISSED && !it.isRead })
        assertEquals(1, entries.count { it.direction == CallDirection.REJECTED && !it.isRead })
    }

    @Test
    fun blocklistMatcher_ruTrunkMaskAndInternationalPrefixSafety() {
        val ruMask = BlockRule(id = 1L, pattern = "8999*42", matchType = BlockMatchType.MASK)
        assertTrue(BlocklistMatcher.evaluate("+79991230042", listOf(ruMask)).blocked)
        assertFalse(BlocklistMatcher.evaluate("+79991230043", listOf(ruMask)).blocked)

        val intlPrefix = BlockRule(id = 2L, pattern = "81049", matchType = BlockMatchType.PREFIX)
        assertFalse(BlocklistMatcher.evaluate("+71049123456", listOf(intlPrefix)).blocked)
        assertTrue(BlocklistMatcher.evaluate("810491234567", listOf(intlPrefix)).blocked)
    }

    @Test
    fun callStateReducer_waitingSecondaryAndAudioRouteImmutability() {
        val active = activeCall(id = "c-act", status = CallStatus.ACTIVE)
        val waiting = activeCall(id = "c-wait", status = CallStatus.RINGING)
        val mutableRoutes = mutableSetOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)

        var state = CallStateReducer.upsertCall(CallUiState(), active)
        state = CallStateReducer.upsertCall(state, waiting)
        state = CallStateReducer.updateAudio(state, AudioRoute.SPEAKER, mutableRoutes, muted = true)
        mutableRoutes.add(AudioRoute.BLUETOOTH)

        assertEquals("c-act", state.primaryCall?.callId)
        assertEquals("c-wait", state.waitingCall?.callId)
        assertEquals("c-wait", state.secondaryCall?.callId)
        assertEquals(setOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER), state.availableRoutes)
        assertTrue(state.isMuted)
    }

    // ---- Manifest FOSS & Zero-Network Compliance ----

    @Test
    fun manifestIsOfflineAndDeclaresCoreDialerComponents() {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app-dialer/src/main/AndroidManifest.xml")
        )
        val manifestFile = candidates.firstOrNull(File::exists)
        assertNotNull("AndroidManifest.xml not found in expected paths", manifestFile)
        val manifest = manifestFile!!.readText()

        assertFalse(manifest.contains("android.permission.INTERNET"))
        assertTrue(manifest.contains("PharosInCallService"))
        assertTrue(manifest.contains("PharosCallScreeningService"))
        assertTrue(manifest.contains("FileProvider"))
    }

    private fun callEntry(
        id: Long,
        number: String,
        name: String = "",
        direction: CallDirection,
        ts: Long,
        hasRecording: Boolean = false
    ): CallLogEntry = CallLogEntry(
        id = id,
        number = number,
        contactName = name,
        contactId = null,
        direction = direction,
        timestampMillis = ts,
        durationSeconds = 30L,
        hasRecording = hasRecording
    )

    private fun activeCall(id: String, status: CallStatus): ActiveCallUi = ActiveCallUi(
        callId = id,
        number = "+79991234567",
        displayName = "Test Caller",
        status = status,
        isIncoming = status == CallStatus.RINGING,
        connectedAtMillis = if (status == CallStatus.ACTIVE) 1_700_000_000_000L else null
    )

    companion object {
        private const val DAY_MS = 86_400_000L
    }
}
