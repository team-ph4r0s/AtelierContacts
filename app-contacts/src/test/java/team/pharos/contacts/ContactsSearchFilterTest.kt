package team.pharos.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactAccountInfo
import team.pharos.common.ContactRecord
import team.pharos.common.NameAndNoteNormalizer
import team.pharos.contacts.ui.ContactFilter
import team.pharos.contacts.ui.ContactsHighlightRange
import team.pharos.contacts.ui.ContactsSearchFilter

class ContactsSearchFilterTest {

    @Test
    fun emptyQueryGroupsCyrillicBeforeLatinBeforeHash() {
        val contacts = listOf(
            ContactRecord(id = 1L, displayName = "123 Service", phones = listOf("+79990000001")),
            ContactRecord(id = 2L, displayName = "Zoe Miller", phones = listOf("+79990000002")),
            ContactRecord(id = 3L, displayName = "Alice Brown", phones = listOf("+79990000003")),
            ContactRecord(id = 4L, displayName = "Яна Орлова", phones = listOf("+79990000004")),
            ContactRecord(id = 5L, displayName = "Ёж Лесной", phones = listOf("+79990000005")),
            ContactRecord(id = 6L, displayName = "Борис Абрамов", phones = listOf("+79990000006")),
            ContactRecord(id = 7L, displayName = "Анна Яковлева", phones = listOf("+79990000007"))
        )

        val sections = ContactsSearchFilter.buildSections(
            contacts = contacts,
            query = "",
            filter = ContactFilter.ALL
        )

        assertEquals(listOf("А", "Б", "Е", "Я", "A", "Z", "#"), sections.map { it.key })
        assertEquals(listOf("Анна Яковлева"), sections[0].items.map { it.contact.displayName })
        assertEquals(listOf("Alice Brown"), sections[4].items.map { it.contact.displayName })
        assertEquals(listOf("123 Service"), sections[6].items.map { it.contact.displayName })
    }

    @Test
    fun sortByLastNamePlacesYakovlevaAfterAbramov() {
        val contacts = listOf(
            ContactRecord(id = 1L, displayName = "Анна Яковлева", phones = listOf("+79991112233")),
            ContactRecord(id = 2L, displayName = "Борис Абрамов", phones = listOf("+79991112244"))
        )

        val sections = ContactsSearchFilter.buildSections(
            contacts = contacts,
            query = "",
            filter = ContactFilter.ALL,
            sortByLastName = true
        )

        assertEquals(listOf("А", "Я"), sections.map { it.key })
        val flattened = sections.flatMap { section -> section.items.map { it.contact.displayName } }
        assertEquals(listOf("Борис Абрамов", "Анна Яковлева"), flattened)
    }

    @Test
    fun transliteratedQueryMatchesCyrillicContact() {
        val contact = ContactRecord(
            id = 1L,
            displayName = "Иван Петров",
            phones = listOf("+79991234567")
        )
        val other = ContactRecord(
            id = 2L,
            displayName = "Ольга Сидорова",
            phones = listOf("+79997654321")
        )

        val sections = ContactsSearchFilter.buildSections(
            contacts = listOf(contact, other),
            query = "ivan",
            filter = ContactFilter.ALL
        )

        val items = sections.flatMap { it.items }
        assertEquals(listOf("Иван Петров"), items.map { it.contact.displayName })
        assertTrue(items.single().nameMatches.isNotEmpty())
        assertEquals(ContactsHighlightRange(0, 4), items.single().nameMatches.first())
    }

    @Test
    fun keyboardLayoutSwapQueryMatchesCyrillicContact() {
        assertEquals("иван", NameAndNoteNormalizer.swapKeyboardLayout("bdfy"))

        val contact = ContactRecord(
            id = 1L,
            displayName = "Иван Петров",
            phones = listOf("+79991234567")
        )
        val other = ContactRecord(
            id = 2L,
            displayName = "Мария Смирнова",
            phones = listOf("+79990001122")
        )

        val sections = ContactsSearchFilter.buildSections(
            contacts = listOf(contact, other),
            query = "bdfy",
            filter = ContactFilter.ALL
        )

        val items = sections.flatMap { it.items }
        assertEquals(listOf("Иван Петров"), items.map { it.contact.displayName })
        assertEquals(listOf(ContactsHighlightRange(0, 4)), items.single().nameMatches)
    }

    @Test
    fun phoneQueryMatchesFormattedNumber() {
        val contact = ContactRecord(
            id = 1L,
            displayName = "Иван Петров",
            phones = listOf("8 (999) 123-45-67")
        )
        val other = ContactRecord(
            id = 2L,
            displayName = "Елена Волкова",
            phones = listOf("+7 (901) 555-00-11")
        )

        val sections = ContactsSearchFilter.buildSections(
            contacts = listOf(contact, other),
            query = "999123",
            filter = ContactFilter.ALL
        )

        val items = sections.flatMap { it.items }
        assertEquals(listOf("Иван Петров"), items.map { it.contact.displayName })
        assertEquals(listOf(ContactsHighlightRange(3, 11)), items.single().phoneMatches)
    }

    @Test
    fun filterChipsFilterFavoritesGroupsAccountsAndNeedsAttention() {
        val workAccount = ContactAccountInfo(name = "user@example.org", type = "org.pharos.sync")
        val personalAccount = ContactAccountInfo(name = "phone", type = "local")

        val cleanFavorite = ContactRecord(
            id = 1L,
            displayName = "Иван Петров",
            phones = listOf("+79991234567"),
            favorite = true,
            groups = setOf("Семья"),
            accountName = personalAccount.name,
            accountType = personalAccount.type
        )
        val workContact = ContactRecord(
            id = 2L,
            displayName = "Олег Соколов",
            phones = listOf("+79991112233"),
            favorite = false,
            groups = setOf("Работа"),
            accountName = workAccount.name,
            accountType = workAccount.type
        )
        val unnamedContact = ContactRecord(
            id = 3L,
            displayName = "Без имени",
            phones = listOf("+79990001122")
        )
        val noReachability = ContactRecord(
            id = 4L,
            displayName = "Анна Ким"
        )
        val unnormalizedPhone = ContactRecord(
            id = 5L,
            displayName = "Павел Громов",
            phones = listOf("8 (999) 222-33-44")
        )
        val roleInName = ContactRecord(
            id = 6L,
            displayName = "Дмитрий сантехник",
            phones = listOf("+79993334455")
        )

        val all = listOf(
            cleanFavorite,
            workContact,
            unnamedContact,
            noReachability,
            unnormalizedPhone,
            roleInName
        )

        val favorites = ContactsSearchFilter.buildSections(all, "", ContactFilter.FAVORITES)
            .flatMap { it.items }.map { it.contact.id }
        assertEquals(listOf(1L), favorites)

        val group = ContactsSearchFilter.buildSections(
            contacts = all,
            query = "",
            filter = ContactFilter.GROUP,
            selectedGroupTitle = "семья"
        ).flatMap { it.items }.map { it.contact.id }
        assertEquals(listOf(1L), group)

        val account = ContactsSearchFilter.buildSections(
            contacts = all,
            query = "",
            filter = ContactFilter.ACCOUNT,
            selectedAccountKey = ContactsSearchFilter.accountKey(workAccount)
        ).flatMap { it.items }.map { it.contact.id }
        assertEquals(listOf(2L), account)

        val attention = ContactsSearchFilter.buildSections(all, "", ContactFilter.NEEDS_ATTENTION)
            .flatMap { it.items }.map { it.contact.id }.toSet()
        assertEquals(setOf(3L, 4L, 5L, 6L), attention)
        assertFalse(ContactsSearchFilter.needsAttention(cleanFavorite))
        assertFalse(ContactsSearchFilter.needsAttention(workContact))
    }

    @Test
    fun highlightRangesMatchDirectSubstring() {
        val ranges = ContactsSearchFilter.findMatchRanges("Иван Петров", "пет")
        assertEquals(listOf(ContactsHighlightRange(5, 8)), ranges)
        assertEquals("Пет", "Иван Петров".substring(ranges.single().start, ranges.single().endExclusive))
    }

    @Test
    fun sortByLastNameHandlesRussianThreeWordFioAndTwoWordName() {
        val contacts = listOf(
            ContactRecord(id = 1L, displayName = "Иванов Иван Иванович", phones = listOf("+79991112201")),
            ContactRecord(id = 2L, displayName = "Иван Иванов", phones = listOf("+79991112202")),
            ContactRecord(id = 3L, displayName = "Анна Петровна Соколова", phones = listOf("+79991112203")),
            ContactRecord(id = 4L, displayName = "Смирнова Елена Сергеевна", phones = listOf("+79991112204")),
            ContactRecord(id = 5L, displayName = "Ёлкина Анна Ильинична", phones = listOf("+79991112205")),
            ContactRecord(id = 6L, displayName = "Иван Абрамов", phones = listOf("+79991112206"))
        )

        assertEquals("И", ContactsSearchFilter.sectionKey("Иванов Иван Иванович", sortByLastName = true))
        assertEquals("И", ContactsSearchFilter.sectionKey("Иван Иванов", sortByLastName = true))
        assertEquals("С", ContactsSearchFilter.sectionKey("Анна Петровна Соколова", sortByLastName = true))
        assertEquals("С", ContactsSearchFilter.sectionKey("Смирнова Елена Сергеевна", sortByLastName = true))
        assertEquals("Е", ContactsSearchFilter.sectionKey("Ёлкина Анна Ильинична", sortByLastName = true))

        val sections = ContactsSearchFilter.buildSections(
            contacts = contacts,
            query = "",
            filter = ContactFilter.ALL,
            sortByLastName = true
        )

        assertEquals(listOf("А", "Е", "И", "С"), sections.map { it.key })
        assertEquals(
            listOf("Иван Иванов", "Иванов Иван Иванович"),
            sections[2].items.map { it.contact.displayName }
        )
        assertEquals(
            listOf("Смирнова Елена Сергеевна", "Анна Петровна Соколова"),
            sections[3].items.map { it.contact.displayName }
        )
    }

    @Test
    fun sortByLastNamePreservesFirstNameOrderingWhenDisabled() {
        val contacts = listOf(
            ContactRecord(id = 1L, displayName = "Иванов Иван Иванович", phones = listOf("+79991112201")),
            ContactRecord(id = 2L, displayName = "Иван Иванов", phones = listOf("+79991112202")),
            ContactRecord(id = 3L, displayName = "Анна Петровна Соколова", phones = listOf("+79991112203"))
        )

        val sections = ContactsSearchFilter.buildSections(
            contacts = contacts,
            query = "",
            filter = ContactFilter.ALL,
            sortByLastName = false
        )

        assertEquals(listOf("А", "И"), sections.map { it.key })
        assertEquals(
            listOf("Иван Иванов", "Иванов Иван Иванович"),
            sections[1].items.map { it.contact.displayName }
        )
    }
}
