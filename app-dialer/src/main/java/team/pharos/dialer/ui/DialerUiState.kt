package team.pharos.dialer.ui

import java.util.Locale
import team.pharos.common.PhoneNormalizer
import team.pharos.common.T9Matcher
import team.pharos.dialer.data.CallLogEntry
import team.pharos.dialer.data.CallLogFilter
import team.pharos.dialer.data.CallLogGrouper
import team.pharos.dialer.data.DialerContactInfo
import team.pharos.dialer.data.GroupedCallLogItem
import team.pharos.dialer.data.SpeedDialEntity
import team.pharos.dialer.telecom.SimAccountInfo

enum class PharosDialerTab {
    KEYPAD,
    RECENTS,
    RECORDINGS,
    SETTINGS
}

data class T9ContactResult(
    val contact: DialerContactInfo,
    val matchedPhone: String,
    val score: Int,
    val highlightRanges: List<IntRange> = emptyList()
)

data class DialerUiState(
    val activeTab: PharosDialerTab = PharosDialerTab.KEYPAD,
    val dialInput: String = "",
    val t9Matches: List<T9ContactResult> = emptyList(),
    val contacts: List<DialerContactInfo> = emptyList(),
    val callLog: List<CallLogEntry> = emptyList(),
    val groupedCallLog: List<GroupedCallLogItem> = emptyList(),
    val callLogFilter: CallLogFilter = CallLogFilter.ALL,
    val callLogQuery: String = "",
    val speedDials: List<SpeedDialEntity> = emptyList(),
    val simAccounts: List<SimAccountInfo> = emptyList(),
    val selectedSimIndex: Int = 0,
    val recordingsCount: Int = 0,
    val recordingsFilterPhone: String? = null,
    val missedCount: Int = 0,
    val unreadRejectedCount: Int = 0,
    val isDefaultDialer: Boolean = false,
    val hasCallLogPermission: Boolean = false,
    val hasContactsPermission: Boolean = false,
    val isLoading: Boolean = false,
    val pendingSnackbarMessage: String? = null
)

object DialerT9Engine {
    const val DEFAULT_LIMIT = 25

    private const val SCORE_TEXT_NAME_EXACT = 1200
    private const val SCORE_TEXT_NAME_PREFIX = 1050
    private const val SCORE_TEXT_WORD_PREFIX = 850
    private const val SCORE_TEXT_NAME_SUBSTRING = 600
    private const val SCORE_TEXT_ORG_PREFIX = 550
    private const val SCORE_TEXT_ORG_SUBSTRING = 400
    private const val SCORE_TEXT_NOTE_SUBSTRING = 250
    private const val SCORE_PHONE_LITERAL_EXACT = 950
    private const val SCORE_PHONE_LITERAL_PREFIX = 500
    private const val SCORE_PHONE_LITERAL_SUBSTRING = 350
    private const val SCORE_PHONE_RU_EXACT = 900
    private const val SCORE_PHONE_RU_PREFIX = 450
    private const val MAX_PHONE_RU_PREFIX_BONUS = 30

    private val RESULT_COMPARATOR = compareByDescending<T9ContactResult> { it.score }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.contact.displayName }

    fun matchContacts(
        query: String,
        contacts: List<DialerContactInfo>,
        limit: Int = DEFAULT_LIMIT
    ): List<T9ContactResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || contacts.isEmpty() || limit <= 0) return emptyList()

        val useTextFallback = trimmed.any { ch ->
            ch == '+' || ch == '*' || ch == '#' || ch.isLetter()
        }

        val results = if (useTextFallback) {
            matchWithTextFallback(trimmed, contacts)
        } else {
            val digitQuery = PhoneNormalizer.searchableDigits(trimmed)
            if (digitQuery.isEmpty()) return emptyList()
            matchWithT9Digits(digitQuery, contacts)
        }

        if (results.isEmpty()) return emptyList()
        return results.sortedWith(RESULT_COMPARATOR).take(limit)
    }

    private fun matchWithT9Digits(
        digitQuery: String,
        contacts: List<DialerContactInfo>
    ): List<T9ContactResult> {
        val results = ArrayList<T9ContactResult>()
        for (contact in contacts) {
            val match = T9Matcher.match(
                digitQuery = digitQuery,
                displayName = contact.displayName,
                phones = contact.phones,
                organization = contact.organization
            )
            val ruPhoneMatch = pickBestRuPhoneMatch(
                rawQuery = digitQuery,
                queryDigits = digitQuery,
                phones = contact.phones
            )
            val useRuPhone = ruPhoneMatch.score > 0 && (!match.matched || ruPhoneMatch.score > match.score)
            if (!match.matched && !useRuPhone) continue

            if (useRuPhone) {
                results.add(
                    T9ContactResult(
                        contact = contact,
                        matchedPhone = ruPhoneMatch.phone,
                        score = ruPhoneMatch.score,
                        highlightRanges = emptyList()
                    )
                )
            } else {
                val matchedPhone = pickBestDigitPhone(digitQuery, contact.phones)
                results.add(
                    T9ContactResult(
                        contact = contact,
                        matchedPhone = matchedPhone,
                        score = match.score,
                        highlightRanges = match.highlightRanges
                    )
                )
            }
        }
        return results
    }

    private fun matchWithTextFallback(
        trimmedQuery: String,
        contacts: List<DialerContactInfo>
    ): List<T9ContactResult> {
        val lowerQuery = trimmedQuery.lowercase(Locale.ROOT)
        val compactQuery = stripDialFormatting(lowerQuery)
        val hasLetters = trimmedQuery.any(Char::isLetter)
        val digitQuery = PhoneNormalizer.searchableDigits(trimmedQuery)
        val normalizedQuery = if (!hasLetters) PhoneNormalizer.normalize(trimmedQuery) else null
        val results = ArrayList<T9ContactResult>()

        for (contact in contacts) {
            var bestScore = 0
            var bestRanges: List<IntRange> = emptyList()

            val nameMatch = scoreDisplayName(contact.displayName, lowerQuery)
            if (nameMatch.score > bestScore) {
                bestScore = nameMatch.score
                bestRanges = nameMatch.ranges
            }

            if (contact.organization.isNotEmpty()) {
                val orgLower = contact.organization.lowercase(Locale.ROOT)
                val orgScore = when {
                    orgLower.startsWith(lowerQuery) -> SCORE_TEXT_ORG_PREFIX
                    orgLower.contains(lowerQuery) -> SCORE_TEXT_ORG_SUBSTRING
                    else -> 0
                }
                if (orgScore > bestScore) {
                    bestScore = orgScore
                    bestRanges = emptyList()
                }
            }

            if (contact.note.isNotEmpty() && bestScore < SCORE_TEXT_NOTE_SUBSTRING) {
                if (contact.note.lowercase(Locale.ROOT).contains(lowerQuery)) {
                    bestScore = SCORE_TEXT_NOTE_SUBSTRING
                    bestRanges = emptyList()
                }
            }

            val bestPhoneMatch = pickBestTextPhone(
                phones = contact.phones,
                rawQuery = trimmedQuery,
                lowerQuery = lowerQuery,
                compactQuery = compactQuery,
                digitQuery = if (!hasLetters) digitQuery else "",
                normalizedQuery = normalizedQuery
            )
            if (bestPhoneMatch.score > bestScore) {
                bestScore = bestPhoneMatch.score
                bestRanges = emptyList()
            }

            if (bestScore > 0) {
                val resolvedPhone = bestPhoneMatch.phone.ifEmpty { contact.phones.firstOrNull().orEmpty() }
                results.add(
                    T9ContactResult(
                        contact = contact,
                        matchedPhone = resolvedPhone,
                        score = bestScore,
                        highlightRanges = bestRanges
                    )
                )
            }
        }
        return results
    }

    private fun pickBestDigitPhone(digitQuery: String, phones: List<String>): String {
        if (phones.isEmpty()) return ""
        if (phones.size == 1) return phones[0]

        var bestPhone = phones[0]
        var bestScore = 0
        for (phone in phones) {
            val match = T9Matcher.match(
                digitQuery = digitQuery,
                displayName = "",
                phones = listOf(phone),
                organization = ""
            )
            val ruScore = ruPhonePrefixMatchScore(phone, digitQuery, digitQuery)
            val candidateScore = maxOf(if (match.matched) match.score else 0, ruScore)
            if (candidateScore > bestScore) {
                bestScore = candidateScore
                bestPhone = phone
            }
        }
        return bestPhone
    }

    private fun pickBestRuPhoneMatch(
        rawQuery: String,
        queryDigits: String,
        phones: List<String>
    ): PhoneScore {
        if (phones.isEmpty() || queryDigits.isEmpty()) return PhoneScore.NONE
        var bestPhone = ""
        var bestScore = 0
        for (phone in phones) {
            val score = ruPhonePrefixMatchScore(phone, rawQuery, queryDigits)
            if (score > bestScore) {
                bestScore = score
                bestPhone = phone
            }
        }
        return if (bestScore > 0) PhoneScore(bestPhone, bestScore) else PhoneScore.NONE
    }

    private fun ruPhonePrefixMatchScore(
        phone: String,
        rawQuery: String,
        queryDigits: String
    ): Int {
        val canonicalQuery = CallLogGrouper.canonicalRuPrefixDigits(rawQuery, queryDigits) ?: return 0
        val canonicalPhone = CallLogGrouper.canonicalRuPrefixDigits(phone) ?: return 0
        if (!canonicalPhone.startsWith(canonicalQuery)) return 0
        return if (canonicalQuery.length == canonicalPhone.length) {
            SCORE_PHONE_RU_EXACT
        } else {
            val bonus = minOf(
                MAX_PHONE_RU_PREFIX_BONUS,
                (canonicalQuery.length * MAX_PHONE_RU_PREFIX_BONUS) / canonicalPhone.length
            )
            SCORE_PHONE_RU_PREFIX + bonus
        }
    }

    private fun pickBestTextPhone(
        phones: List<String>,
        rawQuery: String,
        lowerQuery: String,
        compactQuery: String,
        digitQuery: String,
        normalizedQuery: String?
    ): PhoneScore {
        if (phones.isEmpty()) return PhoneScore.NONE

        var bestPhone = ""
        var bestScore = 0
        for (phone in phones) {
            val score = scoreSinglePhoneText(
                phone = phone,
                rawQuery = rawQuery,
                lowerQuery = lowerQuery,
                compactQuery = compactQuery,
                digitQuery = digitQuery,
                normalizedQuery = normalizedQuery
            )
            if (score > bestScore) {
                bestScore = score
                bestPhone = phone
            }
        }
        return if (bestScore > 0) PhoneScore(bestPhone, bestScore) else PhoneScore.NONE
    }

    private fun scoreSinglePhoneText(
        phone: String,
        rawQuery: String,
        lowerQuery: String,
        compactQuery: String,
        digitQuery: String,
        normalizedQuery: String?
    ): Int {
        val phoneLower = phone.lowercase(Locale.ROOT)
        val compactPhone = stripDialFormatting(phoneLower)
        var best = 0

        if (compactQuery.isNotEmpty()) {
            when {
                compactPhone == compactQuery || phoneLower == lowerQuery ->
                    best = maxOf(best, SCORE_PHONE_LITERAL_EXACT)
                compactPhone.startsWith(compactQuery) || phoneLower.startsWith(lowerQuery) ->
                    best = maxOf(best, SCORE_PHONE_LITERAL_PREFIX)
                compactPhone.contains(compactQuery) || phoneLower.contains(lowerQuery) ->
                    best = maxOf(best, SCORE_PHONE_LITERAL_SUBSTRING)
            }

            if (best < SCORE_PHONE_LITERAL_PREFIX && compactQuery.startsWith('+')) {
                val normalizedPhone = PhoneNormalizer.normalize(phone)
                if (normalizedPhone != null) {
                    val normLower = normalizedPhone.lowercase(Locale.ROOT)
                    when {
                        normLower == compactQuery || (normalizedQuery != null && normalizedPhone == normalizedQuery) ->
                            best = maxOf(best, SCORE_PHONE_LITERAL_EXACT)
                        normLower.startsWith(compactQuery) ->
                            best = maxOf(best, SCORE_PHONE_LITERAL_PREFIX)
                        normLower.contains(compactQuery) ->
                            best = maxOf(best, SCORE_PHONE_LITERAL_SUBSTRING)
                    }
                }
            }
        }

        if (digitQuery.isNotEmpty() && best < SCORE_PHONE_LITERAL_PREFIX && !compactQuery.startsWith('*') && !compactQuery.startsWith('#')) {
            val digitMatch = T9Matcher.match(
                digitQuery = digitQuery,
                displayName = "",
                phones = listOf(phone),
                organization = ""
            )
            if (digitMatch.matched) {
                best = maxOf(best, digitMatch.score)
            }
            best = maxOf(best, ruPhonePrefixMatchScore(phone, rawQuery, digitQuery))
        }

        return best
    }

    private fun scoreDisplayName(displayName: String, lowerQuery: String): TextScore {
        if (displayName.isEmpty() || lowerQuery.isEmpty()) return TextScore.NONE
        val nameLower = displayName.lowercase(Locale.ROOT)
        val matchIdx = nameLower.indexOf(lowerQuery)
        if (matchIdx < 0) return TextScore.NONE

        val endIdx = (matchIdx + lowerQuery.length - 1).coerceAtMost(displayName.lastIndex)
        val range = if (matchIdx <= endIdx) listOf(matchIdx..endIdx) else emptyList()

        val score = when {
            nameLower == lowerQuery -> SCORE_TEXT_NAME_EXACT
            matchIdx == 0 -> SCORE_TEXT_NAME_PREFIX
            isWordBoundary(displayName, matchIdx) -> SCORE_TEXT_WORD_PREFIX
            else -> SCORE_TEXT_NAME_SUBSTRING
        }
        return TextScore(score = score, ranges = range)
    }

    private fun isWordBoundary(text: String, index: Int): Boolean {
        if (index <= 0) return true
        val prev = text[index - 1]
        return !prev.isLetterOrDigit()
    }

    private fun stripDialFormatting(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                if (!ch.isWhitespace() && ch != '-' && ch != '(' && ch != ')' && ch != '.' && ch != '\u00A0') {
                    append(ch)
                }
            }
        }

    private data class TextScore(val score: Int, val ranges: List<IntRange>) {
        companion object {
            val NONE = TextScore(0, emptyList())
        }
    }

    private data class PhoneScore(val phone: String, val score: Int) {
        companion object {
            val NONE = PhoneScore("", 0)
        }
    }
}
