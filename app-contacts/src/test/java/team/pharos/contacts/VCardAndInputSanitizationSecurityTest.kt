package team.pharos.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactRecord
import team.pharos.contacts.core.VCardParser
import team.pharos.contacts.core.VCardSerializer

class VCardAndInputSanitizationSecurityTest {
    @Test
    fun fieldsRoundTripAndAreEscaped() {
        val original = ContactRecord(
            id = 42,
            displayName = "Иван; Петров, \"дом\"",
            phones = listOf("+79991234567"),
            note = "Строка 1\nСтрока 2"
        )
        val encoded = VCardSerializer.serialize(listOf(original)).toString(Charsets.UTF_8)
        assertTrue(encoded.contains("Иван\\; Петров\\, \"дом\""))
        assertTrue(encoded.contains("Строка 1\\nСтрока 2"))
        val parsed = VCardParser.parse(encoded.toByteArray()).single()
        assertEquals(original.displayName, parsed.displayName)
        assertEquals(original.note, parsed.note)
    }

    @Test
    fun malformedLargePayloadIsRejected() {
        val huge = ByteArray(VCardParser.MAX_VCARD_BYTES + 1) { 'A'.code.toByte() }
        var rejected = false
        try {
            VCardParser.parse(huge)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }
}
