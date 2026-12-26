package team.pharos.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class T9AndNormalizerTest {

    // --- T9 keypad mapping tests ---

    @Test fun toDigitsMapsLatinKeypad() {
        assertEquals("22233344455566677778889999", T9Matcher.toDigits("ABCDEFGHIJKLMNOPQRSTUVWXYZ"))
        assertEquals("4826", T9Matcher.toDigits("Ivan"))
        assertEquals("738768", T9Matcher.toDigits("Petrov"))
        assertEquals("4826738768", T9Matcher.toDigits("Ivan Petrov"))
    }

    @Test fun toDigitsMapsRussianUkrainianBelarusianCyrillic() {
        assertEquals("2222", T9Matcher.toDigits("АБВГ"))
        assertEquals("2", T9Matcher.toDigits("Ґ"))
        assertEquals("33333", T9Matcher.toDigits("ДЕЁЖЗ"))
        assertEquals("3", T9Matcher.toDigits("Є"))
        assertEquals("4444", T9Matcher.toDigits("ИЙКЛ"))
        assertEquals("44", T9Matcher.toDigits("ІЇ"))
        assertEquals("5555", T9Matcher.toDigits("МНОП"))
        assertEquals("6666", T9Matcher.toDigits("РСТУ"))
        assertEquals("6", T9Matcher.toDigits("Ў"))
        assertEquals("7777", T9Matcher.toDigits("ФХЦЧ"))
        assertEquals("8888", T9Matcher.toDigits("ШЩЪЫ"))
        assertEquals("9999", T9Matcher.toDigits("ЬЭЮЯ"))
        // Lowercase verification
        assertEquals("23456789", T9Matcher.toDigits("ґєїмрфшя"))
        // Digits preserved, punctuation skipped
        assertEquals("42253", T9Matcher.toDigits("Иван-3"))
    }

    // --- T9 matching & highlight ranges tests ---

    @Test fun t9MatchesFullNamePrefixAndHighlights() {
        val m = T9Matcher.match("4225", "Иван Петров")
        assertTrue(m.matched)
        assertEquals(listOf(0..3), m.highlightRanges)
        assertTrue(m.score >= 1000)

        // Cross-word prefix skips space cleanly
        val cross = T9Matcher.match("422553", "Иван Петров")
        assertTrue(cross.matched)
        assertEquals(listOf(0..3, 5..6), cross.highlightRanges)
    }

    @Test fun t9MatchesExactNameWithTopScore() {
        val exact = T9Matcher.match("4225", "Иван")
        val partial = T9Matcher.match("4225", "Иван Петров")
        assertTrue(exact.matched && partial.matched)
        assertTrue(exact.score > partial.score)
        assertEquals(listOf(0..3), exact.highlightRanges)
    }

    @Test fun t9MatchesSecondWordPrefixWithHighlights() {
        val m = T9Matcher.match("536", "Иван Петров")
        assertTrue(m.matched)
        assertEquals(listOf(5..7), m.highlightRanges)
        assertTrue(m.score in 700..950)

        // Hyphenated word start
        val hyphen = T9Matcher.match("526", "Анна-Мария")
        assertTrue(hyphen.matched)
        assertEquals(listOf(5..7), hyphen.highlightRanges)
    }

    @Test fun t9MatchesInitialsAcronymLatinAndCyrillic() {
        // Latin "Ivan Petrov": I=4, P=7 -> "47"
        val lat = T9Matcher.match("47", "Ivan Petrov")
        assertTrue(lat.matched)
        assertEquals(listOf(0..0, 5..5), lat.highlightRanges)

        // Cyrillic "Иван Петров": И=4, П=5 -> "45"
        val cyr = T9Matcher.match("45", "Иван Петров")
        assertTrue(cyr.matched)
        assertEquals(listOf(0..0, 5..5), cyr.highlightRanges)

        // Cyrillic "Иван Федоров": И=4, Ф=7 -> "47"
        val cyr47 = T9Matcher.match("47", "Иван Федоров")
        assertTrue(cyr47.matched)
        assertEquals(listOf(0..0, 5..5), cyr47.highlightRanges)

        // Three-word initials: "Иван Алексеевич Петров" -> И(4) А(2) П(5)
        val three = T9Matcher.match("425", "Иван Алексеевич Петров")
        assertTrue(three.matched)
        assertEquals(listOf(0..0, 5..5, 16..16), three.highlightRanges)
    }

    @Test fun t9MatchesOrganizationAndPhoneDigits() {
        val orgMatch = T9Matcher.match(
            digitQuery = "283",
            displayName = "Иван",
            organization = "Avenue Studio"
        )
        assertTrue(orgMatch.matched)
        assertTrue(orgMatch.highlightRanges.isEmpty())

        val phoneSub = T9Matcher.match(
            digitQuery = "1234",
            displayName = "Анна",
            phones = listOf("+7 (999) 123-45-67")
        )
        assertTrue(phoneSub.matched)
        assertTrue(phoneSub.highlightRanges.isEmpty())

        val phoneExact = T9Matcher.match(
            digitQuery = "79991234567",
            displayName = "Анна",
            phones = listOf("+7 (999) 123-45-67")
        )
        assertTrue(phoneExact.matched)
        assertTrue(phoneExact.score > phoneSub.score)
    }

    @Test fun t9RanksNamePrefixAboveWordPrefixAboveInitialsAbovePhone() {
        val namePrefix = T9Matcher.match("42", "Иван Петров")
        val wordPrefix = T9Matcher.match("53", "Иван Петров")
        val initials = T9Matcher.match("45", "Иван Петров")
        val phone = T9Matcher.match("999", "Анна", phones = listOf("+7 (999) 123-45-67"))

        assertTrue(namePrefix.score > wordPrefix.score)
        assertTrue(wordPrefix.score > initials.score)
        assertTrue(initials.score > phone.score)
    }

    @Test fun t9EmptyAndNonMatchingQueriesReturnNoMatch() {
        assertFalse(T9Matcher.match("", "Иван Петров").matched)
        assertFalse(T9Matcher.match("   ", "Иван Петров").matched)
        assertFalse(T9Matcher.match("999", "Иван Петров").matched)
        assertEquals(T9Matcher.NO_MATCH, T9Matcher.match("888", "Иван"))
    }

    // --- Transliteration tests ---

    @Test fun bidirectionalTransliterationWorks() {
        assertEquals("andrej", NameAndNoteNormalizer.transliterate("Андрей"))
        assertEquals("olga", NameAndNoteNormalizer.transliterate("Ольга"))
        assertEquals("schuka", NameAndNoteNormalizer.transliterate("Щука"))

        assertEquals("андрей", NameAndNoteNormalizer.transliterateLatToCyr("andrej"))
        assertEquals("андрей", NameAndNoteNormalizer.transliterateLatToCyr("andrey"))
        assertEquals("сергей", NameAndNoteNormalizer.transliterateLatToCyr("sergey"))
        assertEquals("щука", NameAndNoteNormalizer.transliterateLatToCyr("schuka"))
        assertEquals("женя", NameAndNoteNormalizer.transliterateLatToCyr("zhenya"))
        assertEquals("юля", NameAndNoteNormalizer.transliterateLatToCyr("yulya"))
        assertEquals("маяк", NameAndNoteNormalizer.transliterateLatToCyr("mayak"))
        assertEquals("школа", NameAndNoteNormalizer.transliterateLatToCyr("shkola"))
    }

    // --- Keyboard layout swap tests ---

    @Test fun swapKeyboardLayoutRecoversEnAndRu() {
        assertEquals("привет", NameAndNoteNormalizer.swapKeyboardLayout("ghbdtn"))
        assertEquals("ghbdtn", NameAndNoteNormalizer.swapKeyboardLayout("привет"))
        assertEquals("Привет", NameAndNoteNormalizer.swapKeyboardLayout("Ghbdtn"))
        assertEquals("работа", NameAndNoteNormalizer.swapKeyboardLayout("hf,jnf"))
        assertEquals("иван", NameAndNoteNormalizer.swapKeyboardLayout("bdfy"))
        assertEquals("ivan", NameAndNoteNormalizer.swapKeyboardLayout("шмфт"))
        assertEquals(
            "Тест 123",
            NameAndNoteNormalizer.swapKeyboardLayout(NameAndNoteNormalizer.swapKeyboardLayout("Тест 123"))
        )
    }

    // --- Similarity tests ---

    @Test fun jaroWinklerSimilarityMatchesStandardValues() {
        assertEquals(1.0, NameAndNoteNormalizer.jaroWinklerSimilarity("", ""), 1e-9)
        assertEquals(0.0, NameAndNoteNormalizer.jaroWinklerSimilarity("abc", ""), 1e-9)
        assertEquals(1.0, NameAndNoteNormalizer.jaroWinklerSimilarity("Иван", "иван"), 1e-9)
        assertEquals(0.0, NameAndNoteNormalizer.jaroWinklerSimilarity("abc", "xyz"), 1e-9)
        assertEquals(0.9611, NameAndNoteNormalizer.jaroWinklerSimilarity("MARTHA", "MARHTA"), 1e-3)
        assertEquals(0.8133, NameAndNoteNormalizer.jaroWinklerSimilarity("DIXON", "DICKSONX"), 1e-3)
    }

    @Test fun tokenSetSimilarityHandlesReorderTyposAndDisjointNames() {
        assertEquals(1.0, NameAndNoteNormalizer.tokenSetSimilarity("Иван Петров", "Петров Иван"), 1e-9)
        assertEquals(1.0, NameAndNoteNormalizer.tokenSetSimilarity("", ""), 1e-9)
        assertEquals(0.0, NameAndNoteNormalizer.tokenSetSimilarity("Иван", ""), 1e-9)
        assertEquals(0.0, NameAndNoteNormalizer.tokenSetSimilarity("Иван Петров", "Мария Сидорова"), 1e-9)

        val typo = NameAndNoteNormalizer.tokenSetSimilarity("Иван Петров", "Иван Петр")
        assertTrue("Expected high similarity for minor typo, got $typo", typo > 0.85)

        val sameFirstDiffLast = NameAndNoteNormalizer.tokenSetSimilarity("Иван Петров", "Иван Сидоров")
        assertTrue("Expected low similarity for different surname, got $sameFirstDiffLast", sameFirstDiffLast < 0.5)

        val extraRole = NameAndNoteNormalizer.tokenSetSimilarity("Иван Петров", "Иван Петров работа")
        assertEquals(2.0 / 3.0, extraRole, 1e-3)
    }

    // --- Role-word extraction tests ---

    @Test fun suggestDetectsRicherRuAndEnRoleWords() {
        val s1 = NameAndNoteNormalizer.suggest("Дмитрий шиномонтаж автосервис")
        assertEquals("Дмитрий", s1.cleanName)
        assertTrue(s1.note.contains("Шиномонтаж"))
        assertTrue(s1.note.contains("Автосервис"))
        assertEquals(2, s1.score)

        val s2 = NameAndNoteNormalizer.suggest("Олег электрик ремонт")
        assertEquals("Олег", s2.cleanName)
        assertTrue(s2.note.contains("Электрик"))
        assertTrue(s2.note.contains("Ремонт"))

        val s3 = NameAndNoteNormalizer.suggest("Марина риэлтор -")
        assertEquals("Марина", s3.cleanName)
        assertEquals("Риэлтор", s3.note)

        val s4 = NameAndNoteNormalizer.suggest("John mechanic plumber")
        assertEquals("John", s4.cleanName)
        assertTrue(s4.note.contains("Mechanic"))
        assertTrue(s4.note.contains("Plumber"))
    }

    // --- Enhanced matches() tests ---

    @Test fun matchesCoversEmailOrgLayoutSwapTranslitAndPhones() {
        val contact = ContactRecord(
            id = 42L,
            displayName = "Андрей Соколов",
            phones = listOf("+7 (999) 123-45-67"),
            emails = listOf("a.sokolov@pharos.dev"),
            note = "Шиномонтаж",
            organization = "Pharos Motors",
            title = "Mechanic",
            tags = setOf("VIP")
        )

        // Direct, translit & reverse translit
        assertTrue(NameAndNoteNormalizer.matches("андрей", contact))
        assertTrue(NameAndNoteNormalizer.matches("andrey", contact))
        assertTrue(NameAndNoteNormalizer.matches("sokolov", contact))

        // Keyboard-layout swap ("fylhtq" -> "андрей", "vjnjh" -> "мотор")
        assertTrue(NameAndNoteNormalizer.matches("fylhtq", contact))
        assertTrue(NameAndNoteNormalizer.matches("ibyjvjynf;", contact)) // "шиномонтаж"

        // Email, organization, title, tag
        assertTrue(NameAndNoteNormalizer.matches("pharos.dev", contact))
        assertTrue(NameAndNoteNormalizer.matches("motors", contact))
        assertTrue(NameAndNoteNormalizer.matches("mechanic", contact))
        assertTrue(NameAndNoteNormalizer.matches("vip", contact))

        // Formatted & normalized phone queries
        assertTrue(NameAndNoteNormalizer.matches("999123", contact))
        assertTrue(NameAndNoteNormalizer.matches("8 (999) 123-45-67", contact))
        assertTrue(NameAndNoteNormalizer.matches("+7 999 123", contact))

        // Non-matches
        assertFalse(NameAndNoteNormalizer.matches("елена", contact))
        assertFalse(NameAndNoteNormalizer.matches("000111", contact))
    }

    @Test fun matchesUsesEffectivePhonesAndEmailsAndRootLocale() {
        val entriesOnly = ContactRecord(
            id = 43L,
            displayName = "Elena Ivanova",
            phones = emptyList(),
            emails = emptyList(),
            phoneEntries = listOf(PhoneEntry("+7 (901) 555-01-23")),
            emailEntries = listOf(EmailEntry("elena@clinic.example"))
        )

        assertTrue(NameAndNoteNormalizer.matches("901555", entriesOnly))
        assertTrue(NameAndNoteNormalizer.matches("8 (901) 555-01-23", entriesOnly))
        assertTrue(NameAndNoteNormalizer.matches("clinic.example", entriesOnly))

        val entriesOverride = entriesOnly.copy(
            phones = listOf("+7 (999) 000-00-00"),
            emails = listOf("legacy@old.example")
        )
        assertTrue(NameAndNoteNormalizer.matches("901555", entriesOverride))
        assertFalse(NameAndNoteNormalizer.matches("000000", entriesOverride))
        assertTrue(NameAndNoteNormalizer.matches("clinic.example", entriesOverride))
        assertFalse(NameAndNoteNormalizer.matches("legacy@old.example", entriesOverride))

        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            val suggestion = NameAndNoteNormalizer.suggest("Ivan CLINIC")
            assertEquals("Ivan", suggestion.cleanName)
            assertEquals("Clinic", suggestion.note)
            assertTrue(NameAndNoteNormalizer.matches("CLINIC", entriesOnly))
            assertTrue(NameAndNoteNormalizer.matches("ivanova", entriesOnly))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
