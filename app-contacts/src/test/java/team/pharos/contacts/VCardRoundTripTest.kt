package team.pharos.contacts

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PostalAddressEntry
import team.pharos.contacts.core.VCardParser
import team.pharos.contacts.core.VCardSerializer

class VCardRoundTripTest {

    @Test
    fun fullContactRoundTripsWithCyrillicAndTypedFields() {
        val original = ContactRecord(
            id = 77L,
            displayName = "Елена Соколова",
            phones = listOf("+7 (999) 123-45-67", "112", "+7 495 555-01-02"),
            emails = listOf("elena@example.com", "elena.work@example.org"),
            note = "Первая строка заметки\nВторая строка: проверка; запятая, слэш \\ конец",
            organization = "Северный Маяк; Отдел",
            title = "Архитектор систем",
            birthday = "1991-04-12",
            tags = setOf("работа", "важное", "семья, друзья"),
            addresses = listOf(
                PostalAddressEntry("ул. Ленина, 10, Москва, 101000", ContactFieldType.HOME),
                PostalAddressEntry("пр. Мира, 25, офис 4", ContactFieldType.WORK)
            ),
            websites = listOf("https://example.com/elena", "https://example.org/work"),
            phoneEntries = listOf(
                PhoneEntry("+7 (999) 123-45-67", ContactFieldType.MOBILE, isPrimary = true),
                PhoneEntry("112", ContactFieldType.MAIN),
                PhoneEntry("+7 495 555-01-02", ContactFieldType.WORK)
            ),
            emailEntries = listOf(
                EmailEntry("elena@example.com", ContactFieldType.HOME, isPrimary = true),
                EmailEntry("elena.work@example.org", ContactFieldType.WORK)
            )
        )

        val encodedBytes = VCardSerializer.serialize(listOf(original))
        val parsed = VCardParser.parse(encodedBytes).single()

        assertEquals(77L, parsed.id)
        assertEquals("Елена Соколова", parsed.displayName)
        assertEquals(listOf("+79991234567", "112", "+74955550102"), parsed.phones)
        assertEquals(
            listOf(
                PhoneEntry("+79991234567", ContactFieldType.MOBILE, isPrimary = true),
                PhoneEntry("112", ContactFieldType.MAIN),
                PhoneEntry("+74955550102", ContactFieldType.WORK)
            ),
            parsed.phoneEntries
        )
        assertEquals(listOf("elena@example.com", "elena.work@example.org"), parsed.emails)
        assertEquals(
            listOf(
                EmailEntry("elena@example.com", ContactFieldType.HOME, isPrimary = true),
                EmailEntry("elena.work@example.org", ContactFieldType.WORK)
            ),
            parsed.emailEntries
        )
        assertEquals(original.addresses, parsed.addresses)
        assertEquals(original.organization, parsed.organization)
        assertEquals(original.title, parsed.title)
        assertEquals(original.birthday, parsed.birthday)
        assertEquals(original.websites, parsed.websites)
        assertEquals(original.note, parsed.note)
        assertEquals(original.tags, parsed.tags)
    }

    @Test
    fun vCard21QuotedPrintableRussianNameAndSoftLineBreaksDecode() {
        val raw = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:2.1\r\n")
            append("FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=D0=98=D0=B2=D0=B0=D0=BD=\r\n")
            append("=20=D0=9F=D0=B5=\n")
            append("=D1=82=D1=80=D0=BE=D0=B2\r\n")
            append("TEL;CELL:+79990001122\r\n")
            append("EMAIL;WORK:ivan@example.com\r\n")
            append("NOTE;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=D0=9F=D1=80=D0=B8=D0=B2=D0=B5=D1=82\r\n")
            append("END:VCARD\r\n")
        }

        val parsed = VCardParser.parse(raw.toByteArray(Charsets.UTF_8)).single()

        assertEquals("Иван Петров", parsed.displayName)
        assertEquals(listOf("+79990001122"), parsed.phones)
        assertEquals(ContactFieldType.MOBILE, parsed.phoneEntries.single().type)
        assertEquals(listOf("ivan@example.com"), parsed.emails)
        assertEquals(ContactFieldType.WORK, parsed.emailEntries.single().type)
        assertEquals("Привет", parsed.note)
    }

    @Test
    fun vCard40SerializationAndGroupedItemParsingWork() {
        val contact = ContactRecord(
            id = 9L,
            displayName = "Анна Ким",
            phoneEntries = listOf(PhoneEntry("+79995554433", ContactFieldType.MOBILE, isPrimary = true)),
            emailEntries = listOf(EmailEntry("anna@example.com", ContactFieldType.WORK))
        )

        val encoded = VCardSerializer.serialize(listOf(contact), version = "4.0")
            .toString(Charsets.UTF_8)
        assertTrue(encoded.contains("VERSION:4.0\r\n"))
        assertTrue(encoded.contains("TEL;TYPE=cell;PREF=1:+79995554433\r\n"))
        assertTrue(encoded.contains("EMAIL;TYPE=work:anna@example.com\r\n"))

        val withGroupedProps = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:4.0\r\n")
            append("FN:Анна Ким\r\n")
            append("item1.TEL;TYPE=cell:+79995554433\r\n")
            append("item2.TEL;VALUE=uri;TYPE=work:tel:+74951112233\r\n")
            append("item3.ADR;TYPE=home:;;ул. Пушкина\\, 1;Казань;;420000;Россия\r\n")
            append("END:VCARD\r\n")
        }

        val parsed = VCardParser.parse(withGroupedProps.toByteArray(Charsets.UTF_8)).single()
        assertEquals(listOf("+79995554433", "+74951112233"), parsed.phones)
        assertEquals(ContactFieldType.MOBILE, parsed.phoneEntries[0].type)
        assertEquals(ContactFieldType.WORK, parsed.phoneEntries[1].type)
        assertEquals("ул. Пушкина, 1, Казань, 420000, Россия", parsed.addresses.single().formatted)
    }

    @Test
    fun lineUnfoldingSupportsSpaceAndTabContinuations() {
        val raw = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:Алексей\r\n")
            append(" Волков\n")
            append("\tМладший\r\n")
            append("NOTE:Очень длинная\r\n")
            append("\tзаметка с\n")
            append(" переносами\r\n")
            append("END:VCARD\r\n")
        }

        val parsed = VCardParser.parse(raw.toByteArray(Charsets.UTF_8)).single()
        assertEquals("АлексейВолковМладший", parsed.displayName)
        assertEquals("Очень длиннаязаметка спереносами", parsed.note)
    }

    @Test
    fun structuredNameUsedAsFallbackWhenFormattedNameMissing() {
        val raw = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("N:Смирнов;Дмитрий;Олегович;Д-р;\r\n")
            append("TEL;TYPE=HOME:+79997778899\r\n")
            append("END:VCARD\r\n")
        }

        val parsed = VCardParser.parse(raw.toByteArray(Charsets.UTF_8)).single()
        assertEquals("Д-р Дмитрий Олегович Смирнов", parsed.displayName)
        assertEquals(ContactFieldType.HOME, parsed.phoneEntries.single().type)
    }

    @Test
    fun oversizedAndMalformedPhotosAreSkippedSafely() {
        val oversizedBytes = ByteArray(512 * 1024 + 128) { 0x2A }
        val oversizedBase64 = Base64.getEncoder().encodeToString(oversizedBytes)
        val raw = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:Фото Контакт\r\n")
            append("PHOTO;ENCODING=b;TYPE=JPEG:").append(oversizedBase64).append("\r\n")
            append("PHOTO;ENCODING=BASE64:!!!not-valid-base64!!!\r\n")
            append("TEL;TYPE=CELL:+79991110000\r\n")
            append("END:VCARD\r\n")
        }

        assertNull(VCardParser.parsePhotoSafely(oversizedBase64))
        assertNull(VCardParser.parsePhotoSafely("!!!not-valid-base64!!!"))

        val parsed = VCardParser.parse(raw.toByteArray(Charsets.UTF_8)).single()
        assertEquals("Фото Контакт", parsed.displayName)
        assertEquals(listOf("+79991110000"), parsed.phones)
    }

    @Test
    fun crlfInjectionInNoteAndFnIsNeutralized() {
        val contact = ContactRecord(
            id = 13L,
            displayName = "Иван\r\nTEL;TYPE=WORK:+70000000000\u0000",
            note = "Обычная заметка\r\nEND:VCARD\r\nBEGIN:VCARD\r\nFN:Внедрение\u0007"
        )

        val encoded = VCardSerializer.serialize(listOf(contact)).toString(Charsets.UTF_8)
        assertFalse(encoded.contains("\r\nTEL;TYPE=WORK:+70000000000"))
        assertFalse(encoded.contains("\r\nFN:Внедрение"))
        assertFalse(encoded.contains('\u0000'))
        assertFalse(encoded.contains('\u0007'))

        val parsedList = VCardParser.parse(encoded.toByteArray(Charsets.UTF_8))
        assertEquals(1, parsedList.size)
        val parsed = parsedList.single()
        assertTrue(parsed.phones.isEmpty())
        assertFalse(parsed.displayName.contains('\r'))
        assertFalse(parsed.displayName.contains('\n'))
        assertFalse(parsed.displayName.contains('\u0000'))
        assertFalse(parsed.note.contains('\u0007'))
        assertEquals("Обычная заметка\nEND:VCARD\nBEGIN:VCARD\nFN:Внедрение", parsed.note)
    }

    @Test
    fun longCyrillicNoteIsFoldedWithoutSplittingUtf8Characters() {
        val longNote = "Длинная заметка на русском языке ".repeat(6).trim()
        val contact = ContactRecord(id = 5L, displayName = "Тест Свертки", note = longNote)

        val encoded = VCardSerializer.serialize(listOf(contact)).toString(Charsets.UTF_8)
        assertTrue(encoded.contains("\r\n "))
        encoded.split("\r\n").forEach { physicalLine ->
            assertTrue(
                "Line exceeds 75 UTF-8 bytes: ${physicalLine.toByteArray(Charsets.UTF_8).size}",
                physicalLine.toByteArray(Charsets.UTF_8).size <= 75
            )
            assertFalse("Replacement char indicates split UTF-8", physicalLine.contains('\uFFFD'))
        }

        val parsed = VCardParser.parse(encoded.toByteArray(Charsets.UTF_8)).single()
        assertEquals(longNote, parsed.note)
    }

    @Test
    fun maxVCardBytesIs32MiB() {
        val expected = 32 * 1024 * 1024
        assertEquals(expected, VCardParser.MAX_VCARD_BYTES)
        assertEquals(expected, VCardSerializer.MAX_VCARD_BYTES)
    }

    @Test
    fun categoriesPreserveBothTagsAndGroupsAcrossRoundTrip() {
        val contact = ContactRecord(
            id = 21L,
            displayName = "Мария Лебедева",
            tags = setOf("важное"),
            groups = setOf("Семья", "Работа, отдел")
        )
        val expectedCategories = setOf("важное", "Семья", "Работа, отдел")

        listOf(VCardSerializer.VERSION_3_0, VCardSerializer.VERSION_4_0).forEach { version ->
            val encodedBytes = VCardSerializer.serialize(listOf(contact), version = version)
            val encodedText = encodedBytes.toString(Charsets.UTF_8)
            assertTrue(encodedText.contains("CATEGORIES:"))
            assertTrue(encodedText.contains("Работа\\, отдел"))

            val parsed = VCardParser.parse(encodedBytes).single()
            assertEquals(expectedCategories, parsed.tags)
            assertEquals(expectedCategories, parsed.groups)
        }

        val raw = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:Олег Орлов\r\n")
            append("CATEGORIES:Друзья,Коллеги\\, IT,VIP\r\n")
            append("END:VCARD\r\n")
        }
        val parsedRaw = VCardParser.parse(raw.toByteArray(Charsets.UTF_8)).single()
        assertEquals(setOf("Друзья", "Коллеги, IT", "VIP"), parsedRaw.tags)
        assertEquals(setOf("Друзья", "Коллеги, IT", "VIP"), parsedRaw.groups)
    }

    @Test
    fun filterDuplicatesReportsAccurateCountsAndRetainsOnlyNewPhotos() {
        val existing = listOf(
            ContactRecord(
                id = 100L,
                displayName = "Иван Петров",
                phones = listOf("+79991234567")
            )
        )
        val tinyPngBase64 = Base64.getEncoder().encodeToString(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        )
        val raw = buildString {
            // Card 1: matches existing contact by normalized phone
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:Иван Петров\r\n")
            append("TEL;TYPE=CELL:8 (999) 123-45-67\r\n")
            append("END:VCARD\r\n")
            // Card 2: new contact with valid photo
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:Ольга Новикова\r\n")
            append("TEL;TYPE=CELL:+79995556677\r\n")
            append("PHOTO;ENCODING=b;TYPE=PNG:").append(tinyPngBase64).append("\r\n")
            append("END:VCARD\r\n")
            // Card 3: duplicate within the same import batch
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:Ольга Новикова\r\n")
            append("TEL;TYPE=CELL:+79995556677\r\n")
            append("END:VCARD\r\n")
            // Card 4: empty card -> skippedCardCount
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("END:VCARD\r\n")
            // Card 5: new contact with invalid photo -> rejectedPhotoCount
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:Виктор Сидоров\r\n")
            append("TEL;TYPE=WORK:+79998889900\r\n")
            append("PHOTO;ENCODING=b;TYPE=JPEG:!!!invalid!!!\r\n")
            append("END:VCARD\r\n")
        }

        val parsed = VCardParser.parseWithPhotos(raw.toByteArray(Charsets.UTF_8))
        val plan = VCardParser.filterDuplicates(parsed, existing)

        assertEquals(4, parsed.contacts.size)
        assertEquals(1, parsed.skippedCards)
        assertEquals(1, parsed.rejectedPhotos)

        assertEquals(listOf("Ольга Новикова", "Виктор Сидоров"), plan.toInsert.map { it.displayName })
        assertEquals(2, plan.skippedDuplicateCount)
        assertEquals(1, plan.skippedCardCount)
        assertEquals(1, plan.rejectedPhotoCount)
        assertEquals(3, plan.totalSkippedCount)
        assertEquals(2, plan.photosByIndex.size)
        assertNotNull(plan.photosByIndex[0])
        assertNull(plan.photosByIndex[1])
    }
}
