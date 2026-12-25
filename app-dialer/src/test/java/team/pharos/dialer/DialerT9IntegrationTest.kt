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
}
