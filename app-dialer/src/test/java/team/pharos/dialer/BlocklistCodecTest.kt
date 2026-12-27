package team.pharos.dialer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.dialer.data.BlocklistCodec
import team.pharos.dialer.telecom.BlockMatchType
import team.pharos.dialer.telecom.BlockRule

class BlocklistCodecTest {

    @Test
    fun roundTripJson_preservesFieldsCyrillicQuotesAndBackslashes() {
        val rules = listOf(
            BlockRule(
                id = 10L,
                pattern = "+79991234567",
                matchType = BlockMatchType.EXACT,
                label = "Спам \"Банк\" \\ отдел",
                isAllowlist = false
            ),
            BlockRule(
                id = 20L,
                pattern = "+7495",
                matchType = BlockMatchType.PREFIX,
                label = "Офис Москва",
                isAllowlist = true
            ),
            BlockRule(
                id = 30L,
                pattern = "+7999*00??",
                matchType = BlockMatchType.MASK,
                label = "",
                isAllowlist = false
            )
        )

        val encoded = BlocklistCodec.encodeJson(rules)
        assertTrue(encoded.contains("\\\"Банк\\\""))
        assertTrue(encoded.contains("\\\\"))

        val decoded = BlocklistCodec.decodeJson(encoded)
        assertEquals(rules.size, decoded.size)
        for (i in rules.indices) {
            assertEquals(0L, decoded[i].id)
            assertEquals(rules[i].pattern, decoded[i].pattern)
            assertEquals(rules[i].matchType, decoded[i].matchType)
            assertEquals(rules[i].label, decoded[i].label)
            assertEquals(rules[i].isAllowlist, decoded[i].isAllowlist)
        }
    }

    @Test
    fun encodeAndDecodeJson_emptyList() {
        assertEquals("[]", BlocklistCodec.encodeJson(emptyList()))
        assertTrue(BlocklistCodec.decodeJson("[]").isEmpty())
        assertTrue(BlocklistCodec.decodeJson("   \n\t  ").isEmpty())
    }

    @Test
    fun encodeJson_escapesControlCharacters_andDecodeStripsThem() {
        val rule = BlockRule(
            id = 1L,
            pattern = "+7999\t123\u00004567",
            matchType = BlockMatchType.EXACT,
            label = "Line1\nLine2\r\t\u0007\u001B",
            isAllowlist = false
        )

        val encoded = BlocklistCodec.encodeJson(listOf(rule))
        assertFalse(encoded.contains('\u0000'))
        assertFalse(encoded.contains('\u0007'))
        assertFalse(encoded.contains('\u001B'))
        assertTrue(encoded.contains("\\u0000"))
        assertTrue(encoded.contains("\\u0007"))
        assertTrue(encoded.contains("\\u001b"))
        assertTrue(encoded.contains("\\n"))
        assertTrue(encoded.contains("\\r"))
        assertTrue(encoded.contains("\\t"))

        val decoded = BlocklistCodec.decodeJson(encoded)
        assertEquals(1, decoded.size)
        assertEquals("+79991234567", decoded[0].pattern)
        assertEquals("Line1Line2", decoded[0].label)
    }

    @Test
    fun decodeJson_preservesAllowlistFlag() {
        val json = """
            [
              {"pattern": "+74950001122", "matchType": "EXACT", "label": "Allow", "isAllowlist": true},
              {"pattern": "+7495", "matchType": "PREFIX", "label": "Block", "isAllowlist": false},
              {"pattern": "+7812*", "matchType": "MASK"}
            ]
        """.trimIndent()

        val decoded = BlocklistCodec.decodeJson(json)
        assertEquals(3, decoded.size)
        assertTrue(decoded[0].isAllowlist)
        assertFalse(decoded[1].isAllowlist)
        assertFalse(decoded[2].isAllowlist)
        assertEquals("", decoded[2].label)
    }

    @Test
    fun decodeJson_skipsInvalidEntriesWithoutCrashing() {
        val overlong = "+7" + "9".repeat(BlocklistCodec.MAX_PATTERN_LENGTH)
        val json = """
            [
              {"pattern": "+79991112233", "matchType": "EXACT", "label": "Valid 1", "isAllowlist": false},
              "not-an-object",
              42,
              null,
              {"pattern": "", "matchType": "EXACT", "label": "Blank"},
              {"pattern": "$overlong", "matchType": "EXACT", "label": "Too long"},
              {"pattern": "+7999000", "matchType": "REGEX", "label": "Unsupported type"},
              {"pattern": "+7999000", "label": "Missing matchType"},
              {"matchType": "EXACT", "label": "Missing pattern"},
              {"pattern": "+7999000", "matchType": "EXACT", "isAllowlist": "yes"},
              {"pattern": "+7999", "matchType": "prefix", "label": "Valid 2", "extra": [1, {"a": true}]}
            ]
        """.trimIndent()

        val decoded = BlocklistCodec.decodeJson(json)
        assertEquals(2, decoded.size)
        assertEquals("+79991112233", decoded[0].pattern)
        assertEquals(BlockMatchType.EXACT, decoded[0].matchType)
        assertEquals("+7999", decoded[1].pattern)
        assertEquals(BlockMatchType.PREFIX, decoded[1].matchType)
    }

    @Test
    fun decodeJson_malformedInputsReturnEmptyList() {
        val samples = listOf(
            "",
            "{}",
            "not json",
            "[{\"pattern\": \"+7999\", \"matchType\": \"EXACT\"}",
            "[{\"pattern\": \"+7999\", \"matchType\": \"EXACT\"}] trailing",
            "[{\"pattern\": \"raw\u0001char\", \"matchType\": \"EXACT\"}]",
            "[{\"pattern\": \"bad\\xescape\", \"matchType\": \"EXACT\"}]",
            "[{\"pattern\": \"bad\\u12zz\", \"matchType\": \"EXACT\"}]",
            "[".repeat(32) + "]".repeat(32)
        )
        for (sample in samples) {
            assertTrue("Expected empty list for malformed sample: $sample", BlocklistCodec.decodeJson(sample).isEmpty())
        }
    }

    @Test
    fun decodeJson_rejectsOversizedUtf8Payload() {
        val asciiOversized = "[" + " ".repeat(BlocklistCodec.MAX_PAYLOAD_BYTES) + "]"
        assertTrue(BlocklistCodec.decodeJson(asciiOversized).isEmpty())

        // Each Cyrillic character encodes to 2 bytes in UTF-8; 530k chars > 1 MiB.
        val cyrillicLabel = "А".repeat(530_000)
        val utf8Oversized = """[{"pattern":"+79991234567","matchType":"EXACT","label":"$cyrillicLabel"}]"""
        assertTrue(utf8Oversized.length < BlocklistCodec.MAX_PAYLOAD_BYTES)
        assertTrue(BlocklistCodec.decodeJson(utf8Oversized).isEmpty())
    }

    @Test
    fun decodeJson_capsRuleCountAtMaxRules() {
        val rules = (1..(BlocklistCodec.MAX_RULES + 50)).map { index ->
            BlockRule(
                id = index.toLong(),
                pattern = "+7999%07d".format(index),
                matchType = BlockMatchType.EXACT
            )
        }
        val encoded = BlocklistCodec.encodeJson(rules)
        val decoded = BlocklistCodec.decodeJson(encoded)
        assertEquals(BlocklistCodec.MAX_RULES, decoded.size)
        assertEquals("+79990000001", decoded.first().pattern)
    }

    @Test
    fun decodePlainLines_ignoresCommentsBlanksAndDetectsWildcards() {
        val overlong = "+7" + "8".repeat(BlocklistCodec.MAX_PATTERN_LENGTH)
        val raw = """
            # Exported spam list
               # Indented comment

            +79991234567
            8 (495) 000-11-22
            +7999*42
            +799912300??
            $overlong
            +7812\u0000
        """.trimIndent().replace("\\u0000", "\u0000")

        val decoded = BlocklistCodec.decodePlainLines(raw)
        assertEquals(4, decoded.size)

        assertEquals("+79991234567", decoded[0].pattern)
        assertEquals(BlockMatchType.EXACT, decoded[0].matchType)
        assertFalse(decoded[0].isAllowlist)

        assertEquals("+74950001122", decoded[1].pattern)
        assertEquals(BlockMatchType.EXACT, decoded[1].matchType)

        assertEquals("+7999*42", decoded[2].pattern)
        assertEquals(BlockMatchType.MASK, decoded[2].matchType)

        assertEquals("+799912300??", decoded[3].pattern)
        assertEquals(BlockMatchType.MASK, decoded[3].matchType)
    }

    @Test
    fun decodePlainLines_rejectsOversizedPayloadAndCapsRules() {
        val oversized = "# " + "1".repeat(BlocklistCodec.MAX_PAYLOAD_BYTES)
        assertTrue(BlocklistCodec.decodePlainLines(oversized).isEmpty())

        val manyLines = (1..(BlocklistCodec.MAX_RULES + 25)).joinToString("\n") { "+7999%07d".format(it) }
        val decoded = BlocklistCodec.decodePlainLines(manyLines)
        assertEquals(BlocklistCodec.MAX_RULES, decoded.size)
    }

    @Test
    fun decodeJson_normalizesExactRussianAndShortServiceNumbers() {
        val json = """
            [
              {"pattern": "8 (999) 123-45-67", "matchType": "EXACT", "label": "RU trunk"},
              {"pattern": "+7 999 123-45-67", "matchType": "EXACT", "label": "RU e164"},
              {"pattern": "999-123-45-67", "matchType": "EXACT", "label": "RU national"},
              {"pattern": "900", "matchType": "EXACT", "label": "Service"}
            ]
        """.trimIndent()

        val decoded = BlocklistCodec.decodeJson(json)
        assertEquals(4, decoded.size)
        assertEquals("+79991234567", decoded[0].pattern)
        assertEquals("+79991234567", decoded[1].pattern)
        assertEquals("+79991234567", decoded[2].pattern)
        assertEquals("900", decoded[3].pattern)
    }

    @Test
    fun decodeJson_andPlainLines_rejectEmergencyNumbersAndWildcards() {
        val json = """
            [
              {"pattern": "112", "matchType": "EXACT", "label": "EU"},
              {"pattern": "911", "matchType": "EXACT", "label": "US"},
              {"pattern": "101", "matchType": "EXACT", "label": "Fire"},
              {"pattern": "102", "matchType": "EXACT", "label": "Police"},
              {"pattern": "103", "matchType": "EXACT", "label": "Ambulance"},
              {"pattern": "104", "matchType": "EXACT", "label": "Gas"},
              {"pattern": "999", "matchType": "EXACT", "label": "UK"},
              {"pattern": "000", "matchType": "EXACT", "label": "AU"},
              {"pattern": "1*", "matchType": "MASK", "label": "Wildcard 1"},
              {"pattern": "9??", "matchType": "MASK", "label": "Wildcard 9"},
              {"pattern": "11", "matchType": "PREFIX", "label": "Prefix 11"},
              {"pattern": "+79991112233", "matchType": "EXACT", "label": "Valid"}
            ]
        """.trimIndent()

        val decodedJson = BlocklistCodec.decodeJson(json)
        assertEquals(1, decodedJson.size)
        assertEquals("+79991112233", decodedJson[0].pattern)

        val plain = "112\n911\n1*\n9??\n900\n+79991112233"
        val decodedPlain = BlocklistCodec.decodePlainLines(plain)
        assertEquals(listOf("900", "+79991112233"), decodedPlain.map { it.pattern })
    }

    @Test
    fun decodeJson_rejectsGarbageAndFormulaLikePatterns() {
        val json = """
            [
              {"pattern": "hello", "matchType": "EXACT", "label": "Word"},
              {"pattern": "=SUM(A1:A2)", "matchType": "EXACT", "label": "Formula"},
              {"pattern": "+cmd|' /C calc'!A0", "matchType": "EXACT", "label": "DDE"},
              {"pattern": "@12345", "matchType": "EXACT", "label": "At formula"},
              {"pattern": "+7999abc4567", "matchType": "EXACT", "label": "Mixed"},
              {"pattern": "8495=1", "matchType": "PREFIX", "label": "Bad prefix"},
              {"pattern": "7+999", "matchType": "PREFIX", "label": "Mid plus"},
              {"pattern": "+7999*abc", "matchType": "MASK", "label": "Bad mask"},
              {"pattern": "+79991112233", "matchType": "EXACT", "label": "Safe"}
            ]
        """.trimIndent()

        val decoded = BlocklistCodec.decodeJson(json)
        assertEquals(1, decoded.size)
        assertEquals("+79991112233", decoded[0].pattern)
        assertEquals("Safe", decoded[0].label)
    }

    @Test
    fun decodeJson_stripsUtf8BomCapsLabelAndStaysIdempotent() {
        val longLabel = "A".repeat(BlocklistCodec.MAX_LABEL_LENGTH + 40)
        val jsonWithBom = "\uFEFF" + """
            [
              {"pattern": "8 (495) 000-11-22", "matchType": "EXACT", "label": "$longLabel", "isAllowlist": true},
              {"pattern": "+7812", "matchType": "PREFIX", "label": "=cmd|' /C calc'!A0", "isAllowlist": false},
              {"pattern": "+7999*42", "matchType": "MASK", "label": "Mask", "isAllowlist": false}
            ]
        """.trimIndent()

        val firstPass = BlocklistCodec.decodeJson(jsonWithBom)
        assertEquals(3, firstPass.size)
        assertEquals("+74950001122", firstPass[0].pattern)
        assertEquals(BlocklistCodec.MAX_LABEL_LENGTH, firstPass[0].label.length)
        assertEquals("=cmd|' /C calc'!A0", firstPass[1].label)

        val firstEncoded = BlocklistCodec.encodeJson(firstPass)
        val secondPass = BlocklistCodec.decodeJson(firstEncoded)
        val secondEncoded = BlocklistCodec.encodeJson(secondPass)

        assertEquals(firstPass, secondPass)
        assertEquals(firstEncoded, secondEncoded)
    }

    @Test
    fun decodePlainLines_stripsUtf8BomAndRejectsFormulaAndGarbageLines() {
        val raw = "\uFEFF" + """
            # header
            =1+1
            =SUM(A1:A2)
            +cmd|' /C calc'!A0
            @pharos
            not-a-phone-number
            DROP TABLE blocklist;
            8-916-555-01-99
            +7999*00??
            900
        """.trimIndent()

        val decoded = BlocklistCodec.decodePlainLines(raw)
        assertEquals(3, decoded.size)
        assertEquals("+79165550199", decoded[0].pattern)
        assertEquals(BlockMatchType.EXACT, decoded[0].matchType)
        assertEquals("+7999*00??", decoded[1].pattern)
        assertEquals(BlockMatchType.MASK, decoded[1].matchType)
        assertEquals("900", decoded[2].pattern)
        assertEquals(BlockMatchType.EXACT, decoded[2].matchType)
    }
}
