package team.pharos.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PhoneNormalizerTest {
    @Test fun normalizesRussianAndKazakhNumbers() {
        assertEquals("+79991234567", PhoneNormalizer.normalize("8 (999) 123-45-67"))
        assertEquals("+79991234567", PhoneNormalizer.normalize("+7-999-123-45-67"))
        assertEquals("+79991234567", PhoneNormalizer.normalize("9991234567"))
        assertEquals("+74951234567", PhoneNormalizer.normalize("495 123-45-67"))
        assertEquals("+78121234567", PhoneNormalizer.normalize("(812) 123 45 67"))
        assertEquals("+73831234567", PhoneNormalizer.normalize("3831234567"))
        assertEquals("+77011234567", PhoneNormalizer.normalize("8 (701) 123-45-67", "KZ"))
        assertEquals("+77011234567", PhoneNormalizer.normalize("7011234567", "KZ"))
        assertEquals("+79991234567", PhoneNormalizer.normalize("79991234567", "ru"))
    }

    @Test fun normalizesBelarusAndUkraineNumbers() {
        assertEquals("+375291234567", PhoneNormalizer.normalize("80 29 123-45-67", "BY"))
        assertEquals("+375291234567", PhoneNormalizer.normalize("291234567", "BY"))
        assertEquals("+375291234567", PhoneNormalizer.normalize("+375 (29) 123-45-67", "BY"))
        assertEquals("+380501234567", PhoneNormalizer.normalize("050 123 45 67", "UA"))
        assertEquals("+380501234567", PhoneNormalizer.normalize("501234567", "UA"))
        assertEquals("+380501234567", PhoneNormalizer.normalize("+380 (50) 123-45-67", "UA"))
    }

    @Test fun normalizesNorthAmericaNumbers() {
        assertEquals("+14155550199", PhoneNormalizer.normalize("(415) 555-0199", "US"))
        assertEquals("+14155550199", PhoneNormalizer.normalize("1-415-555-0199", "US"))
        assertEquals("+14165550199", PhoneNormalizer.normalize("416.555.0199", "CA"))
        assertEquals("+14155550199", PhoneNormalizer.normalize("+1 415 555 0199"))
    }

    @Test fun normalizesMajorEuropeanNumbersAndExitPrefixes() {
        assertEquals("+442079460958", PhoneNormalizer.normalize("020 7946 0958", "GB"))
        assertEquals("+4930901820", PhoneNormalizer.normalize("030 901820", "DE"))
        assertEquals("+33142685300", PhoneNormalizer.normalize("01 42 68 53 00", "FR"))
        assertEquals("+390612345678", PhoneNormalizer.normalize("06 1234 5678", "IT"))
        assertEquals("+393201234567", PhoneNormalizer.normalize("320 123 4567", "IT"))
        assertEquals("+34912345678", PhoneNormalizer.normalize("912 345 678", "ES"))
        assertEquals("+48501234567", PhoneNormalizer.normalize("501 234 567", "PL"))
        assertEquals("+31201234567", PhoneNormalizer.normalize("020 123 4567", "NL"))
        assertEquals("+41441234567", PhoneNormalizer.normalize("044 123 45 67", "CH"))
        assertEquals("+43158800", PhoneNormalizer.normalize("01 588 00", "AT"))
        assertEquals("+46812345678", PhoneNormalizer.normalize("08 123 456 78", "SE"))
        assertEquals("+4721234567", PhoneNormalizer.normalize("21 23 45 67", "NO"))
        assertEquals("+35891234567", PhoneNormalizer.normalize("09 123 4567", "FI"))
        assertEquals("+442079460958", PhoneNormalizer.normalize("0044 20 7946 0958"))
        assertEquals("+4930901820", PhoneNormalizer.normalize("810 49 30 901820", "RU"))
    }

    @Test fun stripsAndExtractsExtensions() {
        val cases = listOf(
            "+7 (999) 123-45-67 ext 123" to "123",
            "+7 (999) 123-45-67 ext. 45" to "45",
            "+7 (999) 123-45-67 доб 78" to "78",
            "+7 (999) 123-45-67 доб. 901" to "901",
            "+7 (999) 123-45-67 ДОБ. 32" to "32",
            "+7 (999) 123-45-67 (доб. 14)" to "14",
            "+7 999 123-45-67 x99" to "99",
            "+79991234567x7" to "7",
            "+79991234567 #42" to "42",
            "+79991234567;ext=55" to "55",
            "+79991234567;56" to "56",
            "+79991234567,,19" to "19"
        )
        cases.forEach { (raw, expectedExt) ->
            assertEquals("normalize($raw)", "+79991234567", PhoneNormalizer.normalize(raw))
            assertEquals("extractExtension($raw)", expectedExt, PhoneNormalizer.extractExtension(raw))
            assertFalse("stripExtension($raw) should be shorter than raw", PhoneNormalizer.stripExtension(raw).length >= raw.length)
        }
        assertNull(PhoneNormalizer.extractExtension("+7 999 123-45-67"))
        assertEquals("+7 999 123-45-67", PhoneNormalizer.stripExtension("+7 999 123-45-67"))
        assertEquals("*100#", PhoneNormalizer.stripExtension("*100#"))
        assertNull(PhoneNormalizer.extractExtension("*100#"))
    }

    @Test fun preservesEmergencyShortAndUssdCodes() {
        val codes = listOf("112", "911", "101", "102", "103", "104", "900", "0611", "*100#", "#31#", "*#06#")
        codes.forEach { code ->
            assertTrue("isShortOrServiceCode($code)", PhoneNormalizer.isShortOrServiceCode(code))
            assertNull("normalize($code) must be null", PhoneNormalizer.normalize(code))
            assertEquals("canonicalDialString($code)", code, PhoneNormalizer.canonicalDialString(code))
            assertEquals("format($code)", code, PhoneNormalizer.format(code))
            assertNull("canonicalComparisonKey($code)", PhoneNormalizer.canonicalComparisonKey(code))
        }
        assertFalse(PhoneNormalizer.isShortOrServiceCode("+79991234567"))
        assertFalse(PhoneNormalizer.isShortOrServiceCode("+900"))
        assertFalse(PhoneNormalizer.isShortOrServiceCode(""))
        assertFalse(PhoneNormalizer.isShortOrServiceCode("abc"))
        assertEquals("+79991234567,123", PhoneNormalizer.canonicalDialString("8 (999) 123-45-67 ext. 123"))
        assertEquals("0611", PhoneNormalizer.canonicalDialString("06 11"))
    }

    @Test fun formatsInternationalNumbersCleanly() {
        assertEquals("+7 (999) 123-45-67", PhoneNormalizer.format("+79991234567"))
        assertEquals("+7 (999) 123-45-67", PhoneNormalizer.format("89991234567"))
        assertEquals("+1 (415) 555-0199", PhoneNormalizer.format("+14155550199"))
        assertEquals("+375 (29) 123-45-67", PhoneNormalizer.format("+375291234567"))
        assertEquals("+380 (50) 123-45-67", PhoneNormalizer.format("+380501234567"))
        assertEquals("+44 20 7946 0958", PhoneNormalizer.format("+442079460958"))
        assertEquals("+49 30 901820", PhoneNormalizer.format("+4930901820"))
        assertEquals("+33 1 42 68 53 00", PhoneNormalizer.format("+33142685300"))
        assertEquals("+7 (999) 123-45-67 ext. 42", PhoneNormalizer.format("8 (999) 123-45-67 доб. 42"))
        assertEquals("+998 901 234 567", PhoneNormalizer.format("+998901234567"))
        assertEquals("", PhoneNormalizer.format("   "))
    }

    @Test fun handlesMalformedInputsAndComparisonKeys() {
        assertNull(PhoneNormalizer.normalize(""))
        assertNull(PhoneNormalizer.normalize("   "))
        assertNull(PhoneNormalizer.normalize("not-a-phone"))
        assertNull(PhoneNormalizer.normalize("fax 89991234567"))
        assertNull(PhoneNormalizer.normalize("+0123456789"))
        assertNull(PhoneNormalizer.normalize("123+4567890"))
        assertNull(PhoneNormalizer.normalize("1234567890123456"))

        assertEquals("9991234567", PhoneNormalizer.suffix10("8 (999) 123-45-67"))
        assertEquals("89991234567", PhoneNormalizer.searchableDigits("8 (999) 123-45-67"))
        assertEquals("+79991234567", PhoneNormalizer.canonicalComparisonKey("8 (999) 123-45-67"))
        assertEquals("7890123456", PhoneNormalizer.canonicalComparisonKey("1234567890123456"))
        assertNull(PhoneNormalizer.canonicalComparisonKey("12345"))
    }

    @Test fun normalizesLowercaseRegionsWithTurkishDefaultLocale() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            assertEquals("+35891234567", PhoneNormalizer.normalize("09 123 4567", "fi"))
            assertEquals("+390612345678", PhoneNormalizer.normalize("06 1234 5678", "it"))
            assertEquals("+393201234567", PhoneNormalizer.normalize("320 123 4567", "it"))
            assertEquals("+35891234567", PhoneNormalizer.canonicalDialString("09 123 4567", "fi"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test fun supportLinksContainsAllOfficialHandles() {
        assertEquals("https://app.lava.top/pharosteam", SupportLinks.DONATION_URL)
        assertEquals(
            listOf("@team-ph4r0s", "@Johnny-Wickky", "@ph4r0s-team", "@bezpaniki-arch", "@ghostoftheeleven"),
            SupportLinks.TEAM_HANDLES
        )
    }
}
