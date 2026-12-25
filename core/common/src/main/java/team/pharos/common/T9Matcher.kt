package team.pharos.common

data class T9Match(
    val matched: Boolean,
    val score: Int,
    val highlightRanges: List<IntRange>
)

object T9Matcher {
    val NO_MATCH = T9Match(matched = false, score = 0, highlightRanges = emptyList())

    private const val NO_DIGIT = '\u0000'

    private const val SCORE_NAME_PREFIX = 1000
    private const val SCORE_NAME_EXACT_BONUS = 200
    private const val SCORE_WORD_PREFIX = 800
    private const val SCORE_WORD_EXACT_BONUS = 50
    private const val SCORE_INITIALS_HEAD = 650
    private const val SCORE_INITIALS_TAIL = 580
    private const val SCORE_INITIALS_EXACT_BONUS = 80
    private const val SCORE_ORG_FULL_PREFIX = 520
    private const val SCORE_ORG_WORD_PREFIX = 500
    private const val SCORE_ORG_INITIALS = 420
    private const val SCORE_PHONE_EXACT = 900
    private const val SCORE_PHONE_PREFIX = 450
    private const val SCORE_PHONE_SUFFIX = 400
    private const val SCORE_PHONE_SUBSTRING = 300

    /**
     * Converts text into a T9 digit stream using the standard ITU E.161 Latin keypad
     * extended with Russian, Ukrainian, and Belarusian Cyrillic letters:
     * - 2: ABC АБВГ Ґ
     * - 3: DEF ДЕЁЖЗ Є
     * - 4: GHI ИЙКЛ ІЇ
     * - 5: JKL МНОП
     * - 6: MNO РСТУ Ў
     * - 7: PQRS ФХЦЧ
     * - 8: TUV ШЩЪЫ
     * - 9: WXYZ ЬЭЮЯ
     */
    fun toDigits(text: String): String {
        if (text.isEmpty()) return ""
        val sb = StringBuilder(text.length)
        for (i in 0 until text.length) {
            val digit = charToDigit(text[i])
            if (digit != NO_DIGIT) sb.append(digit)
        }
        return sb.toString()
    }

    fun match(
        digitQuery: String,
        displayName: String,
        phones: List<String> = emptyList(),
        organization: String = ""
    ): T9Match {
        val query = cleanDigitQuery(digitQuery)
        if (query.isEmpty()) return NO_MATCH

        var bestScore = 0
        var bestMatch = NO_MATCH

        if (displayName.isNotEmpty()) {
            val prefixMatch = matchNamePrefix(query, displayName)
            if (prefixMatch.matched && prefixMatch.score > bestScore) {
                bestScore = prefixMatch.score
                bestMatch = prefixMatch
            }

            if (bestScore < SCORE_WORD_PREFIX + SCORE_WORD_EXACT_BONUS + 40) {
                val wordMatch = matchNameWordPrefix(query, displayName)
                if (wordMatch.matched && wordMatch.score > bestScore) {
                    bestScore = wordMatch.score
                    bestMatch = wordMatch
                }
            }

            if (bestScore < SCORE_INITIALS_HEAD + SCORE_INITIALS_EXACT_BONUS + 30) {
                val initialsMatch = matchInitials(query, displayName)
                if (initialsMatch.matched && initialsMatch.score > bestScore) {
                    bestScore = initialsMatch.score
                    bestMatch = initialsMatch
                }
            }
        }

        if (organization.isNotEmpty() && bestScore < SCORE_ORG_FULL_PREFIX + 30) {
            val orgScore = matchOrganizationScore(query, organization)
            if (orgScore > bestScore) {
                bestScore = orgScore
                bestMatch = T9Match(matched = true, score = orgScore, highlightRanges = emptyList())
            }
        }

        if (phones.isNotEmpty() && bestScore < SCORE_PHONE_EXACT) {
            var bestPhoneScore = 0
            for (i in phones.indices) {
                val s = phoneMatchScore(phones[i], query)
                if (s > bestPhoneScore) bestPhoneScore = s
            }
            if (bestPhoneScore > bestScore) {
                bestScore = bestPhoneScore
                bestMatch = T9Match(matched = true, score = bestPhoneScore, highlightRanges = emptyList())
            }
        }

        return bestMatch
    }

    internal fun charToDigit(ch: Char): Char = when (ch) {
        in '0'..'9' -> ch
        'a', 'b', 'c', 'A', 'B', 'C',
        'а', 'б', 'в', 'г', 'А', 'Б', 'В', 'Г',
        'ґ', 'Ґ' -> '2'

        'd', 'e', 'f', 'D', 'E', 'F',
        'д', 'е', 'ё', 'ж', 'з', 'Д', 'Е', 'Ё', 'Ж', 'З',
        'є', 'Є' -> '3'

        'g', 'h', 'i', 'G', 'H', 'I',
        'и', 'й', 'к', 'л', 'И', 'Й', 'К', 'Л',
        'і', 'ї', 'І', 'Ї' -> '4'

        'j', 'k', 'l', 'J', 'K', 'L',
        'м', 'н', 'о', 'п', 'М', 'Н', 'О', 'П' -> '5'

        'm', 'n', 'o', 'M', 'N', 'O',
        'р', 'с', 'т', 'у', 'Р', 'С', 'Т', 'У',
        'ў', 'Ў' -> '6'

        'p', 'q', 'r', 's', 'P', 'Q', 'R', 'S',
        'ф', 'х', 'ц', 'ч', 'Ф', 'Х', 'Ц', 'Ч' -> '7'

        't', 'u', 'v', 'T', 'U', 'V',
        'ш', 'щ', 'ъ', 'ы', 'Ш', 'Щ', 'Ъ', 'Ы' -> '8'

        'w', 'x', 'y', 'z', 'W', 'X', 'Y', 'Z',
        'ь', 'э', 'ю', 'я', 'Ь', 'Э', 'Ю', 'Я' -> '9'

        else -> NO_DIGIT
    }

    private fun cleanDigitQuery(raw: String): String {
        val len = raw.length
        if (len == 0) return ""
        var allDigits = true
        for (i in 0 until len) {
            if (raw[i] !in '0'..'9') {
                allDigits = false
                break
            }
        }
        if (allDigits) return raw
        val sb = StringBuilder(len)
        for (i in 0 until len) {
            val ch = raw[i]
            if (ch in '0'..'9') sb.append(ch)
        }
        return sb.toString()
    }

    private fun matchNamePrefix(query: String, displayName: String): T9Match {
        val qLen = query.length
        val nLen = displayName.length
        var qi = 0
        var totalMapped = 0
        var endIdx = -1
        var endedOnWordBoundary = false

        for (i in 0 until nLen) {
            val d = charToDigit(displayName[i])
            if (d == NO_DIGIT) continue
            if (qi < qLen) {
                if (d != query[qi]) return NO_MATCH
                qi++
                if (qi == qLen) {
                    endIdx = i
                    endedOnWordBoundary = (i + 1 == nLen) || (charToDigit(displayName[i + 1]) == NO_DIGIT)
                }
            }
            totalMapped++
        }
        if (qi < qLen) return NO_MATCH

        var score = SCORE_NAME_PREFIX + ratioBonus(qLen, totalMapped, 50)
        if (qLen == totalMapped) {
            score += SCORE_NAME_EXACT_BONUS
        } else if (endedOnWordBoundary) {
            score += SCORE_WORD_EXACT_BONUS
        }

        val ranges = collectMatchedRanges(query, displayName, startIdx = 0, limit = endIdx + 1)
        return T9Match(matched = true, score = score, highlightRanges = ranges)
    }

    private fun matchNameWordPrefix(query: String, displayName: String): T9Match {
        val nLen = displayName.length
        val qLen = query.length
        var wordIndex = 0
        var inWord = false

        for (i in 0 until nLen) {
            val d = charToDigit(displayName[i])
            if (d == NO_DIGIT) {
                inWord = false
                continue
            }
            if (!inWord) {
                inWord = true
                if (wordIndex > 0) {
                    val matchEnd = findPrefixEnd(query, displayName, i)
                    if (matchEnd >= 0) {
                        val wordEnd = findWordEnd(displayName, i)
                        val wordDigits = countDigits(displayName, i, wordEnd)
                        val exactWord = (matchEnd == wordEnd - 1) && (qLen == wordDigits)
                        val positionPenalty = minOf(wordIndex * 10, 100)
                        var score = SCORE_WORD_PREFIX - positionPenalty + ratioBonus(qLen, nLen, 40)
                        if (exactWord) score += SCORE_WORD_EXACT_BONUS
                        val ranges = collectMatchedRanges(query, displayName, startIdx = i, limit = matchEnd + 1)
                        return T9Match(matched = true, score = score, highlightRanges = ranges)
                    }
                }
                wordIndex++
            }
        }
        return NO_MATCH
    }

    private fun matchInitials(query: String, displayName: String): T9Match {
        val qLen = query.length
        val nLen = displayName.length
        var wordCount = 0
        var inWord = false

        // Count words and track if query matches starting from any word start.
        var bestStartWordIdx = -1
        var bestWordStartCharIdx = -1

        for (i in 0 until nLen) {
            val d = charToDigit(displayName[i])
            if (d == NO_DIGIT) {
                inWord = false
                continue
            }
            if (!inWord) {
                inWord = true
                if (bestStartWordIdx == -1 && matchInitialsFrom(query, displayName, i)) {
                    bestStartWordIdx = wordCount
                    bestWordStartCharIdx = i
                }
                wordCount++
            }
        }

        if (bestStartWordIdx == -1 || wordCount < qLen) return NO_MATCH

        val exactAllInitials = (bestStartWordIdx == 0 && qLen == wordCount)
        val baseScore = if (bestStartWordIdx == 0) {
            SCORE_INITIALS_HEAD
        } else {
            SCORE_INITIALS_TAIL - minOf(bestStartWordIdx * 10, 80)
        }
        var score = baseScore + ratioBonus(qLen, wordCount, 30)
        if (exactAllInitials) score += SCORE_INITIALS_EXACT_BONUS

        val ranges = ArrayList<IntRange>(qLen)
        var qi = 0
        var scanningWord = false
        for (i in bestWordStartCharIdx until nLen) {
            val d = charToDigit(displayName[i])
            if (d == NO_DIGIT) {
                scanningWord = false
                continue
            }
            if (!scanningWord) {
                scanningWord = true
                if (qi < qLen) {
                    ranges.add(i..i)
                    qi++
                    if (qi == qLen) break
                }
            }
        }
        return T9Match(matched = true, score = score, highlightRanges = ranges)
    }

    private fun matchInitialsFrom(query: String, text: String, startCharIdx: Int): Boolean {
        val qLen = query.length
        val tLen = text.length
        var qi = 0
        var inWord = false
        for (i in startCharIdx until tLen) {
            val d = charToDigit(text[i])
            if (d == NO_DIGIT) {
                inWord = false
                continue
            }
            if (!inWord) {
                inWord = true
                if (d != query[qi]) return false
                qi++
                if (qi == qLen) return true
            }
        }
        return false
    }

    private fun matchOrganizationScore(query: String, org: String): Int {
        val oLen = org.length
        val qLen = query.length
        var wordIndex = 0
        var inWord = false
        var bestScore = 0

        for (i in 0 until oLen) {
            val d = charToDigit(org[i])
            if (d == NO_DIGIT) {
                inWord = false
                continue
            }
            if (!inWord) {
                inWord = true
                if (findPrefixEnd(query, org, i) >= 0) {
                    val base = if (wordIndex == 0) SCORE_ORG_FULL_PREFIX else SCORE_ORG_WORD_PREFIX
                    val candidate = base - minOf(wordIndex * 10, 60) + ratioBonus(qLen, oLen, 25)
                    if (candidate > bestScore) bestScore = candidate
                }
                if (bestScore < SCORE_ORG_INITIALS && matchInitialsFrom(query, org, i)) {
                    val candidate = SCORE_ORG_INITIALS - minOf(wordIndex * 10, 50)
                    if (candidate > bestScore) bestScore = candidate
                }
                wordIndex++
            }
        }
        return bestScore
    }

    private fun findPrefixEnd(query: String, text: String, startIdx: Int): Int {
        val qLen = query.length
        val tLen = text.length
        var qi = 0
        for (i in startIdx until tLen) {
            val d = charToDigit(text[i])
            if (d == NO_DIGIT) continue
            if (d != query[qi]) return -1
            qi++
            if (qi == qLen) return i
        }
        return -1
    }

    private fun findWordEnd(text: String, startIdx: Int): Int {
        val tLen = text.length
        var i = startIdx
        while (i < tLen && charToDigit(text[i]) != NO_DIGIT) {
            i++
        }
        return i
    }

    private fun countDigits(text: String, startIdx: Int, endExclusive: Int): Int {
        var count = 0
        for (i in startIdx until endExclusive) {
            if (charToDigit(text[i]) != NO_DIGIT) count++
        }
        return count
    }

    private fun collectMatchedRanges(
        query: String,
        text: String,
        startIdx: Int,
        limit: Int
    ): List<IntRange> {
        val qLen = query.length
        val ranges = ArrayList<IntRange>(4)
        var qi = 0
        var runStart = -1
        var runEnd = -1

        for (i in startIdx until limit) {
            val d = charToDigit(text[i])
            if (d == NO_DIGIT) continue
            if (qi >= qLen) break
            if (runStart == -1) {
                runStart = i
                runEnd = i
            } else if (i == runEnd + 1) {
                runEnd = i
            } else {
                ranges.add(runStart..runEnd)
                runStart = i
                runEnd = i
            }
            qi++
        }
        if (runStart != -1) {
            ranges.add(runStart..runEnd)
        }
        return ranges
    }

    private fun phoneMatchScore(phone: String, query: String): Int {
        val qLen = query.length
        val pLen = phone.length
        if (qLen == 0 || pLen == 0) return 0

        var firstMatchDigitIdx = -1
        var digitIdx = 0
        for (i in 0 until pLen) {
            val ch = phone[i]
            if (ch in '0'..'9') {
                if (firstMatchDigitIdx == -1 && matchesPhoneDigitsAt(phone, i, query)) {
                    firstMatchDigitIdx = digitIdx
                }
                digitIdx++
            }
        }
        if (firstMatchDigitIdx == -1) return 0

        return when {
            firstMatchDigitIdx == 0 && qLen == digitIdx -> SCORE_PHONE_EXACT
            firstMatchDigitIdx == 0 -> SCORE_PHONE_PREFIX + ratioBonus(qLen, digitIdx, 30)
            firstMatchDigitIdx + qLen == digitIdx -> SCORE_PHONE_SUFFIX + ratioBonus(qLen, digitIdx, 25)
            else -> SCORE_PHONE_SUBSTRING + ratioBonus(qLen, digitIdx, 20)
        }
    }

    private fun matchesPhoneDigitsAt(phone: String, startIdx: Int, query: String): Boolean {
        val qLen = query.length
        val pLen = phone.length
        var qi = 0
        for (i in startIdx until pLen) {
            val ch = phone[i]
            if (ch !in '0'..'9') continue
            if (ch != query[qi]) return false
            qi++
            if (qi == qLen) return true
        }
        return false
    }

    private fun ratioBonus(matchedLen: Int, totalLen: Int, maxBonus: Int): Int {
        if (totalLen <= 0) return 0
        return minOf(maxBonus, (matchedLen * maxBonus) / totalLen)
    }
}
