package team.pharos.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateDetectorV2Test {
    @Test fun emptyAndSingleContactReturnNoClusters() {
        assertTrue(DuplicateDetector.findClusters(emptyList()).isEmpty())
        val single = listOf(ContactRecord(1, "Иван Петров", listOf("+79991234567")))
        assertTrue(DuplicateDetector.findClusters(single).isEmpty())
    }

    @Test fun disjointFuzzyPairsProduceTwoSeparateClustersNotMegaCluster() {
        val contacts = listOf(
            ContactRecord(1, "Иван Петров", listOf("+79991000001")),
            ContactRecord(2, "Иван Петроф", listOf("+79991000002")),
            ContactRecord(3, "Мария Соколова", listOf("+79991000003")),
            ContactRecord(4, "Мария Соколава", listOf("+79991000004"))
        )

        val clusters = DuplicateDetector.findClusters(contacts)

        assertEquals(2, clusters.size)
        val idSets = clusters.map { cluster -> cluster.contacts.map(ContactRecord::id).toSet() }.toSet()
        assertEquals(setOf(setOf(1L, 2L), setOf(3L, 4L)), idSets)
        assertTrue(clusters.all { it.reason == DuplicateReason.SIMILAR_NAME })
    }

    @Test fun transitivePhoneChainFormsSingleCluster() {
        val contacts = listOf(
            ContactRecord(1, "Алексей", listOf("+79991112233")),
            ContactRecord(2, "Леша", listOf("8 (999) 111-22-33", "+79164445566")),
            ContactRecord(3, "Сервис", listOf("89164445566"))
        )

        val clusters = DuplicateDetector.findClusters(contacts)

        assertEquals(1, clusters.size)
        val cluster = clusters.single()
        assertEquals(DuplicateReason.EXACT_PHONE, cluster.reason)
        assertEquals(setOf(1L, 2L, 3L), cluster.contacts.map(ContactRecord::id).toSet())
    }

    @Test fun phoneSuffixMatchesDifferentCountryPrefixes() {
        val contacts = listOf(
            ContactRecord(1, "Олег", listOf("+79991234567")),
            ContactRecord(2, "Глеб", listOf("+3809991234567"))
        )

        val clusters = DuplicateDetector.findClusters(contacts)

        assertEquals(1, clusters.size)
        assertEquals(DuplicateReason.PHONE_SUFFIX, clusters.single().reason)
        assertEquals("suffix:9991234567", clusters.single().key)
    }

    @Test fun emailOnlyDuplicateClusterIsDetected() {
        val contacts = listOf(
            ContactRecord(10, "Дмитрий Орлов", emails = listOf("Dmitry.Orlov@Example.COM")),
            ContactRecord(20, "Техподдержка", emails = listOf("  dmitry.orlov@example.com  "))
        )

        val clusters = DuplicateDetector.findClusters(contacts)

        assertEquals(1, clusters.size)
        val cluster = clusters.single()
        assertEquals(DuplicateReason.EXACT_EMAIL, cluster.reason)
        assertEquals(setOf(10L, 20L), cluster.contacts.map(ContactRecord::id).toSet())
    }

    @Test fun strongerReasonWinsOverWeakerReason() {
        val contacts = listOf(
            ContactRecord(1, "Иван Петров", listOf("89991234567"), listOf("ivan@example.com")),
            ContactRecord(2, "Иван Петроф", listOf("+79991234567"), listOf("ivan@example.com"))
        )

        val clusters = DuplicateDetector.findClusters(contacts)

        assertEquals(1, clusters.size)
        assertEquals(DuplicateReason.EXACT_PHONE, clusters.single().reason)
    }

    @Test fun reversedWordOrderCyrillicNamesClusterTogether() {
        val contacts = listOf(
            ContactRecord(1, "Иван Петров", listOf("+79990000001")),
            ContactRecord(2, "Петров Иван", listOf("+79990000002"))
        )

        val clusters = DuplicateDetector.findClusters(contacts)

        assertEquals(1, clusters.size)
        assertEquals(DuplicateReason.SIMILAR_NAME, clusters.single().reason)
        assertEquals(setOf(1L, 2L), clusters.single().contacts.map(ContactRecord::id).toSet())
    }

    @Test fun nonDuplicateSimilarFirstNamesDoNotMerge() {
        val contacts = listOf(
            ContactRecord(1, "Анна Иванова", listOf("+79991110001"), listOf("anna.i@example.com")),
            ContactRecord(2, "Анна Петрова", listOf("+79991110002"), listOf("anna.p@example.com"))
        )

        assertTrue(DuplicateDetector.findClusters(contacts).isEmpty())
    }

    @Test fun similarRussianFirstNamesSharingSurnameDoNotMerge() {
        val contacts = listOf(
            ContactRecord(1, "Валентин Иванов", listOf("+79991110001")),
            ContactRecord(2, "Валерий Иванов", listOf("+79991110002")),
            ContactRecord(3, "Владимир Соколов", listOf("+79991110003")),
            ContactRecord(4, "Владислав Соколов", listOf("+79991110004")),
            ContactRecord(5, "Александр Волков", listOf("+79991110005")),
            ContactRecord(6, "Алексей Волков", listOf("+79991110006"))
        )

        assertTrue(DuplicateDetector.findClusters(contacts).isEmpty())
    }

    @Test fun shortSingleTokenNamesDoNotFalseMerge() {
        val contacts = listOf(
            ContactRecord(1, "Дима", listOf("+79991110011")),
            ContactRecord(2, "Дина", listOf("+79991110012"))
        )

        assertTrue(DuplicateDetector.findClusters(contacts).isEmpty())
    }

    @Test fun transpositionAndTransliterationClusterTogether() {
        val contacts = listOf(
            ContactRecord(1, "Иван Петров", listOf("+79991110021")),
            ContactRecord(2, "Иван Пертов", listOf("+79991110022")),
            ContactRecord(3, "Мария Орлова", listOf("+79991110023")),
            ContactRecord(4, "Maria Orlova", listOf("+79991110024"))
        )

        val clusters = DuplicateDetector.findClusters(contacts)

        assertEquals(2, clusters.size)
        val idSets = clusters.map { cluster -> cluster.contacts.map(ContactRecord::id).toSet() }.toSet()
        assertEquals(setOf(setOf(1L, 2L), setOf(3L, 4L)), idSets)
        assertTrue(clusters.all { it.reason == DuplicateReason.SIMILAR_NAME })
    }

    @Test fun blankDisplayNamesDoNotClusterTogether() {
        val contacts = listOf(
            ContactRecord(1, ""),
            ContactRecord(2, "   "),
            ContactRecord(3, "\t")
        )

        assertTrue(DuplicateDetector.findClusters(contacts).isEmpty())
    }

    @Test fun mergePreservesAllFieldsTypesAndPicksRichestDisplayName() {
        val c1 = ContactRecord(
            id = 5,
            displayName = "ИВАН ПЕТРОВ",
            phones = listOf("8 (999) 111-22-33"),
            emails = listOf("Ivan@Work.Example"),
            note = "Клиент VIP",
            organization = "   ",
            title = "Инженер",
            birthday = null,
            favorite = false,
            tags = setOf("работа"),
            photoUri = null,
            ringtoneUri = "content://ring/one",
            addresses = listOf(PostalAddressEntry("Москва, ул. Тверская, 1", ContactFieldType.WORK, "Офис")),
            websites = listOf("https://example.com"),
            groups = setOf("Коллеги"),
            phoneEntries = listOf(PhoneEntry("8 (999) 111-22-33", ContactFieldType.WORK, "Раб", isPrimary = true)),
            emailEntries = listOf(EmailEntry("Ivan@Work.Example", ContactFieldType.WORK, "Корп", isPrimary = false))
        )
        val c2 = ContactRecord(
            id = 2,
            displayName = "Иван Петров",
            phones = listOf("+79991112233", "+79162223344"),
            emails = listOf("ivan@work.example", "personal@home.example"),
            note = "Знакомый с конференции",
            organization = "Pharos Labs",
            title = "Ведущий инженер",
            birthday = "1990-04-20",
            favorite = true,
            tags = setOf("vip", "москва"),
            photoUri = "content://photo/2",
            ringtoneUri = "content://ring/two",
            addresses = listOf(
                PostalAddressEntry("москва, ул. тверская, 1", ContactFieldType.WORK),
                PostalAddressEntry("Санкт-Петербург, Невский пр., 10", ContactFieldType.HOME)
            ),
            websites = listOf("HTTPS://EXAMPLE.COM", "https://pharos.team"),
            groups = setOf("Друзья", "Коллеги"),
            phoneEntries = listOf(
                PhoneEntry("+79991112233", ContactFieldType.OTHER),
                PhoneEntry("+79162223344", ContactFieldType.HOME, "Дом", isPrimary = false)
            ),
            emailEntries = listOf(
                EmailEntry("ivan@work.example", ContactFieldType.OTHER),
                EmailEntry("personal@home.example", ContactFieldType.HOME, "Личный", isPrimary = true)
            )
        )
        val c3 = ContactRecord(
            id = 9,
            displayName = "иван петров",
            note = "Клиент VIP"
        )

        val cluster = DuplicateCluster(listOf(c1, c2, c3), "+79991112233", DuplicateReason.EXACT_PHONE)
        val merged = DuplicateDetector.merge(cluster)

        assertEquals(2L, merged.id)
        assertEquals("Иван Петров", merged.displayName)
        assertEquals(listOf("+79991112233", "+79162223344"), merged.phones)
        assertEquals(2, merged.phoneEntries.size)
        assertEquals(ContactFieldType.WORK, merged.phoneEntries[0].type)
        assertTrue(merged.phoneEntries[0].isPrimary)
        assertEquals("Раб", merged.phoneEntries[0].label)
        assertEquals(ContactFieldType.HOME, merged.phoneEntries[1].type)
        assertEquals("Дом", merged.phoneEntries[1].label)

        assertEquals(listOf("Ivan@Work.Example", "personal@home.example"), merged.emails)
        assertEquals(2, merged.emailEntries.size)
        assertEquals(ContactFieldType.WORK, merged.emailEntries[0].type)
        assertEquals(ContactFieldType.HOME, merged.emailEntries[1].type)
        assertTrue(merged.emailEntries[1].isPrimary)

        assertEquals("Клиент VIP\nЗнакомый с конференции", merged.note)
        assertEquals("Pharos Labs", merged.organization)
        assertEquals("Инженер", merged.title)
        assertEquals("1990-04-20", merged.birthday)
        assertEquals("content://photo/2", merged.photoUri)
        assertEquals("content://ring/one", merged.ringtoneUri)
        assertTrue(merged.favorite)
        assertEquals(setOf("работа", "vip", "москва"), merged.tags)
        assertEquals(setOf("Коллеги", "Друзья"), merged.groups)
        assertEquals(2, merged.addresses.size)
        assertEquals(listOf("https://example.com", "https://pharos.team"), merged.websites)

        val overridden = DuplicateDetector.merge(cluster, canonicalName = "  Иван Сергеевич Петров  ")
        assertEquals("Иван Сергеевич Петров", overridden.displayName)
    }

    @Test fun benchmarkTwoThousandContactsWithHundredPlantedPairs() {
        val firstNames = listOf(
            "Александр", "Алексей", "Анатолий", "Андрей", "Антон",
            "Артем", "Борис", "Вадим", "Валентин", "Валерий",
            "Василий", "Виктор", "Виталий", "Владимир", "Владислав",
            "Вячеслав", "Геннадий", "Георгий", "Григорий", "Даниил",
            "Денис", "Дмитрий", "Евгений", "Егор", "Игорь",
            "Илья", "Кирилл", "Константин", "Леонид", "Максим",
            "Матвей", "Михаил", "Николай", "Олег", "Павел",
            "Петр", "Роман", "Руслан", "Сергей", "Станислав",
            "Степан", "Тимур", "Федор", "Юрий", "Ярослав"
        )
        // All 40 surnames have distinct 2-letter Cyrillic AND transliterated prefixes.
        val lastNames = listOf(
            "Абрамов", "Богданов", "Волков", "Громов", "Давыдов",
            "Егоров", "Жуков", "Зайцев", "Игнатов", "Крылов",
            "Лебедев", "Морозов", "Никитин", "Орлов", "Павлов",
            "Романов", "Соколов", "Тарасов", "Ушаков", "Федоров",
            "Харитонов", "Цветков", "Чернов", "Шаповалов", "Щербаков",
            "Яковлев", "Блинов", "Гусев", "Дроздов", "Ермаков",
            "Зорин", "Карпов", "Логинов", "Мишин", "Носов",
            "Потапов", "Руднев", "Савин", "Титов", "Фролов"
        )

        val contacts = ArrayList<ContactRecord>(2000)
        var nextId = 1L

        // 1,800 distinct background contacts.
        for (i in 0 until 1800) {
            val first = firstNames[i % firstNames.size]
            val last = lastNames[i / firstNames.size]
            val phone = "+7900${i.toString().padStart(7, '0')}"
            contacts.add(ContactRecord(nextId++, "$first $last", listOf(phone), listOf("u$i@synth.example")))
        }

        // 100 planted duplicate pairs using 3-token names so they stay disjoint from 2-token background contacts.
        val pairSurnames = listOf(
            "Абрамович", "Богданович", "Волкович", "Громович", "Давыдович",
            "Егорович", "Жукович", "Зайцевич", "Игнатович", "Крылович",
            "Лебедевич", "Морозович", "Никитич", "Орлович", "Павлович",
            "Романович", "Соколович", "Тарасович", "Ушакович", "Федорович",
            "Харитонович", "Цветкович", "Чернович", "Шаповалович", "Щербакович",
            "Яковлевич", "Блинович", "Гусевич", "Дроздович", "Ермакович",
            "Зоринович", "Карпович", "Логинович", "Мишинович", "Носович",
            "Потапович", "Рудневич", "Савинович", "Титович", "Фролович",
            "Антонович", "Архипович", "Багратович", "Белозеров", "Валентинов",
            "Венедиктов", "Гаврилович", "Георгиевич", "Демидович", "Димитриев",
            "Елисеевич", "Ефимович", "Захарович", "Зиновьев", "Иванович",
            "Илларионов", "Кириллович", "Климентьев", "Королевич", "Кузьмич",
            "Лаврентьев", "Лукинич", "Макарович", "Борисов", "Виноградов",
            "Медведевич", "Миронович", "Назарович", "Нестерович", "Николаевич",
            "Олегович", "Осипович", "Пантелеев", "Петрович", "Платонович",
            "Прохорович", "Радиславов", "Родинович", "Савельевич", "Семенович",
            "Булгаков", "Сидорович", "Степанович", "Тимофеевич", "Трифонович",
            "Устинович", "Филиппович", "Фоминович", "Эдуардович", "Юрьевич",
            "Якубович", "Васильев", "Власович", "Вячеславов", "Геннадьев",
            "Григорьевич", "Даниилович", "Денисович", "Константинов", "Жданов"
        )
        val expectedPairs = mutableSetOf<Set<Long>>()
        for (pairIndex in 0 until 100) {
            val uniqueSurname = pairSurnames[pairIndex]
            val basePhoneA = "+7950${(pairIndex * 2).toString().padStart(7, '0')}"
            val basePhoneB = "+7950${(pairIndex * 2 + 1).toString().padStart(7, '0')}"
            val idA = nextId++
            val idB = nextId++
            expectedPairs.add(setOf(idA, idB))

            when {
                pairIndex < 40 -> {
                    val sharedLocal = "8 (951) ${(pairIndex * 2).toString().padStart(3, '0')}-${pairIndex.toString().padStart(2, '0')}-99"
                    val sharedE164 = "+7951${(pairIndex * 2).toString().padStart(3, '0')}${pairIndex.toString().padStart(2, '0')}99"
                    contacts.add(ContactRecord(idA, "Пациент Первый $uniqueSurname", listOf(sharedLocal)))
                    contacts.add(ContactRecord(idB, "Контакт Другой $uniqueSurname", listOf(sharedE164)))
                }
                pairIndex < 70 -> {
                    val sharedEmail = "dup.$pairIndex@benchmark.example"
                    contacts.add(ContactRecord(idA, "Заказ Один $uniqueSurname", listOf(basePhoneA), listOf(sharedEmail)))
                    contacts.add(ContactRecord(idB, "Офис Два $uniqueSurname", listOf(basePhoneB), listOf("  ${sharedEmail.uppercase()}  ")))
                }
                else -> {
                    val canonical = "Вероника Николаева $uniqueSurname"
                    val variant = if (pairIndex % 2 == 0) {
                        "$uniqueSurname Вероника Николаева"
                    } else {
                        "Вероника Николаева ${uniqueSurname.dropLast(1)}а"
                    }
                    contacts.add(ContactRecord(idA, canonical, listOf(basePhoneA)))
                    contacts.add(ContactRecord(idB, variant, listOf(basePhoneB)))
                }
            }
        }

        assertEquals(2000, contacts.size)

        val startNanos = System.nanoTime()
        val clusters = DuplicateDetector.findClusters(contacts)
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L

        assertTrue("Expected < 2000 ms for 2000 contacts, took ${elapsedMs}ms", elapsedMs < 2000L)
        assertEquals(100, clusters.size)
        val actualPairs = clusters.map { cluster -> cluster.contacts.map(ContactRecord::id).toSet() }.toSet()
        assertEquals(expectedPairs, actualPairs)
    }
}
