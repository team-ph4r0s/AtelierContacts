package team.pharos.contacts

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PostalAddressEntry
import team.pharos.contacts.data.ContactSnapshotCodec
import team.pharos.contacts.data.ContactSyncAdapter
import team.pharos.contacts.data.ContactsSyncController
import team.pharos.crypto.CryptoVaultEngine
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

/**
 * Pure-JVM security regression tests for contacts `PHAR02` encrypted vault backups,
 * `SyncEngine` failure/conflict/tombstone behavior, passphrase wiping, and static checks
 * on `ContactsSyncController`.
 */
class ContactsBackupSecurityTest {

    private class FakeRemoteStorage(
        var blob: ByteArray? = null,
        var uploadResult: Boolean = true,
        var downloadError: Throwable? = null,
        var uploadError: Throwable? = null
    ) : SyncRemoteStorage {
        var downloadCount: Int = 0
        var uploadCount: Int = 0

        override suspend fun downloadLatest(remoteKey: String): ByteArray? {
            downloadCount++
            downloadError?.let { throw it }
            return blob?.copyOf()
        }

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            uploadCount++
            uploadError?.let { throw it }
            if (!uploadResult) return false
            blob = encryptedBytes.copyOf()
            return true
        }
    }

    private class FakeHlcStore(initial: Map<String, HlcTimestamp> = emptyMap()) : HlcStore {
        val values = LinkedHashMap<String, HlcTimestamp>(initial)
        var saveCalls: Int = 0

        override fun load(appId: String): HlcTimestamp? = values[appId]

        override fun save(appId: String, timestamp: HlcTimestamp) {
            saveCalls++
            values[appId] = timestamp
        }
    }

    private fun sampleContacts(): List<ContactRecord> = listOf(
        ContactRecord(
            id = 101L,
            displayName = "Елена Соколова 🌟",
            phones = listOf("+79991234567", "+74955550102"),
            emails = listOf("elena@example.org", "elena.work@example.net"),
            note = "Первая строка заметки 🔐\nЦитата: \"привет\", слэш \\ конец",
            organization = "Северный Маяк 🚀",
            title = "Инженер безопасности",
            birthday = "1991-04-12",
            favorite = true,
            tags = setOf("важное", "работа"),
            rawContactId = 2001L,
            lookupKey = "0r101-ELENA",
            accountName = "elena@example.org",
            accountType = "org.pharos.sync",
            photoUri = "content://com.android.contacts/contacts/101/photo",
            ringtoneUri = "content://settings/system/ringtone",
            addresses = listOf(
                PostalAddressEntry("ул. Ленина, 10, Москва 🏠", ContactFieldType.HOME, label = "Дом"),
                PostalAddressEntry("пр. Мира, 25, офис 4", ContactFieldType.WORK)
            ),
            websites = listOf("https://example.org/elena"),
            groups = setOf("Семья 👨‍👩‍👧", "Коллеги"),
            phoneEntries = listOf(
                PhoneEntry("+79991234567", ContactFieldType.MOBILE, label = "Личный", isPrimary = true),
                PhoneEntry("+74955550102", ContactFieldType.WORK)
            ),
            emailEntries = listOf(
                EmailEntry("elena@example.org", ContactFieldType.HOME, label = "Основной", isPrimary = true),
                EmailEntry("elena.work@example.net", ContactFieldType.WORK)
            )
        ),
        ContactRecord(
            id = 202L,
            displayName = "Дмитрий Орлов",
            phones = listOf("+79990001122"),
            emails = listOf("dmitry@example.org"),
            note = "Встреча в 14:00 ☕",
            birthday = "--09-28",
            favorite = false,
            tags = setOf("друзья"),
            groups = setOf("Путешествия ✈️"),
            phoneEntries = listOf(
                PhoneEntry("+79990001122", ContactFieldType.MAIN, isPrimary = true)
            )
        )
    )

    private fun multiChunkContacts(): List<ContactRecord> =
        (1..8).map { index ->
            ContactRecord(
                id = index.toLong(),
                displayName = "Контакт №$index 📇",
                phones = listOf("+7999000${index.toString().padStart(4, '0')}"),
                emails = listOf("user$index@example.org"),
                note = "Длинная заметка с кириллицей и эмодзи 🔐 ".repeat(16).trim(),
                organization = "Организация $index",
                birthday = "1990-01-0${index.coerceAtMost(9)}",
                groups = setOf("Группа $index", "Общая")
            )
        }

    private fun encryptContactsVault(
        contacts: List<ContactRecord>,
        passphrase: String,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        iterations: Int = TEST_KDF_ITERATIONS
    ): ByteArray {
        val plain = ContactSnapshotCodec.encodeList(contacts).toByteArray(Charsets.UTF_8)
        val pw = passphrase.toCharArray()
        return try {
            PharosVaultStream.encryptBytes(
                plaintext = plain,
                password = pw,
                chunkSize = chunkSize,
                iterations = iterations
            )
        } finally {
            plain.fill(0)
            assertTrue("passphrase must be wiped after encryptBytes", pw.all { it == '\u0000' })
        }
    }

    private fun decryptContactsVault(envelope: ByteArray, passphrase: String): List<ContactRecord> {
        val pw = passphrase.toCharArray()
        val plain = try {
            PharosVaultStream.decryptBytes(envelope, pw)
        } finally {
            assertTrue("passphrase must be wiped after decryptBytes", pw.all { it == '\u0000' })
        }
        return try {
            ContactSnapshotCodec.decodeList(String(plain, Charsets.UTF_8))
        } finally {
            plain.fill(0)
        }
    }

    private fun assertAuthFailureNoLeak(
        label: String,
        envelope: ByteArray,
        passphrase: String,
        assertZeroStreamOutput: Boolean = true
    ) {
        val pwBytes = passphrase.toCharArray()
        var bytesFailed = false
        try {
            PharosVaultStream.decryptBytes(envelope, pwBytes)
        } catch (_: DecryptionAuthException) {
            bytesFailed = true
        } finally {
            assertTrue("$label: passphrase must be wiped (decryptBytes)", pwBytes.all { it == '\u0000' })
        }
        assertTrue("$label: expected DecryptionAuthException from decryptBytes", bytesFailed)

        val pwStream = passphrase.toCharArray()
        val output = ByteArrayOutputStream()
        var streamFailed = false
        try {
            PharosVaultStream.decryptStream(ByteArrayInputStream(envelope), output, pwStream)
        } catch (_: DecryptionAuthException) {
            streamFailed = true
        } finally {
            assertTrue("$label: passphrase must be wiped (decryptStream)", pwStream.all { it == '\u0000' })
        }
        assertTrue("$label: expected DecryptionAuthException from decryptStream", streamFailed)
        if (assertZeroStreamOutput) {
            assertEquals("$label: must emit zero partial bytes on auth failure", 0, output.size())
        }
    }

    private fun splitPhar02Chunks(envelope: ByteArray): Pair<ByteArray, List<ByteArray>> {
        val header = envelope.copyOfRange(0, PHAR02_HEADER_BYTES)
        val chunks = mutableListOf<ByteArray>()
        var offset = PHAR02_HEADER_BYTES
        while (offset < envelope.size) {
            val chunkLen = ByteBuffer.wrap(envelope, offset, 4).int
            val end = offset + 4 + chunkLen
            chunks += envelope.copyOfRange(offset, end)
            offset = end
        }
        assertEquals(envelope.size, offset)
        return header to chunks
    }

    private fun joinChunks(header: ByteArray, chunks: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(header)
        chunks.forEach(out::write)
        return out.toByteArray()
    }

    private fun hlc(millis: Long, counter: Int, nodeId: String): String =
        HlcTimestamp(millis, counter, nodeId).toString()

    private fun buildEncryptedSnapshot(
        appId: String,
        deviceId: String,
        hlcTimestamp: String,
        entities: List<SyncEntity>,
        passphrase: String,
        schemaVersion: Int = SyncSnapshot.CURRENT_SCHEMA_VERSION,
        sha256Override: String? = null
    ): ByteArray {
        val unsigned = SyncSnapshot(
            appId = appId,
            schemaVersion = schemaVersion,
            deviceId = deviceId,
            hlcTimestamp = hlcTimestamp,
            entities = entities,
            sha256 = ""
        )
        val unsignedBytes = unsigned.toJsonBytes()
        val digestHex = try {
            SyncSnapshot.computeSha256Hex(unsignedBytes)
        } finally {
            unsignedBytes.fill(0)
        }
        val finalSnapshot = unsigned.copy(sha256 = sha256Override ?: digestHex)
        val plainBytes = finalSnapshot.toJsonBytes()
        return try {
            PharosVaultStream.encryptBytes(
                plaintext = plainBytes,
                password = passphrase.toCharArray(),
                iterations = TEST_KDF_ITERATIONS
            )
        } finally {
            plainBytes.fill(0)
        }
    }

    @Test
    fun phar02BackupRoundTripsFullCyrillicAndEmojiContacts() {
        val contacts = sampleContacts()
        val passphrase = "секретный-пароль-vault-🔑"

        val firstEncrypted = encryptContactsVault(contacts, passphrase)
        val secondEncrypted = encryptContactsVault(contacts, passphrase)

        assertTrue(CryptoVaultEngine.isPhar02(firstEncrypted))
        assertFalse(CryptoVaultEngine.isAtel01(firstEncrypted))
        assertFalse(PharosVaultStream.isPhrk01(firstEncrypted))
        assertTrue(firstEncrypted.size > PHAR02_HEADER_BYTES + 4 + GCM_TAG_BYTES)

        // Fresh salt and base nonce on every export.
        assertFalse(firstEncrypted.contentEquals(secondEncrypted))
        assertFalse(
            firstEncrypted.copyOfRange(SALT_START, SALT_END)
                .contentEquals(secondEncrypted.copyOfRange(SALT_START, SALT_END))
        )
        assertFalse(
            firstEncrypted.copyOfRange(NONCE_START, NONCE_END)
                .contentEquals(secondEncrypted.copyOfRange(NONCE_START, NONCE_END))
        )

        // No plaintext leakage inside ciphertext envelope.
        val rawUtf8 = firstEncrypted.toString(Charsets.ISO_8859_1)
        listOf("elena@example.org", "+79991234567", "1991-04-12", "dmitry@example.org").forEach { marker ->
            assertFalse("ciphertext leaked plaintext marker '$marker'", rawUtf8.contains(marker))
        }
        assertFalse(firstEncrypted.containsSubarray("Елена Соколова".toByteArray(Charsets.UTF_8)))
        assertFalse(firstEncrypted.containsSubarray("Семья".toByteArray(Charsets.UTF_8)))

        val restored = decryptContactsVault(firstEncrypted, passphrase)
        assertEquals(contacts, restored)
    }

    @Test
    fun wrongPassphraseAndSingleBitFlipsRejectWithoutLeakingPartialData() {
        val contacts = sampleContacts()
        val passphrase = "correct-horse-battery-staple"
        val envelope = encryptContactsVault(contacts, passphrase)

        assertAuthFailureNoLeak("wrong passphrase", envelope, "wrong-horse-battery-staple")

        val ciphertextStart = PHAR02_HEADER_BYTES + 4
        val tagStart = envelope.size - GCM_TAG_BYTES
        val midCiphertext = ciphertextStart + (tagStart - ciphertextStart) / 2
        val positions = linkedMapOf(
            "header magic start" to 0,
            "header magic end" to 5,
            "header version" to 6,
            "header kdf id" to 7,
            "header iterations" to 10,
            "header chunk size" to 14,
            "salt start" to SALT_START,
            "salt mid" to (SALT_START + 15),
            "salt end" to (SALT_END - 1),
            "nonce start" to NONCE_START,
            "nonce mid" to (NONCE_START + 6),
            "nonce end" to (NONCE_END - 1),
            "chunk length high byte" to PHAR02_HEADER_BYTES,
            "chunk length low byte" to (PHAR02_HEADER_BYTES + 3),
            "ciphertext first byte" to ciphertextStart,
            "ciphertext mid byte" to midCiphertext,
            "gcm tag first byte" to tagStart,
            "gcm tag last byte" to (envelope.size - 1)
        )

        for ((label, index) in positions) {
            val tampered = envelope.copyOf().also { it[index] = (it[index].toInt() xor 0x01).toByte() }
            assertAuthFailureNoLeak("bit flip at $label (byte $index)", tampered, passphrase)
        }

        // Multi-chunk tampering: final chunk corruption must fail decryptBytes without partial contacts.
        val multi = encryptContactsVault(multiChunkContacts(), passphrase, chunkSize = SMALL_CHUNK_SIZE)
        val (header, chunks) = splitPhar02Chunks(multi)
        assertTrue("expected multi-chunk vault (>= 3 chunks), got ${chunks.size}", chunks.size >= 3)

        val tamperedLast = chunks.toMutableList()
        val lastCopy = tamperedLast.last().copyOf()
        lastCopy[lastCopy.lastIndex] = (lastCopy.last().toInt() xor 0x01).toByte()
        tamperedLast[tamperedLast.lastIndex] = lastCopy
        assertAuthFailureNoLeak(
            label = "multi-chunk final tag bit flip",
            envelope = joinChunks(header, tamperedLast),
            passphrase = passphrase,
            assertZeroStreamOutput = false
        )

        val tamperedFirst = chunks.toMutableList()
        val firstCopy = tamperedFirst.first().copyOf()
        firstCopy[firstCopy.lastIndex] = (firstCopy.last().toInt() xor 0x01).toByte()
        tamperedFirst[0] = firstCopy
        assertAuthFailureNoLeak(
            label = "multi-chunk first chunk tag bit flip",
            envelope = joinChunks(header, tamperedFirst),
            passphrase = passphrase,
            assertZeroStreamOutput = true
        )
    }

    @Test
    fun truncatedPayloadsAndTrailingBytesAreRejectedCleanly() {
        val passphrase = "truncation-audit-pass"
        val envelope = encryptContactsVault(sampleContacts(), passphrase)

        val truncatedCases = linkedMapOf(
            "empty" to ByteArray(0),
            "partial magic" to envelope.copyOfRange(0, 3),
            "magic only" to envelope.copyOfRange(0, 6),
            "mid header" to envelope.copyOfRange(0, 30),
            "header only" to envelope.copyOfRange(0, PHAR02_HEADER_BYTES),
            "partial chunk length" to envelope.copyOfRange(0, PHAR02_HEADER_BYTES + 2),
            "chunk length no body" to envelope.copyOfRange(0, PHAR02_HEADER_BYTES + 4),
            "mid ciphertext" to envelope.copyOfRange(0, envelope.size / 2),
            "truncated tag -8" to envelope.copyOfRange(0, envelope.size - 8),
            "truncated tag -1" to envelope.copyOfRange(0, envelope.size - 1)
        )
        for ((label, truncated) in truncatedCases) {
            assertAuthFailureNoLeak("truncated ($label)", truncated, passphrase)
        }

        val trailingCases = linkedMapOf(
            "1 trailing zero byte" to (envelope + byteArrayOf(0x00)),
            "4 trailing bytes" to (envelope + byteArrayOf(0x01, 0x02, 0x03, 0x04)),
            "64 trailing bytes" to (envelope + ByteArray(64) { it.toByte() })
        )
        for ((label, withTrailing) in trailingCases) {
            assertAuthFailureNoLeak("trailing ($label)", withTrailing, passphrase)
        }

        // Missing final chunk in multi-chunk vault must fail authentication.
        val multi = encryptContactsVault(multiChunkContacts(), passphrase, chunkSize = SMALL_CHUNK_SIZE)
        val (header, chunks) = splitPhar02Chunks(multi)
        assertTrue(chunks.size >= 3)
        assertAuthFailureNoLeak(
            label = "multi-chunk missing final chunk",
            envelope = joinChunks(header, chunks.dropLast(1)),
            passphrase = passphrase,
            assertZeroStreamOutput = false
        )

        // Plaintext codec rejects truncated and trailing JSON cleanly.
        listOf("[{\"id\":1", "[] trailing", "[][]", "").forEach { badJson ->
            try {
                ContactSnapshotCodec.decodeList(badJson)
                fail("Expected IllegalArgumentException for malformed JSON: '$badJson'")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }

    @Test
    fun tombstoneDeletionPropagatesAndRemovesDeletedContact() = runTest {
        val appId = ContactsSyncController.APP_ID
        val passphrase = "tombstone-sync-pass"
        val baseTime = 1_700_100_000_000L

        val (alice, bob) = sampleContacts()
        val aliceId = ContactSyncAdapter.resolveStableEntityId(alice)
        val bobId = ContactSyncAdapter.resolveStableEntityId(bob)

        val localEntities = listOf(
            ContactSyncAdapter.toSyncEntity(alice, hlc = hlc(baseTime + 1_000L, 0, "device-a"), entityId = aliceId),
            ContactSyncAdapter.toSyncEntity(bob, hlc = hlc(baseTime + 1_000L, 1, "device-a"), entityId = bobId)
        )
        // Remote deletes Bob at a later timestamp well outside the 60s concurrent window.
        val remoteEntities = listOf(
            ContactSyncAdapter.toSyncEntity(alice, hlc = hlc(baseTime + 1_000L, 0, "device-a"), entityId = aliceId),
            ContactSyncAdapter.toSyncEntity(
                bob,
                hlc = hlc(baseTime + 120_000L, 0, "device-b"),
                entityId = bobId,
                deleted = true
            )
        )
        val storage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = appId,
                deviceId = "device-b",
                hlcTimestamp = hlc(baseTime + 120_000L, 0, "device-b"),
                entities = remoteEntities,
                passphrase = passphrase
            )
        )
        val store = FakeHlcStore()
        val engine = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { baseTime + 130_000L }),
            hlcStore = store
        )

        val (result, merged) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Success)
        val success = result as SyncResult.Success
        assertEquals(2, success.pulled)
        assertEquals(0, success.pushed)
        assertEquals(0, storage.uploadCount)
        assertTrue(success.conflicts.isEmpty())
        assertEquals(1, store.saveCalls)

        val bobMerged = merged.single { it.entityId == bobId }
        assertTrue("tombstone must propagate to merged entity", bobMerged.deleted)
        assertNull("deleted entity must decode to null", ContactSyncAdapter.fromSyncEntity(bobMerged))

        val activeContacts = merged.mapNotNull { ContactSyncAdapter.fromSyncEntity(it, fallbackId = 1L) }
        assertEquals(1, activeContacts.size)
        assertEquals(alice.displayName, activeContacts.single().displayName)
        assertEquals(alice.groups, activeContacts.single().groups)
    }

    @Test
    fun concurrentContactEditsSurfaceDeterministicConflicts() = runTest {
        val appId = ContactsSyncController.APP_ID
        val passphrase = "concurrent-edit-pass"
        val baseTime = 1_700_200_000_000L

        val baseContact = sampleContacts().first()
        val entityId = ContactSyncAdapter.resolveStableEntityId(baseContact)
        val editedA = baseContact.copy(
            phones = listOf("+79991111111"),
            note = "Правка с устройства А 📱"
        )
        val editedB = baseContact.copy(
            phones = listOf("+79992222222"),
            note = "Правка с устройства Б 💻"
        )

        val sideA = listOf(
            ContactSyncAdapter.toSyncEntity(editedA, hlc = hlc(baseTime + 5_000L, 0, "device-a"), entityId = entityId)
        )
        val sideB = listOf(
            ContactSyncAdapter.toSyncEntity(editedB, hlc = hlc(baseTime + 6_000L, 0, "device-b"), entityId = entityId)
        )

        val storageAB = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(appId, "device-b", hlc(baseTime + 6_000L, 0, "device-b"), sideB, passphrase)
        )
        val engineAB = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { baseTime + 10_000L }),
            hlcStore = FakeHlcStore()
        )
        val (resAB, mergedAB) = engineAB.synchronize(sideA, storageAB, { passphrase.toCharArray() })

        val storageBA = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(appId, "device-a", hlc(baseTime + 5_000L, 0, "device-a"), sideA, passphrase)
        )
        val engineBA = SyncEngine(
            appId = appId,
            deviceId = "device-b",
            clock = HybridLogicalClock("device-b", nowMillis = { baseTime + 10_000L }),
            hlcStore = FakeHlcStore()
        )
        val (resBA, mergedBA) = engineBA.synchronize(sideB, storageBA, { passphrase.toCharArray() })

        assertTrue(resAB is SyncResult.Success)
        assertTrue(resBA is SyncResult.Success)
        val successAB = resAB as SyncResult.Success
        val successBA = resBA as SyncResult.Success

        assertEquals("CRDT merge must be commutative", mergedAB, mergedBA)
        assertEquals(
            setOf(ContactSyncAdapter.FIELD_NOTE, ContactSyncAdapter.FIELD_PHONES),
            successAB.conflicts.map { it.fieldName }.toSet()
        )
        assertEquals(
            successAB.conflicts.map { it.entityId to it.fieldName }.toSet(),
            successBA.conflicts.map { it.entityId to it.fieldName }.toSet()
        )

        val noteConflict = successAB.conflicts.single { it.fieldName == ContactSyncAdapter.FIELD_NOTE }
        assertEquals("Правка с устройства А 📱", noteConflict.localValue.value)
        assertEquals("Правка с устройства Б 💻", noteConflict.remoteValue.value)

        val decoded = ContactSyncAdapter.fromSyncEntity(mergedAB.single(), fallbackId = baseContact.id)
        assertNotNull(decoded)
        assertEquals("Правка с устройства Б 💻", decoded?.note)
        assertEquals(listOf("+79992222222"), decoded?.phones)
    }

    @Test
    fun failedSyncPathsLeaveLocalListAndHlcStoreUntouched() = runTest {
        val appId = ContactsSyncController.APP_ID
        val passphrase = "sync-failure-guard-pass"
        val secretError = "internal-token-do-not-leak"
        val initialHlc = HlcTimestamp(1_700_300_000_000L, 4, "device-a")
        val localContact = sampleContacts().first()
        val localEntities = listOf(
            ContactSyncAdapter.toSyncEntity(localContact, hlc = initialHlc.toString())
        )
        val remoteContact = sampleContacts().last()
        val remoteEntities = listOf(
            ContactSyncAdapter.toSyncEntity(remoteContact, hlc = hlc(1_700_300_100_000L, 1, "device-b"))
        )
        val validRemoteBlob = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(1_700_300_100_000L, 1, "device-b"),
            entities = remoteEntities,
            passphrase = passphrase
        )
        val wrongAppBlob = buildEncryptedSnapshot(
            appId = "notes",
            deviceId = "device-b",
            hlcTimestamp = hlc(1_700_300_100_000L, 1, "device-b"),
            entities = remoteEntities,
            passphrase = passphrase
        )
        val corruptJsonBlob = PharosVaultStream.encryptBytes(
            plaintext = "{not-valid-snapshot-json".toByteArray(Charsets.UTF_8),
            password = passphrase.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )
        val tamperedHashBlob = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(1_700_300_100_000L, 1, "device-b"),
            entities = remoteEntities,
            passphrase = passphrase,
            sha256Override = "f".repeat(64)
        )

        val cases = listOf(
            Triple("download IOException", FakeRemoteStorage(downloadError = IOException(secretError)), SyncFailureReason.NETWORK_ERROR),
            Triple("garbage remote blob", FakeRemoteStorage(blob = "corrupt-bytes".toByteArray()), SyncFailureReason.AUTH_FAILED),
            Triple("wrong passphrase on valid remote", FakeRemoteStorage(blob = validRemoteBlob), SyncFailureReason.AUTH_FAILED),
            Triple("encrypted corrupt json", FakeRemoteStorage(blob = corruptJsonBlob), SyncFailureReason.CORRUPT_SNAPSHOT),
            Triple("tampered sha256", FakeRemoteStorage(blob = tamperedHashBlob), SyncFailureReason.CORRUPT_SNAPSHOT),
            Triple("appId mismatch", FakeRemoteStorage(blob = wrongAppBlob), SyncFailureReason.APP_MISMATCH),
            Triple("upload returns false", FakeRemoteStorage(blob = validRemoteBlob, uploadResult = false), SyncFailureReason.UPLOAD_FAILED),
            Triple("upload IOException", FakeRemoteStorage(blob = validRemoteBlob, uploadError = IOException(secretError)), SyncFailureReason.NETWORK_ERROR)
        )

        for ((label, storage, expectedReason) in cases) {
            val store = FakeHlcStore(initial = mapOf(appId to initialHlc))
            val engine = SyncEngine(
                appId = appId,
                deviceId = "device-a",
                clock = HybridLogicalClock("device-a", nowMillis = { 1_700_300_000_000L }),
                hlcStore = store
            )
            val attemptPassword = if (label == "wrong passphrase on valid remote") {
                "incorrect-$passphrase".toCharArray()
            } else {
                passphrase.toCharArray()
            }
            val (result, returned) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = storage,
                passphraseProvider = { attemptPassword }
            )

            assertTrue("$label: passphrase must be wiped", attemptPassword.all { it == '\u0000' })
            assertTrue("$label: expected Failure, got $result", result is SyncResult.Failure)
            val failure = result as SyncResult.Failure
            assertEquals("$label: unexpected failure reason", expectedReason, failure.reason)
            assertSame("$label: must return original localEntities reference", localEntities, returned)
            assertEquals("$label: HLC store must not save on failure", 0, store.saveCalls)
            assertEquals("$label: HLC store value must stay unchanged", initialHlc, store.values[appId])
            assertFalse("$label: leaked passphrase", failure.message.contains(passphrase))
            assertFalse("$label: leaked internal error detail", failure.message.contains(secretError))
            assertFalse("$label: leaked contact display name", failure.message.contains("Елена"))
            assertFalse("$label: leaked remote contact name", failure.message.contains("Дмитрий"))
        }
    }

    @Test
    fun passphraseWipingContractHoldsAcrossSuccessFailureAndCancellation() = runTest {
        // 1. Encrypt/decrypt invalid-parameter and error paths.
        val badChunkPw = "wipe-on-bad-chunk".toCharArray()
        var chunkRejected = false
        try {
            PharosVaultStream.encryptBytes(ByteArray(4), badChunkPw, chunkSize = 128, iterations = TEST_KDF_ITERATIONS)
        } catch (_: IllegalArgumentException) {
            chunkRejected = true
        }
        assertTrue(chunkRejected)
        assertTrue(badChunkPw.all { it == '\u0000' })

        val badIterPw = "wipe-on-bad-iter".toCharArray()
        var iterRejected = false
        try {
            PharosVaultStream.encryptBytes(ByteArray(4), badIterPw, chunkSize = SMALL_CHUNK_SIZE, iterations = 10)
        } catch (_: IllegalArgumentException) {
            iterRejected = true
        }
        assertTrue(iterRejected)
        assertTrue(badIterPw.all { it == '\u0000' })

        // 2. SyncEngine cancellation propagates while still wiping passphrase and keeping HLC intact.
        val appId = ContactsSyncController.APP_ID
        val initialHlc = HlcTimestamp(1_700_400_000_000L, 2, "device-a")
        val store = FakeHlcStore(initial = mapOf(appId to initialHlc))
        val engine = SyncEngine(appId = appId, deviceId = "device-a", hlcStore = store)
        val cancelPw = "wipe-on-cancel".toCharArray()
        val local = listOf(ContactSyncAdapter.toSyncEntity(sampleContacts().first(), hlc = initialHlc.toString()))
        try {
            engine.synchronize(
                localEntities = local,
                remoteStorage = FakeRemoteStorage(downloadError = CancellationException("stopped")),
                passphraseProvider = { cancelPw }
            )
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected.
        } finally {
            assertTrue("passphrase must be wiped on cancellation", cancelPw.all { it == '\u0000' })
        }
        assertEquals(0, store.saveCalls)
        assertEquals(initialHlc, store.values[appId])

        // 3. ContactsSyncController wipes passphrase and sensitive byte buffers in finally blocks.
        val controllerSource = resolveExistingFile(
            "src/main/java/team/pharos/contacts/data/ContactsSyncController.kt",
            "app-contacts/src/main/java/team/pharos/contacts/data/ContactsSyncController.kt"
        ).readText(Charsets.UTF_8)
        listOf(
            "fun exportEncryptedVault",
            "fun importEncryptedVault",
            "suspend fun exportToSaf",
            "suspend fun importFromSaf",
            "suspend fun syncWithSafBridge"
        ).forEach { signature ->
            val body = extractFunctionBody(controllerSource, signature)
            assertTrue("$signature must copy passphrase", body.contains("passphrase.copyOf()"))
            assertTrue("$signature must wipe passphraseCopy", body.contains("passphraseCopy.fill('\\u0000')"))
            assertTrue("$signature must wipe caller passphrase", body.contains("passphrase.fill('\\u0000')"))
            assertTrue("$signature must wipe inside finally block", body.contains("finally"))
        }
    }

    @Test
    fun contactsSyncControllerUsesRunCatchingCancellableAndEncryptsBeforeOpeningOutputStream() {
        val controllerFile = resolveExistingFile(
            "src/main/java/team/pharos/contacts/data/ContactsSyncController.kt",
            "app-contacts/src/main/java/team/pharos/contacts/data/ContactsSyncController.kt"
        )
        val controllerSource = controllerFile.readText(Charsets.UTF_8)
        val strippedController = stripCommentsAndStrings(controllerSource)

        // Never open an OutputStream directly before encrypting payload bytes.
        assertFalse(
            "ContactsSyncController.kt must not call openOutputStream directly",
            strippedController.contains("openOutputStream(")
        )
        val exportToSafBody = extractFunctionBody(controllerSource, "suspend fun exportToSaf")
        val writeAfterPrepareIndex = exportToSafBody.indexOf("SafFileHelper.writeBytesAfterPrepare")
        val encryptCallIndex = exportToSafBody.indexOf("exportEncryptedVault(")
        assertTrue(
            "exportToSaf must delegate writes to SafFileHelper.writeBytesAfterPrepare",
            writeAfterPrepareIndex >= 0
        )
        assertTrue(
            "exportToSaf must encrypt inside the prepare lambda before opening the destination stream",
            encryptCallIndex > writeAfterPrepareIndex
        )

        val safHelperSource = resolveExistingFile(
            "../core/common/src/main/java/team/pharos/common/SafFileHelper.kt",
            "core/common/src/main/java/team/pharos/common/SafFileHelper.kt"
        ).readText(Charsets.UTF_8)
        val writeHelperBody = extractFunctionBody(safHelperSource, "fun writeBytesAfterPrepare")
        val prepareIndex = writeHelperBody.indexOf("prepare()")
        val openStreamIndex = writeHelperBody.indexOf("openTruncatedOutputStream(")
        assertTrue(
            "SafFileHelper.writeBytesAfterPrepare must call prepare() before openTruncatedOutputStream()",
            prepareIndex in 0 until openStreamIndex
        )

        // Every suspend function must use runCatchingCancellable instead of raw runCatching.
        assertTrue(
            "ContactsSyncController.kt must use runCatchingCancellable in suspend functions",
            strippedController.contains("runCatchingCancellable")
        )
        val suspendFunctions = extractSuspendFunctions(controllerSource)
        assertTrue("Expected suspend functions in ContactsSyncController.kt", suspendFunctions.isNotEmpty())
        val rawRunCatchingRegex = Regex("""\brunCatching\s*\{""")
        for ((name, body) in suspendFunctions) {
            val cleanedBody = stripCommentsAndStrings(body)
            assertFalse(
                "suspend fun $name must use runCatchingCancellable instead of raw runCatching",
                rawRunCatchingRegex.containsMatchIn(cleanedBody)
            )
        }
    }

    private fun ByteArray.containsSubarray(needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > size) return false
        outer@ for (i in 0..(size - needle.size)) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun resolveExistingFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private fun extractSuspendFunctions(source: String): List<Pair<String, String>> {
        val signatureRegex = Regex("""\bsuspend\s+fun\s+([A-Za-z0-9_]+)\s*\(""")
        return signatureRegex.findAll(source).map { match ->
            val name = match.groupValues[1]
            name to extractFunctionBody(source, match.value)
        }.toList()
    }

    private fun extractFunctionBody(source: String, signatureSnippet: String): String {
        val start = source.indexOf(signatureSnippet)
        require(start >= 0) { "Function signature not found: $signatureSnippet" }
        val openBrace = findFunctionBodyStart(source, start + signatureSnippet.length)
        val closeBrace = findMatchingBrace(source, openBrace)
        return source.substring(openBrace, closeBrace + 1)
    }

    private fun findFunctionBodyStart(source: String, fromIndex: Int): Int {
        var i = fromIndex
        var parenDepth = 0
        while (i < source.length) {
            val ch = source[i]
            when {
                ch == '(' -> parenDepth++
                ch == ')' -> if (parenDepth > 0) parenDepth--
                ch == '{' && parenDepth == 0 -> return i
            }
            i++
        }
        error("Opening brace for function body not found from index $fromIndex")
    }

    private fun findMatchingBrace(source: String, openBraceIndex: Int): Int {
        var depth = 0
        var i = openBraceIndex
        while (i < source.length) {
            val ch = source[i]
            when {
                ch == '/' && i + 1 < source.length && source[i + 1] == '/' -> {
                    i = source.indexOf('\n', i + 2).let { if (it < 0) source.length else it + 1 }
                    continue
                }
                ch == '/' && i + 1 < source.length && source[i + 1] == '*' -> {
                    val end = source.indexOf("*/", i + 2)
                    i = if (end < 0) source.length else end + 2
                    continue
                }
                ch == '"' -> {
                    i = skipQuoted(source, i, '"')
                    continue
                }
                ch == '\'' -> {
                    i = skipQuoted(source, i, '\'')
                    continue
                }
                ch == '{' -> depth++
                ch == '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        error("Unmatched opening brace at index $openBraceIndex")
    }

    private fun skipQuoted(source: String, start: Int, quote: Char): Int {
        var i = start + 1
        while (i < source.length) {
            val ch = source[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            if (ch == quote) return i + 1
            i++
        }
        return source.length
    }

    private fun stripCommentsAndStrings(source: String): String {
        val sb = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            when {
                ch == '/' && i + 1 < source.length && source[i + 1] == '/' -> {
                    i = source.indexOf('\n', i + 2).let { if (it < 0) source.length else it }
                }
                ch == '/' && i + 1 < source.length && source[i + 1] == '*' -> {
                    val end = source.indexOf("*/", i + 2)
                    i = if (end < 0) source.length else end + 2
                }
                ch == '"' -> {
                    i = skipQuoted(source, i, '"')
                    sb.append("\"\"")
                }
                ch == '\'' -> {
                    i = skipQuoted(source, i, '\'')
                    sb.append("''")
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private companion object {
        const val PHAR02_HEADER_BYTES = 60
        const val SALT_START = 16
        const val SALT_END = 48
        const val NONCE_START = 48
        const val NONCE_END = 60
        const val GCM_TAG_BYTES = 16
        const val DEFAULT_CHUNK_SIZE = 65_536
        const val SMALL_CHUNK_SIZE = 1_024
        const val TEST_KDF_ITERATIONS = 100_000
    }
}
