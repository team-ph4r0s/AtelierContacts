package team.pharos.dialer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.T9Matcher
import team.pharos.dialer.data.DialerContactInfo
import team.pharos.dialer.ui.DialerT9Engine

class DialerT9IntegrationTest {

    private val sampleContacts = listOf(
        DialerContactInfo(
            contactId = 1L,
            displayName = "Иван Петров",
            phones = listOf("+7 (900) 111-22-33")
        ),
        DialerContactInfo(
            contactId = 2L,
            displayName = "Maria Orlova",
            phones = listOf("+1 (555) 204-88-10")
        ),
        DialerContactInfo(
            contactId = 3L,
            displayName = "Дмитрий Соколов",
            phones = listOf("8 (999) 123-45-67")
        ),
        DialerContactInfo(
            contactId = 4L,
            displayName = "Иван",
            phones = listOf("+7 (916) 555-00-01")
        ),
        DialerContactInfo(
            contactId = 5L,
            displayName = "Сергей Волков",
            phones = listOf("+7 (912) 422-50-00")
        )
    )

    @Test
    fun cyrillicT9Query_matchesIvanPetrov() {
        val ivanDigits = T9Matcher.toDigits("Иван")
        assertEquals("4225", ivanDigits)

        val results = DialerT9Engine.matchContacts(
            query = "4225",
            contacts = listOf(sampleContacts[0])
        )

        assertEquals(1, results.size)
        val match = results.first()
        assertEquals(1L, match.contact.contactId)
        assertEquals("+7 (900) 111-22-33", match.matchedPhone)
        assertEquals(listOf(0..3), match.highlightRanges)
        assertTrue(match.score > 0)
    }

    @Test
    fun latinT9Query_matchesMariaOrlova() {
        assertEquals("62742", T9Matcher.toDigits("Maria"))

        val results = DialerT9Engine.matchContacts(
            query = "6274",
            contacts = sampleContacts
        )

        assertEquals(1, results.size)
        val match = results.first()
        assertEquals(2L, match.contact.contactId)
        assertEquals("Maria Orlova", match.contact.displayName)
        assertEquals("+1 (555) 204-88-10", match.matchedPhone)
        assertEquals(listOf(0..3), match.highlightRanges)
    }

    @Test
    fun phoneDigits_matchesFormattedRussianNumber() {
        val results = DialerT9Engine.matchContacts(
            query = "999123",
            contacts = sampleContacts
        )

        assertEquals(1, results.size)
        val match = results.first()
        assertEquals(3L, match.contact.contactId)
        assertEquals("8 (999) 123-45-67", match.matchedPhone)
        assertTrue(match.highlightRanges.isEmpty())
    }

    @Test
    fun ranking_exactNamePrefixOutranksSubstringPhoneMatch() {
        val results = DialerT9Engine.matchContacts(
            query = "4225",
            contacts = listOf(
                sampleContacts[4], // phone substring match: +7 (912) 422-50-00
                sampleContacts[0], // name prefix match: Иван Петров
                sampleContacts[3]  // exact name match: Иван
            )
        )

        assertEquals(listOf(4L, 1L, 5L), results.map { it.contact.contactId })
        assertTrue(results[0].score > results[1].score)
        assertTrue(results[1].score > results[2].score)
    }

    @Test
    fun emptyQueryReturnsEmptyList_andLimitIsRespected() {
        assertTrue(DialerT9Engine.matchContacts("", sampleContacts).isEmpty())
        assertTrue(DialerT9Engine.matchContacts("   ", sampleContacts).isEmpty())

        val manyIvans = (1L..5L).map { id ->
            DialerContactInfo(
                contactId = id,
                displayName = "Иван $id",
                phones = listOf("+7900000000$id")
            )
        }

        val limited = DialerT9Engine.matchContacts(
            query = "4225",
            contacts = manyIvans,
            limit = 2
        )
        assertEquals(2, limited.size)
        assertTrue(DialerT9Engine.matchContacts("4225", manyIvans, limit = 0).isEmpty())
    }

    @Test
    fun ruPrefixQuery_matchesNormalizedPlusSevenAndEightNumbers() {
        val byTrunkPrefix = DialerT9Engine.matchContacts(
            query = "8900",
            contacts = sampleContacts
        )
        assertEquals(listOf(1L), byTrunkPrefix.map { it.contact.contactId })
        assertEquals("+7 (900) 111-22-33", byTrunkPrefix.first().matchedPhone)

        val byCountryPrefix = DialerT9Engine.matchContacts(
            query = "7999",
            contacts = sampleContacts
        )
        assertEquals(listOf(3L), byCountryPrefix.map { it.contact.contactId })
        assertEquals("8 (999) 123-45-67", byCountryPrefix.first().matchedPhone)

        val byPlusPrefix = DialerT9Engine.matchContacts(
            query = "+7999",
            contacts = sampleContacts
        )
        assertEquals(listOf(3L), byPlusPrefix.map { it.contact.contactId })

        val byExactRuEquivalent = DialerT9Engine.matchContacts(
            query = "89001112233",
            contacts = sampleContacts
        )
        assertEquals(listOf(1L), byExactRuEquivalent.map { it.contact.contactId })

        // Leading +8 must not rewrite to +7 for a +7 contact.
        val invalidPlusEight = DialerT9Engine.matchContacts(
            query = "+8900",
            contacts = listOf(sampleContacts[0])
        )
        assertTrue(invalidPlusEight.isEmpty())
    }

    @Test
    fun cyrillicT9Query_matchesSecondWordInitialsAndYoLetter() {
        assertEquals("73356", T9Matcher.toDigits("Фёдор"))
        assertEquals("536652", T9Matcher.toDigits("Петров"))
        assertEquals("6545452", T9Matcher.toDigits("Соколов"))

        val bySurname = DialerT9Engine.matchContacts(
            query = "6545",
            contacts = sampleContacts
        )
        assertEquals(listOf(3L), bySurname.map { it.contact.contactId })

        val byInitials = DialerT9Engine.matchContacts(
            query = "45",
            contacts = listOf(sampleContacts[0])
        )
        assertEquals(listOf(1L), byInitials.map { it.contact.contactId })
        assertEquals(listOf(0..0, 5..5), byInitials.first().highlightRanges)
    }

    @Test
    fun latinT9Query_matchesSecondWordAndOrganizationFallback() {
        val withOrg = sampleContacts + DialerContactInfo(
            contactId = 6L,
            displayName = "Alex Kim",
            phones = listOf("+7 (901) 222-33-44"),
            organization = "Pharos Labs"
        )

        val bySecondWord = DialerT9Engine.matchContacts(
            query = "675682",
            contacts = withOrg
        )
        assertEquals(listOf(2L), bySecondWord.map { it.contact.contactId })

        val byOrg = DialerT9Engine.matchContacts(
            query = "pharos",
            contacts = withOrg
        )
        assertEquals(listOf(6L), byOrg.map { it.contact.contactId })
    }

    @Test
    fun multiPhoneContact_selectsMatchingPhoneForRuPrefix() {
        val multiPhone = DialerContactInfo(
            contactId = 10L,
            displayName = "Олег Тест",
            phones = listOf("+7 (495) 111-22-33", "+7 (903) 777-88-99")
        )

        val results = DialerT9Engine.matchContacts(
            query = "8903",
            contacts = listOf(multiPhone)
        )
        assertEquals(1, results.size)
        assertEquals("+7 (903) 777-88-99", results.first().matchedPhone)
    }
}
