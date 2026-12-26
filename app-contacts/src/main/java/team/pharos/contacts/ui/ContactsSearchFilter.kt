package team.pharos.contacts.ui

import java.util.Locale
import team.pharos.common.ContactAccountInfo
import team.pharos.common.ContactRecord
import team.pharos.common.NameAndNoteNormalizer
import team.pharos.common.PhoneNormalizer

object ContactsSearchFilter {
    private const val CYRILLIC_ALPHABET = "АБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ"
    private const val LATIN_BASE_RANK = 100
    private const val OTHER_SECTION_RANK = 200
    private const val SECTION_OTHER = "#"
    private const val DEFAULT_UNNAMED_RU = "Без имени"
    private const val DEFAULT_UNNAMED_EN = "Unnamed"
    private val WHITESPACE_REGEX = Regex("\\s+")
    private const val MIN_PATRONYMIC_LENGTH = 5
    private val PATRONYMIC_SUFFIXES = listOf(
        "ович",
        "евич",
        "ьевич",
        "ич",
        "овна",
        "евна",
        "ьевна",
        "инична",
        "ична",
        "кызы",
        "оглы",
        "улы"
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

        val phones = collectPhones(contact)
        val emails = collectEmails(contact)
        if (phones.none(String::isNotBlank) && emails.none(String::isNotBlank)) {
            return true
        }

        val hasUnnormalizedPhone = phones.any { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return@any false
            val normalized = PhoneNormalizer.normalize(trimmed)
            normalized != null && trimmed != normalized
        }
        if (hasUnnormalizedPhone) return true

        return NameAndNoteNormalizer.suggest(trimmedName).score > 0
    }

    fun sectionKey(displayName: String, sortByLastName: Boolean = false): String {
        val key = sortKey(displayName, sortByLastName)
        if (key.isEmpty()) return SECTION_OTHER
        val firstUpper = normalizeYo(key.first().uppercaseChar())
        return when {
            firstUpper in 'А'..'Я' -> firstUpper.toString()
            firstUpper in 'A'..'Z' -> firstUpper.toString()
            else -> SECTION_OTHER
        }
    }

    fun findMatchRanges(text: String, query: String): List<ContactsHighlightRange> {
        val qLower = query.trim().lowercase(Locale.ROOT)
        if (text.isEmpty() || qLower.isEmpty()) return emptyList()

        val textLower = text.lowercase(Locale.ROOT)
        val direct = findDirectRanges(textLower, qLower)
        if (direct.isNotEmpty()) {
            return clampRanges(direct, text.length)
        }

        if (qLower.any(Char::isLetter)) {
            val swapped = NameAndNoteNormalizer.swapKeyboardLayout(qLower).lowercase(Locale.ROOT)
            if (swapped != qLower) {
                val swappedDirect = findDirectRanges(textLower, swapped)
                if (swappedDirect.isNotEmpty()) {
                    return clampRanges(swappedDirect, text.length)
                }
            }

            val qLatToCyr = NameAndNoteNormalizer.transliterateLatToCyr(qLower)
            if (qLatToCyr != qLower) {
                val latToCyrRanges = findDirectRanges(textLower, qLatToCyr)
                if (latToCyrRanges.isNotEmpty()) {
                    return clampRanges(latToCyrRanges, text.length)
                }
            }

            val qTranslit = NameAndNoteNormalizer.transliterate(qLower)
            val translitRanges = findTranslitMatches(textLower, qTranslit)
            if (translitRanges.isNotEmpty()) {
                return clampRanges(translitRanges, text.length)
            }

            if (swapped != qLower) {
                val swappedTranslit = NameAndNoteNormalizer.transliterate(swapped)
                if (swappedTranslit != swapped) {
                    val swappedTranslitRanges = findTranslitMatches(textLower, swappedTranslit)
                    if (swappedTranslitRanges.isNotEmpty()) {
                        return clampRanges(swappedTranslitRanges, text.length)
                    }
                }
            }
            return emptyList()
        }

        val queryDigits = PhoneNormalizer.searchableDigits(qLower)
        return if (queryDigits.isNotEmpty()) {
            findDigitRanges(text, queryDigits)
        } else {
            emptyList()
        }
    }

    fun matchesQuery(contact: ContactRecord, query: String): Boolean {
        val qLower = query.trim().lowercase(Locale.ROOT)
        if (qLower.isEmpty()) return true

        val phones = collectPhones(contact)
        val emails = collectEmails(contact)
        val enriched = if (contact.phones.size == phones.size && contact.emails.size == emails.size) {
            contact
        } else {
            contact.copy(phones = phones, emails = emails)
        }
        if (NameAndNoteNormalizer.matches(qLower, enriched)) return true

        val variants = buildQueryVariants(qLower)
        if (contact.groups.any { textMatchesVariants(it, variants) }) return true
        if (phones.any { raw -> raw.lowercase(Locale.ROOT).contains(qLower) }) return true
        return false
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

        val trimmedQuery = query.trim()
        val hasQuery = trimmedQuery.isNotEmpty()
        val normalizedGroup = selectedGroupTitle?.trim()?.takeIf(String::isNotEmpty)
        val normalizedAccount = selectedAccountKey?.trim()?.takeIf(String::isNotEmpty)

        val grouped = LinkedHashMap<String, MutableList<FilteredContactItem>>()
        for (contact in contacts) {
            val isAttention = attentionIds?.contains(contact.id) ?: needsAttention(contact)
            if (!matchesFilter(contact, filter, isAttention, normalizedGroup, normalizedAccount)) {
                continue
            }
            if (hasQuery && !matchesQuery(contact, trimmedQuery)) {
                continue
            }

            val primaryPhone = resolvePrimaryPhone(contact)
            val key = sectionKey(contact.displayName, sortByLastName)
            val item = FilteredContactItem(
                contact = contact,
                primaryPhone = primaryPhone,
                sectionKey = key,
                nameMatches = if (hasQuery) findMatchRanges(contact.displayName, trimmedQuery) else emptyList(),
                phoneMatches = if (hasQuery && primaryPhone != null) {
                    findMatchRanges(primaryPhone, trimmedQuery)
                } else {
                    emptyList()
                },
                needsAttention = isAttention
            )
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }

        val itemComparator = compareBy<FilteredContactItem>(
            { comparableSortKey(it.contact.displayName, sortByLastName) },
            { it.contact.displayName.lowercase(Locale.ROOT) },
            { it.contact.id }
        )

        return grouped.entries
            .sortedWith(compareBy({ sectionRank(it.key) }, { it.key }))
            .map { (key, items) ->
                ContactSection(
                    key = key,
                    items = items.sortedWith(itemComparator)
                )
            }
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

    private fun collectPhones(contact: ContactRecord): List<String> =
        if (contact.phoneEntries.isEmpty()) {
            contact.phones
        } else {
            val seen = contact.phoneEntries.mapTo(LinkedHashSet()) { it.number }
            contact.phones.forEach { seen.add(it) }
            seen.toList()
        }

    private fun collectEmails(contact: ContactRecord): List<String> =
        if (contact.emailEntries.isEmpty()) {
            contact.emails
        } else {
            val seen = contact.emailEntries.mapTo(LinkedHashSet()) { it.address }
            contact.emails.forEach { seen.add(it) }
            seen.toList()
        }

    private fun sortKey(displayName: String, sortByLastName: Boolean): String {
        val trimmed = displayName.trim()
        if (trimmed.isEmpty()) return ""
        if (!sortByLastName) return trimmed
        val parts = trimmed.split(WHITESPACE_REGEX).filter(String::isNotEmpty)
        if (parts.size <= 1) return trimmed
        if (parts.size == 3 && !isRussianPatronymic(parts[1]) && isRussianPatronymic(parts[2])) {
            return trimmed
        }
        return "${parts.last()} ${parts.dropLast(1).joinToString(" ")}"
    }

    private fun isRussianPatronymic(token: String): Boolean {
        val cleaned = token.trimEnd(',', '.', ';', ':').lowercase(Locale.ROOT).replace('ё', 'е')
        if (cleaned.length < MIN_PATRONYMIC_LENGTH) return false
        return PATRONYMIC_SUFFIXES.any { cleaned.endsWith(it) }
    }

    private fun comparableSortKey(displayName: String, sortByLastName: Boolean): String {
        val key = sortKey(displayName, sortByLastName).lowercase(Locale.ROOT)
        if (key.isEmpty()) return ""
        return key.replace('ё', 'е')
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

    private fun buildQueryVariants(qLower: String): List<String> = buildList {
        add(qLower)
        val qTranslit = NameAndNoteNormalizer.transliterate(qLower)
        if (qTranslit != qLower) add(qTranslit)
        val qLatToCyr = NameAndNoteNormalizer.transliterateLatToCyr(qLower)
        if (qLatToCyr != qLower) add(qLatToCyr)
        if (qLower.any(Char::isLetter)) {
            val swapped = NameAndNoteNormalizer.swapKeyboardLayout(qLower).lowercase(Locale.ROOT)
            if (swapped != qLower) {
                add(swapped)
                val swappedTranslit = NameAndNoteNormalizer.transliterate(swapped)
                if (swappedTranslit != swapped) add(swappedTranslit)
            }
        }
    }

    private fun textMatchesVariants(value: String, variants: List<String>): Boolean {
        if (value.isBlank()) return false
        val lower = value.lowercase(Locale.ROOT)
        val translit = NameAndNoteNormalizer.transliterate(lower)
        return variants.any { variant ->
            lower.contains(variant) || (translit != lower && translit.contains(variant))
        }
    }

    private fun findDirectRanges(
        haystackLower: String,
        needleLower: String
    ): List<ContactsHighlightRange> {
        if (needleLower.isEmpty() || haystackLower.length < needleLower.length) return emptyList()
        val ranges = ArrayList<ContactsHighlightRange>()
        var searchFrom = 0
        while (searchFrom <= haystackLower.length - needleLower.length) {
            val index = haystackLower.indexOf(needleLower, searchFrom)
            if (index < 0) break
            ranges.add(ContactsHighlightRange(index, index + needleLower.length))
            searchFrom = index + needleLower.length
        }
        return ranges
    }

    private fun findTranslitMatches(
        textLower: String,
        needleTranslit: String
    ): List<ContactsHighlightRange> {
        if (needleTranslit.isEmpty()) return emptyList()
        val sb = StringBuilder(textLower.length * 2)
        val startMap = ArrayList<Int>(textLower.length * 2)
        val endMap = ArrayList<Int>(textLower.length * 2)
        for (i in textLower.indices) {
            val mapped = NameAndNoteNormalizer.transliterate(textLower[i].toString())
            for (ch in mapped) {
                sb.append(ch)
                startMap.add(i)
                endMap.add(i + 1)
            }
        }
        val rawRanges = findDirectRanges(sb.toString(), needleTranslit)
        if (rawRanges.isEmpty()) return emptyList()
        val result = ArrayList<ContactsHighlightRange>(rawRanges.size)
        for (range in rawRanges) {
            if (range.start >= startMap.size || range.endExclusive <= 0) continue
            val srcStart = startMap[range.start]
            val srcEnd = endMap[(range.endExclusive - 1).coerceAtMost(endMap.lastIndex)]
            if (srcStart >= srcEnd) continue
            val prev = result.lastOrNull()
            if (prev != null && srcStart < prev.endExclusive) {
                result[result.lastIndex] = ContactsHighlightRange(
                    prev.start,
                    maxOf(prev.endExclusive, srcEnd)
                )
            } else {
                result.add(ContactsHighlightRange(srcStart, srcEnd))
            }
        }
        return result
    }

    private fun findDigitRanges(text: String, queryDigits: String): List<ContactsHighlightRange> {
        if (queryDigits.isEmpty()) return emptyList()
        val sb = StringBuilder(text.length)
        val indexMap = ArrayList<Int>(text.length)
        for (i in text.indices) {
            val ch = text[i]
            if (ch.isDigit()) {
                sb.append(ch)
                indexMap.add(i)
            }
        }
        val rawRanges = findDirectRanges(sb.toString(), queryDigits)
        if (rawRanges.isEmpty()) return emptyList()
        return rawRanges.mapNotNull { range ->
            if (range.start >= indexMap.size || range.endExclusive <= 0) return@mapNotNull null
            val srcStart = indexMap[range.start]
            val srcEnd = indexMap[(range.endExclusive - 1).coerceAtMost(indexMap.lastIndex)] + 1
            if (srcStart < srcEnd) ContactsHighlightRange(srcStart, srcEnd) else null
        }
    }

    private fun clampRanges(
        ranges: List<ContactsHighlightRange>,
        maxLength: Int
    ): List<ContactsHighlightRange> = ranges.mapNotNull { range ->
        val start = range.start.coerceIn(0, maxLength)
        val end = range.endExclusive.coerceIn(0, maxLength)
        if (start < end) ContactsHighlightRange(start, end) else null
    }
}
