package team.pharos.common

import java.util.Locale

object DuplicateDetector {
    private const val SUFFIX_LENGTH = 10
    private const val PREFIX_LENGTH = 2
    private const val MIN_FUZZY_NAME_LENGTH = 3
    private const val MIN_FUZZY_TOKEN_LENGTH = 4
    private const val MIN_SINGLE_TOKEN_FUZZY_LENGTH = 6
    private const val MAX_BASE_LENGTH_DIFF = 2
    private const val MAX_LENGTH_DIFF_RATIO = 0.15

    private val WHITESPACE_REGEX = Regex("\\s+")

    private data class NameSignature(
        val index: Int,
        val tokens: List<String>,
        val canonical: String,
        val prefixKey: String,
        val translitPrefixKey: String
    )

    private class DisjointSet(size: Int) {
        private val parent = IntArray(size) { it }
        private val rank = IntArray(size)
        private val bestReason = arrayOfNulls<DuplicateReason>(size)

        fun find(x: Int): Int {
            var root = x
            while (parent[root] != root) {
                root = parent[root]
            }
            var current = x
            while (current != root) {
                val next = parent[current]
                parent[current] = root
                current = next
            }
            return root
        }

        fun union(a: Int, b: Int, reason: DuplicateReason) {
            val rootA = find(a)
            val rootB = find(b)
            if (rootA == rootB) {
                bestReason[rootA] = strongerReason(bestReason[rootA], reason)
                return
            }
            val mergedReason = strongerReason(bestReason[rootB], strongerReason(bestReason[rootA], reason))
            val newRoot = when {
                rank[rootA] < rank[rootB] -> {
                    parent[rootA] = rootB
                    rootB
                }
                rank[rootA] > rank[rootB] -> {
                    parent[rootB] = rootA
                    rootA
                }
                else -> {
                    parent[rootB] = rootA
                    rank[rootA]++
                    rootA
                }
            }
            bestReason[newRoot] = mergedReason
        }

        fun reasonOf(root: Int): DuplicateReason = bestReason[root] ?: DuplicateReason.SIMILAR_NAME
    }

    fun findClusters(contacts: List<ContactRecord>): List<DuplicateCluster> {
        if (contacts.size < 2) return emptyList()

        val dsu = DisjointSet(contacts.size)
        unionExactIdentifiers(contacts, dsu)
        unionFuzzyNames(contacts, dsu)

        val components = linkedMapOf<Int, MutableList<ContactRecord>>()
        for (i in contacts.indices) {
            components.getOrPut(dsu.find(i)) { mutableListOf() }.add(contacts[i])
        }

        return components.entries
            .filter { (_, members) -> members.size > 1 }
            .map { (root, members) ->
                val sortedMembers = members.sortedBy(ContactRecord::id)
                val reason = dsu.reasonOf(root)
                DuplicateCluster(
                    contacts = sortedMembers,
                    key = clusterKey(sortedMembers, reason),
                    reason = reason
                )
            }
            .sortedWith(
                compareBy<DuplicateCluster>(
                    { reasonRank(it.reason) },
                    { canonicalName(it.contacts.first().displayName) },
                    { it.key }
                )
            )
    }

    fun merge(cluster: DuplicateCluster, canonicalName: String? = null): ContactRecord {
        val contacts = cluster.contacts
        require(contacts.isNotEmpty()) { "Cannot merge an empty DuplicateCluster" }

        val name = canonicalName?.trim().takeUnless(String?::isNullOrEmpty)
            ?: pickRichestDisplayName(contacts)

        val mergedPhoneEntries = mergePhoneEntries(contacts)
        val mergedEmailEntries = mergeEmailEntries(contacts)

        return ContactRecord(
            id = contacts.minOf(ContactRecord::id),
            displayName = name,
            phones = mergedPhoneEntries.map(PhoneEntry::number),
            emails = mergedEmailEntries.map(EmailEntry::address),
            note = contacts.map(ContactRecord::note).map(String::trim).filter(String::isNotEmpty).distinct().joinToString("\n"),
            organization = firstNonBlank(contacts.map(ContactRecord::organization)),
            title = firstNonBlank(contacts.map(ContactRecord::title)),
            birthday = firstNonBlankOrNull(contacts.mapNotNull(ContactRecord::birthday)),
            favorite = contacts.any(ContactRecord::favorite),
            tags = contacts.flatMap(ContactRecord::tags).map(String::trim).filter(String::isNotEmpty).toSet(),
            photoUri = firstNonBlankOrNull(contacts.mapNotNull(ContactRecord::photoUri)),
            ringtoneUri = firstNonBlankOrNull(contacts.mapNotNull(ContactRecord::ringtoneUri)),
            addresses = mergeAddresses(contacts),
            websites = mergeWebsites(contacts),
            groups = contacts.flatMap(ContactRecord::groups).map(String::trim).filter(String::isNotEmpty).toSet(),
            phoneEntries = mergedPhoneEntries,
            emailEntries = mergedEmailEntries
        )
    }

    private fun unionExactIdentifiers(contacts: List<ContactRecord>, dsu: DisjointSet) {
        val exactPhoneFirst = HashMap<String, Int>()
        val suffixPhoneFirst = HashMap<String, Int>()
        val exactEmailFirst = HashMap<String, Int>()

        for (i in contacts.indices) {
            val contact = contacts[i]
            for (rawPhone in allRawPhones(contact)) {
                val normalized = PhoneNormalizer.normalize(rawPhone) ?: continue
                unionOrRecord(exactPhoneFirst, normalized, i, dsu, DuplicateReason.EXACT_PHONE)
                val suffix = PhoneNormalizer.suffix10(rawPhone)
                if (suffix != null && suffix.length == SUFFIX_LENGTH) {
                    unionOrRecord(suffixPhoneFirst, suffix, i, dsu, DuplicateReason.PHONE_SUFFIX)
                }
            }
            for (rawEmail in allRawEmails(contact)) {
                val normalizedEmail = rawEmail.trim().lowercase(Locale.ROOT)
                if (normalizedEmail.isNotEmpty()) {
                    unionOrRecord(exactEmailFirst, normalizedEmail, i, dsu, DuplicateReason.EXACT_EMAIL)
                }
            }
        }
    }

    private fun unionOrRecord(
        indexByKey: MutableMap<String, Int>,
        key: String,
        contactIndex: Int,
        dsu: DisjointSet,
        reason: DuplicateReason
    ) {
        val existing = indexByKey.putIfAbsent(key, contactIndex)
        if (existing != null) {
            dsu.union(existing, contactIndex, reason)
        }
    }

    private fun unionFuzzyNames(contacts: List<ContactRecord>, dsu: DisjointSet) {
        val exactCanonicalFirst = HashMap<String, Int>()
        val prefixBuckets = HashMap<String, MutableList<NameSignature>>()
        val translitBuckets = HashMap<String, MutableList<NameSignature>>()

        for (i in contacts.indices) {
            val signature = buildNameSignature(i, contacts[i].displayName) ?: continue
            unionOrRecord(exactCanonicalFirst, signature.canonical, i, dsu, DuplicateReason.SIMILAR_NAME)
            if (signature.canonical.length < MIN_FUZZY_NAME_LENGTH) continue
            prefixBuckets.getOrPut(signature.prefixKey) { mutableListOf() }.add(signature)
            translitBuckets.getOrPut(signature.translitPrefixKey) { mutableListOf() }.add(signature)
        }

        compareBucketMap(prefixBuckets, dsu)
        compareBucketMap(translitBuckets, dsu)
    }

    private fun buildNameSignature(index: Int, displayName: String): NameSignature? {
        val tokens = tokenizeSorted(displayName)
        if (tokens.isEmpty()) return null
        val canonical = tokens.joinToString(" ")
        val prefixKey = "p:${tokens.size}:${tokens.joinToString("|") { it.take(PREFIX_LENGTH) }}"
        val translitKey = "t:${tokens.size}:${tokens.map { NameAndNoteNormalizer.transliterate(it).take(PREFIX_LENGTH) }.sorted().joinToString("|")}"
        return NameSignature(index, tokens, canonical, prefixKey, translitKey)
    }

    private fun compareBucketMap(buckets: Map<String, List<NameSignature>>, dsu: DisjointSet) {
        for (bucket in buckets.values) {
            if (bucket.size < 2) continue
            val sorted = bucket.sortedBy { it.canonical.length }
            for (i in 0 until sorted.size - 1) {
                val a = sorted[i]
                val lenA = a.canonical.length
                val maxLenB = maxOf(lenA + MAX_BASE_LENGTH_DIFF, (lenA / (1.0 - MAX_LENGTH_DIFF_RATIO)).toInt() + 1)
                for (j in i + 1 until sorted.size) {
                    val b = sorted[j]
                    val lenB = b.canonical.length
                    if (lenB > maxLenB) break
                    if (!isLengthDiffSmall(lenA, lenB)) continue
                    if (dsu.find(a.index) == dsu.find(b.index)) continue
                    if (isFuzzyMatch(a, b)) {
                        dsu.union(a.index, b.index, DuplicateReason.SIMILAR_NAME)
                    }
                }
            }
        }
    }

    private fun isLengthDiffSmall(lenA: Int, lenB: Int): Boolean {
        val maxLen = maxOf(lenA, lenB)
        val allowedDiff = maxOf(MAX_BASE_LENGTH_DIFF, (maxLen * MAX_LENGTH_DIFF_RATIO).toInt())
        return kotlin.math.abs(lenA - lenB) <= allowedDiff
    }

    private fun isFuzzyMatch(a: NameSignature, b: NameSignature): Boolean {
        if (a.canonical == b.canonical) return true
        if (a.tokens.size != b.tokens.size || a.tokens.isEmpty()) return false
        if (tokensMatchWithinOneEdit(a.tokens, b.tokens)) return true
        val translitA = a.tokens.map(NameAndNoteNormalizer::transliterate).sorted()
        val translitB = b.tokens.map(NameAndNoteNormalizer::transliterate).sorted()
        return tokensMatchWithinOneEdit(translitA, translitB)
    }

    private fun tokensMatchWithinOneEdit(tokensA: List<String>, tokensB: List<String>): Boolean {
        if (tokensA == tokensB) return true
        val remainingB = tokensB.toMutableList()
        var unmatchedA: String? = null
        for (token in tokensA) {
            if (!remainingB.remove(token)) {
                if (unmatchedA != null) return false
                unmatchedA = token
            }
        }
        if (unmatchedA == null || remainingB.size != 1) return false
        val tb = remainingB[0]
        val maxLen = maxOf(unmatchedA.length, tb.length)
        if (tokensA.size == 1 && maxLen < MIN_SINGLE_TOKEN_FUZZY_LENGTH) return false
        if (maxLen < MIN_FUZZY_TOKEN_LENGTH) return false
        return damerauLevenshteinAtMostOne(unmatchedA, tb)
    }

    private fun damerauLevenshteinAtMostOne(a: String, b: String): Boolean {
        if (a == b) return true
        val diff = a.length - b.length
        if (kotlin.math.abs(diff) > 1) return false
        val minLen = minOf(a.length, b.length)
        var i = 0
        while (i < minLen && a[i] == b[i]) {
            i++
        }
        if (i == minLen) return true
        return when (diff) {
            0 -> a.regionMatches(i + 1, b, i + 1, a.length - i - 1) ||
                (i + 1 < a.length &&
                    a[i] == b[i + 1] &&
                    a[i + 1] == b[i] &&
                    a.regionMatches(i + 2, b, i + 2, a.length - i - 2))
            1 -> a.regionMatches(i + 1, b, i, b.length - i)
            else -> a.regionMatches(i, b, i + 1, a.length - i)
        }
    }

    private fun allRawPhones(contact: ContactRecord): List<String> =
        if (contact.phoneEntries.isEmpty()) {
            contact.phones
        } else {
            val entryNumbers = contact.phoneEntries.mapTo(mutableSetOf(), PhoneEntry::number)
            contact.phoneEntries.map(PhoneEntry::number) + contact.phones.filterNot { it in entryNumbers }
        }

    private fun allRawEmails(contact: ContactRecord): List<String> =
        if (contact.emailEntries.isEmpty()) {
            contact.emails
        } else {
            val entryAddresses = contact.emailEntries.mapTo(mutableSetOf(), EmailEntry::address)
            contact.emailEntries.map(EmailEntry::address) + contact.emails.filterNot { it in entryAddresses }
        }

    private fun mergePhoneEntries(contacts: List<ContactRecord>): List<PhoneEntry> {
        val merged = linkedMapOf<String, PhoneEntry>()
        for (contact in contacts) {
            val entries = if (contact.phoneEntries.isEmpty()) {
                contact.phones.map { PhoneEntry(it) }
            } else {
                val entryNumbers = contact.phoneEntries.mapTo(mutableSetOf(), PhoneEntry::number)
                contact.phoneEntries + contact.phones.filterNot { it in entryNumbers }.map { PhoneEntry(it) }
            }
            for (entry in entries) {
                val normalized = PhoneNormalizer.normalize(entry.number) ?: continue
                val existing = merged[normalized]
                if (existing == null) {
                    merged[normalized] = entry.copy(number = normalized)
                } else {
                    merged[normalized] = existing.copy(
                        type = preferFieldType(existing.type, entry.type),
                        label = existing.label?.trim()?.takeIf(String::isNotEmpty) ?: entry.label?.trim()?.takeIf(String::isNotEmpty),
                        isPrimary = existing.isPrimary || entry.isPrimary
                    )
                }
            }
        }
        return merged.values.toList()
    }

    private fun mergeEmailEntries(contacts: List<ContactRecord>): List<EmailEntry> {
        val merged = linkedMapOf<String, EmailEntry>()
        for (contact in contacts) {
            val entries = if (contact.emailEntries.isEmpty()) {
                contact.emails.map { EmailEntry(it) }
            } else {
                val entryAddresses = contact.emailEntries.mapTo(mutableSetOf(), EmailEntry::address)
                contact.emailEntries + contact.emails.filterNot { it in entryAddresses }.map { EmailEntry(it) }
            }
            for (entry in entries) {
                val trimmed = entry.address.trim()
                if (trimmed.isEmpty()) continue
                val key = trimmed.lowercase(Locale.ROOT)
                val existing = merged[key]
                if (existing == null) {
                    merged[key] = entry.copy(address = trimmed)
                } else {
                    merged[key] = existing.copy(
                        type = preferFieldType(existing.type, entry.type),
                        label = existing.label?.trim()?.takeIf(String::isNotEmpty) ?: entry.label?.trim()?.takeIf(String::isNotEmpty),
                        isPrimary = existing.isPrimary || entry.isPrimary
                    )
                }
            }
        }
        return merged.values.toList()
    }

    private fun mergeAddresses(contacts: List<ContactRecord>): List<PostalAddressEntry> {
        val merged = linkedMapOf<String, PostalAddressEntry>()
        for (contact in contacts) {
            for (entry in contact.addresses) {
                val trimmed = entry.formatted.trim()
                if (trimmed.isEmpty()) continue
                val key = trimmed.lowercase(Locale.ROOT)
                val existing = merged[key]
                if (existing == null) {
                    merged[key] = entry.copy(formatted = trimmed)
                } else {
                    merged[key] = existing.copy(
                        type = preferFieldType(existing.type, entry.type),
                        label = existing.label?.trim()?.takeIf(String::isNotEmpty) ?: entry.label?.trim()?.takeIf(String::isNotEmpty)
                    )
                }
            }
        }
        return merged.values.toList()
    }

    private fun mergeWebsites(contacts: List<ContactRecord>): List<String> {
        val merged = linkedMapOf<String, String>()
        for (contact in contacts) {
            for (site in contact.websites) {
                val trimmed = site.trim()
                if (trimmed.isEmpty()) continue
                merged.putIfAbsent(trimmed.lowercase(Locale.ROOT), trimmed)
            }
        }
        return merged.values.toList()
    }

    private fun preferFieldType(existing: ContactFieldType, candidate: ContactFieldType): ContactFieldType =
        if (existing == ContactFieldType.OTHER && candidate != ContactFieldType.OTHER) candidate else existing

    private fun pickRichestDisplayName(contacts: List<ContactRecord>): String =
        contacts
            .map { it to it.displayName.trim() }
            .filter { (_, name) -> name.isNotEmpty() }
            .minWithOrNull(
                compareByDescending<Pair<ContactRecord, String>> { isMixedCase(it.second) }
                    .thenByDescending { it.second.count(Char::isLetter) }
                    .thenByDescending { it.second.length }
                    .thenBy { it.first.id }
            )
            ?.second
            .orEmpty()

    private fun isMixedCase(value: String): Boolean {
        var hasUpper = false
        var hasLower = false
        for (ch in value) {
            if (ch.isUpperCase()) hasUpper = true
            else if (ch.isLowerCase()) hasLower = true
            if (hasUpper && hasLower) return true
        }
        return false
    }

    private fun firstNonBlank(values: List<String>): String =
        values.map(String::trim).firstOrNull(String::isNotEmpty).orEmpty()

    private fun firstNonBlankOrNull(values: List<String>): String? =
        values.map(String::trim).firstOrNull(String::isNotEmpty)

    private fun clusterKey(contacts: List<ContactRecord>, reason: DuplicateReason): String = when (reason) {
        DuplicateReason.EXACT_PHONE ->
            contacts.flatMap(::allRawPhones).mapNotNull(PhoneNormalizer::normalize).sorted().firstOrNull() ?: "phone"
        DuplicateReason.PHONE_SUFFIX ->
            contacts.flatMap(::allRawPhones).mapNotNull(PhoneNormalizer::suffix10).sorted().firstOrNull()?.let { "suffix:$it" } ?: "suffix"
        DuplicateReason.EXACT_EMAIL ->
            contacts.flatMap(::allRawEmails).map { it.trim().lowercase(Locale.ROOT) }.filter(String::isNotEmpty).sorted().firstOrNull()?.let { "email:$it" } ?: "email"
        DuplicateReason.SIMILAR_NAME ->
            contacts.map { canonicalName(it.displayName) }.filter(String::isNotEmpty).sorted().firstOrNull()?.let { "fuzzy:$it" } ?: "fuzzy"
    }

    private fun canonicalName(value: String): String = tokenizeSorted(value).joinToString(" ")

    private fun tokenizeSorted(value: String): List<String> =
        value.lowercase(Locale.ROOT)
            .split(WHITESPACE_REGEX)
            .map { token -> token.trim { !it.isLetterOrDigit() } }
            .filter(String::isNotBlank)
            .sorted()

    private fun reasonRank(reason: DuplicateReason): Int = when (reason) {
        DuplicateReason.EXACT_PHONE -> 0
        DuplicateReason.PHONE_SUFFIX -> 1
        DuplicateReason.EXACT_EMAIL -> 2
        DuplicateReason.SIMILAR_NAME -> 3
    }

    private fun strongerReason(current: DuplicateReason?, candidate: DuplicateReason): DuplicateReason =
        if (current == null || reasonRank(candidate) < reasonRank(current)) candidate else current
}
