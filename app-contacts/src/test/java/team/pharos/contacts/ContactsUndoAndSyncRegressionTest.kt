package team.pharos.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PostalAddressEntry
import team.pharos.contacts.data.ContactSyncAdapter
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFieldValue

class ContactsUndoAndSyncRegressionTest {

    @Test
    fun resolveStableEntityIdUsesLookupKeyAcrossDifferentLocalIds() {
        val deviceA = ContactRecord(
            id = 11L,
            displayName = "Иван Петров",
            phones = listOf("+79991234567"),
            lookupKey = "0r12-ABCD"
        )
        val deviceB = ContactRecord(
            id = 999L,
            displayName = "Иван Петров (Рабочий)",
            phones = listOf("+79990001122"),
            lookupKey = "  0r12-ABCD  "
        )
        val otherContact = ContactRecord(
            id = 11L,
            displayName = "Иван Петров",
            phones = listOf("+79991234567"),
            lookupKey = "0r12-OTHER"
        )

        val idA = ContactSyncAdapter.resolveStableEntityId(deviceA)
        val idB = ContactSyncAdapter.resolveStableEntityId(deviceB)
        val idOther = ContactSyncAdapter.resolveStableEntityId(otherContact)

        assertTrue(idA.startsWith("lk:"))
        assertEquals(35, idA.length)
        assertEquals(idA, idB)
        assertNotEquals(idA, idOther)
    }

    @Test
    fun resolveStableEntityIdUsesNormalizedContentWhenLookupKeyMissing() {
        val deviceA = ContactRecord(
            id = 1L,
            displayName = "  Иван Петров ",
            phones = listOf("8 (999) 123-45-67", "+7 495 555-01-02"),
            emails = listOf("Ivan@Example.COM", "a@example.org"),
            lookupKey = null
        )
        val deviceB = ContactRecord(
            id = 500L,
            displayName = "иван петров",
            phoneEntries = listOf(
                PhoneEntry("+74955550102", ContactFieldType.WORK),
                PhoneEntry("+79991234567", ContactFieldType.MOBILE)
            ),
            emailEntries = listOf(
                EmailEntry("a@example.org", ContactFieldType.WORK),
                EmailEntry("ivan@example.com", ContactFieldType.HOME)
            ),
            lookupKey = "   "
        )

        val idA = ContactSyncAdapter.resolveStableEntityId(deviceA)
        val idB = ContactSyncAdapter.resolveStableEntityId(deviceB)

        assertTrue(idA.startsWith("uid:"))
        assertEquals(36, idA.length)
        assertEquals(idA, idB)
    }

    @Test
    fun resolveStableEntityIdFallsBackToLocalIdOnlyWhenContactIsEmpty() {
        val positiveLocal = ContactRecord(id = 42L, displayName = "   ")
        val unsavedLocal = ContactRecord(id = 0L, displayName = "")

        assertEquals("local-42", ContactSyncAdapter.resolveStableEntityId(positiveLocal, fallbackIndex = 7))
        assertEquals("local-7", ContactSyncAdapter.resolveStableEntityId(unsavedLocal, fallbackIndex = 7))
    }

    @Test
    fun fromSyncEntityPreservesExistingLocalMetadataAndId() {
        val existingLocal = ContactRecord(
            id = 42L,
            displayName = "Старое имя",
            phones = listOf("+79991112233"),
            rawContactId = 1001L,
            lookupKey = "0r42-LOCAL",
            accountName = "user@example.org",
            accountType = "org.pharos.sync",
            photoUri = "content://com.android.contacts/contacts/42/photo",
            ringtoneUri = "content://settings/system/ringtone"
        )
        val remoteUpdated = ContactRecord(
            id = 9001L,
            displayName = "Елена Соколова",
            phones = listOf("+79991234567", "+74955550102"),
            emails = listOf("elena@example.org"),
            note = "Обновленная заметка\nстрока \"2\" \\ тест",
            organization = "Северный Маяк",
            title = "Инженер",
            birthday = "1991-04-12",
            favorite = true,
            tags = setOf("важное", "работа"),
            groups = setOf("Коллеги", "Семья"),
            addresses = listOf(
                PostalAddressEntry("ул. Ленина, 10, Москва", ContactFieldType.HOME, label = "Квартира"),
                PostalAddressEntry("пр. Мира, 25", ContactFieldType.WORK)
            ),
            websites = listOf("https://example.org")
        )

        val stableId = ContactSyncAdapter.resolveStableEntityId(existingLocal)
        val entity = ContactSyncAdapter.toSyncEntity(
            contact = remoteUpdated,
            hlc = "100-1-devA",
            entityId = stableId
        )
        val merged = ContactSyncAdapter.fromSyncEntity(
            entity = entity,
            fallbackId = 999L,
            existingLocal = existingLocal
        )

        assertNotNull(merged)
        requireNotNull(merged)
        assertEquals(42L, merged.id)
        assertEquals(1001L, merged.rawContactId)
        assertEquals("0r42-LOCAL", merged.lookupKey)
        assertEquals("user@example.org", merged.accountName)
        assertEquals("org.pharos.sync", merged.accountType)
        assertEquals("content://com.android.contacts/contacts/42/photo", merged.photoUri)
        assertEquals("content://settings/system/ringtone", merged.ringtoneUri)

        assertEquals(remoteUpdated.displayName, merged.displayName)
        assertEquals(remoteUpdated.phones, merged.phones)
        assertEquals(remoteUpdated.emails, merged.emails)
        assertEquals(remoteUpdated.note, merged.note)
        assertEquals(remoteUpdated.organization, merged.organization)
        assertEquals(remoteUpdated.title, merged.title)
        assertEquals(remoteUpdated.birthday, merged.birthday)
        assertEquals(remoteUpdated.favorite, merged.favorite)
        assertEquals(remoteUpdated.tags, merged.tags)
        assertEquals(remoteUpdated.groups, merged.groups)
        assertEquals(remoteUpdated.addresses, merged.addresses)
        assertEquals(remoteUpdated.websites, merged.websites)
    }

    @Test
    fun fromSyncEntityHandlesFallbackIdDeletedEntitiesAndDeletedBirthday() {
        val baseContact = ContactRecord(
            id = 5L,
            displayName = "Анна Ким",
            birthday = null
        )
        val hashedEntity = ContactSyncAdapter.toSyncEntity(
            contact = baseContact,
            hlc = "101-1-devA",
            entityId = "uid:0123456789abcdef0123456789abcdef"
        )
        val restoredWithFallback = ContactSyncAdapter.fromSyncEntity(hashedEntity, fallbackId = 77L)
        assertNotNull(restoredWithFallback)
        assertEquals(77L, restoredWithFallback?.id)
        assertNull(restoredWithFallback?.birthday)

        val numericEntity = hashedEntity.copy(entityId = "123")
        assertEquals(123L, ContactSyncAdapter.fromSyncEntity(numericEntity, fallbackId = 77L)?.id)

        val deletedEntity = hashedEntity.copy(deleted = true)
        assertNull(ContactSyncAdapter.fromSyncEntity(deletedEntity))

        val wrongTypeEntity = SyncEntity(
            entityId = "123",
            entityType = "note",
            fields = mapOf(ContactSyncAdapter.FIELD_DISPLAY_NAME to SyncFieldValue("Note", "1-0-a")),
            updatedHlc = "1-0-a"
        )
        assertNull(ContactSyncAdapter.fromSyncEntity(wrongTypeEntity))
    }
}
