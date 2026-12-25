package team.pharos.contacts.data

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneNormalizer

data class SimContactItem(
    val id: String,
    val name: String,
    val phone: String,
    val alreadyExists: Boolean
)

sealed class SimReadResult {
    data class Success(val contacts: List<SimContactItem>) : SimReadResult()
    data object Empty : SimReadResult()
    data class Unavailable(val reason: String) : SimReadResult()
}

internal data class RawSimEntry(
    val sourceId: String,
    val name: String,
    val phone: String
)

class SimContactsReader(
    private val resolver: ContentResolver?,
    private val simUriStrings: List<String> = DEFAULT_SIM_URI_STRINGS
) {

    suspend fun readContacts(
        existingContacts: List<ContactRecord>,
        defaultRegion: String = DEFAULT_REGION
    ): SimReadResult = withContext(Dispatchers.IO) {
        val contentResolver = resolver
            ?: return@withContext SimReadResult.Unavailable(REASON_RESOLVER_UNAVAILABLE)

        val collectedEntries = ArrayList<RawSimEntry>()
        var anyReadableCursor = false
        var firstFailureReason: String? = null

        for (uriString in simUriStrings) {
            val uri = try {
                Uri.parse(uriString)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                if (firstFailureReason == null) firstFailureReason = REASON_URI_UNSUPPORTED
                continue
            }

            try {
                val cursor = contentResolver.query(uri, null, null, null, null)
                if (cursor == null) {
                    if (firstFailureReason == null) firstFailureReason = REASON_PROVIDER_EMPTY
                    continue
                }
                anyReadableCursor = true
                cursor.use { activeCursor ->
                    readEntriesFromCursor(activeCursor, uriString, collectedEntries)
                }
                if (collectedEntries.isNotEmpty()) {
                    break
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: SecurityException) {
                if (firstFailureReason == null) firstFailureReason = REASON_PERMISSION_DENIED
            } catch (_: IllegalArgumentException) {
                if (firstFailureReason == null) firstFailureReason = REASON_URI_UNSUPPORTED
            } catch (_: Exception) {
                if (firstFailureReason == null) firstFailureReason = REASON_GENERIC_UNAVAILABLE
            }
        }

        if (collectedEntries.isEmpty()) {
            return@withContext if (anyReadableCursor) {
                SimReadResult.Empty
            } else {
                SimReadResult.Unavailable(firstFailureReason ?: REASON_GENERIC_UNAVAILABLE)
            }
        }

        val items = normalizeAndDeduplicateSimEntries(
            rawEntries = collectedEntries,
            existingContacts = existingContacts,
            defaultRegion = defaultRegion
        )
        if (items.isEmpty()) SimReadResult.Empty else SimReadResult.Success(items)
    }

    private fun readEntriesFromCursor(
        cursor: Cursor,
        sourceTag: String,
        target: MutableList<RawSimEntry>
    ) {
        val nameIdx = cursor.firstColumnIndex(NAME_COLUMNS)
        val phoneIdx = cursor.firstColumnIndex(PHONE_COLUMNS)
        val idIdx = cursor.getColumnIndex(COLUMN_ID)
        if (phoneIdx < 0) return

        var rowIndex = 0
        while (cursor.moveToNext() && rowIndex < MAX_SIM_ROWS) {
            val rawPhone = cursor.safeString(phoneIdx).trim().take(MAX_PHONE_LENGTH)
            if (rawPhone.isNotEmpty()) {
                val rawName = if (nameIdx >= 0) {
                    cursor.safeString(nameIdx).trim().take(MAX_NAME_LENGTH)
                } else {
                    ""
                }
                val rowId = if (idIdx >= 0) {
                    cursor.safeString(idIdx).trim().takeIf { it.isNotEmpty() } ?: rowIndex.toString()
                } else {
                    rowIndex.toString()
                }
                target.add(
                    RawSimEntry(
                        sourceId = "${sourceTag.hashCode()}_$rowId",
                        name = rawName,
                        phone = rawPhone
                    )
                )
            }
            rowIndex++
        }
    }

    private fun Cursor.firstColumnIndex(candidates: Array<String>): Int {
        for (column in candidates) {
            val idx = getColumnIndex(column)
            if (idx >= 0) return idx
        }
        return -1
    }

    private fun Cursor.safeString(index: Int): String = try {
        if (index < 0 || isNull(index)) "" else getString(index).orEmpty()
    } catch (_: Exception) {
        ""
    }

    companion object {
        const val DEFAULT_REGION = "RU"
        val DEFAULT_SIM_URI_STRINGS: List<String> = listOf(
            "content://icc/adn",
            "content://icc/adn/subId"
        )

        private const val COLUMN_ID = "_id"
        private val NAME_COLUMNS = arrayOf("name", "tag")
        private val PHONE_COLUMNS = arrayOf("number", "anr")

        private const val MAX_SIM_ROWS = 2000
        private const val MAX_NAME_LENGTH = 256
        private const val MAX_PHONE_LENGTH = 64

        private const val REASON_RESOLVER_UNAVAILABLE = "SIM contacts provider is unavailable on this device."
        private const val REASON_PERMISSION_DENIED = "Access to SIM card contacts was denied by the system."
        private const val REASON_URI_UNSUPPORTED = "This device does not expose a readable SIM contacts directory."
        private const val REASON_PROVIDER_EMPTY = "No readable SIM card directory was returned by the system."
        private const val REASON_GENERIC_UNAVAILABLE = "Unable to read contacts from the SIM card on this device."
    }
}

internal fun normalizeAndDeduplicateSimEntries(
    rawEntries: List<RawSimEntry>,
    existingContacts: List<ContactRecord>,
    defaultRegion: String = SimContactsReader.DEFAULT_REGION
): List<SimContactItem> {
    if (rawEntries.isEmpty()) return emptyList()

    val existingNormalizedPhones = HashSet<String>()
    for (contact in existingContacts) {
        for (phoneEntry in contact.effectivePhones()) {
            val normalized = PhoneNormalizer.normalize(phoneEntry.number, defaultRegion)
            if (normalized != null) {
                existingNormalizedPhones.add(normalized)
            }
        }
    }

    val seenKeys = HashSet<String>()
    val usedIds = HashSet<String>()
    val result = ArrayList<SimContactItem>(rawEntries.size)

    for ((index, entry) in rawEntries.withIndex()) {
        val trimmedPhone = entry.phone.trim()
        if (trimmedPhone.isEmpty()) continue
        val trimmedName = entry.name.trim()

        val normalizedPhone = PhoneNormalizer.normalize(trimmedPhone, defaultRegion)
        val dedupPhoneKey = normalizedPhone ?: trimmedPhone.filterNot(Char::isWhitespace)
        val dedupKey = "${trimmedName.lowercase(Locale.ROOT)}|$dedupPhoneKey"
        if (!seenKeys.add(dedupKey)) continue

        val baseId = entry.sourceId.takeIf { it.isNotBlank() } ?: "sim_$index"
        val uniqueId = if (usedIds.add(baseId)) baseId else "${baseId}_$index"
        usedIds.add(uniqueId)

        val alreadyExists = normalizedPhone != null && normalizedPhone in existingNormalizedPhones
        result.add(
            SimContactItem(
                id = uniqueId,
                name = trimmedName,
                phone = trimmedPhone,
                alreadyExists = alreadyExists
            )
        )
    }

    return result.sortedWith(
        compareBy<SimContactItem>(
            { it.name.isBlank() },
            { it.name.lowercase(Locale.ROOT) },
            { it.phone }
        )
    )
}
