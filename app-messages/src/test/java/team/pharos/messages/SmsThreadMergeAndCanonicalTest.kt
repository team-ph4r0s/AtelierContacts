package team.pharos.messages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.messages.core.SmsThreadSummary
import team.pharos.messages.core.mergeDuplicateThreads
import team.pharos.messages.data.SmsRepository

class SmsThreadMergeAndCanonicalTest {

    @Test
    fun mergeDuplicateThreads_mergesRuPhoneVariantsIntoSingleNewestFirstThread() {
        val oldest = SmsThreadSummary(
            threadId = 10L,
            address = "9991234567",
            displayName = "Мария Смирнова",
            snippet = "Первое сообщение",
            timestampMillis = 1_770_000_100_000L,
            unreadCount = 1,
            messageCount = 3,
            isPinned = true,
            isArchived = true,
            isMuted = false,
            lastOtpCode = "111222",
            subscriptionId = 1,
        )
        val middle = SmsThreadSummary(
            threadId = 20L,
            address = "89991234567",
            displayName = "   ",
            snippet = "Второе сообщение",
            timestampMillis = 1_770_000_200_000L,
            unreadCount = 2,
            messageCount = 5,
            isPinned = false,
            isArchived = false,
            isMuted = true,
            lastOtpCode = null,
            subscriptionId = 2,
        )
        val newest = SmsThreadSummary(
            threadId = 30L,
            address = "+79991234567",
            displayName = null,
            snippet = "Новейшее сообщение",
            timestampMillis = 1_770_000_300_000L,
            unreadCount = 4,
            messageCount = 7,
            isPinned = false,
            isArchived = true,
            isMuted = false,
            lastOtpCode = "654321",
            subscriptionId = 3,
        )

        val input = listOf(oldest, newest, middle)
        val snapshotBefore = input.toList()

        val merged = mergeDuplicateThreads(input, SmsRepository::canonicalAddressKey)

        assertEquals(snapshotBefore, input)
        assertEquals(1, merged.size)

        val result = merged.single()
        assertEquals(30L, result.threadId)
        assertEquals("+79991234567", result.address)
        assertEquals("Мария Смирнова", result.displayName)
        assertEquals("Новейшее сообщение", result.snippet)
        assertEquals(1_770_000_300_000L, result.timestampMillis)
        assertEquals(7, result.unreadCount)
        assertEquals(15, result.messageCount)
        assertTrue(result.isPinned)
        assertTrue(result.isMuted)
        assertFalse(result.isArchived)
        assertEquals("654321", result.lastOtpCode)
        assertEquals(3, result.subscriptionId)
        assertEquals(listOf(30L, 20L, 10L), result.mergedThreadIds)
        assertEquals(listOf(30L, 20L, 10L), result.allThreadIds)
    }

    @Test
    fun mergeDuplicateThreads_andsArchivedFlagOnlyWhenAllThreadsArchived() {
        val archivedA = SmsThreadSummary(
            threadId = 101L,
            address = "+79991112233",
            displayName = "Иван",
            snippet = "Новое",
            timestampMillis = 2_000L,
            unreadCount = 0,
            messageCount = 2,
            isArchived = true,
        )
        val archivedB = SmsThreadSummary(
            threadId = 100L,
            address = "89991112233",
            displayName = "Иван Старый",
            snippet = "Старое",
            timestampMillis = 1_000L,
            unreadCount = 0,
            messageCount = 4,
            isArchived = true,
        )

        val merged = mergeDuplicateThreads(
            listOf(archivedB, archivedA),
            SmsRepository::canonicalAddressKey,
        )

        assertEquals(1, merged.size)
        val result = merged.single()
        assertTrue(result.isArchived)
        assertEquals("Иван", result.displayName)
        assertEquals(listOf(101L, 100L), result.mergedThreadIds)
    }

    @Test
    fun mergeDuplicateThreads_keepsBlankAndMultiRecipientThreadsSeparate() {
        val blankA = SmsThreadSummary(
            threadId = 1L,
            address = "",
            snippet = "Blank A",
            timestampMillis = 1_000L,
            messageCount = 1,
        )
        val blankB = SmsThreadSummary(
            threadId = 2L,
            address = "   ",
            snippet = "Blank B",
            timestampMillis = 2_000L,
            messageCount = 1,
        )
        val groupCommaA = SmsThreadSummary(
            threadId = 3L,
            address = "+79991234567, +79990001122",
            snippet = "Group 1",
            timestampMillis = 3_000L,
            messageCount = 2,
        )
        val groupCommaB = SmsThreadSummary(
            threadId = 4L,
            address = "+79991234567, +79990001122",
            snippet = "Group 2",
            timestampMillis = 4_000L,
            messageCount = 3,
        )
        val groupSemicolon = SmsThreadSummary(
            threadId = 5L,
            address = "+79991234567; +79990001122",
            snippet = "Group 3",
            timestampMillis = 5_000L,
            messageCount = 1,
        )
        val blankCanonicalKey = SmsThreadSummary(
            threadId = 6L,
            address = "special-1",
            snippet = "Custom blank key 1",
            timestampMillis = 6_000L,
            messageCount = 1,
        )
        val blankCanonicalKey2 = SmsThreadSummary(
            threadId = 7L,
            address = "special-2",
            snippet = "Custom blank key 2",
            timestampMillis = 7_000L,
            messageCount = 1,
        )

        val merged = mergeDuplicateThreads(
            listOf(
                blankA,
                blankB,
                groupCommaA,
                groupCommaB,
                groupSemicolon,
                blankCanonicalKey,
                blankCanonicalKey2,
            ),
        ) { addr ->
            if (addr.startsWith("special-")) "   " else SmsRepository.canonicalAddressKey(addr)
        }

        assertEquals(7, merged.size)
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L, 2L, 1L), merged.map { it.threadId })
        for (item in merged) {
            assertTrue("Expected unmerged thread ${item.threadId}", item.mergedThreadIds.isEmpty())
            assertEquals(listOf(item.threadId), item.allThreadIds)
        }
    }

    @Test
    fun mergeDuplicateThreads_allThreadIdsDefaultsToSingleThreadIdWhenUnmerged() {
        val standalone = SmsThreadSummary(
            threadId = 42L,
            address = "T-Bank",
            displayName = "T-Bank",
            snippet = "Покупка 450 ₽",
            timestampMillis = 1_770_000_500_000L,
            unreadCount = 1,
            messageCount = 8,
        )

        assertTrue(standalone.mergedThreadIds.isEmpty())
        assertEquals(listOf(42L), standalone.allThreadIds)

        val result = mergeDuplicateThreads(listOf(standalone), SmsRepository::canonicalAddressKey)
        assertEquals(1, result.size)
        assertTrue(result.single().mergedThreadIds.isEmpty())
        assertEquals(listOf(42L), result.single().allThreadIds)
        assertTrue(mergeDuplicateThreads(emptyList(), SmsRepository::canonicalAddressKey).isEmpty())
    }

    @Test
    fun mergeDuplicateThreads_breaksTimestampTiesByThreadIdDescendingAndDeduplicatesNestedIds() {
        val lowerId = SmsThreadSummary(
            threadId = 50L,
            address = "89995554433",
            snippet = "Lower ID",
            timestampMillis = 5_000L,
            messageCount = 2,
            mergedThreadIds = listOf(50L, 49L, 0L, -1L),
        )
        val higherId = SmsThreadSummary(
            threadId = 51L,
            address = "+7 (999) 555-44-33",
            snippet = "Higher ID",
            timestampMillis = 5_000L,
            messageCount = 3,
            mergedThreadIds = listOf(51L, 49L),
        )

        val merged = mergeDuplicateThreads(
            listOf(lowerId, higherId),
            SmsRepository::canonicalAddressKey,
        )

        assertEquals(1, merged.size)
        val single = merged.single()
        assertEquals(51L, single.threadId)
        assertEquals("Higher ID", single.snippet)
        assertEquals("+7 (999) 555-44-33", single.address)
        assertEquals(5, single.messageCount)
        assertEquals(listOf(51L, 49L, 50L), single.mergedThreadIds)
        assertEquals(listOf(51L, 49L, 50L), single.allThreadIds)
    }

    @Test
    fun canonicalAddressKey_normalizesRuFormatsBidiCharsAndAlphanumericSenders() {
        val expectedRuKey = "+79991234567"
        val ruVariants = listOf(
            "+79991234567",
            "89991234567",
            "9991234567",
            "79991234567",
            "+7 (999) 123-45-67",
            "8 (999) 123-45-67",
            "  \u202A+7 999 123-45-67\u202C\u200B  ",
        )
        for (variant in ruVariants) {
            assertEquals("Canonical mismatch for '$variant'", expectedRuKey, SmsRepository.canonicalAddressKey(variant))
        }

        assertEquals("t-bank", SmsRepository.canonicalAddressKey("T-Bank"))
        assertEquals("t-bank", SmsRepository.canonicalAddressKey("  t-bank\uFEFF "))
        assertNotEquals(
            SmsRepository.canonicalAddressKey("+79991234567"),
            SmsRepository.canonicalAddressKey("+79991234568"),
        )
        assertEquals("", SmsRepository.canonicalAddressKey(""))
        assertEquals("", SmsRepository.canonicalAddressKey("   "))
        assertEquals("", SmsRepository.canonicalAddressKey("\u200B\u202E\uFEFF"))
    }

    @Test
    fun formatDisplayAddress_formatsRuNumbersAndPreservesAlphanumericSendersWithoutBlankOutput() {
        assertEquals("+7 (999) 123-45-67", SmsRepository.formatDisplayAddress("+79991234567"))
        assertEquals("+7 (999) 123-45-67", SmsRepository.formatDisplayAddress("89991234567"))
        assertEquals("+7 (999) 123-45-67", SmsRepository.formatDisplayAddress("9991234567"))
        assertEquals("+7 (999) 123-45-67", SmsRepository.formatDisplayAddress("  \u200B8 (999) 123-45-67  "))

        assertEquals("T-Bank", SmsRepository.formatDisplayAddress("T-Bank"))
        assertEquals("T-Bank", SmsRepository.formatDisplayAddress("  T-Bank  "))
        assertEquals("Госуслуги", SmsRepository.formatDisplayAddress("Госуслуги"))
        assertEquals("900", SmsRepository.formatDisplayAddress("900"))

        assertEquals("", SmsRepository.formatDisplayAddress(""))
        assertEquals("", SmsRepository.formatDisplayAddress("   "))

        val nonBlankSamples = listOf(
            "+79991234567",
            "89991234567",
            "T-Bank",
            "Alfa-Bank",
            "900",
            "112",
            "*100#",
            "support@bank.ru",
        )
        for (sample in nonBlankSamples) {
            assertTrue(
                "formatDisplayAddress must never return blank for '$sample'",
                SmsRepository.formatDisplayAddress(sample).isNotBlank(),
            )
        }
    }
}
