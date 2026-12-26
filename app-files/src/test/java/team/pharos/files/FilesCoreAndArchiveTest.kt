package team.pharos.files

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import team.pharos.crypto.DecryptionAuthException
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.FileChecksumEngine

class FilesCoreAndArchiveTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun checksumEmptyStringMatchesNistVectors() {
        val file = tempFolder.newFile("empty.bin")
        val result = FileChecksumEngine.computeChecksums(file)
        assertEquals(0L, result.bytesProcessed)
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            result.sha256
        )
        assertEquals(
            "cf83e1357eefb8bdf1542850d66d8007d620e4050b5715dc83f4a921d36ce9ce47d0d13c5d85f2b0ff8318d2877eec2f63b931bd47417a81a538327af927da3e",
            result.sha512
        )
        assertEquals(result.sha256, FileChecksumEngine.computeSha256(ByteArrayInputStream(ByteArray(0))))
        assertEquals(result.sha512, FileChecksumEngine.computeSha512(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun checksumAbcStringMatchesNistVectors() {
        val file = tempFolder.newFile("abc.txt").apply { writeText("abc", Charsets.US_ASCII) }
        val result = FileChecksumEngine.computeChecksums(file)
        assertEquals(3L, result.bytesProcessed)
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            result.sha256
        )
        assertEquals(
            "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f",
            result.sha512
        )
    }

    @Test
    fun checksumFileSinglePassMatchesStreaming() {
        val payload = ByteArray(25_000) { idx -> (idx * 31 and 0xFF).toByte() }
        val file = tempFolder.newFile("large.bin").apply { writeBytes(payload) }
        val combined = FileChecksumEngine.computeChecksums(file)
        assertEquals(payload.size.toLong(), combined.bytesProcessed)
        assertEquals(FileChecksumEngine.computeSha256(ByteArrayInputStream(payload)), combined.sha256)
        assertEquals(FileChecksumEngine.computeSha512(ByteArrayInputStream(payload)), combined.sha512)
    }

    @Test(expected = IllegalArgumentException::class)
    fun checksumRejectsDirectory() {
        FileChecksumEngine.computeChecksums(tempFolder.newFolder("dir"))
    }

    @Test
    fun zipRoundTripWithNestedDirsAndCyrillicNames() {
        val rootDir = tempFolder.newFolder("docs")
        val nestedDir = File(rootDir, "вложенная").apply { mkdirs() }
        val cyrillicFile = File(nestedDir, "отчёт.txt").apply { writeText("Привет, мир!", Charsets.UTF_8) }
        val rootFile = tempFolder.newFile("notes.txt").apply { writeText("plain note", Charsets.UTF_8) }
        val archive = File(tempFolder.root, "bundle.zip")

        val createdCount = ArchiveEngine.createZip(listOf(rootDir, rootFile), archive)
        assertTrue(createdCount >= 4)

        val listing = ArchiveEngine.listZip(archive)
        assertTrue(listing.any { it.name == "docs/вложенная/отчёт.txt" && !it.isDirectory })
        assertTrue(listing.any { it.name == "notes.txt" && !it.isDirectory })

        val outDir = tempFolder.newFolder("zip_out")
        val extractedCount = ArchiveEngine.extractZip(archive, outDir)
        assertEquals(createdCount, extractedCount)
        assertEquals(
            cyrillicFile.readText(Charsets.UTF_8),
            File(outDir, "docs/вложенная/отчёт.txt").readText(Charsets.UTF_8)
        )
        assertEquals("plain note", File(outDir, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun zipSingleFileRoundTrip() {
        val file = tempFolder.newFile("single.bin").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        val archive = File(tempFolder.root, "single.zip")
        assertEquals(1, ArchiveEngine.createZip(listOf(file), archive))

        val outDir = tempFolder.newFolder("single_out")
        assertEquals(1, ArchiveEngine.extractZip(archive, outDir))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), File(outDir, "single.bin").readBytes())
    }

    @Test
    fun zipExtractRejectsDotDotZipSlip() {
        val archive = writeRawZip("../../evil.txt" to "pwned".toByteArray())
        val outDir = tempFolder.newFolder("zip_slip_dotdot")
        assertThrowsSecurity { ArchiveEngine.extractZip(archive, outDir) }
        assertFalse(File(tempFolder.root, "evil.txt").exists())
    }

    @Test
    fun zipExtractRejectsAbsolutePathZipSlip() {
        val archive = writeRawZip("/etc/passwd" to "root:x:0:0".toByteArray())
        val outDir = tempFolder.newFolder("zip_slip_abs")
        assertThrowsSecurity { ArchiveEngine.extractZip(archive, outDir) }
    }

    @Test
    fun zipExtractRejectsBackslashZipSlip() {
        val archive = writeRawZip("..\\evil.txt" to "pwned".toByteArray())
        val outDir = tempFolder.newFolder("zip_slip_backslash")
        assertThrowsSecurity { ArchiveEngine.extractZip(archive, outDir) }
        assertFalse(File(tempFolder.root, "evil.txt").exists())
    }

    @Test
    fun zipExtractRejectsDriveLetterZipSlip() {
        val archive = writeRawZip("C:/evil.txt" to "pwned".toByteArray())
        val outDir = tempFolder.newFolder("zip_slip_drive")
        assertThrowsSecurity { ArchiveEngine.extractZip(archive, outDir) }
    }

    @Test
    fun zipExtractRejectsBombExceedingMaxBytes() {
        val archive = File(tempFolder.root, "bomb.zip")
        val chunk = ByteArray(1024 * 1024)
        ZipOutputStream(archive.outputStream().buffered(), Charsets.UTF_8).use { zip ->
            zip.putNextEntry(ZipEntry("huge.bin"))
            repeat(65) {
                zip.write(chunk)
            }
            zip.closeEntry()
        }
        val outDir = tempFolder.newFolder("zip_bomb_out")
        assertThrowsSecurity { ArchiveEngine.extractZip(archive, outDir) }
        assertFalse(File(outDir, "huge.bin").exists())
    }

    @Test
    fun zipExtractRejectsTooManyEntries() {
        val archive = File(tempFolder.root, "many.zip")
        ZipOutputStream(archive.outputStream().buffered(), Charsets.UTF_8).use { zip ->
            for (index in 0..ArchiveEngine.MAX_ENTRIES) {
                zip.putNextEntry(ZipEntry("f_$index.txt"))
                zip.closeEntry()
            }
        }
        val outDir = tempFolder.newFolder("zip_many_out")
        assertThrowsSecurity { ArchiveEngine.extractZip(archive, outDir) }
    }

    @Test
    fun tarRoundTripWithNestedDirs() {
        val srcDir = tempFolder.newFolder("project")
        val subDir = File(srcDir, "sub").apply { mkdirs() }
        val fileA = File(srcDir, "alpha.txt").apply { writeText("alpha content", Charsets.UTF_8) }
        val fileB = File(subDir, "beta.bin").apply { writeBytes(ByteArray(1200) { (it % 251).toByte() }) }
        val tarFile = File(tempFolder.root, "project.tar")

        val createdCount = ArchiveEngine.createTar(listOf(srcDir), tarFile)
        assertEquals(4, createdCount)

        val listing = ArchiveEngine.listTar(tarFile)
        assertEquals(4, listing.size)
        assertTrue(listing.any { it.name == "project/alpha.txt" && it.sizeBytes == fileA.length() })
        assertTrue(listing.any { it.name == "project/sub/beta.bin" && it.sizeBytes == fileB.length() })

        val outDir = tempFolder.newFolder("tar_out")
        assertEquals(createdCount, ArchiveEngine.extractTar(tarFile, outDir))
        assertEquals("alpha content", File(outDir, "project/alpha.txt").readText(Charsets.UTF_8))
        assertArrayEquals(fileB.readBytes(), File(outDir, "project/sub/beta.bin").readBytes())
    }

    @Test
    fun tarRoundTripWithCyrillicFilenameAndLongPath() {
        val baseDir = tempFolder.newFolder("base")
        val longSegment = "segment_".repeat(12)
        val deepDir = File(baseDir, longSegment).apply { mkdirs() }
        val cyrillic = File(deepDir, "документ.txt").apply { writeText("Тест TAR", Charsets.UTF_8) }
        val tarFile = File(tempFolder.root, "long.tar")

        val created = ArchiveEngine.createTar(listOf(baseDir), tarFile)
        val outDir = tempFolder.newFolder("long_tar_out")
        val extracted = ArchiveEngine.extractTar(tarFile, outDir)
        assertEquals(created, extracted)

        val restored = File(outDir, "base/$longSegment/документ.txt")
        assertEquals(cyrillic.readText(Charsets.UTF_8), restored.readText(Charsets.UTF_8))
    }

    @Test
    fun tarExtractRejectsDotDotZipSlip() {
        val tarFile = writeRawTarEntry("../../evil.txt", '0'.code.toByte(), "bad".toByteArray())
        val outDir = tempFolder.newFolder("tar_slip_dotdot")
        assertThrowsSecurity { ArchiveEngine.extractTar(tarFile, outDir) }
        assertFalse(File(tempFolder.root, "evil.txt").exists())
    }

    @Test
    fun tarExtractRejectsAbsolutePathZipSlip() {
        val tarFile = writeRawTarEntry("/etc/passwd", '0'.code.toByte(), "bad".toByteArray())
        val outDir = tempFolder.newFolder("tar_slip_abs")
        assertThrowsSecurity { ArchiveEngine.extractTar(tarFile, outDir) }
    }

    @Test
    fun tarExtractRejectsBackslashZipSlip() {
        val tarFile = writeRawTarEntry("..\\evil.txt", '0'.code.toByte(), "bad".toByteArray())
        val outDir = tempFolder.newFolder("tar_slip_backslash")
        assertThrowsSecurity { ArchiveEngine.extractTar(tarFile, outDir) }
        assertFalse(File(tempFolder.root, "evil.txt").exists())
    }

    @Test
    fun tarExtractRejectsSymlinkAndHardlinkEntries() {
        val symlinkTar = writeRawTarEntry("link_sym", '2'.code.toByte(), ByteArray(0))
        val hardlinkTar = writeRawTarEntry("link_hard", '1'.code.toByte(), ByteArray(0))
        val outDir = tempFolder.newFolder("tar_links_out")
        assertThrowsSecurity { ArchiveEngine.extractTar(symlinkTar, outDir) }
        assertThrowsSecurity { ArchiveEngine.extractTar(hardlinkTar, outDir) }
    }

    @Test
    fun tarExtractRejectsCorruptChecksum() {
        val tarFile = writeRawTarEntry("ok.txt", '0'.code.toByte(), "hello".toByteArray())
        val bytes = tarFile.readBytes()
        bytes[10] = (bytes[10].toInt() xor 0xFF).toByte()
        tarFile.writeBytes(bytes)
        val outDir = tempFolder.newFolder("tar_corrupt_out")
        try {
            ArchiveEngine.extractTar(tarFile, outDir)
            fail("Expected IllegalArgumentException for corrupt TAR checksum")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun phVaultRoundTripListAndExtract() {
        val secretFile = tempFolder.newFile("secret.txt").apply { writeText("top secret payload", Charsets.UTF_8) }
        val vaultFile = File(tempFolder.root, "data.phvault")
        val passphrase = "correct-horse-battery-staple".toCharArray()

        val created = ArchiveEngine.createPhVault(listOf(secretFile), vaultFile, passphrase)
        assertEquals(1, created)
        assertTrue(String(vaultFile.readBytes().copyOfRange(0, 6), Charsets.US_ASCII) == "PHAR02")
        // Original caller passphrase must remain intact because ArchiveEngine wipes its own copy
        assertEquals("correct-horse-battery-staple", String(passphrase))

        val listing = ArchiveEngine.listPhVault(vaultFile, passphrase)
        assertEquals(1, listing.size)
        assertEquals("secret.txt", listing[0].name)
        assertEquals(secretFile.length(), listing[0].sizeBytes)

        val outDir = tempFolder.newFolder("vault_out")
        val extracted = ArchiveEngine.extractPhVault(vaultFile, outDir, passphrase)
        assertEquals(1, extracted)
        assertEquals("top secret payload", File(outDir, "secret.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun phVaultRejectsWrongPassphrase() {
        val src = tempFolder.newFile("vault_src.txt").apply { writeText("confidential", Charsets.UTF_8) }
        val vaultFile = File(tempFolder.root, "locked.phvault")
        ArchiveEngine.createPhVault(listOf(src), vaultFile, "right-passphrase".toCharArray())

        val outDir = tempFolder.newFolder("vault_wrong_out")
        try {
            ArchiveEngine.extractPhVault(vaultFile, outDir, "wrong-passphrase".toCharArray())
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // expected
        }
        assertFalse(File(outDir, "vault_src.txt").exists())
    }

    @Test
    fun phVaultRejectsShortPassphrase() {
        val src = tempFolder.newFile("short_src.txt").apply { writeText("data", Charsets.UTF_8) }
        val vaultFile = File(tempFolder.root, "short.phvault")
        try {
            ArchiveEngine.createPhVault(listOf(src), vaultFile, "1234567".toCharArray())
            fail("Expected IllegalArgumentException for short passphrase")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        assertFalse(vaultFile.exists())
    }

    @Test
    fun resolveSafeDestinationRejectsNullByteAndTraversal() {
        val dest = tempFolder.newFolder("safe_dest")
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "bad\u0000name.txt") }
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "../escape.txt") }
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "a/../../escape.txt") }
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "./dot.txt") }
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "a//b.txt") }
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "/abs.txt") }
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "a\\b.txt") }
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "C:file.txt") }
        assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(dest, "") }
    }

    @Test
    fun phVaultWrongPassphraseDoesNotCreateDestDir() {
        val src = tempFolder.newFile("vault_no_mkdir.txt").apply { writeText("secret", Charsets.UTF_8) }
        val vaultFile = File(tempFolder.root, "no_mkdir.phvault")
        ArchiveEngine.createPhVault(listOf(src), vaultFile, "right-passphrase".toCharArray())

        val destDir = File(tempFolder.root, "uncreated_vault_out")
        assertFalse(destDir.exists())
        try {
            ArchiveEngine.extractPhVault(vaultFile, destDir, "wrong-passphrase".toCharArray())
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // expected
        }
        assertFalse("extractPhVault must not create destDir on wrong passphrase", destDir.exists())
    }

    @Test
    fun tarExtractInvalidArchiveDoesNotCreateDestDir() {
        val corruptTar = writeRawTarEntry("ok.txt", '0'.code.toByte(), "hello".toByteArray())
        val bytes = corruptTar.readBytes()
        bytes[12] = (bytes[12].toInt() xor 0xFF).toByte()
        corruptTar.writeBytes(bytes)

        val destDir = File(tempFolder.root, "uncreated_tar_out")
        assertFalse(destDir.exists())
        try {
            ArchiveEngine.extractTar(corruptTar, destDir)
            fail("Expected IllegalArgumentException for corrupt TAR archive")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        assertFalse("extractTar must not create destDir on invalid archive", destDir.exists())
    }

    @Test
    fun zipExtractTraversalDoesNotCreateDestDir() {
        val archive = writeRawZip("../escape.txt" to "pwned".toByteArray())
        val destDir = File(tempFolder.root, "uncreated_zip_out")
        assertFalse(destDir.exists())
        assertThrowsSecurity { ArchiveEngine.extractZip(archive, destDir) }
        assertFalse("extractZip must not create destDir on invalid entry", destDir.exists())
        assertFalse(File(tempFolder.root, "escape.txt").exists())
    }

    @Test
    fun listTarRejectsExcessiveEntryCount() {
        val tarFile = File(tempFolder.root, "many_entries.tar")
        tarFile.outputStream().buffered().use { out ->
            for (index in 0..ArchiveEngine.MAX_ENTRIES) {
                out.write(buildTarHeader("entry_$index.txt", '0'.code.toByte(), 0L))
            }
            out.write(ByteArray(1024))
        }
        assertThrowsSecurity { ArchiveEngine.listTar(tarFile) }
    }

    @Test
    fun listTarRejectsTruncatedHeaderAndOversizedClaimWithoutOom() {
        val truncatedHeader = File(tempFolder.root, "truncated_header.tar").apply {
            writeBytes(ByteArray(200) { 0x41 })
        }
        try {
            ArchiveEngine.listTar(truncatedHeader)
            fail("Expected IllegalArgumentException for truncated TAR header")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        val oversizedClaim = File(tempFolder.root, "oversized_claim.tar").apply {
            writeBytes(buildTarHeader("huge.bin", '0'.code.toByte(), 256L * 1024L * 1024L))
        }
        try {
            ArchiveEngine.listTar(oversizedClaim)
            fail("Expected SecurityException or IllegalArgumentException for oversized TAR payload")
        } catch (_: SecurityException) {
            // expected (rejected by max uncompressed size bound)
        } catch (_: IllegalArgumentException) {
            // expected (rejected as truncated payload)
        }
    }

    @Test
    fun tarExtractRejectsSymlinkAndHardlinkWithLinkTarget() {
        val symlinkTar = writeRawTarEntry("sym_escape", '2'.code.toByte(), ByteArray(0), linkName = "../../etc/passwd")
        val hardlinkTar = writeRawTarEntry("hard_escape", '1'.code.toByte(), ByteArray(0), linkName = "../secret.txt")
        val outDir = tempFolder.newFolder("tar_link_targets_out")
        assertThrowsSecurity { ArchiveEngine.extractTar(symlinkTar, outDir) }
        assertThrowsSecurity { ArchiveEngine.extractTar(hardlinkTar, outDir) }
        assertFalse(File(outDir, "sym_escape").exists())
        assertFalse(File(outDir, "hard_escape").exists())
    }

    @Test
    fun archiveRejectsPathTraversalAndNullByteVectors() {
        val destDir = tempFolder.newFolder("traversal_dest")
        val unsafePaths = listOf("../escape", "/etc/passwd", "a\\b", "a\u0000b")
        for (path in unsafePaths) {
            assertThrowsSecurity { ArchiveEngine.resolveSafeDestination(destDir, path) }
        }
        for (path in listOf("../escape", "/etc/passwd", "a\\b")) {
            val zip = writeRawZip(path to "bad".toByteArray())
            val tar = writeRawTarEntry(path, '0'.code.toByte(), "bad".toByteArray())
            assertThrowsSecurity { ArchiveEngine.extractZip(zip, destDir) }
            assertThrowsSecurity { ArchiveEngine.extractTar(tar, destDir) }
        }
    }

    @Test
    fun createZipAndTarGuardAgainstSymlinkCycle() {
        val srcDir = tempFolder.newFolder("symlink_src")
        File(srcDir, "keep.txt").writeText("ok", Charsets.UTF_8)
        val linkPath = srcDir.toPath().resolve("loop")
        val created = try {
            Files.createSymbolicLink(linkPath, srcDir.toPath())
            true
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
        assumeTrue("Symbolic link creation is unavailable on this host", created)

        val outZip = File(tempFolder.root, "cycle.zip")
        try {
            val count = ArchiveEngine.createZip(listOf(srcDir), outZip)
            assertTrue(count >= 1)
            val names = ArchiveEngine.listZip(outZip).map { it.name }
            assertFalse("ZIP archive must not traverse cyclic symlink", names.any { it.contains("loop/") })
            assertTrue(names.any { it.endsWith("keep.txt") })
        } catch (ex: SecurityException) {
            assertFalse(
                "Symlink cycle must be guarded before hitting MAX_ENTRIES",
                (ex.message ?: "").contains("maximum entry count", ignoreCase = true)
            )
        }

        val outTar = File(tempFolder.root, "cycle.tar")
        try {
            val count = ArchiveEngine.createTar(listOf(srcDir), outTar)
            assertTrue(count >= 1)
            val names = ArchiveEngine.listTar(outTar).map { it.name }
            assertFalse("TAR archive must not traverse cyclic symlink", names.any { it.contains("loop/") })
            assertTrue(names.any { it.endsWith("keep.txt") })
        } catch (ex: SecurityException) {
            assertFalse(
                "Symlink cycle must be guarded before hitting MAX_ENTRIES",
                (ex.message ?: "").contains("maximum entry count", ignoreCase = true)
            )
        }
    }

    private fun writeRawZip(vararg entries: Pair<String, ByteArray>): File {
        val file = File(tempFolder.root, "raw_${System.nanoTime()}.zip")
        ZipOutputStream(file.outputStream().buffered(), Charsets.UTF_8).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return file
    }

    private fun writeRawTarEntry(
        name: String,
        typeFlag: Byte,
        data: ByteArray,
        linkName: String = ""
    ): File {
        val file = File(tempFolder.root, "raw_${System.nanoTime()}.tar")
        val header = buildTarHeader(name, typeFlag, data.size.toLong(), linkName)

        file.outputStream().use { out ->
            out.write(header)
            if (data.isNotEmpty()) {
                out.write(data)
                val remainder = data.size % 512
                if (remainder != 0) {
                    out.write(ByteArray(512 - remainder))
                }
            }
            out.write(ByteArray(1024))
        }
        return file
    }

    private fun buildTarHeader(
        name: String,
        typeFlag: Byte,
        sizeBytes: Long,
        linkName: String = ""
    ): ByteArray {
        val header = ByteArray(512)
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        System.arraycopy(nameBytes, 0, header, 0, nameBytes.size)
        val sizeStr = sizeBytes.toString(8).padStart(11, '0') + "\u0000"
        System.arraycopy(sizeStr.toByteArray(Charsets.US_ASCII), 0, header, 124, 12)
        header[156] = typeFlag
        if (linkName.isNotEmpty()) {
            val linkBytes = linkName.toByteArray(Charsets.UTF_8)
            System.arraycopy(linkBytes, 0, header, 157, linkBytes.size)
        }
        System.arraycopy("ustar\u0000".toByteArray(Charsets.US_ASCII), 0, header, 257, 6)
        System.arraycopy("00".toByteArray(Charsets.US_ASCII), 0, header, 263, 2)
        for (index in 148 until 156) {
            header[index] = ' '.code.toByte()
        }
        val checksum = header.sumOf { (it.toInt() and 0xFF).toLong() }
        val checksumStr = checksum.toString(8).padStart(6, '0') + "\u0000 "
        System.arraycopy(checksumStr.toByteArray(Charsets.US_ASCII), 0, header, 148, 8)
        return header
    }

    private fun assertThrowsSecurity(block: () -> Unit) {
        try {
            block()
            fail("Expected SecurityException")
        } catch (_: SecurityException) {
            // expected
        }
    }
}
