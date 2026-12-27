package team.pharos.files

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.crypto.VaultCipherSuite
import team.pharos.files.core.ArchiveEngine

class FilesVaultCipherSuiteTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun roundTripCreateInspectExtractForAllCipherSuites() {
        val passphrase = "cipher-suite-roundtrip-2026".toCharArray()
        for (suite in VaultCipherSuite.entries) {
            val suiteRoot = tempFolder.newFolder("src_${suite.name}")
            val nestedDir = File(suiteRoot, "nested").apply { mkdirs() }
            val secretText = "SENSITIVE_MARKER_${suite.name}_48291"
            val cyrillicText = "СЕКРЕТНЫЙ_ТЕКСТ_${suite.name}_7319"
            val binaryPayload = ByteArray(MULTI_CHUNK_PAYLOAD_BYTES).also {
                Random(suite.ordinal.toLong() + 101L).nextBytes(it)
            }

            val textFile = File(nestedDir, "note.txt").apply { writeText(secretText, Charsets.UTF_8) }
            val cyrillicFile = File(nestedDir, "документ.txt").apply { writeText(cyrillicText, Charsets.UTF_8) }
            val binaryFile = File(nestedDir, "blob.bin").apply { writeBytes(binaryPayload) }
            val vaultFile = File(tempFolder.root, "bundle_${suite.name}.phvault")

            val createdCount = ArchiveEngine.createPhVault(
                sources = listOf(suiteRoot),
                outputVault = vaultFile,
                passphrase = passphrase,
                cipherSuite = suite
            )
            assertEquals("Unexpected entry count for $suite", 5, createdCount)
            assertEquals(
                "Header cipher suite mismatch for $suite",
                suite,
                ArchiveEngine.detectVaultCipherSuite(vaultFile)
            )

            val vaultBytes = vaultFile.readBytes()
            for (token in listOf(secretText, cyrillicText, "note.txt", "документ.txt", "blob.bin")) {
                assertFalse(
                    "UTF-8 token leaked into $suite vault: $token",
                    containsSubsequence(vaultBytes, token.toByteArray(Charsets.UTF_8))
                )
                assertFalse(
                    "UTF-16LE token leaked into $suite vault: $token",
                    containsSubsequence(vaultBytes, token.toByteArray(Charsets.UTF_16LE))
                )
            }

            val inspection = ArchiveEngine.inspectPhVault(vaultFile, passphrase)
            assertEquals("Inspection cipherSuite mismatch for $suite", suite, inspection.cipherSuite)
            assertEquals("Inspection entry count mismatch for $suite", createdCount, inspection.entries.size)
            assertTrue(inspection.entries.any { it.name.endsWith("/nested/note.txt") && it.sizeBytes == textFile.length() })
            assertTrue(inspection.entries.any { it.name.endsWith("/nested/документ.txt") && it.sizeBytes == cyrillicFile.length() })
            assertTrue(inspection.entries.any { it.name.endsWith("/nested/blob.bin") && it.sizeBytes == binaryFile.length() })

            val outDir = tempFolder.newFolder("out_${suite.name}")
            val extractedCount = ArchiveEngine.extractPhVault(vaultFile, outDir, passphrase)
            assertEquals("Extracted entry count mismatch for $suite", createdCount, extractedCount)

            assertEquals(
                secretText,
                File(outDir, "src_${suite.name}/nested/note.txt").readText(Charsets.UTF_8)
            )
            assertEquals(
                cyrillicText,
                File(outDir, "src_${suite.name}/nested/документ.txt").readText(Charsets.UTF_8)
            )
            assertArrayEquals(
                binaryPayload,
                File(outDir, "src_${suite.name}/nested/blob.bin").readBytes()
            )
        }

        // Caller passphrase remains intact for ArchiveEngine because it wipes its own copy.
        assertEquals("cipher-suite-roundtrip-2026", String(passphrase))
        assertNoLeftoverTempEntries(tempFolder.root)
    }

    @Test
    fun detectVaultCipherSuiteReturnsExactSuiteAndNullForNonVaultInputs() {
        val passphrase = "detect-suite-passphrase-2026".toCharArray()
        val src = tempFolder.newFile("sample.txt").apply { writeText("payload", Charsets.UTF_8) }

        for (suite in VaultCipherSuite.entries) {
            val vaultFile = File(tempFolder.root, "detect_${suite.name}.phvault")
            ArchiveEngine.createPhVault(listOf(src), vaultFile, passphrase, cipherSuite = suite)
            assertEquals(suite, ArchiveEngine.detectVaultCipherSuite(vaultFile))
        }

        val zipFile = File(tempFolder.root, "plain.zip")
        ArchiveEngine.createZip(listOf(src), zipFile)
        assertNull("Plain ZIP must return null", ArchiveEngine.detectVaultCipherSuite(zipFile))

        val garbageFile = tempFolder.newFile("garbage.phvault").apply {
            writeBytes(ByteArray(128) { idx -> (idx * 37 + 11).toByte() })
        }
        assertNull("Garbage file must return null", ArchiveEngine.detectVaultCipherSuite(garbageFile))

        val emptyFile = tempFolder.newFile("empty.phvault")
        assertNull("Empty file must return null", ArchiveEngine.detectVaultCipherSuite(emptyFile))

        val missingFile = File(tempFolder.root, "does_not_exist.phvault")
        assertNull("Missing file must return null", ArchiveEngine.detectVaultCipherSuite(missingFile))

        val dirFile = tempFolder.newFolder("not_a_file.phvault")
        assertNull("Directory must return null", ArchiveEngine.detectVaultCipherSuite(dirFile))

        val targetVault = File(tempFolder.root, "detect_${VaultCipherSuite.AES_256_GCM.name}.phvault")
        val linkFile = File(tempFolder.root, "link.phvault")
        val linkCreated = try {
            Files.createSymbolicLink(linkFile.toPath(), targetVault.toPath())
            true
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: Exception) {
            false
        }
        if (linkCreated) {
            assertNull("Symbolic link must return null", ArchiveEngine.detectVaultCipherSuite(linkFile))
        }
    }

    @Test
    fun detectVaultCipherSuiteRejectsPhrk01TruncatedAndDowngradedPhar03() {
        val passphrase = "downgrade-check-passphrase-2026".toCharArray()
        val src = tempFolder.newFile("dg_src.txt").apply { writeText("downgrade-payload", Charsets.UTF_8) }

        // Raw master-key PHRK01 stream must not be reported as a passphrase vault suite.
        val phrkOut = ByteArrayOutputStream()
        PharosVaultStream.encryptStreamWithKey(
            input = ByteArrayInputStream("raw-key-only".toByteArray(Charsets.UTF_8)),
            output = phrkOut,
            masterKey = ByteArray(32) { (it + 1).toByte() }
        )
        val phrkFile = File(tempFolder.root, "raw_key.phvault").apply { writeBytes(phrkOut.toByteArray()) }
        assertNull("PHRK01 file must return null from detectVaultCipherSuite", ArchiveEngine.detectVaultCipherSuite(phrkFile))

        // PHAR03 downgraded to PHAR02 magic (leaving version 0x03) must return null and fail auth.
        for (suite in listOf(VaultCipherSuite.KUZNYECHIK_256, VaultCipherSuite.CASCADE_AES_KUZNYECHIK)) {
            val vaultFile = File(tempFolder.root, "dg_${suite.name}.phvault")
            ArchiveEngine.createPhVault(listOf(src), vaultFile, passphrase, cipherSuite = suite)
            val original = vaultFile.readBytes()

            val truncatedHeaderFile = File(tempFolder.root, "trunc_${suite.name}.phvault").apply {
                writeBytes(original.copyOfRange(0, 9))
            }
            assertNull(
                "Truncated PHAR03 header must return null for $suite",
                ArchiveEngine.detectVaultCipherSuite(truncatedHeaderFile)
            )

            val downgradedBytes = original.copyOf().also { it[5] = '2'.code.toByte() }
            val downgradedFile = File(tempFolder.root, "downgraded_${suite.name}.phvault").apply {
                writeBytes(downgradedBytes)
            }
            assertNull(
                "Downgraded PHAR03->PHAR02 magic must return null for $suite",
                ArchiveEngine.detectVaultCipherSuite(downgradedFile)
            )
            assertThrowsDecryptionAuth("inspect downgraded $suite") {
                ArchiveEngine.inspectPhVault(downgradedFile, passphrase)
            }
            val outDir = tempFolder.newFolder("dg_out_${suite.name}")
            assertThrowsDecryptionAuth("extract downgraded $suite") {
                ArchiveEngine.extractPhVault(downgradedFile, outDir, passphrase)
            }
            assertEquals("Zero files must leak on downgraded $suite", 0, outDir.listFiles()?.size ?: 0)
        }
    }

    @Test
    fun wrongPassphraseRejectedWithZeroLeakedFilesForAllSuites() {
        val rightPassphrase = "right-passphrase-2026".toCharArray()
        val src = tempFolder.newFile("locked_src.txt").apply { writeText("classified", Charsets.UTF_8) }

        for (suite in VaultCipherSuite.entries) {
            val vaultFile = File(tempFolder.root, "locked_${suite.name}.phvault")
            ArchiveEngine.createPhVault(listOf(src), vaultFile, rightPassphrase, cipherSuite = suite)

            assertThrowsDecryptionAuth("inspect wrong passphrase for $suite") {
                ArchiveEngine.inspectPhVault(vaultFile, "wrong-passphrase-2026".toCharArray())
            }

            val uncreatedDest = File(tempFolder.root, "wrong_uncreated_${suite.name}")
            assertFalse(uncreatedDest.exists())
            assertThrowsDecryptionAuth("extract wrong passphrase (uncreated) for $suite") {
                ArchiveEngine.extractPhVault(vaultFile, uncreatedDest, "wrong-passphrase-2026".toCharArray())
            }
            assertFalse("destDir must not be created on wrong passphrase for $suite", uncreatedDest.exists())

            val existingDest = tempFolder.newFolder("wrong_existing_${suite.name}")
            assertThrowsDecryptionAuth("extract wrong passphrase (existing) for $suite") {
                ArchiveEngine.extractPhVault(vaultFile, existingDest, "wrong-passphrase-2026".toCharArray())
            }
            assertEquals(
                "Zero files must leak into existing destDir for $suite",
                0,
                existingDest.listFiles()?.size ?: 0
            )
        }
    }

    @Test
    fun singleByteCiphertextTamperRejectedWithZeroLeakedFilesForAllSuites() {
        val passphrase = "tamper-guard-passphrase-2026".toCharArray()
        val payload = ByteArray(MULTI_CHUNK_PAYLOAD_BYTES).also { Random(77L).nextBytes(it) }
        val src = tempFolder.newFile("tamper_src.bin").apply { writeBytes(payload) }

        for (suite in VaultCipherSuite.entries) {
            val vaultFile = File(tempFolder.root, "tamper_${suite.name}.phvault")
            ArchiveEngine.createPhVault(listOf(src), vaultFile, passphrase, cipherSuite = suite)
            val originalBytes = vaultFile.readBytes()

            val targets = listOf(
                "mid_ciphertext" to (originalBytes.size / 2),
                "final_tag" to (originalBytes.size - 1)
            )
            for ((label, offset) in targets) {
                val tamperedBytes = originalBytes.copyOf()
                tamperedBytes[offset] = (tamperedBytes[offset].toInt() xor 0x01).toByte()
                val tamperedFile = File(tempFolder.root, "tampered_${suite.name}_$label.phvault").apply {
                    writeBytes(tamperedBytes)
                }

                assertThrowsDecryptionAuth("inspect tamper $suite/$label") {
                    ArchiveEngine.inspectPhVault(tamperedFile, passphrase)
                }

                val outDir = tempFolder.newFolder("tamper_out_${suite.name}_$label")
                assertThrowsDecryptionAuth("extract tamper $suite/$label") {
                    ArchiveEngine.extractPhVault(tamperedFile, outDir, passphrase)
                }
                assertEquals(
                    "Zero files must leak after tamper $suite/$label",
                    0,
                    outDir.listFiles()?.size ?: 0
                )
            }
        }
    }

    @Test
    fun passwordArrayWipedToNullCharsAfterStreamEncryptDecryptAndFailureForAllSuites() {
        val zipBytes = buildSampleZipBytes()

        for (suite in VaultCipherSuite.entries) {
            val encryptPass = "wipe-check-passphrase-2026".toCharArray()
            val encryptedOut = ByteArrayOutputStream()
            PharosVaultStream.encryptStream(
                input = ByteArrayInputStream(zipBytes),
                output = encryptedOut,
                password = encryptPass,
                chunkSize = 1_024,
                cipherSuite = suite
            )
            assertAllZeroed("encryptStream must wipe password for $suite", encryptPass)

            val vaultBytes = encryptedOut.toByteArray()
            val vaultFile = File(tempFolder.root, "minchunk_${suite.name}.phvault").apply {
                writeBytes(vaultBytes)
            }
            assertEquals(suite, ArchiveEngine.detectVaultCipherSuite(vaultFile))

            val decryptPass = "wipe-check-passphrase-2026".toCharArray()
            val decryptedOut = ByteArrayOutputStream()
            PharosVaultStream.decryptStream(
                input = ByteArrayInputStream(vaultBytes),
                output = decryptedOut,
                password = decryptPass
            )
            assertAllZeroed("decryptStream must wipe password for $suite", decryptPass)
            assertArrayEquals(zipBytes, decryptedOut.toByteArray())

            val wrongPass = "wrong-wipe-passphrase-2026".toCharArray()
            assertThrowsDecryptionAuth("decryptStream wrong password for $suite") {
                PharosVaultStream.decryptStream(
                    input = ByteArrayInputStream(vaultBytes),
                    output = ByteArrayOutputStream(),
                    password = wrongPass
                )
            }
            assertAllZeroed("decryptStream must wipe password on auth failure for $suite", wrongPass)

            // Verify ArchiveEngine can also inspect and extract MIN_CHUNK_SIZE vaults of every suite.
            val inspectResult = ArchiveEngine.inspectPhVault(vaultFile, "wipe-check-passphrase-2026".toCharArray())
            assertEquals(suite, inspectResult.cipherSuite)
            assertEquals(1, inspectResult.entries.size)
            val outDir = tempFolder.newFolder("minchunk_out_${suite.name}")
            assertEquals(1, ArchiveEngine.extractPhVault(vaultFile, outDir, "wipe-check-passphrase-2026".toCharArray()))
            assertEquals("wipe-test-content", File(outDir, "entry.txt").readText(Charsets.UTF_8))
        }
    }

    private fun buildSampleZipBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out, Charsets.UTF_8).use { zip ->
            zip.putNextEntry(ZipEntry("entry.txt"))
            zip.write("wipe-test-content".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private fun assertAllZeroed(message: String, chars: CharArray) {
        assertTrue(message, chars.all { it == '\u0000' })
    }

    private fun assertThrowsDecryptionAuth(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected DecryptionAuthException for $label")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
    }

    private fun containsSubsequence(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun assertNoLeftoverTempEntries(root: File) {
        val leftover = root.listFiles().orEmpty().filter { file ->
            file.name.startsWith(".phvault_") || file.name.startsWith(".pharos_extract_")
        }
        assertTrue("Leftover temp entries found: ${leftover.map { it.name }}", leftover.isEmpty())
    }

    companion object {
        private const val MULTI_CHUNK_PAYLOAD_BYTES = 80 * 1024
    }
}
