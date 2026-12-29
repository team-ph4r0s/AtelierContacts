package team.pharos.contacts.ui

import java.util.Locale
import team.pharos.common.ContactAccountInfo
import team.pharos.common.ContactRecord
import team.pharos.common.NameAndNoteNormalizer
import team.pharos.common.PhoneNormalizer
import team.pharos.common.T9Matcher

object ContactsSearchFilter {
    private const val CYRILLIC_ALPHABET = "АБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ"
    private const val LATIN_BASE_RANK = 100
    private const val OTHER_SECTION_RANK = 200
    private const val SECTION_OTHER = "#"
    private const val DEFAULT_UNNAMED_RU = "Без имени"
    private const val DEFAULT_UNNAMED_EN = "Unnamed"
    private const val MIN_PATRONYMIC_LENGTH = 5
    private const val RU_LOCAL_PHONE_LENGTH = 10
    private const val RU_INTL_PREFIX = "810"
    private const val MIN_RU_INTL_DIGITS = 12
    private const val MIN_E164_QUERY_DIGITS = 7
    private val PATRONYMIC_SUFFIXES = listOf(
        "ович", "евич", "ьевич", "ич", "овна", "евна",
        "ьевна", "инична", "ична", "кызы", "оглы", "улы"
    )

    private class PreparedQuery(
        val trimmed: String,
        val lower: String,
        val hasLetter: Boolean,
        val isAllAsciiDigits: Boolean,
        val hasLeadingPlus: Boolean,
        val rawDigits: String = "",
        val normalizedPhoneDigits: String = "",
        val swappedLower: String? = null,
        val latToCyr: String? = null,
        val translit: String? = null,
        val swappedTranslit: String? = null,
        val textVariants: List<String> = listOf(lower),
        val normalizedFullPhoneDigits: String? = null
    )

    private class SortableContactItem(
        val item: FilteredContactItem,
        val sortKey: String,
        val lowerName: String
    )

    fun accountKey(account: ContactAccountInfo): String = "${account.type}::${account.name}"

    fun contactAccountKey(contact: ContactRecord): String? {
        val type = contact.accountType?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val name = contact.accountName?.trim()?.takeIf(String::isNotEmpty) ?: return null
        return "$type::$name"
    }

    fun needsAttention(contact: ContactRecord): Boolean {
        val trimmedName = contact.displayName.trim()
        if (trimmedName.isEmpty() ||
            trimmedName.equals(DEFAULT_UNNAMED_RU, ignoreCase = true) ||
            trimmedName.equals(DEFAULT_UNNAMED_EN, ignoreCase = true)
        ) {
            return true
        }

        val hasPhone = anyPhoneMatches(contact, String::isNotBlank)
        val hasEmail = anyEmailMatches(contact, String::isNotBlank)
        if (!hasPhone && !hasEmail) {
            return true
        }

        val hasUnnormalizedPhone = anyPhoneMatches(contact) { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return@anyPhoneMatches false
            val normalized = PhoneNormalizer.normalize(trimmed)
            normalized != null && trimmed != normalized
        }
        if (hasUnnormalizedPhone) return true

        return NameAndNoteNormalizer.suggest(trimmedName).score > 0
    }

    fun sectionKey(displayName: String, sortByLastName: Boolean = false): String =
        sectionKeyFromSortKey(sortKey(displayName, sortByLastName))

    internal fun normalizePhoneSearchDigits(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val firstNonWs = findFirstNonWhitespaceIndex(raw)
        if (firstNonWs < 0) return ""
        val hasLeadingPlus = raw[firstNonWs] == '+'
        val digits = extractDigits(raw)
        if (digits.isEmpty()) return ""
        return canonicalizeRuDigits(digits, hasLeadingPlus)
    }

    internal fun findDigitMatchRanges(phone: String?, query: String?): List<IntRange> {
        if (phone.isNullOrEmpty() || query.isNullOrBlank()) return emptyList()
        val prepared = prepareQuery(query) ?: return emptyList()
        return findDigitMatchRangesInternal(phone, prepared)
    }

    internal fun findTextMatchRanges(text: String?, query: String?): List<IntRange> {
        if (text.isNullOrEmpty() || query.isNullOrBlank()) return emptyList()
        val prepared = prepareQuery(query) ?: return emptyList()
        return findTextMatchRangesInternal(text, prepared)
    }

    fun findMatchRanges(text: String, query: String): List<ContactsHighlightRange> {
        if (text.isEmpty()) return emptyList()
        val prepared = prepareQuery(query) ?: return emptyList()
        val ranges = if (prepared.hasLetter) {
            findTextMatchRangesInternal(text, prepared)
        } else if (containsLetter(text)) {
            val textMatches = findTextMatchRangesInternal(text, prepared)
            if (textMatches.isNotEmpty()) {
                textMatches
            } else if (prepared.rawDigits.isNotEmpty()) {
                findDigitMatchRangesInternal(text, prepared)
            } else {
                emptyList()
            }
        } else {
            findPhoneHighlightIntRanges(text, prepared)
        }
        return toHighlightRanges(ranges)
    }

    fun matchesQuery(contact: ContactRecord, query: String): Boolean {
        val prepared = prepareQuery(query) ?: return true
        return matchesPreparedQuery(contact, prepared)
    }

    fun buildSections(
        contacts: List<ContactRecord>,
        query: String,
        filter: ContactFilter,
        selectedGroupTitle: String? = null,
        selectedAccountKey: String? = null,
        sortByLastName: Boolean = false,
        attentionIds: Set<Long>? = null
    ): List<ContactSection> {
        if (contacts.isEmpty()) return emptyList()

        val preparedQuery = prepareQuery(query)
        val normalizedGroup = selectedGroupTitle?.trim()?.takeIf(String::isNotEmpty)
        val normalizedAccount = selectedAccountKey?.trim()?.takeIf(String::isNotEmpty)

        val grouped = LinkedHashMap<String, MutableList<SortableContactItem>>()
        for (i in contacts.indices) {
            val contact = contacts[i]
            val isAttention = attentionIds?.contains(contact.id) ?: needsAttention(contact)
            if (!matchesFilter(contact, filter, isAttention, normalizedGroup, normalizedAccount)) {
                continue
            }
            if (preparedQuery != null && !matchesPreparedQuery(contact, preparedQuery)) {
                continue
            }

            val primaryPhone = resolvePrimaryPhone(contact)
            val rawSortKey = sortKey(contact.displayName, sortByLastName)
            val key = sectionKeyFromSortKey(rawSortKey)
            val nameMatches = if (preparedQuery != null) {
                toHighlightRanges(findNameHighlightIntRanges(contact.displayName, preparedQuery))
            } else {
                emptyList()
            }
            val phoneMatches = if (preparedQuery != null && primaryPhone != null) {
                toHighlightRanges(findPhoneHighlightIntRanges(primaryPhone, preparedQuery))
            } else {
                emptyList()
            }
            val item = FilteredContactItem(
                contact = contact,
                primaryPhone = primaryPhone,
                sectionKey = key,
                nameMatches = nameMatches,
                phoneMatches = phoneMatches,
                needsAttention = isAttention
            )
            grouped.getOrPut(key) { ArrayList() }.add(
                SortableContactItem(
                    item = item,
                    sortKey = normalizeComparableSortKey(rawSortKey),
                    lowerName = contact.displayName.lowercase(Locale.ROOT)
                )
            )
        }

        if (grouped.isEmpty()) return emptyList()

        val itemComparator = compareBy<SortableContactItem>(
            { it.sortKey },
            { it.lowerName },
            { it.item.contact.id }
        )

        return grouped.entries
            .sortedWith(compareBy({ sectionRank(it.key) }, { it.key }))
            .map { (key, entries) ->
                entries.sortWith(itemComparator)
                ContactSection(
                    key = key,
                    items = entries.map(SortableContactItem::item)
                )
            }
    }

    private fun prepareQuery(query: String): PreparedQuery? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null

        val lower = trimmed.lowercase(Locale.ROOT)
        var hasLetter = false
        var allAsciiDigits = true
        for (i in trimmed.indices) {
            val ch = trimmed[i]
            if (ch.isLetter()) hasLetter = true
            if (ch !in '0'..'9') allAsciiDigits = false
        }

        val hasLeadingPlus = trimmed[0] == '+'
        if (!hasLetter) {
            val rawDigits = extractDigits(trimmed)
            val normalizedFull = if (rawDigits.length >= MIN_E164_QUERY_DIGITS) {
                PhoneNormalizer.normalize(trimmed)?.let(::extractDigits)
            } else {
                null
            }
            return PreparedQuery(
                trimmed = trimmed,
                lower = lower,
                hasLetter = false,
                isAllAsciiDigits = allAsciiDigits,
                hasLeadingPlus = hasLeadingPlus,
                rawDigits = rawDigits,
                normalizedPhoneDigits = canonicalizeRuDigits(rawDigits, hasLeadingPlus),
                normalizedFullPhoneDigits = normalizedFull
            )
        }

        val swapped = NameAndNoteNormalizer.swapKeyboardLayout(lower)
            .lowercase(Locale.ROOT)
            .takeIf { it != lower }
        val latToCyr = NameAndNoteNormalizer.transliterateLatToCyr(lower).takeIf { it != lower }
        val translit = NameAndNoteNormalizer.transliterate(lower).takeIf { it != lower }
        val swappedTranslit = swapped?.let { s ->
            NameAndNoteNormalizer.transliterate(s).takeIf { it != s }
        }

        return PreparedQuery(
            trimmed = trimmed,
            lower = lower,
            hasLetter = true,
            isAllAsciiDigits = false,
            hasLeadingPlus = hasLeadingPlus,
            swappedLower = swapped,
            latToCyr = latToCyr,
            translit = translit,
            swappedTranslit = swappedTranslit,
            textVariants = buildDistinctVariants(lower, translit, latToCyr, swapped, swappedTranslit)
        )
    }

    private fun buildDistinctVariants(
        lower: String,
        translit: String?,
        latToCyr: String?,
        swapped: String?,
        swappedTranslit: String?
    ): List<String> {
        val list = ArrayList<String>(5)
        list.add(lower)
        if (translit != null && translit !in list) list.add(translit)
        if (latToCyr != null && latToCyr !in list) list.add(latToCyr)
        if (swapped != null && swapped !in list) list.add(swapped)
        if (swappedTranslit != null && swappedTranslit !in list) list.add(swappedTranslit)
        return list
    }

    private fun matchesPreparedQuery(contact: ContactRecord, query: PreparedQuery): Boolean {
        if (textMatchesPrepared(contact.displayName, query)) return true

        if (!query.hasLetter) {
            if (query.rawDigits.isNotEmpty() && anyPhoneMatches(contact) { matchesPhoneDigits(it, query) }) {
                return true
            }
            if (query.isAllAsciiDigits && matchesT9(contact, query.trimmed)) {
                return true
            }
            if (query.rawDigits.isNotEmpty() &&
                !containsLetter(contact.displayName) &&
                matchesPhoneDigits(contact.displayName, query)
            ) {
                return true
            }
            if (anyPhoneMatches(contact) { it.lowercase(Locale.ROOT).contains(query.lower) }) {
                return true
            }
        }

        if (textMatchesPrepared(contact.organization, query)) return true
        if (textMatchesPrepared(contact.title, query)) return true
        if (textMatchesPrepared(contact.note, query)) return true
        if (anyEmailMatches(contact) { textMatchesPrepared(it, query) }) return true
        if (contact.tags.any { textMatchesPrepared(it, query) }) return true
        if (contact.groups.any { textMatchesPrepared(it, query) }) return true

        if (query.hasLetter) {
            if (anyPhoneMatches(contact) { it.lowercase(Locale.ROOT).contains(query.lower) }) {
                return true
            }
        } else if (query.normalizedFullPhoneDigits != null) {
            val expected = query.normalizedFullPhoneDigits
            if (anyPhoneMatches(contact) { phone ->
                    val normalized = PhoneNormalizer.normalize(phone)
                    normalized != null && extractDigits(normalized) == expected
                }
            ) {
                return true
            }
        }

        return false
    }

    private fun matchesT9(contact: ContactRecord, digitQuery: String): Boolean {
        val t9Name = if (containsLetter(contact.displayName)) contact.displayName else ""
        val t9Org = if (containsLetter(contact.organization)) contact.organization else ""
        if (t9Name.isEmpty() && t9Org.isEmpty()) return false
        return T9Matcher.match(
            digitQuery = digitQuery,
            displayName = t9Name,
            phones = emptyList(),
            organization = t9Org
        ).matched
    }

    private fun matchesFilter(
        contact: ContactRecord,
        filter: ContactFilter,
        isAttention: Boolean,
        normalizedGroup: String?,
        normalizedAccount: String?
    ): Boolean = when (filter) {
        ContactFilter.ALL -> true
        ContactFilter.FAVORITES -> contact.favorite
        ContactFilter.NEEDS_ATTENTION -> isAttention
        ContactFilter.GROUP -> normalizedGroup == null ||
            contact.groups.any { it.trim().equals(normalizedGroup, ignoreCase = true) }
        ContactFilter.ACCOUNT -> normalizedAccount == null ||
            contactAccountKey(contact) == normalizedAccount
    }

    private fun resolvePrimaryPhone(contact: ContactRecord): String? {
        val entries = contact.effectivePhones()
        val preferred = entries.firstOrNull { it.isPrimary && it.number.isNotBlank() }
            ?: entries.firstOrNull { it.number.isNotBlank() }
        return preferred?.number?.trim()?.takeIf(String::isNotEmpty)
    }

    private inline fun anyPhoneMatches(
        contact: ContactRecord,
        predicate: (String) -> Boolean
    ): Boolean {
        val entries = contact.phoneEntries
        for (i in entries.indices) {
            if (predicate(entries[i].number)) return true
        }
        val rawPhones = contact.phones
        for (i in rawPhones.indices) {
            if (predicate(rawPhones[i])) return true
        }
        return false
    }

    private inline fun anyEmailMatches(
        contact: ContactRecord,
        predicate: (String) -> Boolean
    ): Boolean {
        val entries = contact.emailEntries
        for (i in entries.indices) {
            if (predicate(entries[i].address)) return true
        }
        val rawEmails = contact.emails
        for (i in rawEmails.indices) {
            if (predicate(rawEmails[i])) return true
        }
        return false
    }

    private fun sortKey(displayName: String, sortByLastName: Boolean): String {
        val trimmed = displayName.trim()
        if (trimmed.isEmpty()) return ""
        if (!sortByLastName) return trimmed
        val parts = splitWhitespace(trimmed)
        if (parts.size <= 1) return trimmed
        if (parts.size == 3 && !isRussianPatronymic(parts[1]) && isRussianPatronymic(parts[2])) {
            return trimmed
        }
        return buildString(trimmed.length) {
            append(parts.last())
            for (i in 0 until parts.lastIndex) {
                append(' ')
                append(parts[i])
            }
        }
    }

    private fun splitWhitespace(text: String): List<String> {
        val len = text.length
        if (len == 0) return emptyList()
        val parts = ArrayList<String>(4)
        var start = -1
        for (i in 0 until len) {
            if (text[i].isWhitespace()) {
                if (start != -1) {
                    parts.add(text.substring(start, i))
                    start = -1
                }
            } else if (start == -1) {
                start = i
            }
        }
        if (start != -1) {
            parts.add(text.substring(start, len))
        }
        return parts
    }

    private fun isRussianPatronymic(token: String): Boolean {
        val cleaned = token.trimEnd(',', '.', ';', ':').lowercase(Locale.ROOT).replace('ё', 'е')
        if (cleaned.length < MIN_PATRONYMIC_LENGTH) return false
        return PATRONYMIC_SUFFIXES.any { cleaned.endsWith(it) }
    }

    private fun normalizeComparableSortKey(rawSortKey: String): String {
        if (rawSortKey.isEmpty()) return ""
        return rawSortKey.lowercase(Locale.ROOT).replace('ё', 'е')
    }

    private fun sectionKeyFromSortKey(key: String): String {
        if (key.isEmpty()) return SECTION_OTHER
        val firstUpper = normalizeYo(key[0].uppercaseChar())
        return when {
            firstUpper in 'А'..'Я' -> firstUpper.toString()
            firstUpper in 'A'..'Z' -> firstUpper.toString()
            else -> SECTION_OTHER
        }
    }

    private fun normalizeYo(ch: Char): Char = when (ch) {
        'Ё' -> 'Е'
        'ё' -> 'е'
        else -> ch
    }

    private fun sectionRank(key: String): Int {
        if (key.length != 1) return OTHER_SECTION_RANK
        val ch = normalizeYo(key[0].uppercaseChar())
        val cyrIndex = CYRILLIC_ALPHABET.indexOf(ch)
        if (cyrIndex >= 0) return cyrIndex
        if (ch in 'A'..'Z') return LATIN_BASE_RANK + (ch - 'A')
        return OTHER_SECTION_RANK
    }

    private fun textMatchesPrepared(value: String, query: PreparedQuery): Boolean {
        if (value.isBlank()) return false
        val lower = value.lowercase(Locale.ROOT)
        val variants = query.textVariants
        for (i in variants.indices) {
            if (lower.contains(variants[i])) return true
        }
        if (!query.hasLetter) return false
        val translit = NameAndNoteNormalizer.transliterate(lower)
        if (translit != lower) {
            for (i in variants.indices) {
                if (translit.contains(variants[i])) return true
            }
        }
        return false
    }

    private fun findNameHighlightIntRanges(displayName: String, query: PreparedQuery): List<IntRange> {
        val textRanges = findTextMatchRangesInternal(displayName, query)
        if (textRanges.isNotEmpty()) return textRanges
        if (!query.hasLetter && query.rawDigits.isNotEmpty() && !containsLetter(displayName)) {
            return findDigitMatchRangesInternal(displayName, query)
        }
        return emptyList()
    }

    private fun findPhoneHighlightIntRanges(phone: String, query: PreparedQuery): List<IntRange> {
        if (query.rawDigits.isNotEmpty()) return findDigitMatchRangesInternal(phone, query)
        if (phone.isEmpty()) return emptyList()
        return clampIntRanges(findDirectIntRanges(phone.lowercase(Locale.ROOT), query.lower), phone.length)
    }

    private fun findTextMatchRangesInternal(text: String, query: PreparedQuery): List<IntRange> {
        if (text.isEmpty()) return emptyList()
        val textLower = text.lowercase(Locale.ROOT)
        val direct = findDirectIntRanges(textLower, query.lower)
        if (direct.isNotEmpty()) return clampIntRanges(direct, text.length)

        if (query.hasLetter) {
            query.swappedLower?.let { swapped ->
                val ranges = findDirectIntRanges(textLower, swapped)
                if (ranges.isNotEmpty()) return clampIntRanges(ranges, text.length)
            }
            query.latToCyr?.let { latToCyr ->
                val ranges = findDirectIntRanges(textLower, latToCyr)
                if (ranges.isNotEmpty()) return clampIntRanges(ranges, text.length)
            }
            val translitNeedle = query.translit ?: query.lower
            if (translitNeedle != query.lower) {
                val directTranslit = findDirectIntRanges(textLower, translitNeedle)
                if (directTranslit.isNotEmpty()) return clampIntRanges(directTranslit, text.length)
            }
            val translitRanges = findTranslitIntRanges(textLower, translitNeedle)
            if (translitRanges.isNotEmpty()) return clampIntRanges(translitRanges, text.length)
            query.swappedTranslit?.let { swappedTranslit ->
                val ranges = findTranslitIntRanges(textLower, swappedTranslit)
                if (ranges.isNotEmpty()) return clampIntRanges(ranges, text.length)
            }
            return emptyList()
        }

        if (query.isAllAsciiDigits && containsLetter(text)) {
            val t9 = T9Matcher.match(digitQuery = query.trimmed, displayName = text)
            if (t9.matched && t9.highlightRanges.isNotEmpty()) {
                return clampIntRanges(t9.highlightRanges, text.length)
            }
        }
        return emptyList()
    }

    private fun matchesPhoneDigits(phone: String, query: PreparedQuery): Boolean {
        if (phone.isEmpty() || query.rawDigits.isEmpty()) return false
        val firstNonWs = findFirstNonWhitespaceIndex(phone)
        if (firstNonWs < 0) return false
        val phoneHasLeadingPlus = phone[firstNonWs] == '+'
        val rawPhoneDigits = extractDigits(phone)
        if (rawPhoneDigits.isEmpty()) return false

        if (!query.hasLeadingPlus && rawPhoneDigits.contains(query.rawDigits)) return true
        return resolveRuEquivalentPrefixLength(rawPhoneDigits, phoneHasLeadingPlus, query) > 0
    }

    private fun findDigitMatchRangesInternal(
        phone: String,
        query: PreparedQuery
    ): List<IntRange> {
        if (phone.isEmpty() || query.hasLetter || query.rawDigits.isEmpty()) return emptyList()
        val firstNonWs = findFirstNonWhitespaceIndex(phone)
        if (firstNonWs < 0) return emptyList()
        val phoneHasLeadingPlus = phone[firstNonWs] == '+'

        val digitIndexMap = IntArray(phone.length)
        val digitsBuilder = StringBuilder(phone.length)
        var digitCount = 0
        for (i in phone.indices) {
            val ch = phone[i]
            if (ch.isDigit()) {
                digitsBuilder.append(ch)
                digitIndexMap[digitCount] = i
                digitCount++
            }
        }
        if (digitCount == 0) return emptyList()

        val rawPhoneDigits = digitsBuilder.toString()
        if (!query.hasLeadingPlus) {
            val directDigitMatches = findDirectDigitRanges(rawPhoneDigits, query.rawDigits, digitIndexMap)
            if (directDigitMatches.isNotEmpty()) return directDigitMatches
        }

        val prefixLen = resolveRuEquivalentPrefixLength(rawPhoneDigits, phoneHasLeadingPlus, query)
        return if (prefixLen > 0) {
            listOf(digitIndexMap[0]..digitIndexMap[prefixLen - 1])
        } else {
            emptyList()
        }
    }

    private fun resolveRuEquivalentPrefixLength(
        rawPhoneDigits: String,
        phoneHasLeadingPlus: Boolean,
        query: PreparedQuery
    ): Int {
        val rawQuery = query.rawDigits
        val normQuery = query.normalizedPhoneDigits

        if (query.hasLeadingPlus) {
            val normPhone = canonicalizeRuDigits(rawPhoneDigits, phoneHasLeadingPlus)
            if (normPhone.startsWith(normQuery)) return normQuery.length
            if (matchesTenDigitRuLocalPrefix(rawPhoneDigits, phoneHasLeadingPlus, normQuery)) {
                return normQuery.length - 1
            }
            return 0
        }

        if (rawQuery[0] == '8') {
            if (rawPhoneDigits[0] == '7' && rawPhoneDigits.startsWith(normQuery)) return normQuery.length
            if (matchesTenDigitRuLocalPrefix(rawPhoneDigits, phoneHasLeadingPlus, normQuery)) {
                return normQuery.length - 1
            }
        } else if (rawQuery[0] == '7') {
            val normPhone = canonicalizeRuDigits(rawPhoneDigits, phoneHasLeadingPlus)
            if (normPhone != rawPhoneDigits && normPhone.startsWith(rawQuery)) return rawQuery.length
            if (matchesTenDigitRuLocalPrefix(rawPhoneDigits, phoneHasLeadingPlus, rawQuery)) {
                return rawQuery.length - 1
            }
        }

        return 0
    }

    private fun findDirectDigitRanges(
        haystackDigits: String,
        needleDigits: String,
        digitIndexMap: IntArray
    ): List<IntRange> {
        val needleLen = needleDigits.length
        val hayLen = haystackDigits.length
        if (needleLen == 0 || hayLen < needleLen) return emptyList()
        var searchFrom = 0
        var result: ArrayList<IntRange>? = null
        while (searchFrom <= hayLen - needleLen) {
            val index = haystackDigits.indexOf(needleDigits, searchFrom)
            if (index < 0) break
            val startChar = digitIndexMap[index]
            val endChar = digitIndexMap[index + needleLen - 1]
            if (startChar <= endChar) {
                if (result == null) result = ArrayList(2)
                result.add(startChar..endChar)
            }
            searchFrom = index + needleLen
        }
        return result ?: emptyList()
    }

    private fun canonicalizeRuDigits(digits: String, hasLeadingPlus: Boolean): String {
        if (hasLeadingPlus) return digits
        if (digits.isEmpty() || digits[0] != '8') return digits
        if (digits.length >= MIN_RU_INTL_DIGITS && digits.startsWith(RU_INTL_PREFIX)) return digits
        return buildString(digits.length) {
            append('7')
            append(digits, 1, digits.length)
        }
    }

    private fun matchesTenDigitRuLocalPrefix(
        rawPhoneDigits: String,
        phoneHasLeadingPlus: Boolean,
        ruSevenPrefixedQuery: String
    ): Boolean {
        if (phoneHasLeadingPlus || rawPhoneDigits.length != RU_LOCAL_PHONE_LENGTH) return false
        if (!isRuNsnPrefix(rawPhoneDigits[0])) return false
        if (ruSevenPrefixedQuery.length < 2 || ruSevenPrefixedQuery[0] != '7') return false
        return rawPhoneDigits.regionMatches(
            thisOffset = 0,
            other = ruSevenPrefixedQuery,
            otherOffset = 1,
            length = ruSevenPrefixedQuery.length - 1
        )
    }

    private fun isRuNsnPrefix(ch: Char): Boolean = when (ch) {
        '3', '4', '6', '7', '8', '9' -> true
        else -> false
    }

    private fun extractDigits(raw: String): String {
        val len = raw.length
        if (len == 0) return ""
        var allDigits = true
        for (i in 0 until len) {
            if (!raw[i].isDigit()) {
                allDigits = false
                break
            }
        }
        if (allDigits) return raw
        val sb = StringBuilder(len)
        for (i in 0 until len) {
            val ch = raw[i]
            if (ch.isDigit()) sb.append(ch)
        }
        return sb.toString()
    }

    private fun findFirstNonWhitespaceIndex(text: String): Int {
        for (i in text.indices) {
            if (!text[i].isWhitespace()) return i
        }
        return -1
    }

    private fun containsLetter(text: String): Boolean {
        for (i in text.indices) {
            if (text[i].isLetter()) return true
        }
        return false
    }

    private fun findDirectIntRanges(
        haystackLower: String,
        needleLower: String
    ): List<IntRange> {
        val needleLen = needleLower.length
        val hayLen = haystackLower.length
        if (needleLen == 0 || hayLen < needleLen) return emptyList()
        var searchFrom = 0
        var ranges: ArrayList<IntRange>? = null
        while (searchFrom <= hayLen - needleLen) {
            val index = haystackLower.indexOf(needleLower, searchFrom)
            if (index < 0) break
            if (ranges == null) ranges = ArrayList(2)
            ranges.add(index..(index + needleLen - 1))
            searchFrom = index + needleLen
        }
        return ranges ?: emptyList()
    }

    private fun findTranslitIntRanges(
        textLower: String,
        needleTranslit: String
    ): List<IntRange> {
        if (needleTranslit.isEmpty()) return emptyList()
        val sb = StringBuilder(textLower.length * 2)
        val charIndexMap = ArrayList<Int>(textLower.length * 2)
        for (i in textLower.indices) {
            val mapped = NameAndNoteNormalizer.transliterate(textLower[i].toString())
            for (j in mapped.indices) {
                sb.append(mapped[j])
                charIndexMap.add(i)
            }
        }
        val rawRanges = findDirectIntRanges(sb.toString(), needleTranslit)
        if (rawRanges.isEmpty()) return emptyList()
        val result = ArrayList<IntRange>(rawRanges.size)
        for (i in rawRanges.indices) {
            val range = rawRanges[i]
            if (range.first >= charIndexMap.size || range.last < 0) continue
            val srcStart = charIndexMap[range.first]
            val srcEnd = charIndexMap[range.last.coerceAtMost(charIndexMap.lastIndex)]
            if (srcStart > srcEnd) continue
            val prev = result.lastOrNull()
            if (prev != null && srcStart <= prev.last) {
                result[result.lastIndex] = prev.first..maxOf(prev.last, srcEnd)
            } else {
                result.add(srcStart..srcEnd)
            }
        }
        return result
    }

    private fun clampIntRanges(ranges: List<IntRange>, maxLength: Int): List<IntRange> {
        if (ranges.isEmpty() || maxLength <= 0) return emptyList()
        val lastValid = maxLength - 1
        val result = ArrayList<IntRange>(ranges.size)
        for (i in ranges.indices) {
            val range = ranges[i]
            if (range.isEmpty()) continue
            if (range.first >= maxLength || range.last < 0) continue
            val start = range.first.coerceIn(0, lastValid)
            val end = range.last.coerceIn(0, lastValid)
            if (start <= end) {
                result.add(start..end)
            }
        }
        return result
    }

    private fun toHighlightRanges(ranges: List<IntRange>): List<ContactsHighlightRange> {
        if (ranges.isEmpty()) return emptyList()
        val result = ArrayList<ContactsHighlightRange>(ranges.size)
        for (i in ranges.indices) {
            val range = ranges[i]
            if (!range.isEmpty()) {
                result.add(ContactsHighlightRange(range.first, range.last + 1))
            }
        }
        return result
    }
}
