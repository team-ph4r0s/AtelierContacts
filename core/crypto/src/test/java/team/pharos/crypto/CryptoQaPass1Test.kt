package team.pharos.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CryptoQaPass1Test {
    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private val minIterations = CryptoVaultEngine.MIN_ITERATIONS
    private val smallChunkSize = PharosVaultStream.MIN_CHUNK_SIZE

    private fun deterministicKey(seed: Int, length: Int = PharosVaultStream.KEY_BYTES): ByteArray =
        ByteArray(length) { index -> ((seed + index * 37) and 0xFF).toByte() }

    private fun deterministicPayload(size: Int, salt: Int): ByteArray =
        ByteArray(size) { index -> ((index * 31 + salt * 13 + 7) and 0xFF).toByte() }

    private fun countFramedChunks(envelope: ByteArray, headerBytes: Int): Int {
        var offset = headerBytes
        var count = 0
        while (offset < envelope.size) {
            assertTrue("Truncated chunk frame length at offset=$offset", offset + 4 <= envelope.size)
            val chunkLen = ByteBuffer.wrap(envelope, offset, 4).int
            assertTrue("Non-positive chunk frame length: $chunkLen", chunkLen > 0)
            offset += 4 + chunkLen
            count += 1
        }
        assertEquals("Framing ended past buffer boundary", envelope.size, offset)
        return count
    }

    private fun expectedChunkCount(payloadSize: Int, chunkSize: Int): Int {
        if (payloadSize == 0) return 1
        return (payloadSize + chunkSize - 1) / chunkSize
    }

    private fun encryptPhrk02(
        payload: ByteArray,
        masterKey: ByteArray,
        suite: VaultCipherSuite,
        chunkSize: Int = smallChunkSize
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

    private fun decryptPhrk02(envelope: ByteArray, masterKey: ByteArray): Pair<VaultCipherSuite, ByteArray> {
        val out = ByteArrayOutputStream()
        val suite = PharosVaultStream.decryptStreamWithMasterKey(
            input = ByteArrayInputStream(envelope),
            output = out,
            masterKey = masterKey
        )
        return suite to out.toByteArray()
    }

    private fun assertPhrk02Rejected(envelope: ByteArray, masterKey: ByteArray, label: String) {
        try {
            decryptPhrk02(envelope, masterKey)
            fail("Expected DecryptionAuthException for $label")
        } catch (_: DecryptionAuthException) {
            // Expected authentication rejection.
        }
    }

    private fun assertPassphraseRejected(envelope: ByteArray, passphrase: String, label: String) {
        val chars = passphrase.toCharArray()
        try {
            PharosVaultStream.decryptBytes(envelope, chars)
            fail("Expected DecryptionAuthException for $label")
        } catch (_: DecryptionAuthException) {
            // Expected authentication rejection.
        } finally {
            assertTrue("Passphrase must be zeroized on failure ($label)", chars.all { it == '\u0000' })
        }
    }

    private fun assertIllegalState(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalStateException for $label")
        } catch (_: IllegalStateException) {
            // Expected wiped-handle rejection.
        }
    }

    @Test
    fun streamingRoundTripZeroAndExactChunkBoundariesAcrossAllSuites() {
        val masterKey = deterministicKey(0x19)
        val keyCopy = masterKey.copyOf()
        val boundarySizes = listOf(
            0,
            1,
            smallChunkSize - 1,
            smallChunkSize,
            smallChunkSize + 1,
            smallChunkSize * 2 - 1,
            smallChunkSize * 2,
            smallChunkSize * 2 + 1
        )

        for (suite in VaultCipherSuite.values()) {
            for (size in boundarySizes) {
                val payload = deterministicPayload(size, suite.id.toInt() + size)

                // Master-key PHRK02 stream round-trip + exact chunk count check.
                val phrk02 = encryptPhrk02(payload, masterKey, suite, chunkSize = smallChunkSize)
                assertTrue("Expected PHRK02 header for $suite size=$size", PharosVaultStream.isPhrk02(phrk02))
                assertNull("PHRK02 must not inspect as passphrase container", PharosVaultStream.inspectCipherSuite(phrk02))
                assertEquals(
                    "Unexpected PHRK02 chunk count for $suite size=$size",
                    expectedChunkCount(size, smallChunkSize),
                    countFramedChunks(phrk02, PharosVaultStream.PHRK02_HEADER_BYTES)
                )
                val (detectedSuite, decryptedPhrk02) = decryptPhrk02(phrk02, masterKey)
                assertEquals(suite, detectedSuite)
                assertArrayEquals("PHRK02 plaintext mismatch for $suite size=$size", payload, decryptedPhrk02)
                assertArrayEquals("Master key must not be mutated", keyCopy, masterKey)

                // Passphrase PHAR02 / PHAR03 stream round-trip + exact chunk count check.
                val encOut = ByteArrayOutputStream()
                val encPw = "qa-boundary-pass".toCharArray()
                PharosVaultStream.encryptStream(
                    input = ByteArrayInputStream(payload),
                    output = encOut,
                    password = encPw,
                    chunkSize = smallChunkSize,
                    iterations = minIterations,
                    cipherSuite = suite
                )
                assertTrue("Encrypt stream passphrase must be wiped", encPw.all { it == '\u0000' })
                val pharBytes = encOut.toByteArray()
                val expectedHeaderBytes = if (suite == VaultCipherSuite.AES_256_GCM) {
                    PharosVaultStream.HEADER_BYTES
                } else {
                    PharosVaultStream.PHAR03_HEADER_BYTES
                }
                assertEquals(suite, PharosVaultStream.inspectCipherSuite(pharBytes))
                assertEquals(
                    "Unexpected passphrase stream chunk count for $suite size=$size",
                    expectedChunkCount(size, smallChunkSize),
                    countFramedChunks(pharBytes, expectedHeaderBytes)
                )

                val decOut = ByteArrayOutputStream()
                val decPw = "qa-boundary-pass".toCharArray()
                PharosVaultStream.decryptStream(
                    input = ByteArrayInputStream(pharBytes),
                    output = decOut,
                    password = decPw
                )
                assertTrue("Decrypt stream passphrase must be wiped", decPw.all { it == '\u0000' })
                assertArrayEquals("PHAR plaintext mismatch for $suite size=$size", payload, decOut.toByteArray())
            }
        }
    }

    @Test
    fun directoryVaultDefaultChunkBoundariesRoundTripAllSuites() {
        val defaultChunk = PharosVaultStream.DEFAULT_CHUNK_SIZE
        val boundarySizes = listOf(0, defaultChunk - 1, defaultChunk, defaultChunk + 1)

        for (suite in VaultCipherSuite.values()) {
            val vaultDir = tempFolder.newFolder("qa-vault-${suite.name.lowercase()}")
            val passphrase = "dir-vault-pass-${suite.id}".toCharArray()
            val passphraseSnapshot = passphrase.copyOf()

            DirectoryVaultEngine.createVault(
                vaultDir = vaultDir,
                displayName = "QA ${suite.name}",
                passphrase = passphrase,
                cipherSuite = suite,
                iterations = minIterations
            )
            assertArrayEquals("createVault must preserve caller passphrase", passphraseSnapshot, passphrase)
            assertTrue(DirectoryVaultEngine.isVaultDirectory(vaultDir))

            DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
                assertArrayEquals("unlockVault must preserve caller passphrase", passphraseSnapshot, passphrase)
                assertEquals(suite, handle.cipherSuite)

                for (size in boundarySizes) {
                    val fileName = "boundary-$size.bin"
                    val payload = deterministicPayload(size, suite.id.toInt() + size)
                    DirectoryVaultEngine.writeFileStream(
                        vaultDir = vaultDir,
                        handle = handle,
                        parentDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                        name = fileName,
                        input = ByteArrayInputStream(payload)
                    )

                    val out = ByteArrayOutputStream()
                    val readSuite = DirectoryVaultEngine.readFileStream(
                        vaultDir = vaultDir,
                        handle = handle,
                        parentDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                        name = fileName,
                        output = out
                    )
                    assertEquals(suite, readSuite)
                    assertArrayEquals("Vault file round-trip mismatch $suite size=$size", payload, out.toByteArray())
                }
            }
        }
    }

    @Test
    fun tamperedHeadersCiphertextAndDowngradesRejectedAcrossAllSuites() {
        val masterKey = deterministicKey(0x5B)
        val payload = deterministicPayload(smallChunkSize * 2 + 19, 0x33)

        // Truncated PHRK02 headers across boundary lengths 0..55 bytes.
        val samplePhrk02 = encryptPhrk02(payload, masterKey, VaultCipherSuite.CASCADE_AES_KUZNYECHIK)
        for (truncLen in listOf(0, 1, 5, 6, 7, 12, 32, PharosVaultStream.PHRK02_HEADER_BYTES - 1)) {
            assertPhrk02Rejected(
                samplePhrk02.copyOf(truncLen),
                masterKey,
                "truncated PHRK02 len=$truncLen"
            )
        }

        // Invalid PHRK02 version, unknown suite id, and out-of-range chunk sizes.
        assertPhrk02Rejected(
            samplePhrk02.copyOf().also { it[6] = 0x09 },
            masterKey,
            "bad PHRK02 version"
        )
        assertPhrk02Rejected(
            samplePhrk02.copyOf().also { it[7] = 0x7F },
            masterKey,
            "unknown PHRK02 suite"
        )
        assertPhrk02Rejected(
            samplePhrk02.copyOf().also {
                ByteBuffer.wrap(it, 8, 4).putInt(PharosVaultStream.MIN_CHUNK_SIZE - 1)
            },
            masterKey,
            "PHRK02 chunkSize below minimum"
        )
        assertPhrk02Rejected(
            samplePhrk02.copyOf().also {
                ByteBuffer.wrap(it, 8, 4).putInt(PharosVaultStream.MAX_CHUNK_SIZE + 1)
            },
            masterKey,
            "PHRK02 chunkSize above maximum"
        )

        // Per-suite header tampering, downgrade tampering, ciphertext/tag flips, truncation, trailing bytes.
        for (suite in VaultCipherSuite.values()) {
            val phrk02 = encryptPhrk02(payload, masterKey, suite)

            // Flip salt and nonce bytes in PHRK02 header.
            assertPhrk02Rejected(
                phrk02.copyOf().also { it[12] = (it[12].toInt() xor 0x80).toByte() },
                masterKey,
                "$suite PHRK02 salt flip"
            )
            assertPhrk02Rejected(
                phrk02.copyOf().also {
                    val idx = PharosVaultStream.PHRK02_HEADER_BYTES - 1
                    it[idx] = (it[idx].toInt() xor 0x01).toByte()
                },
                masterKey,
                "$suite PHRK02 nonce flip"
            )

            // Downgrade / cross-suite substitution in PHRK02 header.
            for (otherSuite in VaultCipherSuite.values()) {
                if (otherSuite != suite) {
                    assertPhrk02Rejected(
                        phrk02.copyOf().also { it[7] = otherSuite.id },
                        masterKey,
                        "$suite -> $otherSuite PHRK02 suite tamper"
                    )
                }
            }

            // Ciphertext body flip (first chunk payload) and final auth tag flip (last byte).
            val bodyFlipIdx = PharosVaultStream.PHRK02_HEADER_BYTES + 4
            assertPhrk02Rejected(
                phrk02.copyOf().also { it[bodyFlipIdx] = (it[bodyFlipIdx].toInt() xor 0x04).toByte() },
                masterKey,
                "$suite PHRK02 ciphertext flip"
            )
            assertPhrk02Rejected(
                phrk02.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x01).toByte() },
                masterKey,
                "$suite PHRK02 final tag flip"
            )
            assertPhrk02Rejected(
                phrk02.copyOf(phrk02.size - 1),
                masterKey,
                "$suite PHRK02 truncated tail"
            )
            assertPhrk02Rejected(
                phrk02 + byteArrayOf(0x00, 0x00, 0x00, 0x01, 0xAA.toByte()),
                masterKey,
                "$suite PHRK02 trailing garbage"
            )

            // Passphrase stream tampering & downgrade checks.
            val phar = PharosVaultStream.encryptBytes(
                plaintext = payload,
                password = "tamper-pass".toCharArray(),
                chunkSize = smallChunkSize,
                iterations = minIterations,
                cipherSuite = suite
            )
            assertPassphraseRejected(
                phar.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x01).toByte() },
                "tamper-pass",
                "$suite PHAR tag flip"
            )
            assertPassphraseRejected(
                phar.copyOf(phar.size - 3),
                "tamper-pass",
                "$suite PHAR truncated payload"
            )
            if (suite != VaultCipherSuite.AES_256_GCM) {
                assertPassphraseRejected(
                    phar.copyOf().also { it[8] = VaultCipherSuite.AES_256_GCM.id },
                    "tamper-pass",
                    "$suite -> AES PHAR03 downgrade"
                )
            }
        }

        // inspectCipherSuite rejects truncated/malformed passphrase headers cleanly.
        assertNull(PharosVaultStream.inspectCipherSuite(ByteArray(0)))
        assertNull(PharosVaultStream.inspectCipherSuite("PHAR03".toByteArray(StandardCharsets.US_ASCII)))
        assertNull(PharosVaultStream.inspectCipherSuite("PHAR02".toByteArray(StandardCharsets.US_ASCII)))
    }

    @Test
    fun malformedVaultConfigAndSuiteDowngradeRejected() {
        val vaultDir = tempFolder.newFolder("qa-config-tamper")
        val passphrase = "config-passphrase".toCharArray()
        val config = DirectoryVaultEngine.createVault(
            vaultDir = vaultDir,
            displayName = "Cascade Vault",
            passphrase = passphrase,
            cipherSuite = VaultCipherSuite.CASCADE_AES_KUZNYECHIK,
            iterations = minIterations
        )

        // Write a valid file inside the Cascade vault, then attempt PHRK01 substitution on disk.
        DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
            DirectoryVaultEngine.writeFileStream(
                vaultDir = vaultDir,
                handle = handle,
                parentDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                name = "secret.dat",
                input = ByteArrayInputStream("cascade-secret".toByteArray(StandardCharsets.UTF_8))
            )

            val phfFiles = ArrayList<java.nio.file.Path>()
            Files.walk(vaultDir.toPath()).use { stream ->
                stream.filter { it.fileName.toString().endsWith(".phf") }.forEach { phfFiles.add(it) }
            }
            assertEquals(1, phfFiles.size)

            // Replace on-disk .phf with a valid PHRK01 stream encrypted under the same contentKey.
            val contentKey = handle.contentKeyCopy()
            try {
                val phrk01Out = ByteArrayOutputStream()
                PharosVaultStream.encryptStreamWithKey(
                    input = ByteArrayInputStream("downgraded".toByteArray(StandardCharsets.UTF_8)),
                    output = phrk01Out,
                    masterKey = contentKey,
                    chunkSize = smallChunkSize
                )
                Files.write(phfFiles[0], phrk01Out.toByteArray())
            } finally {
                contentKey.fill(0)
            }

            try {
                DirectoryVaultEngine.readFileStream(
                    vaultDir = vaultDir,
                    handle = handle,
                    parentDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                    name = "secret.dat",
                    output = ByteArrayOutputStream()
                )
                fail("Expected DecryptionAuthException when PHRK01 is substituted into CASCADE vault")
            } catch (_: DecryptionAuthException) {
                // Expected suite-mismatch rejection.
            }
        }

        // Downgrade cipherSuite inside vault.pharos.json -> AAD verification must fail unlock.
        val configFile = File(vaultDir, DirectoryVaultEngine.CONFIG_FILE_NAME)
        val originalJson = configFile.readText(StandardCharsets.UTF_8)
        val downgradedJson = DirectoryVaultConfigCodec.encode(
            config.copy(cipherSuite = VaultCipherSuite.AES_256_GCM)
        )
        configFile.writeText(downgradedJson, StandardCharsets.UTF_8)
        try {
            DirectoryVaultEngine.unlockVault(vaultDir, passphrase)
            fail("Expected DecryptionAuthException on cipherSuite downgrade in vault.pharos.json")
        } catch (_: DecryptionAuthException) {
            // Expected AAD authentication failure.
        }

        // Truncated JSON and invalid UTF-8 bytes in vault.pharos.json.
        configFile.writeText(originalJson.substring(0, originalJson.length / 2), StandardCharsets.UTF_8)
        assertFalse(DirectoryVaultEngine.isVaultDirectory(vaultDir))
        try {
            DirectoryVaultEngine.unlockVault(vaultDir, passphrase)
            fail("Expected DecryptionAuthException on truncated vault.pharos.json")
        } catch (_: DecryptionAuthException) {
            // Expected rejection.
        }

        Files.write(configFile.toPath(), byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0xFD.toByte()))
        assertFalse(DirectoryVaultEngine.isVaultDirectory(vaultDir))
        try {
            DirectoryVaultEngine.unlockVault(vaultDir, passphrase)
            fail("Expected DecryptionAuthException on invalid UTF-8 vault.pharos.json")
        } catch (_: DecryptionAuthException) {
            // Expected rejection.
        }
    }

    @Test
    fun wipedDirectoryVaultKeyHandleRejectsAllReuseOperations() {
        val vaultDir = tempFolder.newFolder("qa-wiped-handle")
        val passphrase = "wipe-check-pass".toCharArray()
        DirectoryVaultEngine.createVault(
            vaultDir = vaultDir,
            displayName = "Wipe Check",
            passphrase = passphrase,
            cipherSuite = VaultCipherSuite.KUZNYECHIK_256,
            iterations = minIterations
        )

        val handle = DirectoryVaultEngine.unlockVault(vaultDir, passphrase)
        DirectoryVaultEngine.writeFileStream(
            vaultDir = vaultDir,
            handle = handle,
            parentDirId = DirectoryVaultEngine.ROOT_DIR_ID,
            name = "seed.txt",
            input = ByteArrayInputStream("hello".toByteArray(StandardCharsets.UTF_8))
        )
        val folder = DirectoryVaultEngine.createSubdirectory(
            vaultDir = vaultDir,
            handle = handle,
            parentDirId = DirectoryVaultEngine.ROOT_DIR_ID,
            name = "docs"
        )
        val folderId = requireNotNull(folder.childDirId)

        assertFalse(handle.isWiped)
        handle.wipe()
        assertTrue(handle.isWiped)
        // Idempotent second wipe/close must not throw.
        handle.wipe()
        handle.close()
        assertTrue(handle.isWiped)

        assertIllegalState("contentKeyCopy") { handle.contentKeyCopy() }
        assertIllegalState("nameKeyCopy") { handle.nameKeyCopy() }
        assertIllegalState("rawMasterKeyCopy") { handle.rawMasterKeyCopy() }
        assertIllegalState("copySubkeys") { handle.copySubkeys() }

        assertIllegalState("listDirectory") {
            DirectoryVaultEngine.listDirectory(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID)
        }
        assertIllegalState("createSubdirectory") {
            DirectoryVaultEngine.createSubdirectory(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "after-wipe")
        }
        assertIllegalState("writeFileStream") {
            DirectoryVaultEngine.writeFileStream(
                vaultDir,
                handle,
                DirectoryVaultEngine.ROOT_DIR_ID,
                "after-wipe.txt",
                ByteArrayInputStream(byteArrayOf(1, 2, 3))
            )
        }
        assertIllegalState("readFileStream") {
            DirectoryVaultEngine.readFileStream(
                vaultDir,
                handle,
                DirectoryVaultEngine.ROOT_DIR_ID,
                "seed.txt",
                ByteArrayOutputStream()
            )
        }
        assertIllegalState("renameNode") {
            DirectoryVaultEngine.renameNode(
                vaultDir,
                handle,
                DirectoryVaultEngine.ROOT_DIR_ID,
                "seed.txt",
                "renamed.txt"
            )
        }
        assertIllegalState("moveNode") {
            DirectoryVaultEngine.moveNode(
                vaultDir,
                handle,
                DirectoryVaultEngine.ROOT_DIR_ID,
                folderId,
                "seed.txt"
            )
        }
        assertIllegalState("deleteNode") {
            DirectoryVaultEngine.deleteNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "seed.txt")
        }
        assertIllegalState("changePassphrase") {
            DirectoryVaultEngine.changePassphrase(
                vaultDir,
                handle,
                "new-pass".toCharArray(),
                iterations = minIterations
            )
        }
    }

    @Test
    fun caseCollidingNamesDuplicateCollisionAndDeepNestingWorkSafely() {
        val vaultDir = tempFolder.newFolder("qa-names-depth")
        val passphrase = "names-depth-pass".toCharArray()
        DirectoryVaultEngine.createVault(
            vaultDir = vaultDir,
            displayName = "Names And Depth",
            passphrase = passphrase,
            cipherSuite = VaultCipherSuite.AES_256_GCM,
            iterations = minIterations
        )

        DirectoryVaultEngine.unlockVault(vaultDir, passphrase).use { handle ->
            // Case-colliding filenames coexist with distinct SIV ciphertexts and deterministic order.
            DirectoryVaultEngine.writeFileStream(
                vaultDir,
                handle,
                DirectoryVaultEngine.ROOT_DIR_ID,
                "Report.txt",
                ByteArrayInputStream("UPPER".toByteArray(StandardCharsets.UTF_8))
            )
            DirectoryVaultEngine.writeFileStream(
                vaultDir,
                handle,
                DirectoryVaultEngine.ROOT_DIR_ID,
                "report.txt",
                ByteArrayInputStream("lower".toByteArray(StandardCharsets.UTF_8))
            )
            val entries = DirectoryVaultEngine.listDirectory(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID)
            assertEquals(listOf("Report.txt", "report.txt"), entries.map { it.name })

            // File vs directory exact name collision rejected.
            try {
                DirectoryVaultEngine.createSubdirectory(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "Report.txt")
                fail("Expected FileAlreadyExistsException for dir colliding with file")
            } catch (_: FileAlreadyExistsException) {
                // Expected.
            }

            // Deep nested hierarchy (24 levels) supports write, read, cycle guard, and recursive delete.
            var parentId = DirectoryVaultEngine.ROOT_DIR_ID
            var topDirId = ""
            for (depth in 1..24) {
                val dir = DirectoryVaultEngine.createSubdirectory(vaultDir, handle, parentId, "lvl-$depth")
                val childId = requireNotNull(dir.childDirId)
                if (depth == 1) topDirId = childId
                parentId = childId
            }
            val deepPayload = "deep-node-payload".toByteArray(StandardCharsets.UTF_8)
            DirectoryVaultEngine.writeFileStream(
                vaultDir,
                handle,
                parentId,
                "leaf.bin",
                ByteArrayInputStream(deepPayload)
            )
            val deepRead = ByteArrayOutputStream()
            DirectoryVaultEngine.readFileStream(vaultDir, handle, parentId, "leaf.bin", deepRead)
            assertArrayEquals(deepPayload, deepRead.toByteArray())

            // Moving top directory into its deep descendant must be rejected.
            try {
                DirectoryVaultEngine.moveNode(
                    vaultDir = vaultDir,
                    handle = handle,
                    fromDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                    toDirId = parentId,
                    name = "lvl-1"
                )
                fail("Expected IllegalArgumentException for cyclic directory move")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }

            assertTrue(topDirId.isNotEmpty())
            assertTrue(
                DirectoryVaultEngine.deleteNode(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID, "lvl-1")
            )
            val remaining = DirectoryVaultEngine.listDirectory(vaultDir, handle, DirectoryVaultEngine.ROOT_DIR_ID)
            assertEquals(listOf("Report.txt", "report.txt"), remaining.map { it.name })
        }
    }

    @Test
    fun passphraseWipedEvenWhenStreamValidationFails() {
        val badChunkPw = "bad-chunk-secret".toCharArray()
        try {
            PharosVaultStream.encryptBytes(
                plaintext = byteArrayOf(1, 2, 3),
                password = badChunkPw,
                chunkSize = PharosVaultStream.MIN_CHUNK_SIZE - 1,
                iterations = minIterations
            )
            fail("Expected IllegalArgumentException for too-small chunk size")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        assertTrue("Passphrase must be zeroized even when argument validation fails", badChunkPw.all { it == '\u0000' })
    }
}
