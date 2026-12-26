package team.pharos.notes

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.notes.data.NoteEntity
import team.pharos.notes.data.NotebookEntity
import team.pharos.notes.sync.NotesSyncCodec
import team.pharos.notes.sync.NotesSyncSnapshot
import team.pharos.sync.hlc.HybridLogicalClock

class NotesSyncControllerTest {

    @Test
    fun roundTripFullSnapshotPreservesCyrillicMarkdownAndLockedPayload() {
        val snapshot = sampleSnapshot()

        val encoded = NotesSyncCodec.encode(snapshot)
        val decoded = NotesSyncCodec.decode(encoded)

        assertEquals(snapshot.notebooks.sortedBy { it.id }, decoded.notebooks)
        assertEquals(snapshot.notes.sortedBy { it.uid }, decoded.notes)
        val lockedOriginal = snapshot.notes.first { it.isLocked }
        val lockedDecoded = decoded.notes.first { it.isLocked }
        assertArrayEquals(lockedOriginal.encryptedPayload, lockedDecoded.encryptedPayload)
    }

    @Test
    fun roundTripEmptySnapshotSucceeds() {
        val empty = NotesSyncSnapshot()

        val encoded = NotesSyncCodec.encode(empty)
        val decoded = NotesSyncCodec.decode(encoded)

        assertEquals(NotesSyncCodec.HEADER_BYTES + 8, encoded.size)
        assertEquals(empty, decoded)
    }

    @Test
    fun encodingIsDeterministicRegardlessOfInputOrder() {
        val snapshotA = sampleSnapshot()
        val snapshotB = NotesSyncSnapshot(
            notebooks = snapshotA.notebooks.reversed(),
            notes = snapshotA.notes.reversed()
        )

        val encodedA = NotesSyncCodec.encode(snapshotA)
        val encodedB = NotesSyncCodec.encode(snapshotB)

        assertArrayEquals(encodedA, encodedB)
    }

    @Test
    fun rejectsBadMagicHeader() {
        val encoded = NotesSyncCodec.encode(sampleSnapshot())
        encoded[0] = 'X'.code.toByte()

        assertThrowsIllegalArgument("bad magic") {
            NotesSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsUnsupportedVersion() {
        val zeroVersion = NotesSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x00
        }
        val futureVersion = NotesSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x02
        }

        assertThrowsIllegalArgument("version 0") {
            NotesSyncCodec.decode(zeroVersion)
        }
        assertThrowsIllegalArgument("version 2") {
            NotesSyncCodec.decode(futureVersion)
        }
    }

    @Test
    fun rejectsUnsupportedFlags() {
        val encoded = NotesSyncCodec.encode(sampleSnapshot()).apply {
            this[7] = 0x01
        }

        assertThrowsIllegalArgument("non-zero flags") {
            NotesSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsTruncatedAndTrailingPayloads() {
        val encoded = NotesSyncCodec.encode(sampleSnapshot())

        assertThrowsIllegalArgument("empty payload") {
            NotesSyncCodec.decode(ByteArray(0))
        }
        assertThrowsIllegalArgument("short header") {
            NotesSyncCodec.decode(encoded.copyOf(NotesSyncCodec.HEADER_BYTES - 1))
        }
        assertThrowsIllegalArgument("truncated mid-record") {
            NotesSyncCodec.decode(encoded.copyOf(encoded.size / 2))
        }
        assertThrowsIllegalArgument("truncated last byte") {
            NotesSyncCodec.decode(encoded.copyOf(encoded.size - 1))
        }
        assertThrowsIllegalArgument("trailing byte") {
            NotesSyncCodec.decode(encoded + byteArrayOf(0x42))
        }
    }

    @Test
    fun rejectsOversizedPayload() {
        val oversized = ByteArray(NotesSyncCodec.MAX_PAYLOAD_BYTES + 1)

        assertThrowsIllegalArgument("oversized payload") {
            NotesSyncCodec.decode(oversized)
        }
    }

    @Test
    fun rejectsInvalidBooleanFlagAndCorruptStringLength() {
        val invalidBool = buildRawHeader(notebookCount = 1) +
            longBytes(1L) +
            stringBytes("General") +
            intBytes(0xFF9C580C.toInt()) +
            byteArrayOf(0x02) +
            longBytes(1_770_000_000_000L) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid boolean flag") {
            NotesSyncCodec.decode(invalidBool)
        }

        val negativeLength = buildRawHeader(notebookCount = 1) +
            longBytes(1L) +
            intBytes(-5)

        assertThrowsIllegalArgument("negative string length") {
            NotesSyncCodec.decode(negativeLength)
        }

        val lengthOverflow = buildRawHeader(notebookCount = 1) +
            longBytes(1L) +
            intBytes(1024) +
            byteArrayOf(0x41, 0x42)

        assertThrowsIllegalArgument("string length exceeding remaining bytes") {
            NotesSyncCodec.decode(lengthOverflow)
        }
    }

    @Test
    fun rejectsInvalidUtf8Sequence() {
        val invalidUtf8 = buildRawHeader(notebookCount = 1) +
            longBytes(1L) +
            intBytes(2) +
            byteArrayOf(0xC3.toByte(), 0x28.toByte()) +
            intBytes(0xFF000000.toInt()) +
            byteArrayOf(0x01) +
            longBytes(1_770_000_000_000L) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid UTF-8") {
            NotesSyncCodec.decode(invalidUtf8)
        }
    }

    @Test
    fun rejectsNegativeAndInvalidFieldsOnEncodeAndDecode() {
        assertThrowsIllegalArgument("negative notebook id") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notebooks = listOf(NotebookEntity(id = -1L, name = "Bad", createdAtMillis = 0L))
                )
            )
        }
        assertThrowsIllegalArgument("negative notebook createdAtMillis") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notebooks = listOf(NotebookEntity(id = 1L, name = "Bad", createdAtMillis = -10L))
                )
            )
        }
        assertThrowsIllegalArgument("negative note id") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(id = -1L))
                )
            )
        }
        assertThrowsIllegalArgument("blank note uid") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(uid = "   "))
                )
            )
        }
        assertThrowsIllegalArgument("non-positive note notebookId") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(notebookId = 0L))
                )
            )
        }
        assertThrowsIllegalArgument("negative note createdAtMillis") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(createdAtMillis = -1L))
                )
            )
        }
        assertThrowsIllegalArgument("negative note updatedAtMillis") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(updatedAtMillis = -1L))
                )
            )
        }
        assertThrowsIllegalArgument("negative note trashedAtMillis") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(trashedAtMillis = -5L))
                )
            )
        }

        val negativeCount = buildRawHeader(notebookCount = -1)
        assertThrowsIllegalArgument("negative notebook count") {
            NotesSyncCodec.decode(negativeCount)
        }

        val negativeNotebookId = buildRawHeader(notebookCount = 1) +
            longBytes(-9L) +
            stringBytes("Bad") +
            intBytes(0) +
            byteArrayOf(0x01) +
            longBytes(0L) +
            intBytes(0)
        assertThrowsIllegalArgument("negative decoded notebook id") {
            NotesSyncCodec.decode(negativeNotebookId)
        }
    }

    @Test
    fun syncEntityMappingRoundTripsAndSkipsTombstones() {
        val snapshot = sampleSnapshot()
        val clock = HybridLogicalClock("notes-test-device-1")
        val entities = NotesSyncCodec.toSyncEntities(snapshot, clock)
        assertTrue(entities.any { it.entityId == "notebook:1" })
        assertTrue(entities.any { it.entityId == "note:note-locked-02" })

        val withTombstones = entities +
            entities.first { it.entityType == "notebook" }.copy(
                entityId = "notebook:999",
                deleted = true
            ) +
            entities.first { it.entityType == "note" }.copy(
                entityId = "note:tombstoned-uid",
                deleted = true
            )

        val restored = NotesSyncCodec.fromSyncEntities(withTombstones)

        assertEquals(snapshot.notebooks.sortedBy { it.id }, restored.notebooks)
        assertEquals(snapshot.notes.sortedBy { it.uid }, restored.notes)
        assertFalse(restored.notebooks.any { it.id == 999L })
        assertFalse(restored.notes.any { it.uid == "tombstoned-uid" })
    }

    @Test
    fun phar02VaultRoundTripAndWrongPassphraseRejection() {
        val snapshot = sampleSnapshot()
        val plain = NotesSyncCodec.encode(snapshot)
        val passphrase = "correct-horse-battery-staple".toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(plain, passphrase)

        assertEquals("PHAR02", String(encrypted, 0, 6, StandardCharsets.US_ASCII))
        assertTrue(passphrase.all { it == '\u0000' })

        val decrypted = PharosVaultStream.decryptBytes(
            encrypted,
            "correct-horse-battery-staple".toCharArray()
        )
        val restored = NotesSyncCodec.decode(decrypted)
        assertEquals(snapshot.notebooks.sortedBy { it.id }, restored.notebooks)
        assertEquals(snapshot.notes.sortedBy { it.uid }, restored.notes)

        try {
            PharosVaultStream.decryptBytes(encrypted, "wrong-passphrase".toCharArray())
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
    }

    private fun sampleSnapshot(): NotesSyncSnapshot {
        val notebooks = listOf(
            NotebookEntity(
                id = 2L,
                name = "Работа / Projects \"Core\"",
                colorArgb = 0xFF1D4ED8.toInt(),
                isDefault = false,
                createdAtMillis = 1_770_000_010_000L
            ),
            NotebookEntity(
                id = 1L,
                name = "Личные\tзаметки",
                colorArgb = 0xFF9C580C.toInt(),
                isDefault = true,
                createdAtMillis = 1_770_000_000_000L
            )
        )
        val rawLockedPayload = ByteArray(48) { index -> ((index * 37 + 11) and 0xFF).toByte() }
        rawLockedPayload[0] = 0x00
        rawLockedPayload[1] = 0xFF.toByte()
        rawLockedPayload[2] = 0x7F

        val notes = listOf(
            NoteEntity(
                id = 30L,
                uid = "note-trashed-03",
                notebookId = 2L,
                title = "Черновик отчёта",
                contentMarkdown = "Строка 1\nСтрока 2\n- [x] Проверено",
                tagsCsv = "archive,draft",
                colorArgb = 0xFF334155.toInt(),
                isPinned = false,
                isArchived = true,
                isTrashed = true,
                isLocked = false,
                encryptedPayload = null,
                createdAtMillis = 1_770_000_200_000L,
                updatedAtMillis = 1_770_000_300_000L,
                trashedAtMillis = 1_770_000_350_000L
            ),
            NoteEntity(
                id = 10L,
                uid = "note-cyrillic-md-01",
                notebookId = 1L,
                title = "Заметка «Север» — план\tнедели",
                contentMarkdown = "# Заголовок\n\nТекст с **выделением** и `кодом`.\r\n" +
                    "> Цитата: \"один\" и 'два', путь C:\\docs\\notes.md\n\n" +
                    "| Колонка | Значение |\n| --- | --- |\n| α | 42 |\n\n" +
                    "Ссылка: [[Архитектура]]",
                tagsCsv = "план,личное,markdown",
                colorArgb = 0xFF9C580C.toInt(),
                isPinned = true,
                isArchived = false,
                isTrashed = false,
                isLocked = false,
                encryptedPayload = null,
                createdAtMillis = 1_770_000_100_000L,
                updatedAtMillis = 1_770_000_150_000L,
                trashedAtMillis = null
            ),
            NoteEntity(
                id = 20L,
                uid = "note-locked-02",
                notebookId = 2L,
                title = "Закрытая запись",
                contentMarkdown = "",
                tagsCsv = "private",
                colorArgb = 0,
                isPinned = false,
                isArchived = false,
                isTrashed = false,
                isLocked = true,
                encryptedPayload = rawLockedPayload,
                createdAtMillis = 1_770_000_120_000L,
                updatedAtMillis = 1_770_000_180_000L,
                trashedAtMillis = null
            )
        )
        return NotesSyncSnapshot(
            notebooks = notebooks,
            notes = notes
        )
    }

    private fun validNote(): NoteEntity = NoteEntity(
        id = 1L,
        uid = "note-valid-1",
        notebookId = 1L,
        title = "Valid",
        contentMarkdown = "Body",
        createdAtMillis = 1_000L,
        updatedAtMillis = 1_000L
    )

    private fun buildRawHeader(notebookCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(NotesSyncCodec.MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII))
        out.write(NotesSyncCodec.VERSION)
        out.write(0x00)
        out.write(intBytes(notebookCount))
        return out.toByteArray()
    }

    private fun intBytes(value: Int): ByteArray =
        ByteBuffer.allocate(Int.SIZE_BYTES).putInt(value).array()

    private fun longBytes(value: Long): ByteArray =
        ByteBuffer.allocate(Long.SIZE_BYTES).putLong(value).array()

    private fun stringBytes(value: String): ByteArray {
        val utf8 = value.toByteArray(StandardCharsets.UTF_8)
        return intBytes(utf8.size) + utf8
    }

    private fun assertThrowsIllegalArgument(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
