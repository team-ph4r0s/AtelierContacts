package team.pharos.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DirectoryVaultEngineTest {
    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private val fastIterations = 10_000
    private val smallChunkSize = 1_024

    private fun testKey(seed: Byte, size: Int = PharosVaultStream.KEY_BYTES): ByteArray =
        ByteArray(size) { index -> (seed.toInt() + index * 17).toByte() }

    private fun encryptPhrk02(
        payload: ByteArray,
        masterKey: ByteArray,
        suite: VaultCipherSuite,
        chunkSize: Int = PharosVaultStream.DEFAULT_CHUNK_SIZE
    ): ByteArray {
        val out = ByteArrayOutputStream()
        PharosVaultStream.encryptStreamWithMasterKey(
            input = ByteArrayInputStream(payload),
            output = out,
            masterKey = masterKey,
            suite = suite,
            chunkSize = chunkSize
        )
        return out.toByteArray()
    }

    private fun decryptPhrk02(
        envelope: ByteArray,
        masterKey: ByteArray,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ): Pair<VaultCipherSuite, ByteArray> {
        val out = ByteArrayOutputStream()
        val suite = PharosVaultStream.decryptStreamWithMasterKey(
            input = ByteArrayInputStream(envelope),
            output = out,
            masterKey = masterKey,
            maxPlaintextBytes = maxPlaintextBytes
        )
        return suite to out.toByteArray()
    }

    private fun splitPhrk02Chunks(envelope: ByteArray): Pair<ByteArray, List<ByteArray>> {
        val header = envelope.copyOfRange(0, PharosVaultStream.PHRK02_HEADER_BYTES)
        val chunks = mutableListOf<ByteArray>()
        var offset = PharosVaultStream.PHRK02_HEADER_BYTES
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

    private fun assertPhrk02AuthFailure(
        envelope: ByteArray,
        masterKey: ByteArray,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ) {
        try {
            decryptPhrk02(envelope, masterKey, maxPlaintextBytes)
            fail("Expected DecryptionAuthException")
        } catch (_: DecryptionAuthException) {
            // Expected.
        }
    }

    private fun sampleConfig(
        suite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM,
        displayName: String = "Personal Vault"
    ): DirectoryVaultConfig {
        val encoder = Base64.getEncoder()
        return DirectoryVaultConfig(
            version = DirectoryVaultConfigCodec.CURRENT_VERSION,
            vaultId = "vault-12345678-90ab-cdef",
            displayName = displayName,
            cipherSuite = suite,
            kdfIterations = 100_000,
            saltBase64 = encoder.encodeToString(ByteArray(CryptoVaultEngine.SALT_BYTES) { it.toByte() }),
            masterKeyNonceBase64 = encoder.encodeToString(ByteArray(CryptoVaultEngine.IV_BYTES) { (it + 3).toByte() }),
            wrappedMasterKeyBase64 = encoder.encodeToString(
                ByteArray(DirectoryVaultKeyHandle.MASTER_KEY_BYTES + CryptoVaultEngine.TAG_BYTES) {
                    (it * 5 + 1).toByte()
                }
            ),
            createdAtMillis = 1_760_000_000_000L
        )
    }

    private fun assertCodecRejects(json: String, reason: String) {
        try {
            DirectoryVaultConfigCodec.decode(json)
            fail("Expected IllegalArgumentException for: $reason")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private fun readVaultFileBytes(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        parentDirId: String,
        name: String
    ): Pair<VaultCipherSuite, ByteArray> {
        val out = ByteArrayOutputStream()
        val suite = DirectoryVaultEngine.readFileStream(vaultDir, handle, parentDirId, name, out)
        return suite to out.toByteArray()
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun collectAllPaths(root: File): List<Path> {
        val result = ArrayList<Path>()
        Files.walk(root.toPath()).use { stream ->
            stream.forEach { result.add(it) }
        }
        return result
    }

    private fun listLeafShardDirs(vaultDir: File): List<Path> {
        val dataRoot = vaultDir.toPath().resolve("d")
        if (!Files.exists(dataRoot)) return emptyList()
        val shards = ArrayList<Path>()
        Files.newDirectoryStream(dataRoot).use { buckets ->
            for (bucket in buckets) {
                if (!Files.isDirectory(bucket)) continue
                Files.newDirectoryStream(bucket).use { shardStream ->
                    for (shard in shardStream) {
                        if (Files.isDirectory(shard)) {
                            shards.add(shard)
                        }
                    }
                }
            }
        }
        return shards
    }

    // -------------------------------------------------------------------------
    // 1. PharosVaultStream.encryptStreamWithMasterKey / decryptStreamWithMasterKey
    // -------------------------------------------------------------------------

    @Test fun phrk02RoundTripAllSuitesEmptySmallAndMultiChunkOver200Kb() {
        val masterKey = testKey(0x21)
        val keySnapshot = masterKey.copyOf()
        val payloads = listOf(
            ByteArray(0),
            "Small streaming payload: Привет, мир! 0123456789".toByteArray(StandardCharsets.UTF_8),
            ByteArray(PharosVaultStream.DEFAULT_CHUNK_SIZE) { index -> (index and 0xFF).toByte() },
            ByteArray(220 * 1024 + 317) { index -> (index * 31 + 13).toByte() }
        )

        for (suite in VaultCipherSuite.values()) {
            for (payload in payloads) {
                val encrypted = encryptPhrk02(payload, masterKey, suite)
                assertTrue("Expected PHRK02 magic for $suite", PharosVaultStream.isPhrk02(encrypted))
                assertFalse(PharosVaultStream.isPhrk01(encrypted))
                assertTrue(encrypted.size >= PharosVaultStream.PHRK02_HEADER_BYTES)

                val (header, chunks) = splitPhrk02Chunks(encrypted)
                assertEquals(PharosVaultStream.PHRK02_HEADER_BYTES, header.size)
                assertEquals(PharosVaultStream.PHRK02_VERSION, header[6])
                assertEquals(suite.id, header[7])
                if (payload.size > 200 * 1024) {
                    assertTrue("Expected multi-chunk stream for >200 KB payload", chunks.size >= 4)
                }

                val (detectedSuite, decrypted) = decryptPhrk02(encrypted, masterKey)
                assertEquals("Detected suite mismatch", suite, detectedSuite)
                assertArrayEquals("Plaintext mismatch for $suite (${payload.size}B)", payload, decrypted)
                assertArrayEquals("Master key must not be mutated", keySnapshot, masterKey)
            }
        }
    }

    @Test fun phrk02DecryptStreamWithMasterKeySupportsLegacyPhrk01() {
        val masterKey = testKey(0x37)
        val payload = ByteArray(smallChunkSize * 2 + 123) { index -> (index xor 0x5A).toByte() }
        val phrk01Out = ByteArrayOutputStream()
        PharosVaultStream.encryptStreamWithKey(
            input = ByteArrayInputStream(payload),
            output = phrk01Out,
            masterKey = masterKey,
            chunkSize = smallChunkSize
        )
        val phrk01 = phrk01Out.toByteArray()
        assertTrue(PharosVaultStream.isPhrk01(phrk01))
        assertFalse(PharosVaultStream.isPhrk02(phrk01))

        val (suite, decrypted) = decryptPhrk02(phrk01, masterKey)
        assertEquals(VaultCipherSuite.AES_256_GCM, suite)
        assertArrayEquals(payload, decrypted)
    }

    @Test fun phrk02WrongMasterKeyFailsForAllSuites() {
        val rightKey = testKey(0x11)
        val wrongKey = rightKey.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        val payload = ByteArray(smallChunkSize * 2 + 77) { index -> (index * 7).toByte() }

        for (suite in VaultCipherSuite.values()) {
            val encrypted = encryptPhrk02(payload, rightKey, suite, chunkSize = smallChunkSize)
            assertPhrk02AuthFailure(encrypted, wrongKey)
        }
    }

    @Test fun phrk02BitFlipTamperInHeaderOrChunksFailsForAllSuites() {
        val masterKey = testKey(0x45)
        val payload = ByteArray(smallChunkSize * 3 + 91) { index -> (index * 19 + 3).toByte() }

        for (suite in VaultCipherSuite.values()) {
            val encrypted = encryptPhrk02(payload, masterKey, suite, chunkSize = smallChunkSize)

            // Flip magic, version, cipher suite, chunk size, salt, and base nonce header bytes.
            val headerIndices = listOf(0, 5, 6, 7, 11, 12, 43, 44, 55)
            for (index in headerIndices) {
                val tampered = encrypted.copyOf()
                tampered[index] = (tampered[index].toInt() xor 0x01).toByte()
                assertPhrk02AuthFailure(tampered, masterKey)
            }

            // Flip ciphertext/tag bits inside each chunk.
            val (header, chunks) = splitPhrk02Chunks(encrypted)
            assertEquals(4, chunks.size)
            for (chunkIdx in chunks.indices) {
                val modifiedTail = chunks.toMutableList()
                val copyTail = modifiedTail[chunkIdx].copyOf()
                copyTail[copyTail.lastIndex] = (copyTail.last().toInt() xor 0x01).toByte()
                modifiedTail[chunkIdx] = copyTail
                assertPhrk02AuthFailure(joinChunks(header, modifiedTail), masterKey)

                val modifiedBody = chunks.toMutableList()
                val copyBody = modifiedBody[chunkIdx].copyOf()
                copyBody[4] = (copyBody[4].toInt() xor 0x80).toByte()
                modifiedBody[chunkIdx] = copyBody
                assertPhrk02AuthFailure(joinChunks(header, modifiedBody), masterKey)
            }

            // Reordering chunks must fail authentication.
            val swapped = listOf(chunks[1], chunks[0], chunks[2], chunks[3])
            assertPhrk02AuthFailure(joinChunks(header, swapped), masterKey)
        }
    }

    @Test fun phrk02TruncationAndTrailingGarbageFailForAllSuites() {
        val masterKey = testKey(0x63)
        val payload = ByteArray(smallChunkSize * 3 + 128) { index -> (index and 0xFF).toByte() }

        for (suite in VaultCipherSuite.values()) {
            val encrypted = encryptPhrk02(payload, masterKey, suite, chunkSize = smallChunkSize)
            val (header, chunks) = splitPhrk02Chunks(encrypted)
            assertEquals(4, chunks.size)

            // Truncated header.
            assertPhrk02AuthFailure(encrypted.copyOfRange(0, 3), masterKey)
            assertPhrk02AuthFailure(encrypted.copyOfRange(0, 24), masterKey)
            // Header only (no chunks).
            assertPhrk02AuthFailure(header, masterKey)
            // Missing final chunk.
            assertPhrk02AuthFailure(joinChunks(header, chunks.dropLast(1)), masterKey)
            // Mid-chunk truncation.
            assertPhrk02AuthFailure(encrypted.copyOfRange(0, encrypted.size - 7), masterKey)
            // Trailing garbage byte.
            assertPhrk02AuthFailure(encrypted + byteArrayOf(0x00), masterKey)
            // Max plaintext cap enforcement.
            assertPhrk02AuthFailure(encrypted, masterKey, maxPlaintextBytes = (payload.size - 1).toLong())
        }
    }

    @Test fun phrk02InvalidMasterKeySizeRejected() {
        val invalidKeys = listOf(ByteArray(0), ByteArray(16), ByteArray(31), ByteArray(33), ByteArray(64))
        for (badKey in invalidKeys) {
            try {
                encryptPhrk02("data".toByteArray(), badKey, VaultCipherSuite.AES_256_GCM)
                fail("Expected IllegalArgumentException for encrypt with key size ${badKey.size}")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
            try {
                decryptPhrk02(ByteArray(64), badKey)
                fail("Expected IllegalArgumentException for decrypt with key size ${badKey.size}")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }

    // -------------------------------------------------------------------------
    // 2. DirectoryVaultConfigCodec
    // -------------------------------------------------------------------------

    @Test fun configCodecRoundTripAllSuitesAndSpecialDisplayNames() {
        val names = listOf(
            "Work Archive",
            "Личный сейф \"Альфа\" \\ 2026",
            "Line1\nLine2\tTab"
        )
        for (suite in VaultCipherSuite.values()) {
            for (name in names) {
                val original = sampleConfig(suite = suite, displayName = name)
                val encoded = DirectoryVaultConfigCodec.encode(original)
                val decoded = DirectoryVaultConfigCodec.decode(encoded)
                assertEquals(original, decoded)
            }
        }
    }

    @Test fun configCodecRejectsInvalidVersionUnknownSuiteBadIterationsTrailingGarbageAndOversizedJson() {
        val valid = sampleConfig(suite = VaultCipherSuite.CASCADE_AES_KUZNYECHIK)
        val validJson = DirectoryVaultConfigCodec.encode(valid)

        // Invalid versions.
        assertCodecRejects(validJson.replace("\"version\":1", "\"version\":0"), "version 0")
        assertCodecRejects(validJson.replace("\"version\":1", "\"version\":2"), "version 2")
        assertCodecRejects(validJson.replace("\"version\":1", "\"version\":-1"), "version -1")

        // Unknown cipher suites.
        assertCodecRejects(
            validJson.replace("CASCADE_AES_KUZNYECHIK", "UNKNOWN_SUITE"),
            "unknown cipherSuite"
        )
        assertCodecRejects(
            validJson.replace("CASCADE_AES_KUZNYECHIK", "AES_128_GCM"),
            "unsupported AES_128_GCM suite"
        )

        // Bad iterations.
        assertCodecRejects(
            validJson.replace("\"kdfIterations\":100000", "\"kdfIterations\":9999"),
            "iterations below min"
        )
        assertCodecRejects(
            validJson.replace("\"kdfIterations\":100000", "\"kdfIterations\":2000001"),
            "iterations above max"
        )
        assertCodecRejects(
            validJson.replace("\"kdfIterations\":100000", "\"kdfIterations\":0"),
            "zero iterations"
        )
        assertCodecRejects(
            validJson.replace("\"kdfIterations\":100000", "\"kdfIterations\":-50000"),
            "negative iterations"
        )
        assertCodecRejects(
            validJson.replace("\"kdfIterations\":100000", "\"kdfIterations\":100000.0"),
            "float iterations"
        )

        // Trailing garbage.
        assertCodecRejects(validJson + "{}", "trailing object")
        assertCodecRejects(validJson + " trailing", "trailing text")
        assertCodecRejects(validJson + ",", "trailing comma")

        // Oversized JSON (> 16 KB ASCII and > 16 KB multi-byte UTF-8).
        val oversizedAscii = DirectoryVaultConfigCodec.encode(
            valid.copy(displayName = "A".repeat(DirectoryVaultConfigCodec.MAX_CONFIG_BYTES))
        )
        assertTrue(oversizedAscii.toByteArray(StandardCharsets.UTF_8).size > DirectoryVaultConfigCodec.MAX_CONFIG_BYTES)
        assertCodecRejects(oversizedAscii, "oversized ASCII JSON")

        val oversizedCyrillic = DirectoryVaultConfigCodec.encode(
            valid.copy(displayName = "Я".repeat(9_000))
        )
        assertTrue(oversizedCyrillic.length < DirectoryVaultConfigCodec.MAX_CONFIG_BYTES)
        assertTrue(oversizedCyrillic.toByteArray(StandardCharsets.UTF_8).size > DirectoryVaultConfigCodec.MAX_CONFIG_BYTES)
        assertCodecRejects(oversizedCyrillic, "oversized UTF-8 JSON")

        // Duplicate, missing, and unknown fields, bad Base64, negative timestamp, bad vaultId.
        val duplicateField = validJson.replaceFirst(
            "\"version\":1,",
            "\"version\":1,\"version\":1,"
        )
        assertCodecRejects(duplicateField, "duplicate field")

        val unknownField = validJson.dropLast(1) + ",\"extra\":1}"
        assertCodecRejects(unknownField, "unknown field")

        val missingField = validJson.replace(",\"createdAtMillis\":1760000000000", "")
        assertCodecRejects(missingField, "missing field")

        val badBase64 = validJson.replace(valid.saltBase64, "not!valid!base64")
        assertCodecRejects(badBase64, "invalid base64")

        val negativeTimestamp = validJson.replace(
            "\"createdAtMillis\":1760000000000",
            "\"createdAtMillis\":-1"
        )
        assertCodecRejects(negativeTimestamp, "negative createdAtMillis")

        val badVaultId = validJson.replace(valid.vaultId, "bad/vault|id")
        assertCodecRejects(badVaultId, "forbidden characters in vaultId")
    }

    // -------------------------------------------------------------------------
    // 3. DirectoryVaultEngine end-to-end across ALL 3 cipher suites
    // -------------------------------------------------------------------------

    @Test fun directoryVaultEndToEndAllSuitesAndZeroPlaintextOnDisk() {
        for (suite in VaultCipherSuite.values()) {
            val vaultDir = tempFolder.newFolder("vault_e2e_${suite.name}")
            assertFalse(DirectoryVaultEngine.isVaultDirectory(vaultDir))

            val passphrase = "Strong-Passphrase-${suite.name}!".toCharArray()
            val createdConfig = DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "Vault_${suite.name}",
                passphrase = passphrase,
                cipherSuite = suite,
                iterations = fastIterations
            )
            assertTrue(DirectoryVaultEngine.isVaultDirectory(vaultDir))
            assertEquals(suite, createdConfig.cipherSuite)
            assertEquals(fastIterations, createdConfig.kdfIterations)
            assertEquals(createdConfig, DirectoryVaultEngine.readConfig(vaultDir))

            DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
                assertEquals(createdConfig.vaultId, handle.vaultId)
                assertEquals(suite, handle.cipherSuite)
                assertFalse(handle.isWiped)
                assertTrue(DirectoryVaultEngine.listDirectory(vaultDir, handle).isEmpty())

                // Create nested folder hierarchy including Cyrillic name.
                val folderFinances = DirectoryVaultEngine.createSubdirectory(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "SecretFolder_Finances"
                )
                assertTrue(folderFinances.isDirectory)
                val financesId = requireNotNull(folderFinances.childDirId)

                val folderTax = DirectoryVaultEngine.createSubdirectory(
                    vaultDir, handle, financesId, "NestedDir_Tax2026"
                )
                val taxId = requireNotNull(folderTax.childDirId)

                val folderCyrillic = DirectoryVaultEngine.createSubdirectory(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "ЛичныеДокументы"
                )
                assertTrue(folderCyrillic.isDirectory)
                val cyrillicId = requireNotNull(folderCyrillic.childDirId)

                // Write empty, small UTF-8, and >200 KB multi-chunk binary files.
                val emptyName = "EmptyMarkerFile_Zero.txt"
                val smallName = "ConfidentialContract_99182.txt"
                val largeName = "LargeBinaryPayload_220KB.bin"
                val nestedName = "ПаспортСкан_Секрет.dat"

                val smallContent =
                    "TOP_SECRET_MARKER_ALPHA_7391\nCYRILLIC_СЕКРЕТ_ТЕКСТ_4402".toByteArray(StandardCharsets.UTF_8)
                val largeContent = ByteArray(220 * 1024 + 511) { index -> (index * 29 + 11).toByte() }
                val sentinel = "MULTI_CHUNK_PAYLOAD_SENTINEL_8841".toByteArray(StandardCharsets.UTF_8)
                System.arraycopy(sentinel, 0, largeContent, 100 * 1024, sentinel.size)
                val nestedContent = "DEEP_NESTED_SECRET_PASSPORT_5519".toByteArray(StandardCharsets.UTF_8)

                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, emptyName, ByteArrayInputStream(ByteArray(0))
                )
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, smallName, ByteArrayInputStream(smallContent)
                )
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, taxId, largeName, ByteArrayInputStream(largeContent)
                )
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, cyrillicId, nestedName, ByteArrayInputStream(nestedContent)
                )

                // Verify listing order: directories first, then files, ascending by name.
                val rootEntries = DirectoryVaultEngine.listDirectory(vaultDir, handle)
                assertEquals(4, rootEntries.size)
                assertTrue(rootEntries[0].isDirectory)
                assertTrue(rootEntries[1].isDirectory)
                assertFalse(rootEntries[2].isDirectory)
                assertFalse(rootEntries[3].isDirectory)
                assertEquals(
                    listOf("SecretFolder_Finances", "ЛичныеДокументы", smallName, emptyName),
                    rootEntries.map { it.name }
                )

                // Read back and verify exact bytes and cipher suite.
                val (s0, r0) = readVaultFileBytes(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, emptyName)
                assertEquals(suite, s0)
                assertEquals(0, r0.size)

                val (s1, r1) = readVaultFileBytes(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, smallName)
                assertEquals(suite, s1)
                assertArrayEquals(smallContent, r1)

                val (s2, r2) = readVaultFileBytes(vaultDir, handle, taxId, largeName)
                assertEquals(suite, s2)
                assertArrayEquals(largeContent, r2)

                val (s3, r3) = readVaultFileBytes(vaultDir, handle, cyrillicId, nestedName)
                assertEquals(suite, s3)
                assertArrayEquals(nestedContent, r3)

                // Verify raw-master-key unlock also reads all data cleanly.
                val rawKey = handle.rawMasterKeyCopy()
                try {
                    DirectoryVaultEngine.unlockVaultWithRawMasterKey(vaultDir, rawKey).use { rawHandle ->
                        val (rs, rr) = readVaultFileBytes(vaultDir, rawHandle, taxId, largeName)
                        assertEquals(suite, rs)
                        assertArrayEquals(largeContent, rr)
                    }
                } finally {
                    rawKey.fill(0)
                }

                // Overwrite existing file atomically and verify updated content.
                val updatedSmall = "UPDATED_SECRET_CONTENT_6610".toByteArray(StandardCharsets.UTF_8)
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, smallName, ByteArrayInputStream(updatedSmall)
                )
                val (_, readUpdated) = readVaultFileBytes(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, smallName)
                assertArrayEquals(updatedSmall, readUpdated)

                // Forensic disk check: ZERO plaintext node filenames or content markers anywhere under vaultDir.
                val forbiddenStrings = listOf(
                    "SecretFolder_Finances",
                    "NestedDir_Tax2026",
                    "ЛичныеДокументы",
                    emptyName,
                    smallName,
                    largeName,
                    nestedName,
                    ".txt",
                    ".bin",
                    ".dat",
                    "TOP_SECRET_MARKER_ALPHA_7391",
                    "CYRILLIC_СЕКРЕТ_ТЕКСТ_4402",
                    "MULTI_CHUNK_PAYLOAD_SENTINEL_8841",
                    "DEEP_NESTED_SECRET_PASSPORT_5519",
                    "UPDATED_SECRET_CONTENT_6610"
                )
                val vaultRootPath = vaultDir.toPath()
                val allPaths = collectAllPaths(vaultDir)
                assertTrue("Expected encrypted files under vaultDir", allPaths.size > 4)

                for (path in allPaths) {
                    val rel = vaultRootPath.relativize(path).toString()
                    for (forbidden in forbiddenStrings) {
                        assertFalse(
                            "Plaintext marker '$forbidden' leaked in path '$rel' ($suite)",
                            rel.contains(forbidden, ignoreCase = true)
                        )
                    }
                    if (Files.isRegularFile(path)) {
                        val fileBytes = Files.readAllBytes(path)
                        for (forbidden in forbiddenStrings) {
                            val needle = forbidden.toByteArray(StandardCharsets.UTF_8)
                            assertFalse(
                                "Plaintext marker '$forbidden' leaked inside file '$rel' ($suite)",
                                containsBytes(fileBytes, needle)
                            )
                        }
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. Wrong passphrase & tampered vault.pharos.json cipherSuite / vaultId
    // -------------------------------------------------------------------------

    @Test fun wrongPassphraseThrowsDecryptionAuthExceptionForAllSuites() {
        for (suite in VaultCipherSuite.values()) {
            val vaultDir = tempFolder.newFolder("vault_wrongpw_${suite.name}")
            DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "AuthCheck",
                passphrase = "correct-passphrase".toCharArray(),
                cipherSuite = suite,
                iterations = fastIterations
            )

            try {
                DirectoryVaultEngine.unlockVault(vaultDir, "wrong-passphrase".toCharArray())
                fail("Expected DecryptionAuthException for wrong passphrase ($suite)")
            } catch (_: DecryptionAuthException) {
                // Expected.
            }

            try {
                DirectoryVaultEngine.unlockVault(vaultDir, CharArray(0))
                fail("Expected DecryptionAuthException for empty passphrase ($suite)")
            } catch (_: DecryptionAuthException) {
                // Expected.
            }
        }
    }

    @Test fun tamperedVaultConfigCipherSuiteAndVaultIdFailAuthenticationForAllSuites() {
        val suites = VaultCipherSuite.values()
        for (i in suites.indices) {
            val suite = suites[i]
            val altSuite = suites[(i + 1) % suites.size]
            val vaultDir = tempFolder.newFolder("vault_tamper_${suite.name}")
            val passphrase = "tamper-test-pass".toCharArray()
            val config = DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "TamperTest",
                passphrase = passphrase,
                cipherSuite = suite,
                iterations = fastIterations
            )

            val configFile = File(vaultDir, DirectoryVaultEngine.CONFIG_FILE_NAME)
            val originalJson = configFile.readText(StandardCharsets.UTF_8)

            // Downgrade / swap cipherSuite in vault.pharos.json -> must fail AEAD AAD check.
            val suiteTamperedJson = originalJson.replace(
                "\"cipherSuite\":\"${suite.name}\"",
                "\"cipherSuite\":\"${altSuite.name}\""
            )
            assertNotEquals(originalJson, suiteTamperedJson)
            configFile.writeText(suiteTamperedJson, StandardCharsets.UTF_8)

            assertEquals(altSuite, DirectoryVaultEngine.readConfig(vaultDir).cipherSuite)
            try {
                DirectoryVaultEngine.unlockVault(vaultDir, passphrase)
                fail("Expected DecryptionAuthException when cipherSuite tampered from $suite to $altSuite")
            } catch (_: DecryptionAuthException) {
                // Expected.
            }

            // Tamper vaultId in vault.pharos.json -> must also fail AEAD AAD check.
            val idTamperedJson = originalJson.replace(
                "\"vaultId\":\"${config.vaultId}\"",
                "\"vaultId\":\"forged-vault-id-0000\""
            )
            configFile.writeText(idTamperedJson, StandardCharsets.UTF_8)
            try {
                DirectoryVaultEngine.unlockVault(vaultDir, passphrase)
                fail("Expected DecryptionAuthException when vaultId tampered ($suite)")
            } catch (_: DecryptionAuthException) {
                // Expected.
            }

            // Restore original config and verify unlock still succeeds.
            configFile.writeText(originalJson, StandardCharsets.UTF_8)
            DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
                assertEquals(suite, handle.cipherSuite)
            }
        }
    }

    @Test fun tamperedEncryptedFileCiphertextFailsReadForAllSuites() {
        for (suite in VaultCipherSuite.values()) {
            val vaultDir = tempFolder.newFolder("vault_filetamper_${suite.name}")
            val passphrase = "file-tamper-pass".toCharArray()
            DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "FileTamper",
                passphrase = passphrase,
                cipherSuite = suite,
                iterations = fastIterations
            )

            DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
                val payload = "authenticated-file-content".toByteArray(StandardCharsets.UTF_8)
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "doc.txt", ByteArrayInputStream(payload)
                )

                val phfFiles = collectAllPaths(vaultDir).filter {
                    Files.isRegularFile(it) && it.fileName.toString().endsWith(".phf")
                }
                assertEquals(1, phfFiles.size)
                val phfPath = phfFiles.single()
                val raw = Files.readAllBytes(phfPath)
                raw[raw.lastIndex] = (raw.last().toInt() xor 0x01).toByte()
                Files.write(phfPath, raw)

                try {
                    readVaultFileBytes(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "doc.txt")
                    fail("Expected DecryptionAuthException on tampered .phf file ($suite)")
                } catch (_: DecryptionAuthException) {
                    // Expected.
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. changePassphrase
    // -------------------------------------------------------------------------

    @Test fun changePassphrasePreservesAllExistingFilesAndInvalidatesOldPassphrase() {
        for (suite in VaultCipherSuite.values()) {
            val vaultDir = tempFolder.newFolder("vault_rekey_${suite.name}")
            val oldPass = "old-passphrase-123".toCharArray()
            val newPass = "new-passphrase-456".toCharArray()

            val initialConfig = DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "RekeyVault",
                passphrase = oldPass,
                cipherSuite = suite,
                iterations = fastIterations
            )

            val rootPayload = "root-file-before-rekey".toByteArray(StandardCharsets.UTF_8)
            val nestedPayload = ByteArray(140 * 1024 + 19) { index -> (index * 13).toByte() }
            val subDirId: String

            DirectoryVaultEngine.unlockVault(vaultDir, oldPass).use { handle ->
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "root.txt", ByteArrayInputStream(rootPayload)
                )
                val sub = DirectoryVaultEngine.createSubdirectory(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "Archive"
                )
                subDirId = requireNotNull(sub.childDirId)
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, subDirId, "nested.bin", ByteArrayInputStream(nestedPayload)
                )

                val updatedConfig = DirectoryVaultEngine.changePassphrase(
                    vaultDir = vaultDir,
                    handle = handle,
                    newPassphrase = newPass,
                    iterations = fastIterations + 2_000
                )
                assertEquals(initialConfig.vaultId, updatedConfig.vaultId)
                assertEquals(suite, updatedConfig.cipherSuite)
                assertEquals(fastIterations + 2_000, updatedConfig.kdfIterations)
                assertNotEquals(initialConfig.saltBase64, updatedConfig.saltBase64)
                assertNotEquals(initialConfig.wrappedMasterKeyBase64, updatedConfig.wrappedMasterKeyBase64)
            }

            // Old passphrase must stop unlocking.
            try {
                DirectoryVaultEngine.unlockVault(vaultDir, oldPass)
                fail("Old passphrase must fail after changePassphrase ($suite)")
            } catch (_: DecryptionAuthException) {
                // Expected.
            }

            // New passphrase unlocks and reads every existing file cleanly.
            DirectoryVaultEngine.unlockVault(vaultDir, newPass).use { newHandle ->
                assertEquals(suite, newHandle.cipherSuite)
                val (sRoot, rRoot) = readVaultFileBytes(vaultDir, newHandle, DirectoryVaultEngine.ROOT_DIR_ID, "root.txt")
                assertEquals(suite, sRoot)
                assertArrayEquals(rootPayload, rRoot)

                val (sNested, rNested) = readVaultFileBytes(vaultDir, newHandle, subDirId, "nested.bin")
                assertEquals(suite, sNested)
                assertArrayEquals(nestedPayload, rNested)

                // Writing new files after passphrase change also works.
                val afterPayload = "after-rekey-file".toByteArray(StandardCharsets.UTF_8)
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, newHandle, subDirId, "after.txt", ByteArrayInputStream(afterPayload)
                )
                val (_, rAfter) = readVaultFileBytes(vaultDir, newHandle, subDirId, "after.txt")
                assertArrayEquals(afterPayload, rAfter)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 6. renameNode, moveNode (including cycle prevention), deleteNode
    // -------------------------------------------------------------------------

    @Test fun renameAndMoveNodesAcrossDirsAndBlockCycleMovesForAllSuites() {
        for (suite in VaultCipherSuite.values()) {
            val vaultDir = tempFolder.newFolder("vault_ops_${suite.name}")
            val passphrase = "ops-passphrase".toCharArray()
            DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "OpsVault",
                passphrase = passphrase,
                cipherSuite = suite,
                iterations = fastIterations
            )

            DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
                val dirA = DirectoryVaultEngine.createSubdirectory(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "FolderA"
                )
                val dirAId = requireNotNull(dirA.childDirId)
                val dirB = DirectoryVaultEngine.createSubdirectory(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "FolderB"
                )
                val dirBId = requireNotNull(dirB.childDirId)
                val childOfA = DirectoryVaultEngine.createSubdirectory(vaultDir, handle, dirAId, "ChildOfA")
                val childOfAId = requireNotNull(childOfA.childDirId)
                val grandChildOfA = DirectoryVaultEngine.createSubdirectory(vaultDir, handle, childOfAId, "GrandChild")
                val grandChildId = requireNotNull(grandChildOfA.childDirId)

                val fileBytes = ByteArray(75 * 1024 + 41) { index -> (index * 23 + 9).toByte() }
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "report.bin", ByteArrayInputStream(fileBytes)
                )
                val innerBytes = "nested-dir-preserved-content".toByteArray(StandardCharsets.UTF_8)
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, grandChildId, "deep.txt", ByteArrayInputStream(innerBytes)
                )

                // Rename file in place.
                val renamedFile = DirectoryVaultEngine.renameNode(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "report.bin", "report_v2.bin"
                )
                assertEquals("report_v2.bin", renamedFile.name)
                assertFalse(renamedFile.isDirectory)
                try {
                    readVaultFileBytes(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "report.bin")
                    fail("Old filename should no longer exist after rename")
                } catch (_: NoSuchFileException) {
                    // Expected.
                }
                val (_, afterRenameBytes) = readVaultFileBytes(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "report_v2.bin"
                )
                assertArrayEquals(fileBytes, afterRenameBytes)

                // Move file across directories with new name, preserving exact content.
                val movedFile = DirectoryVaultEngine.moveNode(
                    vaultDir = vaultDir,
                    handle = handle,
                    fromDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                    toDirId = dirBId,
                    name = "report_v2.bin",
                    newName = "archived_report.bin"
                )
                assertEquals(dirBId, movedFile.parentDirId)
                assertEquals("archived_report.bin", movedFile.name)
                assertFalse(
                    DirectoryVaultEngine.listDirectory(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID)
                        .any { it.name == "report_v2.bin" }
                )
                val (_, afterMoveBytes) = readVaultFileBytes(vaultDir, handle, dirBId, "archived_report.bin")
                assertArrayEquals(fileBytes, afterMoveBytes)

                // Collision on existing destination name must fail.
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, dirBId, "existing.txt", ByteArrayInputStream("x".toByteArray())
                )
                try {
                    DirectoryVaultEngine.renameNode(vaultDir, handle, dirBId, "archived_report.bin", "existing.txt")
                    fail("Expected FileAlreadyExistsException on rename collision")
                } catch (_: FileAlreadyExistsException) {
                    // Expected.
                }

                // Block moving FolderA into itself.
                try {
                    DirectoryVaultEngine.moveNode(
                        vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, dirAId, "FolderA"
                    )
                    fail("Expected IllegalArgumentException when moving directory into itself ($suite)")
                } catch (_: IllegalArgumentException) {
                    // Expected.
                }

                // Block moving FolderA into its direct child.
                try {
                    DirectoryVaultEngine.moveNode(
                        vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, childOfAId, "FolderA"
                    )
                    fail("Expected IllegalArgumentException when moving directory into direct child ($suite)")
                } catch (_: IllegalArgumentException) {
                    // Expected.
                }

                // Block moving FolderA into its deeper grandchild descendant.
                try {
                    DirectoryVaultEngine.moveNode(
                        vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, grandChildId, "FolderA"
                    )
                    fail("Expected IllegalArgumentException when moving directory into grandchild ($suite)")
                } catch (_: IllegalArgumentException) {
                    // Expected.
                }

                // Rename FolderA and move it into FolderB; nested subtree must remain readable.
                val renamedDirA = DirectoryVaultEngine.renameNode(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "FolderA", "FolderA_Renamed"
                )
                assertEquals(dirAId, renamedDirA.childDirId)

                val movedDirA = DirectoryVaultEngine.moveNode(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, dirBId, "FolderA_Renamed", "MovedSubtree"
                )
                assertEquals(dirAId, movedDirA.childDirId)
                assertEquals(dirBId, movedDirA.parentDirId)
                assertEquals("MovedSubtree", movedDirA.name)
                assertTrue(
                    DirectoryVaultEngine.listDirectory(vaultDir, handle, dirBId)
                        .any { it.isDirectory && it.name == "MovedSubtree" && it.childDirId == dirAId }
                )
                val (_, deepRead) = readVaultFileBytes(vaultDir, handle, grandChildId, "deep.txt")
                assertArrayEquals(innerBytes, deepRead)
            }
        }
    }

    @Test fun deleteNodeDeletesFilesAndRecursivelyCleansUpSubdirectoryShards() {
        for (suite in VaultCipherSuite.values()) {
            val vaultDir = tempFolder.newFolder("vault_del_${suite.name}")
            val passphrase = "delete-pass".toCharArray()
            DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "DeleteVault",
                passphrase = passphrase,
                cipherSuite = suite,
                iterations = fastIterations
            )

            DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
                val initialShards = listLeafShardDirs(vaultDir)
                assertEquals("Only root shard should exist initially", 1, initialShards.size)
                val rootShard = initialShards.single()

                // Create file in root and delete it.
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "temp.txt", ByteArrayInputStream("hi".toByteArray())
                )
                assertTrue(DirectoryVaultEngine.deleteNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "temp.txt"))
                assertFalse(DirectoryVaultEngine.deleteNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "temp.txt"))
                assertTrue(DirectoryVaultEngine.listDirectory(vaultDir, handle).isEmpty())

                // Build nested tree: top -> mid -> leaf with files at each level.
                val top = DirectoryVaultEngine.createSubdirectory(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "TopDir"
                )
                val topId = requireNotNull(top.childDirId)
                val mid = DirectoryVaultEngine.createSubdirectory(vaultDir, handle, topId, "MidDir")
                val midId = requireNotNull(mid.childDirId)
                val leaf = DirectoryVaultEngine.createSubdirectory(vaultDir, handle, midId, "LeafDir")
                val leafId = requireNotNull(leaf.childDirId)

                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, topId, "a.txt", ByteArrayInputStream("level-1".toByteArray())
                )
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, midId, "b.txt", ByteArrayInputStream("level-2".toByteArray())
                )
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, leafId, "c.txt", ByteArrayInputStream("level-3".toByteArray())
                )

                assertEquals("Root + 3 nested shards expected", 4, listLeafShardDirs(vaultDir).size)

                // Recursively delete TopDir.
                assertTrue(DirectoryVaultEngine.deleteNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "TopDir"))
                assertFalse(DirectoryVaultEngine.deleteNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "TopDir"))
                assertTrue(DirectoryVaultEngine.listDirectory(vaultDir, handle).isEmpty())

                // Verify ALL descendant shards were cleaned up and only root shard remains.
                val remainingShards = listLeafShardDirs(vaultDir)
                assertEquals("Only root shard should remain after recursive delete ($suite)", 1, remainingShards.size)
                assertEquals(rootShard, remainingShards.single())

                // Verify no orphaned .phf or .phd files remain anywhere in vaultDir.
                val remainingEncryptedNodes = collectAllPaths(vaultDir).filter { path ->
                    val name = path.fileName.toString()
                    Files.isRegularFile(path) && (name.endsWith(".phf") || name.endsWith(".phd"))
                }
                assertTrue("Expected zero leftover .phf/.phd nodes", remainingEncryptedNodes.isEmpty())
            }
        }
    }

    // -------------------------------------------------------------------------
    // 7. Wiped DirectoryVaultKeyHandle & path traversal / invalid name rejection
    // -------------------------------------------------------------------------

    @Test fun wipedKeyHandleRejectsKeyAccessAndAllEngineOperations() {
        // Verify defensive copy and wipe semantics directly on DirectoryVaultKeyHandle.
        val rawInput = testKey(0x51, DirectoryVaultKeyHandle.MASTER_KEY_BYTES)
        val expectedContent = rawInput.copyOfRange(0, DirectoryVaultKeyHandle.SUBKEY_BYTES)
        val expectedName = rawInput.copyOfRange(
            DirectoryVaultKeyHandle.SUBKEY_BYTES,
            DirectoryVaultKeyHandle.MASTER_KEY_BYTES
        )
        val directHandle = DirectoryVaultKeyHandle(rawInput, "vault-direct", VaultCipherSuite.AES_256_GCM)
        rawInput.fill(0)
        assertArrayEquals(expectedContent, directHandle.contentKeyCopy())
        assertArrayEquals(expectedName, directHandle.nameKeyCopy())
        assertFalse(directHandle.isWiped)

        directHandle.wipe()
        assertTrue(directHandle.isWiped)
        directHandle.wipe() // Idempotent.

        assertIllegalState { directHandle.contentKeyCopy() }
        assertIllegalState { directHandle.nameKeyCopy() }
        assertIllegalState { directHandle.rawMasterKeyCopy() }

        // Verify all DirectoryVaultEngine operations reject a wiped handle across all suites.
        for (suite in VaultCipherSuite.values()) {
            val vaultDir = tempFolder.newFolder("vault_wiped_${suite.name}")
            val passphrase = "wipe-check-pass".toCharArray()
            DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "WipeVault",
                passphrase = passphrase,
                cipherSuite = suite,
                iterations = fastIterations
            )

            val handle = DirectoryVaultEngine.unlockVault(vaultDir, passphrase)
            DirectoryVaultEngine.writeFileStream(
                vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "note.txt", ByteArrayInputStream("ok".toByteArray())
            )
            handle.close()
            assertTrue(handle.isWiped)

            assertIllegalState { DirectoryVaultEngine.listDirectory(vaultDir, handle) }
            assertIllegalState {
                DirectoryVaultEngine.createSubdirectory(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "Sub")
            }
            assertIllegalState {
                DirectoryVaultEngine.writeFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "x.txt", ByteArrayInputStream(ByteArray(1))
                )
            }
            assertIllegalState {
                DirectoryVaultEngine.readFileStream(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "note.txt", ByteArrayOutputStream()
                )
            }
            assertIllegalState {
                DirectoryVaultEngine.renameNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "note.txt", "b.txt")
            }
            assertIllegalState {
                DirectoryVaultEngine.moveNode(
                    vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, DirectoryVaultEngine.ROOT_DIR_ID, "note.txt", "c.txt"
                )
            }
            assertIllegalState {
                DirectoryVaultEngine.deleteNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "note.txt")
            }
            assertIllegalState {
                DirectoryVaultEngine.changePassphrase(vaultDir, handle, "next-pass".toCharArray(), fastIterations)
            }
        }
    }

    @Test fun pathTraversalAndInvalidNodeNamesRejected() {
        val vaultDir = tempFolder.newFolder("vault_traversal")
        val passphrase = "traversal-pass".toCharArray()
        DirectoryVaultEngine.createVault(
            vaultDir = vaultDir,
            displayName = "TraversalVault",
            passphrase = passphrase,
            cipherSuite = VaultCipherSuite.AES_256_GCM,
            iterations = fastIterations
        )

        val badNames = listOf(
            "",
            "   ",
            ".",
            "..",
            "../escape",
            "..\\escape",
            "a/b",
            "a\\b",
            "/",
            "\\",
            "bad\u0000name",
            "a".repeat(256),
            "Я".repeat(128) // 256 UTF-8 bytes
        )

        val badDirIds = listOf(
            " ",
            ".",
            "..",
            "../outside",
            "dir/sub",
            "dir\\sub",
            "dir|pipe",
            "dir\u0000null"
        )

        DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
            DirectoryVaultEngine.writeFileStream(
                vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "valid.txt", ByteArrayInputStream("ok".toByteArray())
            )

            for (badName in badNames) {
                assertIllegalArgument("createSubdirectory('$badName')") {
                    DirectoryVaultEngine.createSubdirectory(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, badName)
                }
                assertIllegalArgument("writeFileStream('$badName')") {
                    DirectoryVaultEngine.writeFileStream(
                        vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, badName, ByteArrayInputStream(ByteArray(0))
                    )
                }
                assertIllegalArgument("readFileStream('$badName')") {
                    DirectoryVaultEngine.readFileStream(
                        vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, badName, ByteArrayOutputStream()
                    )
                }
                assertIllegalArgument("renameNode oldName='$badName'") {
                    DirectoryVaultEngine.renameNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, badName, "ok2.txt")
                }
                assertIllegalArgument("renameNode newName='$badName'") {
                    DirectoryVaultEngine.renameNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "valid.txt", badName)
                }
                assertIllegalArgument("moveNode newName='$badName'") {
                    DirectoryVaultEngine.moveNode(
                        vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, DirectoryVaultEngine.ROOT_DIR_ID, "valid.txt", badName
                    )
                }
                assertIllegalArgument("deleteNode('$badName')") {
                    DirectoryVaultEngine.deleteNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, badName)
                }
            }

            for (badDirId in badDirIds) {
                assertIllegalArgument("listDirectory dirId='$badDirId'") {
                    DirectoryVaultEngine.listDirectory(vaultDir, handle, badDirId)
                }
                assertIllegalArgument("createSubdirectory parentDirId='$badDirId'") {
                    DirectoryVaultEngine.createSubdirectory(vaultDir, handle, badDirId, "ok")
                }
                assertIllegalArgument("writeFileStream parentDirId='$badDirId'") {
                    DirectoryVaultEngine.writeFileStream(
                        vaultDir, handle, badDirId, "ok.txt", ByteArrayInputStream(ByteArray(0))
                    )
                }
            }
        }
    }

    @Test fun crossVaultHandleMismatchRejected() {
        val vaultA = tempFolder.newFolder("vault_cross_a")
        val vaultB = tempFolder.newFolder("vault_cross_b")
        val pass = "cross-vault-pass".toCharArray()

        DirectoryVaultEngine.createVault(vaultA, "VaultA", pass, VaultCipherSuite.AES_256_GCM, fastIterations)
        DirectoryVaultEngine.createVault(vaultB, "VaultB", pass, VaultCipherSuite.KUZNYECHIK_256, fastIterations)

        DirectoryVaultEngine.unlockVault(vaultA, pass).use { handleA ->
            try {
                DirectoryVaultEngine.listDirectory(vaultB, handleA)
                fail("Expected DecryptionAuthException when using vaultA handle on vaultB")
            } catch (_: DecryptionAuthException) {
                // Expected.
            }
        }
    }

    private fun assertIllegalState(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalStateException")
        } catch (_: IllegalStateException) {
            // Expected.
        }
    }

    private fun assertIllegalArgument(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
