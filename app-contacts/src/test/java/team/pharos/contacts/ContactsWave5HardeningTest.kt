package team.pharos.contacts

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactRecord
import team.pharos.contacts.core.VCardParser
import team.pharos.contacts.core.VCardSerializer
import team.pharos.contacts.data.mergeContactMissingFields

class ContactsWave5HardeningTest {

    @Test
    fun mergeContactMissingFields_preservesShortCodesSipAndDistinctNotes() {
        val existing = ContactRecord(
            id = 1L,
            displayName = "Alice",
            phones = listOf("+79991234567"),
            note = "Existing note"
        )
        val incoming = ContactRecord(
            id = 2L,
            displayName = "Alice",
            phones = listOf("8 (999) 123-45-67", "900", "*100#", "sip:alice@example.com"),
            note = "Incoming note"
        )

        val merged = mergeContactMissingFields(existing, incoming)
        assertEquals(
            listOf("+79991234567", "900", "*100#", "sip:alice@example.com"),
            merged.phones
        )
        assertEquals("Existing note\nIncoming note", merged.note)

        val mergedAgain = mergeContactMissingFields(merged, incoming)
        assertEquals(merged.phones, mergedAgain.phones)
        assertEquals("Existing note\nIncoming note", mergedAgain.note)
    }

    @Test
    fun filterDuplicates_surfacesDuplicateCardsWithExtraDataInMergeCandidates() {
        val existing = listOf(
            ContactRecord(
                id = 10L,
                displayName = "Иван Петров",
                phones = listOf("+79991234567")
            )
        )
        val raw = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:Иван Петров\r\n")
            append("TEL;TYPE=CELL:+79991234567\r\n")
            append("EMAIL:ivan@example.com\r\n")
            append("NOTE:New office note\r\n")
            append("END:VCARD\r\n")
        }
        val parsed = VCardParser.parseWithPhotos(raw.toByteArray(Charsets.UTF_8))
        val plan = VCardParser.filterDuplicates(parsed, existing)

        assertEquals(1, plan.skippedDuplicateCount)
        assertEquals(1, plan.mergeCandidates.size)
        assertEquals("New office note", plan.mergeCandidates[0].note)
        assertEquals(listOf("ivan@example.com"), plan.mergeCandidates[0].emails)
    }

    @Test
    fun vCardParserAndSerializer_stripBidiZeroWidthAndC1Characters() {
        val dirtyName = "Иван\u202E\u2066\u200F\u200B\uFEFF\u061C\u0085Петров"
        val dirty = ContactRecord(id = 5L, displayName = dirtyName, note = "A\u202EB\u200CC")
        val serialized = VCardSerializer.serialize(listOf(dirty)).toString(Charsets.UTF_8)
        assertFalse(serialized.contains('\u202E'))
        assertFalse(serialized.contains('\u2066'))
        assertFalse(serialized.contains('\u200B'))
        assertFalse(serialized.contains('\uFEFF'))
        assertFalse(serialized.contains('\u0085'))

        val parsed = VCardParser.parse(serialized.toByteArray(Charsets.UTF_8)).single()
        assertEquals("ИванПетров", parsed.displayName)
        assertEquals("ABC", parsed.note)
    }

    @Test
    fun parsePhotoSafely_enforcesImageMagicBytesAndAvoidsUidPhotoCollisions() {
        val encoder = Base64.getEncoder()
        val fakeSvg = encoder.encodeToString("<svg></svg>".toByteArray(Charsets.UTF_8))
        val validJpeg = encoder.encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
        val validPng = encoder.encodeToString(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val validGif = encoder.encodeToString("GIF89a".toByteArray(Charsets.US_ASCII))
        val validWebp = encoder.encodeToString(
            byteArrayOf(
                'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
                0x10, 0x00, 0x00, 0x00,
                'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte()
            )
        )

        assertNull(VCardParser.parsePhotoSafely("data:image/jpeg;base64,$fakeSvg"))
        assertNotNull(VCardParser.parsePhotoSafely("data:image/jpeg;base64,$validJpeg"))
        assertNotNull(VCardParser.parsePhotoSafely("data:image/png;base64,$validPng"))
        assertNotNull(VCardParser.parsePhotoSafely("data:image/gif;base64,$validGif"))
        assertNotNull(VCardParser.parsePhotoSafely("data:image/webp;base64,$validWebp"))

        val collidingUids = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("UID:777\r\n")
            append("FN:First\r\n")
            append("PHOTO;ENCODING=b;TYPE=JPEG:").append(validJpeg).append("\r\n")
            append("END:VCARD\r\n")
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("UID:777\r\n")
            append("FN:Second\r\n")
            append("PHOTO;ENCODING=b;TYPE=PNG:").append(validPng).append("\r\n")
            append("END:VCARD\r\n")
        }
        val parsed = VCardParser.parseWithPhotos(collidingUids.toByteArray(Charsets.UTF_8))
        assertEquals(2, parsed.contacts.size)
        assertEquals(2, parsed.photos.size)
        assertEquals(0xFF.toByte(), parsed.photosByIndex[0]?.get(0))
        assertEquals(0x89.toByte(), parsed.photosByIndex[1]?.get(0))
    }
}
