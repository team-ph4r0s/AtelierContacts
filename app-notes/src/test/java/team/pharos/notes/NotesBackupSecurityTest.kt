package team.pharos.notes

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.notes.core.NoteEdgeStyle
import team.pharos.notes.core.NoteLinkColorMode
import team.pharos.notes.core.NoteLinkColorPreset
import team.pharos.notes.core.NoteLinkColorState
import team.pharos.notes.core.canonicalEdgeKey
import team.pharos.notes.core.uidEdgeKey
import team.pharos.notes.data.NoteEntity
import team.pharos.notes.data.NoteLinkColorStore
import team.pharos.notes.data.NotebookEntity
import team.pharos.notes.sync.NotesSyncCodec
import team.pharos.notes.sync.NotesSyncSnapshot
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

class NotesBackupSecurityTest {

    @Test
    fun phar02RoundTripPreservesLinkColorsStylesTagsCyrillicEmojiAndLockedCiphertext() {
        val linkState = NoteLinkColorState(
            mode = NoteLinkColorMode.CUSTOM_OR_TAG,
            edgeStyles = linkedMapOf(
                uidEdgeKey("uid-alpha-01", "uid-locked-02") to NoteEdgeStyle(
                    colorArgb = NoteLinkColorPreset.ROSE.colorArgb,
                    relationLabel = "секрет 🔐"
                ),
                canonicalEdgeKey(10L, 20L) to NoteEdgeStyle(
                    colorArgb = NoteLinkColorPreset.EMERALD.colorArgb,
                    relationLabel = "project link"
                )
            ),
            tagColors = linkedMapOf(
                "важное" to NoteLinkColorPreset.AMBER.colorArgb,
                "contact" to NoteLinkColorPreset.COBALT.colorArgb,
                "🔒" to NoteLinkColorPreset.INDIGO.colorArgb
            )
        )
        val linkColorsJson = NoteLinkColorStore.encodeSnapshotJson(linkState)
        assertTrue("Encoded link colors JSON must not be blank", linkColorsJson.isNotBlank())

        val lockedSecretMarker = "PLAINTEXT_LOCKED_SECRET_DO_NOT_LEAK_948271"
        val lockedCiphertext = ByteArray(64) { index -> ((index * 53 + 17) and 0xFF).toByte() }.apply {
            this[0] = 0x50
            this[1] = 0x48
            this[2] = 0x00
            this[63] = 0xFE.toByte()
        }

        val snapshot = NotesSyncSnapshot(
            notebooks = listOf(
                NotebookEntity(
                    id = 1L,
                    name = "Личное 📓",
                    colorArgb = 0xFF9C580C.toInt(),
                    isDefault = true,
                    createdAtMillis = BASE_MILLIS
                ),
                NotebookEntity(
                    id = 2L,
                    name = "Проект «Омега» 🚀",
                    colorArgb = 0xFF1D5BD6.toInt(),
                    isDefault = false,
                    createdAtMillis = BASE_MILLIS + 10_000L
                )
            ),
            notes = listOf(
                NoteEntity(
                    id = 10L,
                    uid = "uid-alpha-01",
                    notebookId = 1L,
                    title = "План поездки ✈️ — Москва",
                    contentMarkdown = "Маршрут: [[Защищённая запись]]\n- [x] Билеты 🎫\nПривет, мир! 🌍",
                    tagsCsv = "важное,contact,🔒",
                    colorArgb = NoteLinkColorPreset.TEAL.colorArgb,
                    isPinned = true,
                    isArchived = false,
                    isTrashed = false,
                    isLocked = false,
                    encryptedPayload = null,
                    createdAtMillis = BASE_MILLIS,
                    updatedAtMillis = BASE_MILLIS + 5_000L,
                    trashedAtMillis = null
                ),
                NoteEntity(
                    id = 20L,
                    uid = "uid-locked-02",
                    notebookId = 2L,
                    title = "Защищённая запись",
                    contentMarkdown = "",
                    tagsCsv = "private",
                    colorArgb = 0,
                    isPinned = false,
                    isArchived = false,
                    isTrashed = false,
                    isLocked = true,
                    encryptedPayload = lockedCiphertext,
                    createdAtMillis = BASE_MILLIS + 2_000L,
                    updatedAtMillis = BASE_MILLIS + 6_000L,
                    trashedAtMillis = null
                )
            ),
            linkColorsJson = linkColorsJson
        )

        val encodedPlain = NotesSyncCodec.encode(snapshot)
        assertEquals(FLAG_HAS_LINK_COLORS, encodedPlain[FLAGS_HEADER_OFFSET])
        assertFalse(
            "Locked secret marker must never appear in encoded snapshot",
            containsUtf8(encodedPlain, lockedSecretMarker)
        )

        val passphrase = VALID_PASSPHRASE.toCharArray()
        val vaultBytes = PharosVaultStream.encryptBytes(
            plaintext = encodedPlain,
            password = passphrase,
            iterations = TEST_KDF_ITERATIONS
        )
        assertTrue("Encrypt must wipe caller passphrase", passphrase.all { it == '\u0000' })
        assertEquals("PHAR02", String(vaultBytes, 0, 6, StandardCharsets.US_ASCII))
        assertFalse(
            "Plaintext note title must not appear in PHAR02 ciphertext",
            containsUtf8(vaultBytes, "Москва")
        )
        assertFalse(
            "Link color metadata must not appear in PHAR02 ciphertext",
            containsUtf8(vaultBytes, "project link")
        )
        assertFalse(
            "Locked secret marker must not appear in PHAR02 ciphertext",
            containsUtf8(vaultBytes, lockedSecretMarker)
        )

        val decrypted = PharosVaultStream.decryptBytes(vaultBytes, VALID_PASSPHRASE.toCharArray())
        val restored = NotesSyncCodec.decode(decrypted)
        assertEquals(snapshot.notebooks.sortedBy { it.id }, restored.notebooks)
        assertEquals(snapshot.notes.sortedBy { it.uid }, restored.notes)
        assertEquals(linkColorsJson, restored.linkColorsJson)

        val restoredLocked = restored.notes.first { it.uid == "uid-locked-02" }
        assertTrue(restoredLocked.isLocked)
        assertEquals("", restoredLocked.contentMarkdown)
        assertArrayEquals(lockedCiphertext, restoredLocked.encryptedPayload)

        val restoredLinkState = NoteLinkColorStore.decodeSnapshotJson(restored.linkColorsJson!!)
        assertNotNull(restoredLinkState)
        assertEquals(linkState, restoredLinkState)

        // Verify SyncEntity conversion also preserves meta:link_colors and locked ciphertext.
        val clock = HybridLogicalClock("notes-sec-device", nowMillis = { BASE_MILLIS })
        val syncEntities = NotesSyncCodec.toSyncEntities(snapshot, clock)
        assertTrue(syncEntities.any { it.entityId == "meta:link_colors" && it.entityType == "meta_link_colors" })
        val roundTrippedSnapshot = NotesSyncCodec.fromSyncEntities(syncEntities)
        assertEquals(linkColorsJson, roundTrippedSnapshot.linkColorsJson)
        assertArrayEquals(
            lockedCiphertext,
            roundTrippedSnapshot.notes.first { it.uid == "uid-locked-02" }.encryptedPayload
        )
    }

    @Test
    fun backwardCompatibilityDecodesLegacyV1SnapshotWithoutLinkColorsFlag() {
        val notebook = NotebookEntity(
            id = 1L,
            name = "Legacy",
            colorArgb = 0xFF64748B.toInt(),
            isDefault = true,
            createdAtMillis = BASE_MILLIS
        )
        val note = NoteEntity(
            id = 7L,
            uid = "uid-legacy-v1",
            notebookId = 1L,
            title = "Старая заметка",
            contentMarkdown = "Тело без метаданных цветов",
            tagsCsv = "legacy",
            colorArgb = 0,
            isPinned = false,
            isArchived = false,
            isTrashed = false,
            isLocked = false,
            encryptedPayload = null,
            createdAtMillis = BASE_MILLIS,
            updatedAtMillis = BASE_MILLIS + 1_000L,
            trashedAtMillis = null
        )

        val legacyBytes = buildV1PlainSnapshot(notebook, note)
        assertEquals(FLAGS_NONE, legacyBytes[FLAGS_HEADER_OFFSET])

        val decodedDirect = NotesSyncCodec.decode(legacyBytes)
        assertNull("v1 snapshot without flag 0x02 must decode linkColorsJson as null", decodedDirect.linkColorsJson)
        assertEquals(listOf(notebook), decodedDirect.notebooks)
        assertEquals(listOf(note), decodedDirect.notes)

        val encryptedLegacy = PharosVaultStream.encryptBytes(
            plaintext = legacyBytes,
            password = VALID_PASSPHRASE.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )
        val decryptedLegacy = PharosVaultStream.decryptBytes(encryptedLegacy, VALID_PASSPHRASE.toCharArray())
        val decodedFromVault = NotesSyncCodec.decode(decryptedLegacy)
        assertNull(decodedFromVault.linkColorsJson)
        assertEquals(listOf(note), decodedFromVault.notes)

        // Flipping flag from 0x00 to 0x02 without trailing JSON string must fail closed.
        val mismatchedFlag = legacyBytes.copyOf().apply { this[FLAGS_HEADER_OFFSET] = FLAG_HAS_LINK_COLORS }
        assertThrowsIllegalArgument("flag 0x02 missing linkColorsJson") {
            NotesSyncCodec.decode(mismatchedFlag)
        }
        val unknownFlag = legacyBytes.copyOf().apply { this[FLAGS_HEADER_OFFSET] = 0x03 }
        assertThrowsIllegalArgument("unknown flags byte 0x03") {
            NotesSyncCodec.decode(unknownFlag)
        }
    }

    @Test
    fun singleBitFlipsAcrossHeaderSaltNonceCiphertextAndTagEmitZeroBytes() {
        val plain = NotesSyncCodec.encode(sampleSnapshotWithLinkColors())
        val vault = PharosVaultStream.encryptBytes(
            plaintext = plain,
            password = VALID_PASSPHRASE.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )
        assertTrue("Expected single-chunk PHAR02 vault > 80 bytes", vault.size > PHAR02_HEADER_BYTES + 20)

        val tagStart = vault.size - GCM_TAG_BYTES
        val ciphertextStart = PHAR02_HEADER_BYTES + CHUNK_LEN_BYTES
        val ciphertextMid = ciphertextStart + (tagStart - ciphertextStart) / 2
        val targetOffsets = linkedMapOf(
            "magic-0" to (0 to 0x01),
            "magic-5" to (5 to 0x02),
            "version" to (6 to 0x01),
            "kdf-id" to (7 to 0x01),
            "iterations-high" to (8 to 0x80),
            "iterations-low" to (11 to 0x01),
            "chunk-size-high" to (12 to 0x80),
            "chunk-size-low" to (15 to 0x01),
            "salt-start" to (16 to 0x01),
            "salt-mid" to (31 to 0x40),
            "salt-end" to (47 to 0x80),
            "nonce-start" to (48 to 0x01),
            "nonce-mid" to (54 to 0x10),
            "nonce-end" to (59 to 0x80),
            "chunk-len-lsb" to (63 to 0x01),
            "ciphertext-start" to (ciphertextStart to 0x01),
            "ciphertext-mid" to (ciphertextMid to 0x20),
            "ciphertext-end" to (tagStart - 1 to 0x80),
            "gcm-tag-start" to (tagStart to 0x01),
            "gcm-tag-mid" to (tagStart + 8 to 0x08),
            "gcm-tag-end" to (vault.size - 1 to 0x80)
        )

        for ((label, offsetAndMask) in targetOffsets) {
            val (offset, mask) = offsetAndMask
            val tampered = vault.copyOf()
            tampered[offset] = (tampered[offset].toInt() xor mask).toByte()
            assertDecryptStreamRejectsWithZeroOutput(label, tampered, VALID_PASSPHRASE)
        }
    }

    @Test
    fun truncationAndTrailingBytesEmitZeroBytesOnDecryptStream() {
        val plain = NotesSyncCodec.encode(sampleSnapshotWithLinkColors())
        val vault = PharosVaultStream.encryptBytes(
            plaintext = plain,
            password = VALID_PASSPHRASE.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )

        val truncationLengths = listOf(
            0,
            1,
            5,
            6,
            PHAR02_HEADER_BYTES - 1,
            PHAR02_HEADER_BYTES,
            PHAR02_HEADER_BYTES + CHUNK_LEN_BYTES - 1,
            PHAR02_HEADER_BYTES + CHUNK_LEN_BYTES,
            vault.size / 2,
            vault.size - GCM_TAG_BYTES,
            vault.size - 1
        )
        for (length in truncationLengths) {
            assertDecryptStreamRejectsWithZeroOutput(
                label = "truncated-at-$length",
                inputBytes = vault.copyOf(length),
                passphrase = VALID_PASSPHRASE
            )
        }

        val trailingVariants = linkedMapOf(
            "trailing-1-byte" to (vault + byteArrayOf(0x00)),
            "trailing-4-bytes" to (vault + byteArrayOf(0x01, 0x02, 0x03, 0x04)),
            "trailing-32-bytes" to (vault + ByteArray(32) { it.toByte() }),
            "trailing-duplicate-chunk" to (vault + vault.copyOfRange(PHAR02_HEADER_BYTES, vault.size))
        )
        for ((label, candidate) in trailingVariants) {
            assertDecryptStreamRejectsWithZeroOutput(label, candidate, VALID_PASSPHRASE)
        }
    }

    @Test
    fun wrongPassphraseEmitsZeroBytesAndWipesPassphraseBuffer() {
        val plain = NotesSyncCodec.encode(sampleSnapshotWithLinkColors())
        val vault = PharosVaultStream.encryptBytes(
            plaintext = plain,
            password = VALID_PASSPHRASE.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )

        val wrong = "wrong-passphrase-12345".toCharArray()
        val output = ByteArrayOutputStream()
        try {
            PharosVaultStream.decryptStream(ByteArrayInputStream(vault), output, wrong)
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
        assertEquals("Zero partial bytes may be emitted on auth failure", 0, output.size())
        assertTrue("Passphrase buffer must be wiped after decrypt failure", wrong.all { it == '\u0000' })
    }

    @Test
    fun syncEngineFailurePathsPreserveLocalNotesAndHlcAtomically() = runBlocking {
        val clock = HybridLogicalClock("notes-sec-a", nowMillis = { BASE_MILLIS })
        val seededHlc = clock.tick()
        val hlcStore = RecordingHlcStore().apply { save("notes", seededHlc) }
        val initialSaves = hlcStore.saveCalls
        val initialClock = clock.current()

        val localSnapshot = sampleSnapshotWithLinkColors()
        val localEntities = NotesSyncCodec.toSyncEntities(localSnapshot, clock)
        val expectedHlcAfterPrepare = clock.current()
        hlcStore.save("notes", expectedHlcAfterPrepare)
        val committedHlcBeforeFailures = hlcStore.load("notes")!!
        val savesBeforeFailures = hlcStore.saveCalls

        val engine = SyncEngine(
            appId = "notes",
            deviceId = "notes-sec-a",
            clock = clock,
            hlcStore = hlcStore
        )

        // 1. Wrong passphrase
        val validRemoteBlob = buildEncryptedSyncSnapshot(
            appId = "notes",
            deviceId = "notes-sec-b",
            hlcTimestamp = HlcTimestamp(BASE_MILLIS + 30_000L, 1, "notes-sec-b").toString(),
            entities = localEntities,
            passphrase = VALID_PASSPHRASE
        )
        val authStorage = TrackingRemoteStorage(blob = validRemoteBlob)
        val (authRes, authLocal) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = authStorage,
            passphraseProvider = { "incorrect-sync-pass".toCharArray() }
        )
        assertFailurePreservesState(
            expectedReason = SyncFailureReason.AUTH_FAILED,
            result = authRes,
            expectedEntities = localEntities,
            actualEntities = authLocal,
            expectedHlc = committedHlcBeforeFailures,
            expectedSaves = savesBeforeFailures,
            hlcStore = hlcStore,
            storage = authStorage,
            expectUploadAttempt = false
        )

        // 2. Corrupt snapshot (valid PHAR02 envelope around non-JSON payload)
        val corruptStorage = TrackingRemoteStorage(
            blob = PharosVaultStream.encryptBytes(
                plaintext = "corrupted-payload{{{".toByteArray(StandardCharsets.UTF_8),
                password = VALID_PASSPHRASE.toCharArray(),
                iterations = TEST_KDF_ITERATIONS
            )
        )
        val (corruptRes, corruptLocal) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = corruptStorage,
            passphraseProvider = { VALID_PASSPHRASE.toCharArray() }
        )
        assertFailurePreservesState(
            expectedReason = SyncFailureReason.CORRUPT_SNAPSHOT,
            result = corruptRes,
            expectedEntities = localEntities,
            actualEntities = corruptLocal,
            expectedHlc = committedHlcBeforeFailures,
            expectedSaves = savesBeforeFailures,
            hlcStore = hlcStore,
            storage = corruptStorage,
            expectUploadAttempt = false
        )

        // 3. Wrong appId snapshot
        val mismatchStorage = TrackingRemoteStorage(
            blob = buildEncryptedSyncSnapshot(
                appId = "contacts",
                deviceId = "notes-sec-b",
                hlcTimestamp = HlcTimestamp(BASE_MILLIS + 40_000L, 2, "notes-sec-b").toString(),
                entities = localEntities,
                passphrase = VALID_PASSPHRASE
            )
        )
        val (mismatchRes, mismatchLocal) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = mismatchStorage,
            passphraseProvider = { VALID_PASSPHRASE.toCharArray() }
        )
        assertFailurePreservesState(
            expectedReason = SyncFailureReason.APP_MISMATCH,
            result = mismatchRes,
            expectedEntities = localEntities,
            actualEntities = mismatchLocal,
            expectedHlc = committedHlcBeforeFailures,
            expectedSaves = savesBeforeFailures,
            hlcStore = hlcStore,
            storage = mismatchStorage,
            expectUploadAttempt = false
        )

        // 4. Upload failure
        val uploadFailStorage = TrackingRemoteStorage(blob = null, uploadResult = false)
        val (uploadRes, uploadLocal) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = uploadFailStorage,
            passphraseProvider = { VALID_PASSPHRASE.toCharArray() }
        )
        assertFailurePreservesState(
            expectedReason = SyncFailureReason.UPLOAD_FAILED,
            result = uploadRes,
            expectedEntities = localEntities,
            actualEntities = uploadLocal,
            expectedHlc = committedHlcBeforeFailures,
            expectedSaves = savesBeforeFailures,
            hlcStore = hlcStore,
            storage = uploadFailStorage,
            expectUploadAttempt = true
        )

        assertTrue(initialSaves >= 1)
        assertEquals(expectedHlcAfterPrepare, clock.current())
        assertTrue(clock.current() >= initialClock)
    }

    @Test
    fun noteLinkColorStoreRejectsOversizedDeeplyNestedAndMalformedJson() {
        val oversized = "{\"v\":1,\"mode\":\"BY_TAG\",\"edges\":{},\"tags\":{\"x\":1}}" +
            " ".repeat(NoteLinkColorStore.MAX_SNAPSHOT_JSON_BYTES)
        assertNull("Oversized JSON must be rejected", NoteLinkColorStore.decodeSnapshotJson(oversized))

        val depth5 = "{\"v\":1,\"edges\":{\"a\":{\"b\":{\"c\":{\"d\":1}}}}}"
        assertNull("Nesting deeper than MAX_DEPTH=4 must be rejected", NoteLinkColorStore.decodeSnapshotJson(depth5))

        val extremeNesting = buildString {
            append("{\"v\":1,\"edges\":")
            repeat(400) { append("{\"k\":") }
            append('1')
            repeat(400) { append('}') }
            append('}')
        }
        assertNull("Extreme nesting must be rejected safely without stack overflow", NoteLinkColorStore.decodeSnapshotJson(extremeNesting))

        val malformedInputs = listOf(
            "",
            "   ",
            "[]",
            "\"just-a-string\"",
            "12345",
            "{\"v\":2,\"mode\":\"CUSTOM_OR_TAG\",\"edges\":{},\"tags\":{}}",
            "{\"v\":0,\"mode\":\"CUSTOM_OR_TAG\",\"edges\":{},\"tags\":{}}",
            "{\"v\":1,\"edges\":{},\"tags\":{}} trailing",
            "{\"v\":1,\"edges\":{\"a\":{\"c\":1,\"l\":\"bad\\xescape\"}}}",
            "{\"v\":1,\"edges\":{\"a\":{\"c\":1,\"l\":\"bad\\u12ZZ\"}}}",
            "{\"v\":1,\"edges\":{\"a\":{\"c\":1,\"l\":\"unterminated}}}",
            "{\"v\":1,\"tags\":{\"x\":99999999999999999999999999}}",
            "{\"v\":1,\"edges\":{\"a\":{\"c\":tru}}}",
            "{\"v\":1,\"edges\":",
            "{\"v\":1,\"mode\":\"BY_TAG\" \"tags\":{}}"
        )
        for (input in malformedInputs) {
            assertNull("Expected rejection for malformed linkColorsJson: $input", NoteLinkColorStore.decodeSnapshotJson(input))
        }

        // Valid JSON with unknown mode, oversized edge key, invalid value type, and control chars degrades safely.
        val oversizedKey = "k".repeat(600)
        val mixedValid = "{\"v\":1,\"mode\":\"UNKNOWN_FUTURE_MODE\"," +
            "\"edges\":{\"$oversizedKey\":{\"c\":123},\"bad\":\"not-obj\",\"1->2\":{\"c\":-123456,\"l\":\"line1\\nline2\\tok\"}}," +
            "\"tags\":{\"#Work\":-65536,\"zero\":0,\"\":\"ignore\"}}"
        val parsed = NoteLinkColorStore.decodeSnapshotJson(mixedValid)
        assertNotNull(parsed)
        assertEquals(NoteLinkColorMode.CUSTOM_OR_TAG, parsed!!.mode)
        assertEquals(1, parsed.edgeStyles.size)
        assertEquals(NoteEdgeStyle(colorArgb = -123456, relationLabel = "line1 line2 ok"), parsed.edgeStyles["1->2"])
        assertEquals(mapOf("work" to -65536), parsed.tagColors)
    }

    @Test
    fun safExportFunctionsUseSafFileHelperInsteadOfDirectOpenOutputStream() {
        val syncControllerSource = readProjectSource(
            "src/main/java/team/pharos/notes/sync/NotesSyncController.kt",
            "app-notes/src/main/java/team/pharos/notes/sync/NotesSyncController.kt"
        )
        val exportToSafBody = extractFunctionBody(syncControllerSource, "suspend fun exportToSaf(")
        assertFalse(
            "NotesSyncController.exportToSaf must not call openOutputStream( directly before encrypting",
            exportToSafBody.contains("openOutputStream(")
        )
        assertTrue(
            "NotesSyncController.exportToSaf must write via SafFileHelper.openTruncatedOutputStream or writeBytesAfterPrepare",
            exportToSafBody.contains("SafFileHelper.openTruncatedOutputStream") ||
                exportToSafBody.contains("SafFileHelper.writeBytesAfterPrepare")
        )

        val viewModelSource = readProjectSource(
            "src/main/java/team/pharos/notes/ui/NotesViewModel.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesViewModel.kt"
        )
        val exportNoteBody = extractFunctionBody(viewModelSource, "fun exportNoteToUri(")
        assertFalse(
            "NotesViewModel.exportNoteToUri must not call openOutputStream( directly before rendering",
            exportNoteBody.contains("openOutputStream(")
        )
        assertTrue(
            "NotesViewModel.exportNoteToUri must write via SafFileHelper.openTruncatedOutputStream or writeBytesAfterPrepare",
            exportNoteBody.contains("SafFileHelper.openTruncatedOutputStream") ||
                exportNoteBody.contains("SafFileHelper.writeBytesAfterPrepare")
        )
    }

    private fun sampleSnapshotWithLinkColors(): NotesSyncSnapshot {
        val linkJson = NoteLinkColorStore.encodeSnapshotJson(
            NoteLinkColorState(
                mode = NoteLinkColorMode.BY_TAG,
                edgeStyles = mapOf(
                    uidEdgeKey("uid-1", "uid-2") to NoteEdgeStyle(
                        colorArgb = NoteLinkColorPreset.COBALT.colorArgb,
                        relationLabel = "refers"
                    )
                ),
                tagColors = mapOf("urgent" to NoteLinkColorPreset.ROSE.colorArgb)
            )
        )
        return NotesSyncSnapshot(
            notebooks = listOf(
                NotebookEntity(id = 1L, name = "Основной", isDefault = true, createdAtMillis = BASE_MILLIS)
            ),
            notes = listOf(
                NoteEntity(
                    id = 1L,
                    uid = "uid-1",
                    notebookId = 1L,
                    title = "Заметка 1",
                    contentMarkdown = "Ссылка на [[Заметка 2]]",
                    tagsCsv = "urgent",
                    createdAtMillis = BASE_MILLIS,
                    updatedAtMillis = BASE_MILLIS + 1_000L
                ),
                NoteEntity(
                    id = 2L,
                    uid = "uid-2",
                    notebookId = 1L,
                    title = "Заметка 2",
                    contentMarkdown = "",
                    isLocked = true,
                    encryptedPayload = ByteArray(32) { (it * 7 + 3).toByte() },
                    createdAtMillis = BASE_MILLIS + 500L,
                    updatedAtMillis = BASE_MILLIS + 1_500L
                )
            ),
            linkColorsJson = linkJson
        )
    }

    private fun buildV1PlainSnapshot(notebook: NotebookEntity, note: NoteEntity): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(NotesSyncCodec.MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII))
        out.write(NotesSyncCodec.VERSION)
        out.write(FLAGS_NONE.toInt())
        // Notebooks
        out.write(intBytes(1))
        out.write(longBytes(notebook.id))
        writeString(out, notebook.name)
        out.write(intBytes(notebook.colorArgb))
        out.write(if (notebook.isDefault) 1 else 0)
        out.write(longBytes(notebook.createdAtMillis))
        // Notes
        out.write(intBytes(1))
        out.write(longBytes(note.id))
        writeString(out, note.uid)
        out.write(longBytes(note.notebookId))
        writeString(out, note.title)
        writeString(out, note.contentMarkdown)
        writeString(out, note.tagsCsv)
        out.write(intBytes(note.colorArgb))
        out.write(if (note.isPinned) 1 else 0)
        out.write(if (note.isArchived) 1 else 0)
        out.write(if (note.isTrashed) 1 else 0)
        out.write(if (note.isLocked) 1 else 0)
        val payload = note.encryptedPayload
        if (payload == null) {
            out.write(0)
        } else {
            out.write(1)
            out.write(intBytes(payload.size))
            out.write(payload)
        }
        out.write(longBytes(note.createdAtMillis))
        out.write(longBytes(note.updatedAtMillis))
        val trashedAt = note.trashedAtMillis
        if (trashedAt == null) {
            out.write(0)
        } else {
            out.write(1)
            out.write(longBytes(trashedAt))
        }
        return out.toByteArray()
    }

    private fun assertDecryptStreamRejectsWithZeroOutput(
        label: String,
        inputBytes: ByteArray,
        passphrase: String
    ) {
        val output = ByteArrayOutputStream()
        try {
            PharosVaultStream.decryptStream(
                input = ByteArrayInputStream(inputBytes),
                output = output,
                password = passphrase.toCharArray()
            )
            fail("Expected DecryptionAuthException for $label")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
        assertEquals("Partial plaintext emitted for $label", 0, output.size())
    }

    private fun assertFailurePreservesState(
        expectedReason: SyncFailureReason,
        result: SyncResult,
        expectedEntities: List<SyncEntity>,
        actualEntities: List<SyncEntity>,
        expectedHlc: HlcTimestamp,
        expectedSaves: Int,
        hlcStore: RecordingHlcStore,
        storage: TrackingRemoteStorage,
        expectUploadAttempt: Boolean
    ) {
        assertTrue("Expected SyncResult.Failure($expectedReason), got $result", result is SyncResult.Failure)
        assertEquals(expectedReason, (result as SyncResult.Failure).reason)
        assertEquals(expectedEntities, actualEntities)
        assertEquals("HLC must remain unchanged on $expectedReason", expectedHlc, hlcStore.load("notes"))
        assertEquals("HLC save count must not increase on $expectedReason", expectedSaves, hlcStore.saveCalls)
        if (expectUploadAttempt) {
            assertEquals(1, storage.uploadAttempts)
        } else {
            assertEquals("Upload must not be attempted on $expectedReason", 0, storage.uploadAttempts)
        }
    }

    private fun buildEncryptedSyncSnapshot(
        appId: String,
        deviceId: String,
        hlcTimestamp: String,
        entities: List<SyncEntity>,
        passphrase: String
    ): ByteArray {
        val unsigned = SyncSnapshot(
            appId = appId,
            schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION,
            deviceId = deviceId,
            hlcTimestamp = hlcTimestamp,
            entities = entities,
            sha256 = ""
        )
        val digestHex = SyncSnapshot.computeSha256Hex(unsigned.toJsonBytes())
        val signedPlain = unsigned.copy(sha256 = digestHex).toJsonBytes()
        return PharosVaultStream.encryptBytes(
            plaintext = signedPlain,
            password = passphrase.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )
    }

    private fun extractFunctionBody(source: String, signaturePrefix: String): String {
        val start = source.indexOf(signaturePrefix)
        assertTrue("Function signature not found: $signaturePrefix", start >= 0)
        val paramsOpen = source.indexOf('(', start)
        assertTrue("Opening parenthesis not found for $signaturePrefix", paramsOpen >= 0)
        var parenDepth = 0
        var idx = paramsOpen
        while (idx < source.length) {
            when (source[idx]) {
                '(' -> parenDepth++
                ')' -> {
                    parenDepth--
                    if (parenDepth == 0) break
                }
            }
            idx++
        }
        val bodyOpen = source.indexOf('{', idx)
        assertTrue("Opening brace not found for $signaturePrefix", bodyOpen >= 0)

        var depth = 0
        var i = bodyOpen
        while (i < source.length) {
            val ch = source[i]
            if (ch == '/' && i + 1 < source.length && source[i + 1] == '/') {
                val newline = source.indexOf('\n', i + 2)
                i = if (newline < 0) source.length else newline + 1
                continue
            }
            if (ch == '/' && i + 1 < source.length && source[i + 1] == '*') {
                val close = source.indexOf("*/", i + 2)
                i = if (close < 0) source.length else close + 2
                continue
            }
            if (ch == '"') {
                i++
                while (i < source.length) {
                    if (source[i] == '\\') {
                        i += 2
                    } else if (source[i] == '"') {
                        i++
                        break
                    } else {
                        i++
                    }
                }
                continue
            }
            when (ch) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(bodyOpen, i + 1)
                }
            }
            i++
        }
        error("Unclosed function body for $signaturePrefix")
    }

    private fun readProjectSource(vararg candidates: String): String {
        val file = candidates.map(::File).firstOrNull { it.isFile }
            ?: error("Source file not found in any candidate path: ${candidates.joinToString()}")
        return file.readText(StandardCharsets.UTF_8)
    }

    private fun containsUtf8(haystack: ByteArray, needle: String): Boolean {
        val target = needle.toByteArray(StandardCharsets.UTF_8)
        if (target.isEmpty() || target.size > haystack.size) return false
        outer@ for (i in 0..(haystack.size - target.size)) {
            for (j in target.indices) {
                if (haystack[i + j] != target[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun writeString(out: ByteArrayOutputStream, value: String) {
        val utf8 = value.toByteArray(StandardCharsets.UTF_8)
        out.write(intBytes(utf8.size))
        out.write(utf8)
    }

    private fun intBytes(value: Int): ByteArray =
        ByteBuffer.allocate(Int.SIZE_BYTES).putInt(value).array()

    private fun longBytes(value: Long): ByteArray =
        ByteBuffer.allocate(Long.SIZE_BYTES).putLong(value).array()

    private fun assertThrowsIllegalArgument(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    private class TrackingRemoteStorage(
        private var blob: ByteArray? = null,
        private val uploadResult: Boolean = true
    ) : SyncRemoteStorage {
        var uploadAttempts: Int = 0

        override suspend fun downloadLatest(remoteKey: String): ByteArray? = blob?.copyOf()

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            uploadAttempts++
            if (!uploadResult) return false
            blob = encryptedBytes.copyOf()
            return true
        }
    }

    private class RecordingHlcStore : HlcStore {
        private val stored = LinkedHashMap<String, HlcTimestamp>()
        var saveCalls: Int = 0

        override fun load(appId: String): HlcTimestamp? = stored[appId]

        override fun save(appId: String, timestamp: HlcTimestamp) {
            saveCalls++
            val existing = stored[appId]
            if (existing == null || timestamp > existing) {
                stored[appId] = timestamp
            }
        }
    }

    private companion object {
        const val BASE_MILLIS = 1_770_000_000_000L
        const val VALID_PASSPHRASE = "correct-horse-battery-staple-sec"
        const val TEST_KDF_ITERATIONS = 100_000
        const val FLAGS_HEADER_OFFSET = 7
        const val FLAGS_NONE: Byte = 0x00
        const val FLAG_HAS_LINK_COLORS: Byte = 0x02
        const val PHAR02_HEADER_BYTES = 60
        const val CHUNK_LEN_BYTES = 4
        const val GCM_TAG_BYTES = 16
    }
}
