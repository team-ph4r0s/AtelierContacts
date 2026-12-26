package team.pharos.common

import java.util.Locale

object NameAndNoteNormalizer {
    private val roleWords = setOf(
        // Russian role & context words
        "аварийка", "авто", "автомойка", "автосервис", "аптека", "аренда",
        "банк", "бухгалтер",
        "врач",
        "грузчик",
        "двери", "директор", "доставка",
        "евакуатор", "эвакуатор",
        "клиент", "клиника", "клининг", "кондиционер", "котел", "круглосуточно", "кузовной", "курьер", "кухня",
        "магазин", "маляр", "мастер", "мебель", "менеджер", "мойка", "мэи",
        "нотариус", "няня",
        "окна", "офис", "охрана",
        "парикмахер", "переезд", "плиточник", "поддержка",
        "работа", "ремонт", "репетитор", "риэлтор",
        "сантехник", "сервис", "склад", "стоматолог", "строитель",
        "такси", "тренер",
        "уборка", "универ",
        "шиномонтаж",
        "электрик", "электрика",
        "юрист",
        // English role & context words
        "auto", "bank", "cleaner", "client", "clinic", "courier",
        "delivery", "dentist", "doctor", "driver",
        "electrician",
        "lawyer",
        "manager", "mechanic", "moving",
        "office",
        "plumber",
        "realtor", "repair",
        "service", "support",
        "taxi",
        "work"
    )

    private val cyrToLat = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'ґ' to "g",
        'д' to "d", 'е' to "e", 'ё' to "e", 'є' to "ye", 'ж' to "zh",
        'з' to "z", 'и' to "i", 'і' to "i", 'ї' to "yi", 'й' to "j",
        'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o",
        'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ў' to "u", 'ф' to "f", 'х' to "h", 'ц' to "c", 'ч' to "ch",
        'ш' to "sh", 'щ' to "sch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya"
    )

    private val multiLatToCyr = listOf(
        "shch" to "щ",
        "sch" to "щ",
        "zh" to "ж",
        "kh" to "х",
        "ts" to "ц",
        "ch" to "ч",
        "sh" to "ш",
        "yu" to "ю",
        "ya" to "я",
        "ye" to "е",
        "yo" to "ё",
        "iu" to "ю",
        "ia" to "я"
    )

    private val singleLatToCyr = mapOf(
        'a' to "а", 'b' to "б", 'c' to "ц", 'd' to "д", 'e' to "е",
        'f' to "ф", 'g' to "г", 'h' to "х", 'i' to "и", 'j' to "й",
        'k' to "к", 'l' to "л", 'm' to "м", 'n' to "н", 'o' to "о",
        'p' to "п", 'q' to "к", 'r' to "р", 's' to "с", 't' to "т",
        'u' to "у", 'v' to "в", 'w' to "в", 'x' to "кс", 'y' to "ы",
        'z' to "з"
    )

    private const val EN_LAYOUT = "`qwertyuiop[]asdfghjkl;'zxcvbnm,.~QWERTYUIOP{}ASDFGHJKL:\"ZXCVBNM<>"
    private const val RU_LAYOUT = "ёйцукенгшщзхъфывапролджэячсмитьбюЁЙЦУКЕНГШЩЗХЪФЫВАПРОЛДЖЭЯЧСМИТЬБЮ"

    private val layoutSwapMap: Map<Char, Char> = buildMap(EN_LAYOUT.length * 2) {
        for (i in EN_LAYOUT.indices) {
            val en = EN_LAYOUT[i]
            val ru = RU_LAYOUT[i]
            put(en, ru)
            put(ru, en)
        }
    }

    private const val TOKEN_FUZZY_MATCH_THRESHOLD = 0.85
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun suggest(raw: String): ContactSuggestion {
        val tokens = raw.trim().split(WHITESPACE_REGEX).filter(String::isNotBlank)
        if (tokens.isEmpty()) return ContactSuggestion("Без имени", "", 0)
        val cleaned = tokens.map { it.trim { c -> !c.isLetterOrDigit() } }.filter(String::isNotBlank)
        if (cleaned.isEmpty()) return ContactSuggestion("Без имени", "", 0)
        val nameParts = cleaned.filter { it.lowercase(Locale.ROOT) !in roleWords && !it.any(Char::isDigit) }
        val context = cleaned.filter { it.lowercase(Locale.ROOT) in roleWords || it.any(Char::isDigit) }
        val name = nameParts.ifEmpty { listOf(cleaned.first()) }.joinToString(" ") { titleCase(it) }
        return ContactSuggestion(name, context.map(::titleCase).distinct().joinToString(", "), score = context.size)
    }

    fun transliterate(value: String): String {
        val lower = value.lowercase(Locale.ROOT)
        val sb = StringBuilder(lower.length)
        for (i in 0 until lower.length) {
            val ch = lower[i]
            val mapped = cyrToLat[ch]
            if (mapped != null) sb.append(mapped) else sb.append(ch)
        }
        return sb.toString()
    }

    fun transliterateLatToCyr(value: String): String {
        val lower = value.lowercase(Locale.ROOT)
        val len = lower.length
        val sb = StringBuilder(len)
        var i = 0
        while (i < len) {
            val multi = matchMultiLatToCyr(lower, i)
            if (multi != null) {
                sb.append(multi.second)
                i += multi.first.length
                continue
            }
            if (i + 1 < len && lower[i + 1] == 'y' && lower[i] in "aeou") {
                val next2 = if (i + 2 < len) lower[i + 2] else null
                if (next2 == null || next2 !in "aeiouy") {
                    val vowel = singleLatToCyr[lower[i]]
                    if (vowel != null) {
                        sb.append(vowel).append('й')
                        i += 2
                        continue
                    }
                }
            }
            val ch = lower[i]
            val single = singleLatToCyr[ch]
            if (single != null) sb.append(single) else sb.append(ch)
            i++
        }
        return sb.toString()
    }

    fun swapKeyboardLayout(value: String): String {
        if (value.isEmpty()) return ""
        val sb = StringBuilder(value.length)
        for (i in 0 until value.length) {
            val ch = value[i]
            sb.append(layoutSwapMap[ch] ?: ch)
        }
        return sb.toString()
    }

    fun jaroWinklerSimilarity(a: String, b: String): Double {
        val s1 = a.trim().lowercase(Locale.ROOT)
        val s2 = b.trim().lowercase(Locale.ROOT)
        if (s1 == s2) return 1.0
        val len1 = s1.length
        val len2 = s2.length
        if (len1 == 0 || len2 == 0) return 0.0

        val matchWindow = maxOf(0, maxOf(len1, len2) / 2 - 1)
        val s1Matches = BooleanArray(len1)
        val s2Matches = BooleanArray(len2)

        var matches = 0
        for (i in 0 until len1) {
            val start = maxOf(0, i - matchWindow)
            val end = minOf(i + matchWindow + 1, len2)
            for (j in start until end) {
                if (s2Matches[j] || s1[i] != s2[j]) continue
                s1Matches[i] = true
                s2Matches[j] = true
                matches++
                break
            }
        }
        if (matches == 0) return 0.0

        var transpositions = 0
        var k = 0
        for (i in 0 until len1) {
            if (!s1Matches[i]) continue
            while (!s2Matches[k]) k++
            if (s1[i] != s2[k]) transpositions++
            k++
        }

        val m = matches.toDouble()
        val jaro = (m / len1 + m / len2 + (m - transpositions / 2.0) / m) / 3.0

        val maxPrefix = minOf(4, minOf(len1, len2))
        var prefix = 0
        while (prefix < maxPrefix && s1[prefix] == s2[prefix]) {
            prefix++
        }
        val boosted = jaro + prefix * 0.1 * (1.0 - jaro)
        return boosted.coerceIn(0.0, 1.0)
    }

    /**
     * Soft Jaccard similarity over lowercased, deduplicated word tokens.
     * Exact token matches contribute 1.0; near-duplicate token pairs with
     * Jaro-Winkler similarity >= [TOKEN_FUZZY_MATCH_THRESHOLD] contribute
     * their similarity weight without allowing unrelated tokens to inflate the score.
     */
    fun tokenSetSimilarity(a: String, b: String): Double {
        val tokensA = tokenizeUnique(a)
        val tokensB = tokenizeUnique(b)
        if (tokensA.isEmpty() && tokensB.isEmpty()) return 1.0
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0

        var matchedWeight = 0.0
        val remainingA = tokensA.toMutableSet()
        val remainingB = tokensB.toMutableSet()

        val exact = remainingA.intersect(remainingB)
        matchedWeight += exact.size
        remainingA.removeAll(exact)
        remainingB.removeAll(exact)

        if (remainingA.isNotEmpty() && remainingB.isNotEmpty()) {
            val candidates = ArrayList<Triple<String, String, Double>>()
            for (ta in remainingA) {
                for (tb in remainingB) {
                    val sim = jaroWinklerSimilarity(ta, tb)
                    if (sim >= TOKEN_FUZZY_MATCH_THRESHOLD) {
                        candidates.add(Triple(ta, tb, sim))
                    }
                }
            }
            candidates.sortByDescending { it.third }
            for ((ta, tb, sim) in candidates) {
                if (ta in remainingA && tb in remainingB) {
                    matchedWeight += sim
                    remainingA.remove(ta)
                    remainingB.remove(tb)
                }
            }
        }

        val union = tokensA.size + tokensB.size - matchedWeight
        return if (union <= 0.0) 1.0 else (matchedWeight / union).coerceIn(0.0, 1.0)
    }

    fun matches(query: String, contact: ContactRecord): Boolean {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return true

        val effectivePhones = contact.effectivePhones()
        val phoneDigitsList = effectivePhones.map { PhoneNormalizer.searchableDigits(it.number) }
        val haystack = buildString {
            appendField(contact.displayName)
            appendField(contact.note)
            appendField(contact.organization)
            appendField(contact.title)
            contact.effectiveEmails().forEach { append(it.address.lowercase(Locale.ROOT)).append(' ') }
            phoneDigitsList.forEach { append(it).append(' ') }
            contact.tags.forEach { appendField(it) }
        }

        if (haystack.contains(q)) return true

        val qTranslit = transliterate(q)
        if (qTranslit != q && haystack.contains(qTranslit)) return true

        val qLatToCyr = transliterateLatToCyr(q)
        if (qLatToCyr != q && haystack.contains(qLatToCyr)) return true

        if (q.any(Char::isLetter)) {
            val qSwapped = swapKeyboardLayout(q).lowercase(Locale.ROOT)
            if (qSwapped != q) {
                if (haystack.contains(qSwapped)) return true
                val qSwappedTranslit = transliterate(qSwapped)
                if (qSwappedTranslit != qSwapped && haystack.contains(qSwappedTranslit)) return true
            }
        }

        if (!q.any(Char::isLetter)) {
            val qDigits = PhoneNormalizer.searchableDigits(q)
            if (qDigits.isNotEmpty() && phoneDigitsList.any { it.contains(qDigits) }) return true
            val qNormalized = PhoneNormalizer.normalize(q)
            if (qNormalized != null) {
                val normalizedDigits = qNormalized.filter(Char::isDigit)
                if (effectivePhones.any { PhoneNormalizer.normalize(it.number)?.filter(Char::isDigit) == normalizedDigits }) {
                    return true
                }
            }
        }

        return false
    }

    private fun StringBuilder.appendField(value: String) {
        if (value.isEmpty()) return
        val lower = value.lowercase(Locale.ROOT)
        append(lower).append(' ')
        val translit = transliterate(lower)
        if (translit != lower) append(translit).append(' ')
    }

    private fun matchMultiLatToCyr(text: String, index: Int): Pair<String, String>? {
        val remaining = text.length - index
        for (pair in multiLatToCyr) {
            val key = pair.first
            if (remaining >= key.length && text.regionMatches(index, key, 0, key.length)) {
                return pair
            }
        }
        return null
    }

    private fun tokenizeUnique(value: String): Set<String> {
        val lower = value.lowercase(Locale.ROOT)
        val result = linkedSetOf<String>()
        var start = -1
        for (i in 0 until lower.length) {
            if (lower[i].isLetterOrDigit()) {
                if (start == -1) start = i
            } else if (start != -1) {
                result.add(lower.substring(start, i))
                start = -1
            }
        }
        if (start != -1) result.add(lower.substring(start))
        return result
    }

    private fun titleCase(token: String): String =
        token.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
}
