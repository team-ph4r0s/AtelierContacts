package team.pharos.files

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import team.pharos.files.data.FilesTrashManager
import team.pharos.files.ui.shouldDecodeRecentThumbnailInProcess
import team.pharos.files.vault.VaultDocumentIdCodec
import team.pharos.files.vault.VaultDocumentRef

class FilesQaPass1Test {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun vaultDocumentIdCodec_enforcesLengthTraversalAndBase64Boundaries() {
        val exactVaultId = "v".repeat(128)
        val exactDirId = "d".repeat(128)
        val exactName255 = "Ф".repeat(127) + "a" // 127 * 2 + 1 = 255 UTF-8 bytes
        assertEquals(255, exactName255.toByteArray(StandardCharsets.UTF_8).size)

        val encodedDir = VaultDocumentIdCodec.encodeDirectory(
            vaultId = exactVaultId,
            dirId = exactDirId,
            parentDirId = "",
            name = exactName255
        )
        assertTrue(encodedDir.length <= VaultDocumentIdCodec.MAX_DOCUMENT_ID_LENGTH)
        assertEquals(
            VaultDocumentRef.Directory(exactVaultId, exactDirId, "", exactName255),
            VaultDocumentIdCodec.decode(encodedDir)
        )

        // Over-limit vaultId / dirId / UTF-8 name must fail.
        assertIllegalArg("vaultId 129 chars") {
            VaultDocumentIdCodec.encodeRoot("v".repeat(129))
        }
        assertIllegalArg("dirId 129 chars") {
            VaultDocumentIdCodec.encodeDirectory("v1", "d".repeat(129), "", "ok.txt")
        }
        assertIllegalArg("name 256 UTF-8 bytes") {
            VaultDocumentIdCodec.encodeFile("v1", "", "Ф".repeat(128))
        }

        // Traversal, path separators, NUL, and blank/dot names must be rejected.
        val forbiddenNames = listOf("", "   ", ".", "..", "a/b.txt", "a\\b.txt", "null\u0000.txt")
        for (badName in forbiddenNames) {
            assertIllegalArg("forbidden file name '$badName'") {
                VaultDocumentIdCodec.encodeFile("v1", "", badName)
            }
        }

        // Control chars, delimiters, and traversal tokens must be rejected in vaultId and dirId.
        val forbiddenIds = listOf("", ".", "..", "bad:id", "bad/id", "bad\\id", "bad|id", "ctrl\u0007id")
        for (badId in forbiddenIds) {
            assertIllegalArg("forbidden vaultId '$badId'") {
                VaultDocumentIdCodec.encodeRoot(badId)
            }
            assertIllegalArg("forbidden dirId '$badId'") {
                VaultDocumentIdCodec.encodeDirectory("v1", badId, "", "ok.txt")
            }
        }

        // Malformed Base64, padding '=', invalid UTF-8 bytes, and wrong field count must be rejected.
        val paddedB64 = Base64.getUrlEncoder().encodeToString("a".toByteArray(StandardCharsets.UTF_8))
        assertTrue("Precondition: padded Base64 contains '='", paddedB64.contains('='))
        assertIllegalArg("padded Base64 name") {
            VaultDocumentIdCodec.decode("f:v1::$paddedB64")
        }

        val invalidUtf8B64 = Base64.getUrlEncoder().withoutPadding().encodeToString(
            byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0xFD.toByte())
        )
        assertIllegalArg("invalid UTF-8 inside Base64 name") {
            VaultDocumentIdCodec.decode("f:v1::$invalidUtf8B64")
        }

        assertIllegalArg("extra colon in root id") {
            VaultDocumentIdCodec.decode("r:v1:extra")
        }
        assertIllegalArg("missing segment in directory id") {
            VaultDocumentIdCodec.decode("d:v1:dir1:YQ")
        }
        assertIllegalArg("empty dirId in directory ref") {
            VaultDocumentIdCodec.decode("d:v1:::YQ")
        }
    }

    @Test
    fun filesTrashManager_handlesZeroByteFilesRetentionBoundariesAndSecurityGuards() {
        val root = tempFolder.newFolder("qa_root").canonicalFile
        val outside = tempFolder.newFolder("qa_outside").canonicalFile
        val trashDir = File(root, ".pharos_trash")
        val fallbackDir = File(root, "Restored")

        val manager = FilesTrashManager(trashDir, retentionMillis = 10_000L)
        assertEquals("Empty uninitialized trash must return 0", 0, manager.emptyTrash())
        assertEquals("Purge on empty trash must return 0", 0, manager.purgeExpired(100_000L))

        // Zero-byte file trash & restore preserves 0-byte length.
        val emptyFile = File(root, "empty.txt").apply { writeBytes(ByteArray(0)) }
        val emptyEntry = manager.moveToTrash(emptyFile, listOf(root), nowMillis = 50_000L)
        assertEquals(0L, emptyEntry.sizeBytes)
        assertEquals(60_000L, emptyEntry.expiresAtMillis)
        assertFalse(emptyFile.exists())

        val restoredEmpty = manager.restoreFromTrash(emptyEntry.id, listOf(root), fallbackDir)
        assertTrue(restoredEmpty.isFile)
        assertEquals(0L, restoredEmpty.length())

        // Exact retention expiry boundary: expiresAt == now is purged, expiresAt == now + 1 stays.
        val expiringFile = File(root, "expiring.txt").apply { writeText("old", StandardCharsets.UTF_8) }
        val freshFile = File(root, "fresh.txt").apply { writeText("new", StandardCharsets.UTF_8) }
        val expEntry = manager.moveToTrash(expiringFile, listOf(root), nowMillis = 100_000L)
        val freshEntry = manager.moveToTrash(freshFile, listOf(root), nowMillis = 100_001L)

        assertEquals(0, manager.purgeExpired(nowMillis = 109_999L))
        assertEquals(2, manager.listTrash(nowMillis = 109_999L).size)

        assertEquals(1, manager.purgeExpired(nowMillis = 110_000L))
        val remaining = manager.listTrash(nowMillis = 110_000L)
        assertEquals(listOf(freshEntry.id), remaining.map { it.id })
        assertFalse("Purged entry must not delete again", manager.deletePermanently(expEntry.id))

        // Protected root, trash-dir overlap, and outside-root paths must throw SecurityException.
        assertSecurityFailure("moving protected storage root to trash") {
            manager.moveToTrash(root, listOf(root))
        }
        assertSecurityFailure("moving trash directory into itself") {
            manager.moveToTrash(trashDir, listOf(root))
        }
        val outsideFile = File(outside, "escape.txt").apply { writeText("x", StandardCharsets.UTF_8) }
        assertSecurityFailure("moving file outside allowed roots") {
            manager.moveToTrash(outsideFile, listOf(root))
        }

        // Invalid trash IDs must be rejected on restore and permanent delete.
        for (badId in listOf("", "../escape", "a/b", "id with space")) {
            assertInvalidTrashId("restore '$badId'") {
                manager.restoreFromTrash(badId, listOf(root), fallbackDir)
            }
            assertInvalidTrashId("deletePermanently '$badId'") {
                manager.deletePermanently(badId)
            }
        }

        // Empty remaining trash returns exact count and leaves list empty.
        assertEquals(1, manager.emptyTrash())
        assertTrue(manager.listTrash().isEmpty())

        // Non-existent file throws IOException.
        try {
            manager.moveToTrash(File(root, "does-not-exist.bin"), listOf(root))
            fail("Expected IOException for non-existent source")
        } catch (_: IOException) {
            // Expected.
        }
    }

    @Test
    fun w10MainSourceGuards_warningsKeyedListsA11yAndVaultDocumentsProviderHold() {
        val workspaceOps = readMainSource("data/WorkspaceFileOps.kt")
        val liveVault = readMainSource("ui/LiveVaultBrowserScreen.kt")
        val recentsHub = readMainSource("ui/FilesRecentsHub.kt")
        val trashScreen = readMainSource("ui/FilesTrashScreen.kt")
        val filesNav = readMainSource("ui/PharosFilesNav.kt")
        val browserBars = readMainSource("ui/FilesBrowserBars.kt")
        val provider = readMainSource("vault/PharosVaultDocumentsProvider.kt")

        // W9 compiler warning fixes must not regress.
        assertTrue(workspaceOps.contains("topFiles.poll()?.let { collected.add(it) }"))
        assertFalse(
            "Redundant showError && errorMessage != null check must stay removed",
            liveVault.contains("showError && errorMessage != null")
        )
        assertTrue(liveVault.contains("supportingText = displayedError?.let"))

        // Duplicate name guard & touch targets in unlocked vault & browser.
        assertTrue(liveVault.contains("existingNames = existingNames"))
        assertTrue(liveVault.contains("existingNames = siblingNames"))
        assertTrue(liveVault.contains("minWidth = 44.dp"))
        assertTrue(browserBars.contains("minWidth = 44.dp"))

        // Keyed lists with contentType & Russian wrapping / FlowRow guards.
        assertTrue(recentsHub.contains("FlowRow("))
        assertTrue(recentsHub.contains("contentType = { \"root_chip\" }"))
        assertTrue(recentsHub.contains("contentType = { \"recent_filter_chip\" }"))
        assertTrue(trashScreen.contains("contentType = \"retention_note\""))
        assertTrue(trashScreen.contains("contentType = { if (it.isDirectory) \"trash_dir_row\" else \"trash_file_row\" }"))
        assertTrue(filesNav.contains("contentType = \"search_count\""))
        assertTrue(filesNav.contains("viewModel.sweepExpiredVaultSessions()"))

        // DocumentsProvider passive-query timer safety, synchronized create, and zero !! assertions.
        assertTrue(provider.contains("VaultSessionManager.isUnlocked("))
        assertTrue(provider.contains("synchronized(createMutationLock)"))
        assertTrue(provider.contains("MAX_DIR_LOOKUP_NODES = 512"))
        assertTrue(provider.contains("findFileEntryOrThrow("))
        assertFalse("PharosVaultDocumentsProvider must not use non-null assertion !!", provider.contains("!!"))
    }

    @Test
    fun w10RemoteHardeningGuards_cancellationZeroizationAndListingCapsHold() {
        val sftp = readStandardRemoteSource("SftpClient.kt")
        val ftp = readStandardRemoteSource("FtpClient.kt")
        val smb = readStandardRemoteSource("SmbClient.kt")
        val webdav = readStandardRemoteSource("WebDavRemoteClient.kt")
        val sshKeys = readStandardRemoteSource("SshKeyManager.kt")
        val audit = readStandardRemoteSource("RemoteAuditAdapter.kt")

        assertTrue(sftp.contains("MAX_LISTING_ENTRIES = 10_000"))
        assertTrue(sftp.contains("ERROR_CANCELLED = \"CANCELLED\""))
        assertTrue(webdav.contains("MAX_LISTING_ENTRIES = 10_000"))
        assertTrue(webdav.contains("\"CANCELLED\""))
        assertTrue(ftp.contains("CancellationException"))
        assertTrue(smb.contains("CancellationException"))
        assertTrue(audit.contains("is CancellationException -> \"CANCELLED\""))

        // Private key serialization must avoid immutable StringWriter copies.
        assertTrue(sshKeys.contains("ZeroingByteArrayOutputStream"))
        assertFalse("SshKeyManager must not use StringWriter for unencrypted private keys", sshKeys.contains("StringWriter"))
    }

    @Test
    fun resources_maintainExactEnRuParityAndZeroCryptoJargonInStringsXml() {
        val enStrings = parseXmlKeys(resolveModuleFile("src/main/res/values/strings.xml"), "string")
        val ruStrings = parseXmlKeys(resolveModuleFile("src/main/res/values-ru/strings.xml"), "string")
        assertEquals("EN/RU strings.xml key mismatch", enStrings.keys, ruStrings.keys)

        val enPlurals = parseXmlKeys(resolveModuleFile("src/main/res/values/plurals.xml"), "plurals")
        val ruPlurals = parseXmlKeys(resolveModuleFile("src/main/res/values-ru/plurals.xml"), "plurals")
        assertEquals("EN/RU plurals.xml key mismatch", enPlurals.keys, ruPlurals.keys)

        val forbiddenCryptoTerms = listOf(
            Regex("""AES-256-GCM""", RegexOption.IGNORE_CASE),
            Regex("""PBKDF2""", RegexOption.IGNORE_CASE),
            Regex("""HMAC-SHA256""", RegexOption.IGNORE_CASE)
        )
        val violations = mutableListOf<String>()
        for ((locale, entries) in listOf("EN" to enStrings, "RU" to ruStrings)) {
            for ((key, value) in entries) {
                for (regex in forbiddenCryptoTerms) {
                    if (regex.containsMatchIn(value)) {
                        violations.add("$locale:$key matched ${regex.pattern}")
                    }
                }
            }
        }
        assertTrue("Forbidden crypto acronyms found in strings.xml: $violations", violations.isEmpty())
    }

    @Test
    fun recentsHub_gatesInProcessThumbnailsBehindOpenFilesOnlyInArca() {
        assertFalse(shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca = true))
        assertTrue(shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca = false))

        val recentsHub = readMainSource("ui/FilesRecentsHub.kt")
        val browser = readMainSource("ui/FilesBrowserScreen.kt")

        assertTrue(
            "FilesRecentsHub must default openFilesOnlyInArca to true",
            Regex("""openFilesOnlyInArca\s*:\s*Boolean\s*=\s*true""").containsMatchIn(recentsHub)
        )
        assertTrue(
            "RecentThumbnailCache.load must gate decoding on shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca)",
            Regex(
                """suspend\s+fun\s+load\s*\(\s*entry\s*:\s*FileEntry\s*,\s*openFilesOnlyInArca\s*:\s*Boolean\s*\)\s*:\s*ImageBitmap\?\s*\{\s*if\s*\(\s*!shouldDecodeRecentThumbnailInProcess\s*\(\s*openFilesOnlyInArca\s*\)\s*\)\s*return\s+null"""
            ).containsMatchIn(recentsHub)
        )
        assertTrue(
            "RecentEntryLeading must gate RecentThumbnailCache.load behind shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca)",
            Regex(
                """shouldDecodeRecentThumbnailInProcess\s*\(\s*openFilesOnlyInArca\s*\)[\s\S]{0,160}RecentThumbnailCache\.load\s*\(\s*entry\s*,\s*openFilesOnlyInArca\s*\)"""
            ).containsMatchIn(recentsHub)
        )
        val callStart = browser.indexOf("FilesRecentsHub(")
        assertTrue("FilesBrowserScreen must invoke FilesRecentsHub(...)", callStart >= 0)
        val openParen = browser.indexOf('(', startIndex = callStart)
        var depth = 0
        var closeParen = -1
        for (i in openParen until browser.length) {
            when (browser[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) {
                        closeParen = i
                        break
                    }
                }
            }
        }
        assertTrue("FilesRecentsHub(...) call in FilesBrowserScreen must have balanced parentheses", closeParen > openParen)
        val recentsCallArgs = browser.substring(openParen, closeParen + 1)
        assertTrue(
            "FilesBrowserScreen must pass openFilesOnlyInArca = uiState.openFilesOnlyInArca into FilesRecentsHub",
            Regex("""openFilesOnlyInArca\s*=\s*uiState\.openFilesOnlyInArca""").containsMatchIn(recentsCallArgs)
        )
    }

    private fun assertIllegalArg(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private fun assertSecurityFailure(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected SecurityException for $label")
        } catch (_: SecurityException) {
            // Expected.
        }
    }

    private fun assertInvalidTrashId(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException or SecurityException for $label")
        } catch (_: IllegalArgumentException) {
            // Expected.
        } catch (_: SecurityException) {
            // Expected.
        }
    }

    private fun readMainSource(relPath: String): String =
        resolveModuleFile("src/main/java/team/pharos/files/$relPath").readText(StandardCharsets.UTF_8)

    private fun readStandardRemoteSource(fileName: String): String =
        resolveModuleFile("src/standard/java/team/pharos/files/remote/$fileName").readText(StandardCharsets.UTF_8)

    private fun resolveModuleFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("app-files/$relPath"))
        return candidates.firstOrNull(File::exists)
            ?: error("Could not resolve $relPath from ${File(".").absolutePath}")
    }

    private fun parseXmlKeys(file: File, tagName: String): Map<String, String> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName(tagName)
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            if (name.isNotBlank()) {
                map[name] = el.textContent.orEmpty()
            }
        }
        return map
    }
}
