package team.pharos.files

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.files.core.ArchiveEngine
import team.pharos.interop.PharosSuiteBackup
import team.pharos.interop.PharosSuiteBackupCodec
import team.pharos.interop.SuiteModuleSnapshot

class FilesVaultAndRemoteSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun phar02StreamingMultiChunkRoundTripWithNestedCyrillicAndZeroPlaintextLeakage() {
        val secretAsciiMarker = "TOP_SECRET_MARKER_98421"
        val secretCyrillicMarker = "СЕКРЕТНОЕ_СООБЩЕНИЕ_АЛЬФА_7391"
        val archiveRoot = tempFolder.newFolder("архив")
        val nestedTextDir = File(archiveRoot, "вложенная").apply { mkdirs() }
        val nestedBinDir = File(archiveRoot, "данные").apply { mkdirs() }

        val cyrillicFile = File(nestedTextDir, "документ.txt").apply {
            writeText(secretCyrillicMarker, Charsets.UTF_8)
        }
        val binaryPayload = ByteArray(MULTI_CHUNK_PAYLOAD_BYTES).also { Random(42L).nextBytes(it) }
        val binaryFile = File(nestedBinDir, "blob.bin").apply {
            writeBytes(binaryPayload)
        }
        val rootSecretFile = tempFolder.newFile("alpha_secret.txt").apply {
            writeText(secretAsciiMarker, Charsets.UTF_8)
        }

        val vaultFile = File(tempFolder.root, "secure_bundle.phvault")
        val passphrase = "strong-vault-passphrase-2026".toCharArray()

        val createdCount = ArchiveEngine.createPhVault(
            sources = listOf(archiveRoot, rootSecretFile),
            outputVault = vaultFile,
            passphrase = passphrase
        )
        assertEquals(6, createdCount)

        val vaultBytes = vaultFile.readBytes()
        assertEquals(
            "PHAR02 magic header missing",
            PHAR02_MAGIC,
            String(vaultBytes, 0, PHAR02_MAGIC.length, Charsets.US_ASCII)
        )
        val firstChunkEnd = computeFirstChunkEnd(vaultBytes)
        assertTrue(
            "Expected multi-chunk PHAR02 container, got firstChunkEnd=$firstChunkEnd total=${vaultBytes.size}",
            firstChunkEnd < vaultBytes.size
        )

        val leakedTokens = listOf(
            secretAsciiMarker,
            secretCyrillicMarker,
            "alpha_secret.txt",
            "документ.txt",
            "вложенная",
            "архив",
            "blob.bin"
        )
        for (token in leakedTokens) {
            assertFalse(
                "Plaintext UTF-8 token leaked into PHAR02 archive: $token",
                containsSubsequence(vaultBytes, token.toByteArray(Charsets.UTF_8))
            )
            assertFalse(
                "Plaintext UTF-16LE token leaked into PHAR02 archive: $token",
                containsSubsequence(vaultBytes, token.toByteArray(Charsets.UTF_16LE))
            )
        }

        val listing = ArchiveEngine.listPhVault(vaultFile, passphrase)
        assertEquals(createdCount, listing.size)
        assertTrue(listing.any { it.name == "архив/вложенная/документ.txt" && !it.isDirectory })
        assertTrue(listing.any { it.name == "архив/данные/blob.bin" && it.sizeBytes == binaryFile.length() })
        assertTrue(listing.any { it.name == "alpha_secret.txt" && it.sizeBytes == rootSecretFile.length() })

        val outDir = tempFolder.newFolder("phar02_roundtrip_out")
        val extractedCount = ArchiveEngine.extractPhVault(vaultFile, outDir, passphrase)
        assertEquals(createdCount, extractedCount)

        assertEquals(
            cyrillicFile.readText(Charsets.UTF_8),
            File(outDir, "архив/вложенная/документ.txt").readText(Charsets.UTF_8)
        )
        assertArrayEquals(
            binaryPayload,
            File(outDir, "архив/данные/blob.bin").readBytes()
        )
        assertEquals(
            secretAsciiMarker,
            File(outDir, "alpha_secret.txt").readText(Charsets.UTF_8)
        )

        assertNoLeftoverTempEntries(tempFolder.root)
    }

    @Test
    fun phar02SingleBitFlipsInEveryRegionFailWithZeroExtractedFiles() {
        val passphrase = "bitflip-guard-passphrase".toCharArray()
        val vaultBytes = createMultiChunkVaultBytes(passphrase)
        val firstChunkEnd = computeFirstChunkEnd(vaultBytes)
        assertTrue(
            "Final chunk must contain ciphertext before tag",
            firstChunkEnd + 4 + PHAR02_TAG_BYTES < vaultBytes.size
        )

        val flipTargets = listOf(
            "header_magic" to 0,
            "header_version" to PHAR02_VERSION_OFFSET,
            "header_kdf_id" to PHAR02_KDF_ID_OFFSET,
            "header_iterations" to PHAR02_ITERATIONS_OFFSET,
            "header_chunk_size" to PHAR02_CHUNK_SIZE_OFFSET,
            "salt_start" to PHAR02_SALT_OFFSET,
            "salt_end" to PHAR02_NONCE_OFFSET - 1,
            "nonce_start" to PHAR02_NONCE_OFFSET,
            "nonce_end" to PHAR02_HEADER_BYTES - 1,
            "chunk0_length" to PHAR02_HEADER_BYTES,
            "chunk0_ciphertext" to PHAR02_HEADER_BYTES + 4,
            "chunk0_tag" to firstChunkEnd - 1,
            "final_chunk_ciphertext" to firstChunkEnd + 4,
            "final_chunk_tag" to vaultBytes.size - 1
        )

        for ((label, offset) in flipTargets) {
            val tampered = vaultBytes.copyOf()
            tampered[offset] = (tampered[offset].toInt() xor 0x01).toByte()
            val tamperedFile = File(tempFolder.root, "flip_$label.phvault").apply { writeBytes(tampered) }
            val outDir = tempFolder.newFolder("flip_out_$label")

            assertThrowsDecryptionAuth("bit-flip at $label (offset=$offset)") {
                ArchiveEngine.extractPhVault(tamperedFile, outDir, passphrase)
            }
            assertEquals(
                "Target directory must remain empty after bit-flip at $label",
                0,
                countAllEntries(outDir)
            )
        }

        assertNoLeftoverTempEntries(tempFolder.root)
    }

    @Test
    fun phar02TruncationTrailingBytesAndWrongPassphraseFailWithZeroExtractedFiles() {
        val passphrase = "integrity-guard-passphrase".toCharArray()
        val vaultBytes = createMultiChunkVaultBytes(passphrase)
        val firstChunkEnd = computeFirstChunkEnd(vaultBytes)

        val truncations = listOf(
            "empty" to 0,
            "partial_magic" to 3,
            "partial_header" to PHAR02_HEADER_BYTES - 1,
            "header_only" to PHAR02_HEADER_BYTES,
            "partial_chunk_len" to PHAR02_HEADER_BYTES + 2,
            "partial_chunk0_tag" to firstChunkEnd - 1,
            "missing_final_chunk" to firstChunkEnd,
            "missing_last_tag_byte" to vaultBytes.size - 1
        )

        for ((label, size) in truncations) {
            val truncatedFile = File(tempFolder.root, "trunc_$label.phvault").apply {
                writeBytes(vaultBytes.copyOf(size))
            }
            val outDir = tempFolder.newFolder("trunc_out_$label")
            assertThrowsDecryptionAuth("truncation '$label' ($size bytes)") {
                ArchiveEngine.extractPhVault(truncatedFile, outDir, passphrase)
            }
            assertEquals(
                "Target directory must remain empty after truncation '$label'",
                0,
                countAllEntries(outDir)
            )
        }

        val uncreatedDest = File(tempFolder.root, "trunc_uncreated_dest")
        val missingFinalFile = File(tempFolder.root, "trunc_uncreated.phvault").apply {
            writeBytes(vaultBytes.copyOf(firstChunkEnd))
        }
        assertThrowsDecryptionAuth("truncation on uncreated destination") {
            ArchiveEngine.extractPhVault(missingFinalFile, uncreatedDest, passphrase)
        }
        assertFalse("Uncreated destDir must not be created on truncated vault", uncreatedDest.exists())

        val trailingCases = listOf(
            "one_zero_byte" to byteArrayOf(0x00),
            "four_zero_bytes" to ByteArray(4),
            "sixteen_bytes" to ByteArray(16) { 0xAA.toByte() }
        )

        for ((label, suffix) in trailingCases) {
            val extendedFile = File(tempFolder.root, "trail_$label.phvault").apply {
                writeBytes(vaultBytes + suffix)
            }
            val outDir = tempFolder.newFolder("trail_out_$label")
            assertThrowsDecryptionAuth("trailing bytes '$label'") {
                ArchiveEngine.extractPhVault(extendedFile, outDir, passphrase)
            }
            assertEquals(
                "Target directory must remain empty after trailing bytes '$label'",
                0,
                countAllEntries(outDir)
            )
        }

        val vaultFile = File(tempFolder.root, "wrong_pw_source.phvault").apply { writeBytes(vaultBytes) }
        val wrongPwOut = tempFolder.newFolder("wrong_pw_out")
        assertThrowsDecryptionAuth("wrong passphrase") {
            ArchiveEngine.extractPhVault(vaultFile, wrongPwOut, "completely-wrong-passphrase".toCharArray())
        }
        assertEquals(0, countAllEntries(wrongPwOut))

        assertNoLeftoverTempEntries(tempFolder.root)
    }

    @Test
    fun phar02RejectsZipSlipAbsoluteAndTraversalEntriesWithAtomicRollback() {
        val passphrase = "zipslip-guard-passphrase".toCharArray()
        val evilEntries = listOf(
            "relative_parent" to "../evil.txt",
            "nested_parent" to "nested/../../evil.txt",
            "absolute_unix" to "/etc/evil.txt",
            "drive_letter" to "C:/evil.txt",
            "backslash_traversal" to "..\\evil.txt",
            "dot_segment" to "./dot.txt"
        )

        for ((label, maliciousEntry) in evilEntries) {
            val vaultFile = encryptRawZipAsPhar02(
                entries = listOf(
                    "safe/first.txt" to "benign".toByteArray(Charsets.UTF_8),
                    maliciousEntry to "malicious".toByteArray(Charsets.UTF_8)
                ),
                passphrase = passphrase,
                fileName = "slip_$label.phvault"
            )
            val outDir = tempFolder.newFolder("slip_out_$label")
            assertThrowsSecurity("vault entry '$maliciousEntry'") {
                ArchiveEngine.extractPhVault(vaultFile, outDir, passphrase)
            }
            assertEquals(
                "Staged rollback must leave zero files after rejecting '$maliciousEntry'",
                0,
                countAllEntries(outDir)
            )
            assertFalse("Traversal escaped target dir for '$maliciousEntry'", File(tempFolder.root, "evil.txt").exists())
        }

        assertNoLeftoverTempEntries(tempFolder.root)
    }

    @Test
    fun archiveEngineRejectsSymlinkSourceAndDestinationTargetInVaultOperations() {
        val realTarget = tempFolder.newFile("real_target.txt").apply { writeText("outside", Charsets.UTF_8) }
        val linkFile = File(tempFolder.root, "symlink_source.txt")
        val canSymlink = try {
            Files.createSymbolicLink(linkFile.toPath(), realTarget.toPath())
            true
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
        assumeTrue("Symbolic link creation is unavailable on this host", canSymlink)

        val passphrase = "symlink-guard-passphrase".toCharArray()
        val vaultFromSymlink = File(tempFolder.root, "from_symlink.phvault")
        assertThrowsSecurity("archiving direct symlink source") {
            ArchiveEngine.createPhVault(listOf(linkFile), vaultFromSymlink, passphrase)
        }
        assertFalse(vaultFromSymlink.exists())

        val vaultFile = encryptRawZipAsPhar02(
            entries = listOf(
                "safe/ok.txt" to "ok".toByteArray(Charsets.UTF_8),
                "target.txt" to "overwrite".toByteArray(Charsets.UTF_8)
            ),
            passphrase = passphrase,
            fileName = "dest_symlink.phvault"
        )
        val outDir = tempFolder.newFolder("dest_symlink_out")
        val destLink = File(outDir, "target.txt")
        Files.createSymbolicLink(destLink.toPath(), realTarget.toPath())

        assertThrowsSecurity("extracting PHAR02 entry over symlink destination") {
            ArchiveEngine.extractPhVault(vaultFile, outDir, passphrase)
        }
        assertEquals("outside", realTarget.readText(Charsets.UTF_8))
        assertFalse("Benign entry must not be committed when later entry fails symlink check", File(outDir, "safe/ok.txt").exists())
        assertNoLeftoverTempEntries(tempFolder.root)
    }

    @Test
    fun resolveSafeDestinationRejectsAdditionalTraversalVariants() {
        val destDir = tempFolder.newFolder("extra_traversal_dest")
        val badEntries = listOf(
            "..",
            ".",
            "dir/..",
            "a/./b.txt",
            "///etc/passwd",
            "\\\\server\\share\\file",
            "d:\\windows\\win.ini",
            "safe/nested/../../../escape"
        )
        for (entry in badEntries) {
            assertThrowsSecurity("resolveSafeDestination('$entry')") {
                ArchiveEngine.resolveSafeDestination(destDir, entry)
            }
        }
    }

    @Test
    fun archiveEngineCreatePhVaultWrapsTempFileSetupInTryFinallyCleanup() {
        val archiveEngineFile = resolveExistingFile(
            "src/main/java/team/pharos/files/core/ArchiveEngine.kt",
            "app-files/src/main/java/team/pharos/files/core/ArchiveEngine.kt"
        )
        val code = stripComments(archiveEngineFile.readText(Charsets.UTF_8))
        val fnBody = extractFunctionBody(code, "fun createPhVault(")
        assertNotNull("Could not locate createPhVault in ArchiveEngine.kt", fnBody)
        val body = fnBody!!

        val tempCreateMatch = Regex(
            """Files\.createTempFile\((?:[^()]|\([^)]*\))*?"\.phvault_"(?:[^()]|\([^)]*\))*?"\.tmp"(?:[^()]|\([^)]*\))*?\)"""
        ).find(body)
        assertNotNull("Expected .phvault_*.tmp temp file creation inside createPhVault", tempCreateMatch)
        val tempCreateIdx = tempCreateMatch!!.range.first

        val pipeSetupIdx = listOf(
            body.indexOf("PipedInputStream("),
            body.indexOf("PipedOutputStream("),
            body.indexOf("Thread(")
        ).filter { it >= 0 }.minOrNull()
        assertNotNull("Expected pipe/producer setup inside createPhVault", pipeSetupIdx)

        val tryWrappedBeforeCreate = hasEnclosingTryBeforeIndex(body, tempCreateIdx)
        val tryAfterCreateBeforeSetup = body.indexOf("try {", startIndex = tempCreateIdx)
        val setupIsGuarded = tryWrappedBeforeCreate ||
            (tryAfterCreateBeforeSetup in tempCreateIdx until pipeSetupIdx!!)

        assertTrue(
            "createPhVault must wrap .phvault_*.tmp creation and pipe/thread setup inside try/finally",
            setupIsGuarded
        )

        val finallyCleanupPattern = Regex(
            """finally\s*\{[\s\S]*?(?:if\s*\(\s*!succeeded\s*\)\s*\{?\s*)?tempFile\??\.delete\(\)""",
            setOf(RegexOption.MULTILINE)
        )
        assertTrue(
            "createPhVault must delete .phvault_*.tmp inside a finally block on failure",
            finallyCleanupPattern.containsMatchIn(body)
        )
    }

    @Test
    fun tofuHostKeyStoreUsesConstantTimeMessageDigestIsEqual() {
        val tofuFile = resolveExistingFile(
            "src/standard/java/team/pharos/files/remote/TofuHostKeyStore.kt",
            "app-files/src/standard/java/team/pharos/files/remote/TofuHostKeyStore.kt"
        )
        val code = stripComments(tofuFile.readText(Charsets.UTF_8))

        val helperBody = extractFunctionBody(code, "private fun constantTimeEquals(")
        assertNotNull("Missing constantTimeEquals helper in TofuHostKeyStore.kt", helperBody)
        assertTrue(
            "constantTimeEquals must use MessageDigest.isEqual",
            Regex("""MessageDigest\s*\.\s*isEqual\s*\(""").containsMatchIn(helperBody!!)
        )

        val verifyBody = extractFunctionBody(code, "fun verifyFingerprint(")
        assertNotNull("Missing verifyFingerprint in TofuHostKeyStore.kt", verifyBody)
        assertTrue(
            "verifyFingerprint must compare fingerprint via constantTimeEquals",
            Regex("""constantTimeEquals\s*\(\s*existing\.fingerprintSha256""").containsMatchIn(verifyBody!!)
        )
        assertTrue(
            "verifyFingerprint must compare algorithm via constantTimeEquals",
            Regex("""constantTimeEquals\s*\(\s*existing\.algorithm""").containsMatchIn(verifyBody)
        )

        val pinBody = extractFunctionBody(code, "fun pin(")
        assertNotNull("Missing pin in TofuHostKeyStore.kt", pinBody)
        assertTrue(
            "pin must compare existing key material via constantTimeEquals",
            pinBody!!.contains("constantTimeEquals(")
        )
    }

    @Test
    fun sshKeyManagerNeverMutatesGlobalSecurityProviders() {
        val sshKeyManagerFile = resolveExistingFile(
            "src/standard/java/team/pharos/files/remote/SshKeyManager.kt",
            "app-files/src/standard/java/team/pharos/files/remote/SshKeyManager.kt"
        )
        val code = stripComments(sshKeyManagerFile.readText(Charsets.UTF_8))

        val forbiddenProviderCalls = listOf(
            Regex("""\bSecurity\s*\.\s*addProvider\s*\("""),
            Regex("""\bSecurity\s*\.\s*insertProviderAt\s*\("""),
            Regex("""\baddProvider\s*\("""),
            Regex("""\binsertProviderAt\s*\(""")
        )
        for (pattern in forbiddenProviderCalls) {
            assertFalse(
                "SshKeyManager.kt must never mutate global JCA providers (matched ${pattern.pattern})",
                pattern.containsMatchIn(code)
            )
        }
        assertTrue(
            "SshKeyManager.kt must pass explicit BouncyCastleProvider instance to KeyPairGenerator.getInstance",
            Regex("""KeyPairGenerator\.getInstance\([^)]*bcProvider\)""").containsMatchIn(code)
        )
    }

    @Test
    fun standardSourcesContainNoTrustAllOrEmptyCheckServerTrusted() {
        val standardRoot = resolveExistingFile(
            "src/standard",
            "app-files/src/standard"
        )
        val sourceFiles = standardRoot.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in setOf("kt", "java") }
            .toList()
        assertTrue("Expected Kotlin/Java sources in app-files/src/standard/", sourceFiles.isNotEmpty())

        val bannedPatterns = listOf(
            "TrustAll" to Regex("""TrustAll""", RegexOption.IGNORE_CASE),
            "ALLOW_ALL_HOSTNAME_VERIFIER" to Regex("""ALLOW_ALL_HOSTNAME_VERIFIER"""),
            "NoopHostnameVerifier" to Regex("""NoopHostnameVerifier"""),
            "empty checkServerTrusted block" to Regex(
                """\b(?:fun|void)\s+checkServerTrusted\s*\([^)]*\)(?:\s*:\s*Unit|\s+throws\s+[^{]+)?\s*\{\s*\}"""
            ),
            "no-op checkServerTrusted expression" to Regex(
                """\bfun\s+checkServerTrusted\s*\([^)]*\)\s*=\s*(?:Unit|\{\s*\})"""
            )
        )

        val offenders = mutableListOf<String>()
        for (file in sourceFiles) {
            val code = stripComments(file.readText(Charsets.UTF_8))
            val relPath = file.relativeTo(standardRoot).path
            for ((label, pattern) in bannedPatterns) {
                if (pattern.containsMatchIn(code)) {
                    offenders.add("$relPath: $label")
                }
            }
        }

        assertTrue(
            "Found insecure TLS trust bypass patterns in app-files/src/standard/: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun extractPhVaultRejectsPhste1SuiteBackupExplicitly() {
        val payload = "suite-module-payload".toByteArray(Charsets.UTF_8)
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 1_735_500_000_000L,
            suiteVersion = "2.1.0",
            modules = listOf(
                SuiteModuleSnapshot(
                    appId = "notes",
                    schemaVersion = 1,
                    payload = payload,
                    sha256Hex = PharosSuiteBackupCodec.sha256Hex(payload)
                )
            )
        )
        val passphrase = "suite-vault-passphrase".toCharArray()
        val vaultBytes = PharosSuiteBackupCodec.encryptSuiteVault(backup, passphrase)
        val vaultFile = File(tempFolder.root, "suite_backup.phvault").apply { writeBytes(vaultBytes) }

        val inspection = ArchiveEngine.inspectPhVault(vaultFile, passphrase)
        assertEquals(listOf("notes"), inspection.ownerAppIds)

        val destDir = File(tempFolder.root, "suite_extract_dest")
        try {
            ArchiveEngine.extractPhVault(vaultFile, destDir, passphrase)
            fail("Expected IllegalArgumentException when extracting PHSTE1 suite backup")
        } catch (error: IllegalArgumentException) {
            assertTrue(
                "Expected PHSTE1 rejection message, got: ${error.message}",
                error.message.orEmpty().contains("PHSTE1")
            )
        }
        assertFalse("extractPhVault must not create destDir for PHSTE1 vault", destDir.exists())
        assertNoLeftoverTempEntries(tempFolder.root)
    }

    @Test
    fun listTarRejectsSymlinkHardlinkAndSpecialEntries() {
        val badTypes = listOf(
            "symlink" to '2'.code.toByte(),
            "hardlink" to '1'.code.toByte(),
            "fifo" to '6'.code.toByte()
        )
        for ((label, typeFlag) in badTypes) {
            val tarFile = File(tempFolder.root, "bad_$label.tar")
            val header = ByteArray(512)
            val nameBytes = "entry_$label".toByteArray(Charsets.UTF_8)
            System.arraycopy(nameBytes, 0, header, 0, nameBytes.size)
            val sizeStr = "00000000000\u0000".toByteArray(Charsets.US_ASCII)
            System.arraycopy(sizeStr, 0, header, 124, 12)
            header[156] = typeFlag
            System.arraycopy("ustar\u0000".toByteArray(Charsets.US_ASCII), 0, header, 257, 6)
            System.arraycopy("00".toByteArray(Charsets.US_ASCII), 0, header, 263, 2)
            for (index in 148 until 156) header[index] = ' '.code.toByte()
            val checksum = header.sumOf { (it.toInt() and 0xFF).toLong() }
            val checksumStr = (checksum.toString(8).padStart(6, '0') + "\u0000 ").toByteArray(Charsets.US_ASCII)
            System.arraycopy(checksumStr, 0, header, 148, 8)
            tarFile.outputStream().use { out ->
                out.write(header)
                out.write(ByteArray(1024))
            }
            assertThrowsSecurity("listTar with $label entry") {
                ArchiveEngine.listTar(tarFile)
            }
        }
    }

    @Test
    fun extractZipIsStagedSoLaterFailureDoesNotModifyExistingDestination() {
        val zipFile = File(tempFolder.root, "partial_fail.zip")
        ZipOutputStream(zipFile.outputStream().buffered(), Charsets.UTF_8).use { zip ->
            zip.putNextEntry(ZipEntry("safe/new_file.txt"))
            zip.write("new-content".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("../escape.txt"))
            zip.write("evil".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val destDir = tempFolder.newFolder("staged_zip_dest")
        val keepFile = File(destDir, "keep.txt").apply { writeText("existing", Charsets.UTF_8) }

        assertThrowsSecurity("extractZip with late traversal entry") {
            ArchiveEngine.extractZip(zipFile, destDir)
        }
        assertEquals("existing", keepFile.readText(Charsets.UTF_8))
        assertFalse("Staged entry must not be committed on later failure", File(destDir, "safe/new_file.txt").exists())
        assertNoLeftoverTempEntries(tempFolder.root)
    }

    private fun createMultiChunkVaultBytes(passphrase: CharArray): ByteArray {
        val payload = ByteArray(MULTI_CHUNK_PAYLOAD_BYTES).also { Random(1337L).nextBytes(it) }
        val binFile = File(tempFolder.root, "stream_${System.nanoTime()}.bin").apply { writeBytes(payload) }
        val docFile = File(tempFolder.root, "заметка_${System.nanoTime()}.txt").apply {
            writeText("конфиденциальные данные", Charsets.UTF_8)
        }
        val vaultFile = File(tempFolder.root, "multi_${System.nanoTime()}.phvault")
        ArchiveEngine.createPhVault(listOf(binFile, docFile), vaultFile, passphrase)
        val bytes = vaultFile.readBytes()
        assertTrue(
            "Test vault must span at least two PHAR02 chunks",
            computeFirstChunkEnd(bytes) < bytes.size
        )
        return bytes
    }

    private fun encryptRawZipAsPhar02(
        entries: List<Pair<String, ByteArray>>,
        passphrase: CharArray,
        fileName: String
    ): File {
        val zipBytes = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out, Charsets.UTF_8).use { zip ->
                for ((name, data) in entries) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(data)
                    zip.closeEntry()
                }
            }
            out.toByteArray()
        }
        val vaultFile = File(tempFolder.root, fileName)
        vaultFile.outputStream().buffered().use { out ->
            PharosVaultStream.encryptStream(
                input = ByteArrayInputStream(zipBytes),
                output = out,
                password = passphrase.copyOf(),
                iterations = FAST_TEST_ITERATIONS
            )
        }
        return vaultFile
    }

    private fun computeFirstChunkEnd(vaultBytes: ByteArray): Int {
        assertTrue("Vault shorter than PHAR02 header + chunk length", vaultBytes.size > PHAR02_HEADER_BYTES + 4)
        val chunk0Len = ByteBuffer.wrap(vaultBytes, PHAR02_HEADER_BYTES, 4).int
        assertTrue("Invalid chunk0 length: $chunk0Len", chunk0Len >= PHAR02_TAG_BYTES)
        return PHAR02_HEADER_BYTES + 4 + chunk0Len
    }

    private fun containsSubsequence(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun countAllEntries(dir: File): Int {
        if (!dir.exists()) return 0
        return dir.walkTopDown().drop(1).count()
    }

    private fun assertNoLeftoverTempEntries(parentDir: File) {
        val leftovers = parentDir.listFiles { file ->
            file.name.startsWith(".phvault_") || file.name.startsWith(".pharos_extract_")
        }?.map { it.name }.orEmpty()
        assertTrue("Leftover temporary vault/staging files found: $leftovers", leftovers.isEmpty())
    }

    private fun assertThrowsDecryptionAuth(context: String, block: () -> Unit) {
        try {
            block()
            fail("Expected DecryptionAuthException for $context")
        } catch (_: DecryptionAuthException) {
            // expected
        }
    }

    private fun assertThrowsSecurity(context: String, block: () -> Unit) {
        try {
            block()
            fail("Expected SecurityException for $context")
        } catch (_: SecurityException) {
            // expected
        }
    }

    private fun resolveExistingFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private fun stripComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        val n = source.length
        while (i < n) {
            when {
                source.startsWith("//", i) -> {
                    i += 2
                    while (i < n && source[i] != '\n') i += 1
                }
                source.startsWith("/*", i) -> {
                    i += 2
                    while (i + 1 < n && !(source[i] == '*' && source[i + 1] == '/')) {
                        if (source[i] == '\n') out.append('\n')
                        i += 1
                    }
                    i = (i + 2).coerceAtMost(n)
                }
                source.startsWith("\"\"\"", i) -> {
                    out.append("\"\"\"")
                    i += 3
                    while (i < n && !source.startsWith("\"\"\"", i)) {
                        out.append(source[i])
                        i += 1
                    }
                    if (i < n) {
                        out.append("\"\"\"")
                        i += 3
                    }
                }
                source[i] == '\'' -> {
                    out.append('\'')
                    i += 1
                    while (i < n) {
                        val ch = source[i]
                        out.append(ch)
                        i += 1
                        if (ch == '\\' && i < n) {
                            out.append(source[i])
                            i += 1
                        } else if (ch == '\'') {
                            break
                        }
                    }
                }
                source[i] == '"' -> {
                    out.append('"')
                    i += 1
                    while (i < n) {
                        val ch = source[i]
                        out.append(ch)
                        i += 1
                        if (ch == '\\' && i < n) {
                            out.append(source[i])
                            i += 1
                        } else if (ch == '"') {
                            break
                        }
                    }
                }
                else -> {
                    out.append(source[i])
                    i += 1
                }
            }
        }
        return out.toString()
    }

    private fun extractFunctionBody(code: String, signaturePrefix: String): String? {
        val startIdx = code.indexOf(signaturePrefix)
        if (startIdx < 0) return null
        val braceIdx = code.indexOf('{', startIndex = startIdx)
        if (braceIdx < 0) return null
        var depth = 0
        for (i in braceIdx until code.length) {
            when (code[i]) {
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) {
                        return code.substring(braceIdx + 1, i)
                    }
                }
            }
        }
        return null
    }

    private fun hasEnclosingTryBeforeIndex(body: String, targetIdx: Int): Boolean {
        val prefix = body.substring(0, targetIdx)
        val lastTry = Regex("""\btry\s*\{""").findAll(prefix).lastOrNull() ?: return false
        var depth = 0
        for (i in lastTry.range.last until targetIdx) {
            when (body[i]) {
                '{' -> depth += 1
                '}' -> depth -= 1
            }
        }
        return depth > 0
    }

    private companion object {
        const val PHAR02_MAGIC = "PHAR02"
        const val PHAR02_HEADER_BYTES = 60
        const val PHAR02_VERSION_OFFSET = 6
        const val PHAR02_KDF_ID_OFFSET = 7
        const val PHAR02_ITERATIONS_OFFSET = 8
        const val PHAR02_CHUNK_SIZE_OFFSET = 12
        const val PHAR02_SALT_OFFSET = 16
        const val PHAR02_NONCE_OFFSET = 48
        const val PHAR02_TAG_BYTES = 16
        const val MULTI_CHUNK_PAYLOAD_BYTES = 80 * 1024
        const val FAST_TEST_ITERATIONS = 100_000
    }
}
