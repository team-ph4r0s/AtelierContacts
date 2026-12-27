package team.pharos.contacts.core

import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.PostalAddressEntry

/**
 * Deduplication metadata derived from a parsed vCard entry.
 */
data class VCardContactMeta(
    val uid: String? = null,
    val displayName: String,
    val normalizedPhones: List<String> = emptyList(),
    val normalizedEmails: List<String> = emptyList(),
    val hasPhoto: Boolean = false,
    val photoRejected: Boolean = false,
    val dedupeKey: String
)

/**
 * Result of parsing a vCard payload with optional embedded photos and dedupe metadata.
 */
data class VCardParseResult(
    val contacts: List<ContactRecord>,
    val photos: Map<Long, ByteArray> = emptyMap(),
    val photosByIndex: List<ByteArray?> = emptyList(),
    val metadata: List<VCardContactMeta> = emptyList(),
    val skippedCards: Int = 0,
    val rejectedPhotos: Int = 0
)

/**
 * Import plan produced by matching parsed vCards against existing contacts.
 */
data class VCardDedupePlan(
    val toInsert: List<ContactRecord>,
    val photosByIndex: List<ByteArray?> = emptyList(),
    val skippedDuplicateCount: Int = 0,
    val skippedCardCount: Int = 0,
    val rejectedPhotoCount: Int = 0,
    val mergeCandidates: List<ContactRecord> = emptyList()
) {
    val totalSkippedCount: Int
        get() = skippedDuplicateCount + skippedCardCount
}

/**
 * Streaming, bounded RFC 2426 / 6350 / 2.1 vCard parser with photo validation and dedupe helpers.
 */
object VCardParser {
    const val MAX_VCARD_BYTES = 32 * 1024 * 1024
    const val MAX_CARDS = 25_000
    const val MAX_CARD_CHARS = 2 * 1024 * 1024
    const val MAX_TOTAL_PHOTO_BYTES = 16 * 1024 * 1024
    const val DEFAULT_REGION = "RU"

    internal const val MAX_PHOTO_BYTES = 512 * 1024
    private const val MAX_PHOTO_BASE64_CHARS = ((MAX_PHOTO_BYTES + 2) / 3) * 4
    private const val MAX_SINGLE_PROPERTY_CHARS = 1024 * 1024
    private const val MAX_PROPERTIES_PER_CARD = 512
    private const val IO_BUFFER_BYTES = 8 * 1024

    private const val DEFAULT_DISPLAY_NAME = "Без имени"
    private const val UTF8_BOM = '\uFEFF'
    private const val DATA_URI_PREFIX = "data:"
    private const val IMAGE_MIME_PREFIX = "image/"
    private const val BASE64_MARKER = ";base64,"
    private const val TEL_URI_PREFIX = "tel:"
    private const val MAILTO_URI_PREFIX = "mailto:"

    private val TYPE_TOKEN_MAP = mapOf(
        "CELL" to ContactFieldType.MOBILE,
        "MOBILE" to ContactFieldType.MOBILE,
        "IPHONE" to ContactFieldType.MOBILE,
        "CAR" to ContactFieldType.MOBILE,
        "HOME" to ContactFieldType.HOME,
        "WORK" to ContactFieldType.WORK,
        "OFFICE" to ContactFieldType.WORK,
        "COMPANY" to ContactFieldType.WORK,
        "MAIN" to ContactFieldType.MAIN,
        "OTHER" to ContactFieldType.OTHER
    )

    private val KNOWN_BARE_CHARSETS = setOf("UTF-8", "UTF8", "ISO-8859-1", "LATIN1", "WINDOWS-1251", "CP1251")

    private data class PropertyHeader(
        val name: String,
        val types: Set<String>,
        val isPrimary: Boolean,
        val charset: Charset,
        val isQuotedPrintable: Boolean,
        val valueType: String?
    )

    private class CardBuilder {
        var uid: String? = null
        var formattedName: String? = null
        var structuredName: String? = null
        val phoneEntries = mutableListOf<PhoneEntry>()
        val emailEntries = mutableListOf<EmailEntry>()
        val addresses = mutableListOf<PostalAddressEntry>()
        val websites = mutableListOf<String>()
        val notes = mutableListOf<String>()
        var organization: String? = null
        var title: String? = null
        var birthday: String? = null
        val tags = linkedSetOf<String>()
        val groups = linkedSetOf<String>()
        var photoBytes: ByteArray? = null
        var photoRejected: Boolean = false
        var rejectedPhotoCount: Int = 0
        var propertyCount: Int = 0
        var nonPhotoChars: Int = 0

        fun isEmpty(): Boolean = formattedName.isNullOrBlank() &&
            structuredName.isNullOrBlank() &&
            phoneEntries.isEmpty() &&
            emailEntries.isEmpty() &&
            addresses.isEmpty() &&
            websites.isEmpty() &&
            notes.isEmpty() &&
            organization.isNullOrBlank() &&
            title.isNullOrBlank() &&
            birthday.isNullOrBlank() &&
            tags.isEmpty() &&
            groups.isEmpty() &&
            photoBytes == null
    }

    /**
     * Parses a vCard byte array into [ContactRecord] entries without retaining decoded photos.
     */
    fun parse(bytes: ByteArray): List<ContactRecord> {
        require(bytes.size <= MAX_VCARD_BYTES) { "vCard payload is too large" }
        return parseStream(
            inputStream = ByteArrayInputStream(bytes),
            maxBytes = MAX_VCARD_BYTES.toLong(),
            retainPhotos = false,
            defaultRegion = DEFAULT_REGION
        ).contacts
    }

    /**
     * Parses a vCard stream incrementally without loading the full payload into memory.
     */
    @JvmOverloads
    fun parse(
        inputStream: InputStream,
        maxBytes: Long = MAX_VCARD_BYTES.toLong(),
        defaultRegion: String = DEFAULT_REGION
    ): List<ContactRecord> = parseStream(
        inputStream = inputStream,
        maxBytes = maxBytes,
        retainPhotos = false,
        defaultRegion = defaultRegion
    ).contacts

    /**
     * Parses a vCard byte array while retaining validated photo blobs and dedupe metadata.
     */
    @JvmOverloads
    fun parseWithPhotos(
        bytes: ByteArray,
        defaultRegion: String = DEFAULT_REGION
    ): VCardParseResult {
        require(bytes.size <= MAX_VCARD_BYTES) { "vCard payload is too large" }
        return parseStream(
            inputStream = ByteArrayInputStream(bytes),
            maxBytes = MAX_VCARD_BYTES.toLong(),
            retainPhotos = true,
            defaultRegion = defaultRegion
        )
    }

    /**
     * Streams a vCard [inputStream] while retaining validated photo blobs up to safe memory caps.
     */
    @JvmOverloads
    fun parseWithPhotos(
        inputStream: InputStream,
        maxBytes: Long = MAX_VCARD_BYTES.toLong(),
        defaultRegion: String = DEFAULT_REGION
    ): VCardParseResult = parseStream(
        inputStream = inputStream,
        maxBytes = maxBytes,
        retainPhotos = true,
        defaultRegion = defaultRegion
    )

    /**
     * Computes a deterministic deduplication key for a [ContactRecord].
     */
    @JvmOverloads
    fun dedupeKeyFor(
        contact: ContactRecord,
        defaultRegion: String = DEFAULT_REGION
    ): String {
        val phones = contact.effectivePhones()
            .mapNotNull { normalizePhoneKey(it.number, defaultRegion) }
            .distinct()
            .sorted()
        val emails = contact.effectiveEmails()
            .mapNotNull { normalizeEmailKey(it.address) }
            .distinct()
            .sorted()
        return buildDedupeKey(contact.displayName, phones, emails)
    }

    /**
     * Filters out contacts that already exist in [existingContacts] or repeat within [parsed].
     */
    @JvmOverloads
    fun filterDuplicates(
        parsed: VCardParseResult,
        existingContacts: List<ContactRecord>,
        defaultRegion: String = DEFAULT_REGION
    ): VCardDedupePlan {
        val defaultNameLower = DEFAULT_DISPLAY_NAME.lowercase(Locale.ROOT)
        val existingFullKeys = HashSet<String>()
        val existingNamePhoneKeys = HashSet<String>()
        val existingNameEmailKeys = HashSet<String>()
        val existingPhones = HashSet<String>()
        val existingUnnamedPhones = HashSet<String>()

        fun register(
            nameLower: String,
            phones: List<String>,
            emails: List<String>,
            fullKey: String
        ) {
            val isRealName = nameLower.isNotEmpty() && nameLower != defaultNameLower
            if (phones.isNotEmpty() || emails.isNotEmpty() || isRealName) {
                existingFullKeys.add(fullKey)
            }
            for (phone in phones) {
                existingPhones.add(phone)
                if (isRealName) {
                    existingNamePhoneKeys.add("$nameLower|$phone")
                } else {
                    existingUnnamedPhones.add(phone)
                }
            }
            if (isRealName) {
                for (email in emails) {
                    existingNameEmailKeys.add("$nameLower|$email")
                }
            }
        }

        for (existing in existingContacts) {
            val nameLower = normalizeNameKey(existing.displayName)
            val phones = existing.effectivePhones()
                .mapNotNull { normalizePhoneKey(it.number, defaultRegion) }
                .distinct()
            val emails = existing.effectiveEmails()
                .mapNotNull { normalizeEmailKey(it.address) }
                .distinct()
            register(nameLower, phones, emails, buildDedupeKey(existing.displayName, phones, emails))
        }

        val toInsert = ArrayList<ContactRecord>(parsed.contacts.size)
        val photosToInsert = ArrayList<ByteArray?>(parsed.contacts.size)
        val mergeCandidates = ArrayList<ContactRecord>()
        var skippedDuplicates = 0

        for ((index, contact) in parsed.contacts.withIndex()) {
            val meta = parsed.metadata.getOrNull(index)
            val nameLower = normalizeNameKey(contact.displayName)
            val isRealName = nameLower.isNotEmpty() && nameLower != defaultNameLower
            val phones = meta?.normalizedPhones ?: contact.effectivePhones()
                .mapNotNull { normalizePhoneKey(it.number, defaultRegion) }
                .distinct()
            val emails = meta?.normalizedEmails ?: contact.effectiveEmails()
                .mapNotNull { normalizeEmailKey(it.address) }
                .distinct()
            val fullKey = meta?.dedupeKey ?: buildDedupeKey(contact.displayName, phones, emails)

            val isDuplicate = when {
                (phones.isNotEmpty() || emails.isNotEmpty() || isRealName) && fullKey in existingFullKeys -> true
                phones.any { phone ->
                    if (isRealName) {
                        "$nameLower|$phone" in existingNamePhoneKeys || phone in existingUnnamedPhones
                    } else {
                        phone in existingPhones
                    }
                } -> true
                isRealName && emails.any { "$nameLower|$it" in existingNameEmailKeys } -> true
                else -> false
            }

            if (isDuplicate) {
                skippedDuplicates++
                val hasExtraData = (phones.isNotEmpty() && emails.isNotEmpty()) ||
                    phones.size > 1 ||
                    contact.note.isNotBlank() ||
                    !contact.birthday.isNullOrBlank() ||
                    contact.organization.isNotBlank() ||
                    contact.websites.isNotEmpty() ||
                    contact.addresses.isNotEmpty()
                if (hasExtraData) {
                    mergeCandidates.add(contact)
                }
            } else {
                toInsert.add(contact)
                photosToInsert.add(parsed.photosByIndex.getOrNull(index))
                register(nameLower, phones, emails, fullKey)
            }
        }

        return VCardDedupePlan(
            toInsert = toInsert,
            photosByIndex = photosToInsert,
            skippedDuplicateCount = skippedDuplicates,
            skippedCardCount = parsed.skippedCards,
            rejectedPhotoCount = parsed.rejectedPhotos,
            mergeCandidates = mergeCandidates
        )
    }

    /**
     * Validates and decodes an embedded Base64 or `data:image/...;base64,...` photo value.
     * Returns `null` when the payload is empty, oversized, malformed, or not a valid image data URI.
     */
    internal fun parsePhotoSafely(rawValue: String): ByteArray? {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return null

        val payload = if (trimmed.startsWith(DATA_URI_PREFIX, ignoreCase = true)) {
            val markerIndex = trimmed.indexOf(BASE64_MARKER, ignoreCase = true)
            if (markerIndex < 0) return null
            val mediaType = trimmed.substring(DATA_URI_PREFIX.length, markerIndex).trim()
            if (!mediaType.startsWith(IMAGE_MIME_PREFIX, ignoreCase = true)) return null
            trimmed.substring(markerIndex + BASE64_MARKER.length)
        } else {
            trimmed
        }

        val compact = StringBuilder(minOf(payload.length, MAX_PHOTO_BASE64_CHARS))
        for (ch in payload) {
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') continue
            if (compact.length >= MAX_PHOTO_BASE64_CHARS) return null
            if (!isValidBase64Char(ch)) return null
            compact.append(ch)
        }
        if (compact.isEmpty() || compact.length % 4 == 1) return null

        val decoded = runCatching { Base64.getDecoder().decode(compact.toString()) }.getOrNull()
            ?: return null
        return decoded.takeIf {
            it.isNotEmpty() && it.size <= MAX_PHOTO_BYTES && hasValidImageMagicBytes(it)
        }
    }

    internal fun hasValidImageMagicBytes(bytes: ByteArray): Boolean {
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) {
            return true // JPEG
        }
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) {
            return true // PNG
        }
        if (bytes.size >= 6 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte() &&
            (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
            bytes[5] == 'a'.code.toByte()
        ) {
            return true // GIF87a / GIF89a
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return true // WebP
        }
        return false
    }

    private fun parseStream(
        inputStream: InputStream,
        maxBytes: Long,
        retainPhotos: Boolean,
        defaultRegion: String
    ): VCardParseResult {
        require(maxBytes > 0L) { "maxBytes must be positive" }
        val countingStream = BoundedCountingInputStream(inputStream, maxBytes)
        val bufferedReader = BufferedReader(InputStreamReader(countingStream, Charsets.UTF_8), IO_BUFFER_BYTES)
        val lineReader = LogicalLineReader(bufferedReader)

        val contacts = mutableListOf<ContactRecord>()
        val photosById = LinkedHashMap<Long, ByteArray>()
        val photosByIndex = mutableListOf<ByteArray?>()
        val metadata = mutableListOf<VCardContactMeta>()
        var current: CardBuilder? = null
        var skippedCards = 0
        var rejectedPhotos = 0
        var totalPhotoBytes = 0

        while (true) {
            val logical = lineReader.readLogicalLine(MAX_SINGLE_PROPERTY_CHARS) ?: break
            val line = logical.text

            when {
                !logical.truncated && line.equals("BEGIN:VCARD", ignoreCase = true) -> {
                    if (contacts.size >= MAX_CARDS) {
                        throw IllegalArgumentException("vCard payload exceeds maximum card count of $MAX_CARDS")
                    }
                    current = CardBuilder()
                }
                !logical.truncated && line.equals("END:VCARD", ignoreCase = true) -> {
                    val card = current
                    current = null
                    if (card != null) {
                        rejectedPhotos += card.rejectedPhotoCount
                        if (card.isEmpty()) {
                            skippedCards++
                        } else {
                            val sequentialKey = contacts.size.toLong()
                            val contact = toContact(card, sequentialKey)
                            var retainedPhoto: ByteArray? = null
                            val photo = card.photoBytes
                            if (retainPhotos && photo != null) {
                                if (totalPhotoBytes + photo.size <= MAX_TOTAL_PHOTO_BYTES) {
                                    totalPhotoBytes += photo.size
                                    retainedPhoto = photo
                                    photosById.putIfAbsent(sequentialKey, photo)
                                } else {
                                    rejectedPhotos++
                                    card.photoRejected = true
                                }
                            }
                            contacts += contact
                            photosByIndex += retainedPhoto
                            metadata += buildMetadata(card, contact, retainedPhoto != null, defaultRegion)
                        }
                    }
                }
                current != null -> {
                    val assembled = joinQuotedPrintableContinuations(
                        first = logical,
                        lineReader = lineReader,
                        maxChars = MAX_SINGLE_PROPERTY_CHARS
                    )
                    processPropertyLine(
                        card = current,
                        line = assembled.text,
                        isTruncated = assembled.truncated,
                        retainPhotos = retainPhotos
                    )
                }
            }
        }

        return VCardParseResult(
            contacts = contacts,
            photos = photosById,
            photosByIndex = photosByIndex,
            metadata = metadata,
            skippedCards = skippedCards,
            rejectedPhotos = rejectedPhotos
        )
    }

    private fun joinQuotedPrintableContinuations(
        first: LogicalLineReader.RawLine,
        lineReader: LogicalLineReader,
        maxChars: Int
    ): LogicalLineReader.RawLine {
        val sep = findHeaderSeparator(first.text)
        if (sep <= 0) return first
        val header = parseHeader(first.text.substring(0, sep))
        if (!header.isQuotedPrintable || (!first.truncated && !first.text.endsWith('='))) {
            return first
        }
        if (first.truncated) {
            return first
        }

        var truncated = false
        val builder = StringBuilder(first.text.dropLast(1))
        while (true) {
            val next = lineReader.readRawLine(maxChars) ?: break
            if (!next.truncated && (
                    next.text.equals("END:VCARD", ignoreCase = true) ||
                        next.text.equals("BEGIN:VCARD", ignoreCase = true)
                    )
            ) {
                lineReader.pushBack(next)
                break
            }
            val endsWithSoftBreak = !next.truncated && next.text.endsWith('=')
            if (!truncated) {
                val contentEnd = if (endsWithSoftBreak) next.text.length - 1 else next.text.length
                if (next.truncated || builder.length + contentEnd > maxChars) {
                    truncated = true
                } else if (contentEnd > 0) {
                    builder.append(next.text, 0, contentEnd)
                }
            }
            if (!endsWithSoftBreak) break
        }
        return LogicalLineReader.RawLine(builder.toString(), truncated)
    }

    private fun processPropertyLine(
        card: CardBuilder,
        line: String,
        isTruncated: Boolean,
        retainPhotos: Boolean
    ) {
        val separator = findHeaderSeparator(line)
        if (separator <= 0) return

        val header = parseHeader(line.substring(0, separator))
        val rawValue = line.substring(separator + 1)

        if (header.name == "PHOTO") {
            if (card.photoBytes != null) return
            val decoded = when {
                isTruncated || header.isQuotedPrintable -> null
                header.valueType == "URI" &&
                    !rawValue.trimStart().startsWith(DATA_URI_PREFIX, ignoreCase = true) -> null
                else -> parsePhotoSafely(rawValue)
            }
            if (decoded == null) {
                card.rejectedPhotoCount++
                card.photoRejected = true
            } else if (retainPhotos) {
                card.photoBytes = decoded
            }
            return
        }

        if (isTruncated) return
        if (card.propertyCount >= MAX_PROPERTIES_PER_CARD) return
        if (card.nonPhotoChars + line.length > MAX_CARD_CHARS) return
        card.propertyCount++
        card.nonPhotoChars += line.length

        val decodedRaw = if (header.isQuotedPrintable) {
            decodeQuotedPrintable(rawValue, header.charset)
        } else {
            rawValue
        }

        when (header.name) {
            "UID" -> if (card.uid == null) {
                card.uid = sanitizeSingleLine(unescape(decodedRaw)).trim().ifEmpty { null }
            }
            "FN" -> if (card.formattedName.isNullOrBlank()) {
                card.formattedName = sanitizeSingleLine(unescape(decodedRaw)).trim().ifEmpty { null }
            }
            "N" -> if (card.structuredName.isNullOrBlank()) {
                card.structuredName = parseStructuredName(decodedRaw)
            }
            "TEL" -> addPhone(card, decodedRaw, header)
            "EMAIL" -> addEmail(card, decodedRaw, header)
            "ADR" -> addAddress(card, decodedRaw, header)
            "URL" -> {
                val url = sanitizeSingleLine(unescape(decodedRaw)).trim()
                if (url.isNotEmpty()) card.websites += url
            }
            "ORG" -> if (card.organization == null) {
                val org = splitUnescaped(decodedRaw, ';')
                    .map { sanitizeSingleLine(unescape(it)).trim() }
                    .filter(String::isNotEmpty)
                    .joinToString(", ")
                if (org.isNotEmpty()) card.organization = org
            }
            "TITLE" -> if (card.title == null) {
                card.title = sanitizeSingleLine(unescape(decodedRaw)).trim().ifEmpty { null }
            }
            "BDAY" -> if (card.birthday == null) {
                card.birthday = sanitizeSingleLine(unescape(decodedRaw)).trim().ifEmpty { null }
            }
            "NOTE" -> {
                val note = sanitizeMultiline(unescape(decodedRaw))
                if (note.isNotEmpty()) card.notes += note
            }
            "CATEGORIES" -> {
                splitUnescaped(decodedRaw, ',')
                    .map { sanitizeSingleLine(unescape(it)).trim() }
                    .filter(String::isNotEmpty)
                    .forEach { category ->
                        card.tags += category
                        card.groups += category
                    }
            }
        }
    }

    private fun addPhone(card: CardBuilder, decodedRaw: String, header: PropertyHeader) {
        val raw = sanitizeSingleLine(unescape(decodedRaw)).trim()
        val number = raw.removePrefixIgnoreCase(TEL_URI_PREFIX).trim()
        if (number.isEmpty()) return
        val type = resolveFieldType(header.types, defaultType = ContactFieldType.MOBILE)
        card.phoneEntries += PhoneEntry(
            number = number,
            type = type,
            isPrimary = header.isPrimary
        )
    }

    private fun addEmail(card: CardBuilder, decodedRaw: String, header: PropertyHeader) {
        val raw = sanitizeSingleLine(unescape(decodedRaw)).trim()
        val address = raw.removePrefixIgnoreCase(MAILTO_URI_PREFIX).trim()
        if (address.isEmpty()) return
        val type = resolveFieldType(header.types, defaultType = ContactFieldType.HOME)
        card.emailEntries += EmailEntry(
            address = address,
            type = type,
            isPrimary = header.isPrimary
        )
    }

    private fun addAddress(card: CardBuilder, decodedRaw: String, header: PropertyHeader) {
        val formatted = splitUnescaped(decodedRaw, ';')
            .map { sanitizeSingleLine(unescape(it)).trim() }
            .filter(String::isNotEmpty)
            .joinToString(", ")
        if (formatted.isEmpty()) return
        val type = resolveFieldType(header.types, defaultType = ContactFieldType.HOME)
        card.addresses += PostalAddressEntry(formatted = formatted, type = type)
    }

    private fun parseStructuredName(decodedRaw: String): String? {
        val parts = splitUnescaped(decodedRaw, ';').map { sanitizeSingleLine(unescape(it)).trim() }
        val family = parts.getOrNull(0).orEmpty()
        val given = parts.getOrNull(1).orEmpty()
        val additional = parts.getOrNull(2).orEmpty()
        val prefix = parts.getOrNull(3).orEmpty()
        val suffix = parts.getOrNull(4).orEmpty()
        return listOf(prefix, given, additional, family, suffix)
            .filter(String::isNotEmpty)
            .joinToString(" ")
            .ifEmpty { null }
    }

    private fun toContact(card: CardBuilder, fallbackId: Long): ContactRecord {
        val displayName = card.formattedName?.takeIf(String::isNotBlank)
            ?: card.structuredName?.takeIf(String::isNotBlank)
            ?: DEFAULT_DISPLAY_NAME
        val phones = card.phoneEntries.map(PhoneEntry::number)
        val emails = card.emailEntries.map(EmailEntry::address)
        return ContactRecord(
            id = card.uid?.toLongOrNull() ?: fallbackId,
            displayName = displayName,
            phones = phones,
            emails = emails,
            note = card.notes.joinToString("\n"),
            organization = card.organization.orEmpty(),
            title = card.title.orEmpty(),
            birthday = card.birthday,
            tags = card.tags.toSet(),
            groups = card.groups.toSet(),
            addresses = card.addresses.toList(),
            websites = card.websites.toList(),
            phoneEntries = card.phoneEntries.toList(),
            emailEntries = card.emailEntries.toList()
        )
    }

    private fun buildMetadata(
        card: CardBuilder,
        contact: ContactRecord,
        hasPhoto: Boolean,
        defaultRegion: String
    ): VCardContactMeta {
        val normalizedPhones = contact.phones
            .mapNotNull { normalizePhoneKey(it, defaultRegion) }
            .distinct()
        val normalizedEmails = contact.emails
            .mapNotNull(::normalizeEmailKey)
            .distinct()
        return VCardContactMeta(
            uid = card.uid,
            displayName = contact.displayName,
            normalizedPhones = normalizedPhones,
            normalizedEmails = normalizedEmails,
            hasPhoto = hasPhoto,
            photoRejected = card.photoRejected,
            dedupeKey = buildDedupeKey(contact.displayName, normalizedPhones, normalizedEmails)
        )
    }

    private fun buildDedupeKey(
        displayName: String,
        normalizedPhones: List<String>,
        normalizedEmails: List<String>
    ): String {
        val nameKey = normalizeNameKey(displayName)
        val phoneKey = normalizedPhones.sorted().joinToString(",")
        val emailKey = normalizedEmails.sorted().joinToString(",")
        return "$nameKey|$phoneKey|$emailKey"
    }

    private fun normalizeNameKey(displayName: String): String =
        displayName.trim().lowercase(Locale.ROOT)

    private fun normalizePhoneKey(rawPhone: String, defaultRegion: String): String? {
        val trimmed = rawPhone.trim()
        if (trimmed.isEmpty()) return null
        return PhoneNormalizer.canonicalComparisonKey(trimmed, defaultRegion)
            ?: trimmed.filterNot(Char::isWhitespace).takeIf(String::isNotEmpty)
    }

    private fun normalizeEmailKey(rawEmail: String): String? =
        rawEmail.trim().lowercase(Locale.ROOT).takeIf(String::isNotEmpty)

    private fun parseHeader(rawHeader: String): PropertyHeader {
        val parts = splitHeaderParams(rawHeader)
        val name = parts.firstOrNull().orEmpty().substringAfterLast('.').uppercase(Locale.ROOT)
        val types = linkedSetOf<String>()
        var isPrimary = false
        var charset = Charsets.UTF_8
        var isQuotedPrintable = false
        var valueType: String? = null

        for (index in 1 until parts.size) {
            val token = parts[index].trim()
            if (token.isEmpty()) continue
            val eqIndex = token.indexOf('=')
            if (eqIndex > 0) {
                val paramName = token.substring(0, eqIndex).trim().uppercase(Locale.ROOT)
                val paramValue = token.substring(eqIndex + 1).trim().trim('"')
                when (paramName) {
                    "TYPE" -> paramValue.split(',')
                        .map { it.trim().trim('"').uppercase(Locale.ROOT) }
                        .filter(String::isNotEmpty)
                        .forEach { typeToken ->
                            types += typeToken
                            if (typeToken == "PREF") isPrimary = true
                        }
                    "PREF" -> if (paramValue == "1") isPrimary = true
                    "CHARSET" -> charset = resolveCharset(paramValue)
                    "VALUE" -> valueType = paramValue.uppercase(Locale.ROOT)
                    "ENCODING" -> {
                        val enc = paramValue.uppercase(Locale.ROOT)
                        if (enc == "QUOTED-PRINTABLE" || enc == "QP") {
                            isQuotedPrintable = true
                        }
                    }
                }
            } else {
                val upper = token.uppercase(Locale.ROOT)
                when {
                    upper == "QUOTED-PRINTABLE" || upper == "QP" -> isQuotedPrintable = true
                    upper == "PREF" -> isPrimary = true
                    upper in KNOWN_BARE_CHARSETS -> charset = resolveCharset(upper)
                    upper in TYPE_TOKEN_MAP -> types += upper
                }
            }
        }

        return PropertyHeader(
            name = name,
            types = types,
            isPrimary = isPrimary,
            charset = charset,
            isQuotedPrintable = isQuotedPrintable,
            valueType = valueType
        )
    }

    private fun resolveFieldType(
        types: Set<String>,
        defaultType: ContactFieldType
    ): ContactFieldType {
        for (token in types) {
            TYPE_TOKEN_MAP[token]?.let { return it }
        }
        return defaultType
    }

    private fun resolveCharset(name: String): Charset {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return Charsets.UTF_8
        return runCatching { Charset.forName(cleaned) }.getOrDefault(Charsets.UTF_8)
    }

    private fun findHeaderSeparator(line: String): Int {
        var inQuotes = false
        for (i in line.indices) {
            val ch = line[i]
            if (ch == '"') {
                inQuotes = !inQuotes
            } else if (ch == ':' && !inQuotes) {
                return i
            }
        }
        return -1
    }

    private fun splitHeaderParams(header: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in header) {
            when {
                ch == '"' -> {
                    inQuotes = !inQuotes
                    current.append(ch)
                }
                ch == ';' && !inQuotes -> {
                    parts += current.toString()
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
        }
        parts += current.toString()
        return parts
    }

    private fun decodeQuotedPrintable(raw: String, charset: Charset): String {
        val bytes = ByteArrayOutputStream(raw.length)
        var index = 0
        while (index < raw.length) {
            val ch = raw[index]
            if (ch == '=') {
                if (index + 2 < raw.length) {
                    val hi = raw[index + 1].digitToIntOrNull(16)
                    val lo = raw[index + 2].digitToIntOrNull(16)
                    if (hi != null && lo != null) {
                        bytes.write((hi shl 4) or lo)
                        index += 3
                        continue
                    }
                } else if (index == raw.lastIndex) {
                    break
                }
            }
            if (ch.code < 0x80) {
                bytes.write(ch.code)
            } else {
                bytes.write(ch.toString().toByteArray(charset))
            }
            index++
        }
        return String(bytes.toByteArray(), charset)
    }

    private fun splitUnescaped(value: String, delimiter: Char): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in value) {
            if (escaped) {
                current.append('\\').append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == delimiter) {
                parts += current.toString()
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        if (escaped) current.append('\\')
        parts += current.toString()
        return parts
    }

    private fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var escaped = false
        value.forEach { char ->
            if (escaped) {
                out.append(if (char == 'n' || char == 'N') '\n' else char)
                escaped = false
            } else if (char == '\\') {
                escaped = true
            } else {
                out.append(char)
            }
        }
        if (escaped) out.append('\\')
        return out.toString()
    }

    private fun sanitizeSingleLine(value: String): String = buildString(value.length) {
        var pendingSpace = false
        for (ch in value) {
            when {
                ch == '\r' || ch == '\n' -> {
                    if (isNotEmpty()) pendingSpace = true
                }
                isUnsafeControlChar(ch) -> Unit
                else -> {
                    if (pendingSpace && ch != ' ') append(' ')
                    pendingSpace = false
                    append(ch)
                }
            }
        }
    }

    private fun sanitizeMultiline(value: String): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val ch = value[index]
            when {
                ch == '\r' -> {
                    out.append('\n')
                    if (index + 1 < value.length && value[index + 1] == '\n') index++
                }
                ch == '\n' -> out.append('\n')
                isUnsafeControlChar(ch) -> Unit
                else -> out.append(ch)
            }
            index++
        }
        return out.toString()
    }

    private fun isValidBase64Char(ch: Char): Boolean =
        ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '+' || ch == '/' || ch == '='

    private fun isUnsafeControlChar(ch: Char): Boolean = ch == '\u0000' ||
        (ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r') ||
        ch == '\u007F' ||
        ch in '\u0080'..'\u009F' ||
        ch in '\u200B'..'\u200F' ||
        ch == '\u061C' ||
        ch in '\u202A'..'\u202E' ||
        ch in '\u2066'..'\u2069' ||
        ch == '\uFEFF'

    private fun String.removePrefixIgnoreCase(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this

    private class BoundedCountingInputStream(
        private val delegate: InputStream,
        private val maxBytes: Long
    ) : InputStream() {
        private var bytesRead: Long = 0L

        override fun read(): Int {
            val value = delegate.read()
            if (value >= 0) {
                bytesRead++
                if (bytesRead > maxBytes) {
                    throw IllegalArgumentException("vCard payload is too large")
                }
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) {
                bytesRead += count
                if (bytesRead > maxBytes) {
                    throw IllegalArgumentException("vCard payload is too large")
                }
            }
            return count
        }
    }

    private class LogicalLineReader(private val buffered: BufferedReader) {
        data class RawLine(val text: String, val truncated: Boolean)

        private var pendingChar: Int = NO_PENDING
        private var pushedBack: RawLine? = null
        private var isFirstPhysicalLine: Boolean = true

        fun readLogicalLine(maxChars: Int): RawLine? {
            val first = readPhysicalLine(maxChars) ?: return null
            var truncated = first.truncated
            var builder: StringBuilder? = null

            while (true) {
                val next = readPhysicalLine(maxChars) ?: break
                val isContinuation = next.text.isNotEmpty() &&
                    (next.text[0] == ' ' || next.text[0] == '\t')
                if (!isContinuation) {
                    pushedBack = next
                    break
                }
                if (!truncated) {
                    val active = builder ?: StringBuilder(first.text).also { builder = it }
                    val remaining = maxChars - active.length
                    if (remaining <= 0 || next.truncated) {
                        truncated = true
                    } else {
                        val contentLen = next.text.length - 1
                        if (contentLen > remaining) {
                            truncated = true
                        } else if (contentLen > 0) {
                            active.append(next.text, 1, next.text.length)
                        }
                    }
                }
            }
            return RawLine(builder?.toString() ?: first.text, truncated)
        }

        fun readRawLine(maxChars: Int): RawLine? = readPhysicalLine(maxChars)

        fun pushBack(line: RawLine) {
            pushedBack = line
        }

        private fun readPhysicalLine(maxChars: Int): RawLine? {
            pushedBack?.let {
                pushedBack = null
                return it
            }
            var firstChar = readNextChar()
            if (firstChar < 0) return null

            if (isFirstPhysicalLine) {
                isFirstPhysicalLine = false
                if (firstChar == UTF8_BOM.code) {
                    firstChar = readNextChar()
                    if (firstChar < 0) return null
                }
            }

            val sb = StringBuilder()
            var truncated = false
            var current = firstChar
            while (current >= 0) {
                if (current == '\r'.code) {
                    val after = readNextChar()
                    if (after != '\n'.code && after >= 0) {
                        pendingChar = after
                    }
                    break
                }
                if (current == '\n'.code) break
                if (!truncated) {
                    if (sb.length >= maxChars) {
                        truncated = true
                    } else {
                        sb.append(current.toChar())
                    }
                }
                current = readNextChar()
            }
            return RawLine(sb.toString(), truncated)
        }

        private fun readNextChar(): Int {
            if (pendingChar != NO_PENDING) {
                val ch = pendingChar
                pendingChar = NO_PENDING
                return ch
            }
            return buffered.read()
        }

        private companion object {
            const val NO_PENDING = -2
        }
    }
}
