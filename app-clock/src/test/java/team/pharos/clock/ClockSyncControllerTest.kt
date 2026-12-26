package team.pharos.clock

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.WEEKDAYS_MASK
import team.pharos.clock.core.WEEKENDS_MASK
import team.pharos.clock.data.AlarmEntity
import team.pharos.clock.data.TimerPresetEntity
import team.pharos.clock.data.WorldClockEntity
import team.pharos.clock.sync.ClockSyncCodec
import team.pharos.clock.sync.ClockSyncSnapshot
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.hlc.HybridLogicalClock

class ClockSyncControllerTest {

    @Test
    fun roundTripFullSnapshotPreservesCyrillicAndAllFields() {
        val snapshot = sampleSnapshot()

        val encoded = ClockSyncCodec.encode(snapshot)
        val decoded = ClockSyncCodec.decode(encoded)

        assertEquals(snapshot.alarms.sortedBy { it.uid }, decoded.alarms)
        assertEquals(snapshot.worldClocks.sortedBy { it.zoneId }, decoded.worldClocks)
        assertEquals(snapshot.timerPresets.sortedBy { it.id }, decoded.timerPresets)
        assertEquals(snapshot.totalItemCount, decoded.totalItemCount)
    }

    @Test
    fun roundTripEmptySnapshotSucceeds() {
        val empty = ClockSyncSnapshot()

        val encoded = ClockSyncCodec.encode(empty)
        val decoded = ClockSyncCodec.decode(encoded)

        assertEquals(ClockSyncCodec.HEADER_BYTES + 12, encoded.size)
        assertEquals(empty, decoded)
    }

    @Test
    fun encodingIsDeterministicRegardlessOfInputOrder() {
        val snapshotA = sampleSnapshot()
        val snapshotB = ClockSyncSnapshot(
            alarms = snapshotA.alarms.reversed(),
            worldClocks = snapshotA.worldClocks.reversed(),
            timerPresets = snapshotA.timerPresets.reversed()
        )

        val encodedA = ClockSyncCodec.encode(snapshotA)
        val encodedB = ClockSyncCodec.encode(snapshotB)

        assertArrayEquals(encodedA, encodedB)
    }

    @Test
    fun rejectsBadMagicHeader() {
        val encoded = ClockSyncCodec.encode(sampleSnapshot())
        encoded[0] = 'X'.code.toByte()

        assertThrowsIllegalArgument("bad magic") {
            ClockSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsUnsupportedVersion() {
        val zeroVersion = ClockSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x00
        }
        val futureVersion = ClockSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x02
        }

        assertThrowsIllegalArgument("version 0") {
            ClockSyncCodec.decode(zeroVersion)
        }
        assertThrowsIllegalArgument("version 2") {
            ClockSyncCodec.decode(futureVersion)
        }
    }

    @Test
    fun rejectsUnsupportedFlags() {
        val encoded = ClockSyncCodec.encode(sampleSnapshot()).apply {
            this[7] = 0x01
        }

        assertThrowsIllegalArgument("non-zero flags") {
            ClockSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsTruncatedAndTrailingPayloads() {
        val encoded = ClockSyncCodec.encode(sampleSnapshot())

        assertThrowsIllegalArgument("empty payload") {
            ClockSyncCodec.decode(ByteArray(0))
        }
        assertThrowsIllegalArgument("short header") {
            ClockSyncCodec.decode(encoded.copyOf(ClockSyncCodec.HEADER_BYTES - 1))
        }
        assertThrowsIllegalArgument("truncated mid-record") {
            ClockSyncCodec.decode(encoded.copyOf(encoded.size / 2))
        }
        assertThrowsIllegalArgument("truncated last byte") {
            ClockSyncCodec.decode(encoded.copyOf(encoded.size - 1))
        }
        assertThrowsIllegalArgument("trailing byte") {
            ClockSyncCodec.decode(encoded + byteArrayOf(0x42))
        }
    }

    @Test
    fun rejectsOversizedPayload() {
        val oversized = ByteArray(ClockSyncCodec.MAX_PAYLOAD_BYTES + 1)

        assertThrowsIllegalArgument("oversized payload") {
            ClockSyncCodec.decode(oversized)
        }
    }

    @Test
    fun rejectsInvalidBooleanFlagAndCorruptStringLength() {
        val invalidBool = buildRawHeader(alarmCount = 1) +
            longBytes(1L) +
            stringBytes("uid-1") +
            intBytes(7) +
            intBytes(30) +
            stringBytes("Wake") +
            intBytes(0) +
            byteArrayOf(0x02, 0x01) +
            intBytes(30) +
            intBytes(10) +
            stringBytes(DismissMode.NONE.name) +
            byteArrayOf(0x00) +
            longBytes(1_000L) +
            intBytes(0) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid boolean flag") {
            ClockSyncCodec.decode(invalidBool)
        }

        val negativeLength = buildRawHeader(alarmCount = 1) +
            longBytes(1L) +
            intBytes(-5)

        assertThrowsIllegalArgument("negative string length") {
            ClockSyncCodec.decode(negativeLength)
        }

        val lengthOverflow = buildRawHeader(alarmCount = 1) +
            longBytes(1L) +
            intBytes(1024) +
            byteArrayOf(0x41, 0x42)

        assertThrowsIllegalArgument("string length exceeding remaining bytes") {
            ClockSyncCodec.decode(lengthOverflow)
        }
    }

    @Test
    fun rejectsInvalidUtf8Sequence() {
        val invalidUtf8 = buildRawHeader(alarmCount = 1) +
            longBytes(1L) +
            intBytes(2) +
            byteArrayOf(0xC3.toByte(), 0x28.toByte()) +
            intBytes(7) +
            intBytes(0) +
            stringBytes("Bad") +
            intBytes(0) +
            byteArrayOf(0x01, 0x01) +
            intBytes(0) +
            intBytes(5) +
            stringBytes(DismissMode.NONE.name) +
            byteArrayOf(0x00) +
            longBytes(0L) +
            intBytes(0) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid UTF-8") {
            ClockSyncCodec.decode(invalidUtf8)
        }
    }

    @Test
    fun rejectsInvalidDomainFieldsOnEncodeAndDecode() {
        assertThrowsIllegalArgument("negative alarm id") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(id = -1L))))
        }
        assertThrowsIllegalArgument("blank alarm uid") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(uid = "  "))))
        }
        assertThrowsIllegalArgument("alarm hour out of range") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(hour = 24))))
        }
        assertThrowsIllegalArgument("alarm minute out of range") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(minute = 60))))
        }
        assertThrowsIllegalArgument("invalid repeatDaysMask") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(repeatDaysMask = 128))))
        }
        assertThrowsIllegalArgument("negative gradualVolumeSeconds") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(gradualVolumeSeconds = -1))))
        }
        assertThrowsIllegalArgument("zero snoozeMinutes") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(snoozeMinutes = 0))))
        }
        assertThrowsIllegalArgument("invalid dismissMode") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(dismissMode = "INVALID"))))
        }
        assertThrowsIllegalArgument("negative skipNext") {
            ClockSyncCodec.encode(
                ClockSyncSnapshot(alarms = listOf(validAlarm().copy(skipNextTriggerEpochMillis = -5L)))
            )
        }
        assertThrowsIllegalArgument("negative updatedAtMillis") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(updatedAtMillis = -1L))))
        }
        assertThrowsIllegalArgument("blank world clock zoneId") {
            ClockSyncCodec.encode(
                ClockSyncSnapshot(
                    worldClocks = listOf(WorldClockEntity(id = 1L, zoneId = "", displayNameEn = "X", displayNameRu = "X"))
                )
            )
        }
        assertThrowsIllegalArgument("non-positive timer preset duration") {
            ClockSyncCodec.encode(
                ClockSyncSnapshot(timerPresets = listOf(TimerPresetEntity(id = 1L, label = "Bad", durationSeconds = 0L)))
            )
        }

        val negativeCount = buildRawHeader(alarmCount = -1)
        assertThrowsIllegalArgument("negative alarm count") {
            ClockSyncCodec.decode(negativeCount)
        }

        val negativeAlarmId = buildRawHeader(alarmCount = 1) +
            longBytes(-3L) +
            stringBytes("uid-bad") +
            intBytes(7) +
            intBytes(0) +
            stringBytes("Bad") +
            intBytes(0) +
            byteArrayOf(0x01, 0x01) +
            intBytes(0) +
            intBytes(10) +
            stringBytes(DismissMode.NONE.name) +
            byteArrayOf(0x00) +
            longBytes(0L) +
            intBytes(0) +
            intBytes(0)
        assertThrowsIllegalArgument("negative decoded alarm id") {
            ClockSyncCodec.decode(negativeAlarmId)
        }
    }

    @Test
    fun syncEntityMappingRoundTripsAndSkipsDeletedEntities() {
        val snapshot = sampleSnapshot()
        val clock = HybridLogicalClock("clock-test-device-1")
        val entities = ClockSyncCodec.toSyncEntities(snapshot, clock)
        val withTombstone = entities + entities.first().copy(
            entityId = "alarm:deleted-uid-999",
            deleted = true
        )

        val restored = ClockSyncCodec.fromSyncEntities(withTombstone)

        assertEquals(snapshot.alarms.sortedBy { it.uid }, restored.alarms)
        assertEquals(snapshot.worldClocks.sortedBy { it.zoneId }, restored.worldClocks)
        assertEquals(snapshot.timerPresets.sortedBy { it.id }, restored.timerPresets)
        assertFalse(restored.alarms.any { it.uid == "deleted-uid-999" })
    }

    @Test
    fun phar02VaultRoundTripAndWrongPassphraseRejection() {
        val snapshot = sampleSnapshot()
        val plain = ClockSyncCodec.encode(snapshot)
        val passphrase = "correct-horse-battery-staple".toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(plain, passphrase)

        assertEquals("PHAR02", String(encrypted, 0, 6, StandardCharsets.US_ASCII))
        assertTrue(passphrase.all { it == '\u0000' })

        val decrypted = PharosVaultStream.decryptBytes(
            encrypted,
            "correct-horse-battery-staple".toCharArray()
        )
        val restored = ClockSyncCodec.decode(decrypted)
        assertEquals(snapshot.alarms.sortedBy { it.uid }, restored.alarms)
        assertEquals(snapshot.worldClocks.sortedBy { it.zoneId }, restored.worldClocks)
        assertEquals(snapshot.timerPresets.sortedBy { it.id }, restored.timerPresets)

        try {
            PharosVaultStream.decryptBytes(encrypted, "wrong-passphrase".toCharArray())
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
    }

    private fun sampleSnapshot(): ClockSyncSnapshot {
        val alarms = listOf(
            AlarmEntity(
                id = 2L,
                uid = "alarm-weekend-02",
                hour = 9,
                minute = 15,
                label = "Выходной — «Кофе и чтение»",
                repeatDaysMask = WEEKENDS_MASK,
                isEnabled = false,
                vibrate = false,
                gradualVolumeSeconds = 60,
                snoozeMinutes = 15,
                dismissMode = DismissMode.SHAKE.name,
                skipNextTriggerEpochMillis = null,
                updatedAtMillis = 1_770_000_200_000L
            ),
            AlarmEntity(
                id = 1L,
                uid = "alarm-weekday-01",
                hour = 6,
                minute = 45,
                label = "Подъём\t\"Работа\"",
                repeatDaysMask = WEEKDAYS_MASK,
                isEnabled = true,
                vibrate = true,
                gradualVolumeSeconds = 30,
                snoozeMinutes = 10,
                dismissMode = DismissMode.MATH_MEDIUM.name,
                skipNextTriggerEpochMillis = 1_770_050_000_000L,
                updatedAtMillis = 1_770_000_100_000L
            )
        )
        val worldClocks = listOf(
            WorldClockEntity(
                id = 2L,
                zoneId = "Europe/Moscow",
                displayNameEn = "Moscow",
                displayNameRu = "Москва",
                sortOrder = 1
            ),
            WorldClockEntity(
                id = 1L,
                zoneId = "Asia/Tokyo",
                displayNameEn = "Tokyo",
                displayNameRu = "Токио",
                sortOrder = 0
            )
        )
        val timerPresets = listOf(
            TimerPresetEntity(
                id = 2L,
                label = "Чай (улун)",
                durationSeconds = 180L
            ),
            TimerPresetEntity(
                id = 1L,
                label = "Фокус-сессия",
                durationSeconds = 1_500L
            )
        )
        return ClockSyncSnapshot(
            alarms = alarms,
            worldClocks = worldClocks,
            timerPresets = timerPresets
        )
    }

    private fun validAlarm(): AlarmEntity = AlarmEntity(
        id = 1L,
        uid = "alarm-valid-1",
        hour = 7,
        minute = 30,
        label = "Valid",
        repeatDaysMask = 0,
        isEnabled = true,
        vibrate = true,
        gradualVolumeSeconds = 30,
        snoozeMinutes = 10,
        dismissMode = DismissMode.NONE.name,
        skipNextTriggerEpochMillis = null,
        updatedAtMillis = 1_000L
    )

    private fun buildRawHeader(alarmCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ClockSyncCodec.MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII))
        out.write(ClockSyncCodec.VERSION)
        out.write(0x00)
        out.write(intBytes(alarmCount))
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
