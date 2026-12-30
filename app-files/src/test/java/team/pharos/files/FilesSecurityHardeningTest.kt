package team.pharos.files

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import team.pharos.files.core.FileChecksumEngine
import team.pharos.files.data.FilesRepository
import team.pharos.files.data.WorkspaceFileOps
import team.pharos.files.ui.BoundedMemoryPreviewOutputStream
import team.pharos.files.ui.FilesUiState
import team.pharos.interop.ArcaInstallStatus

class FilesSecurityHardeningTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun deleteRecursivelyContainedUnlinksSymlinkWithoutTouchingTargetDir() {
        val workspace = tempFolder.newFolder("workspace").canonicalFile
        val docs = File(workspace, "Documents").apply { mkdirs() }
        val precious = File(docs, "important.txt").apply { writeText("keep me", Charsets.UTF_8) }
        val link = File(workspace, "docs_link")
        assumeTrue("OS does not allow creating symlinks in test dir", tryCreateSymlink(link, docs))

        val deleted = WorkspaceFileOps.deleteRecursivelyContained(workspace, link)

        assertTrue("Expected symlink itself to be deleted", deleted)
        assertFalse("Symlink should no longer exist", Files.exists(link.toPath(), LinkOption.NOFOLLOW_LINKS))
        assertTrue("Target directory must remain intact", docs.exists() && docs.isDirectory)
        assertTrue("Target file must remain intact", precious.exists())
        assertEquals("keep me", precious.readText(Charsets.UTF_8))
    }

    @Test
    fun copyDirectoryContentsSkipsSelfReferencingSymlinkCycle() {
        val workspace = tempFolder.newFolder("workspace_copy").canonicalFile
        val sourceDir = File(workspace, "src").apply { mkdirs() }
        val regularFile = File(sourceDir, "hello.txt").apply { writeText("world", Charsets.UTF_8) }
        val loopLink = File(sourceDir, "loop")
        assumeTrue("OS does not allow creating symlinks in test dir", tryCreateSymlink(loopLink, workspace))

        val stagingDir = File(workspace, "dst").apply { mkdirs() }
        WorkspaceFileOps.copyDirectoryContents(workspace, sourceDir, stagingDir)

        assertTrue(File(stagingDir, regularFile.name).exists())
        assertEquals("world", File(stagingDir, regularFile.name).readText(Charsets.UTF_8))
        assertFalse(
            "Symlink cycle entry must not be copied into destination",
            Files.exists(File(stagingDir, "loop").toPath(), LinkOption.NOFOLLOW_LINKS)
        )
    }

    @Test
    fun ensureContainedRejectsInternalSymlinkSegment() {
        val workspace = tempFolder.newFolder("workspace_contain").canonicalFile
        val docs = File(workspace, "Documents").apply { mkdirs() }
        val secret = File(docs, "secret.txt").apply { writeText("data", Charsets.UTF_8) }
        val link = File(workspace, "alias_docs")
        assumeTrue("OS does not allow creating symlinks in test dir", tryCreateSymlink(link, docs))

        try {
            WorkspaceFileOps.ensureContained(workspace, File(link, secret.name))
            fail("Expected SecurityException for symlink segment inside workspace")
        } catch (_: SecurityException) {
            // Expected.
        }
    }

    @Test
    fun moveNoReplaceRefusesToOverwriteExistingDestination() {
        val workspace = tempFolder.newFolder("workspace_move").canonicalFile
        val source = File(workspace, "source.txt").apply { writeText("new-content", Charsets.UTF_8) }
        val existing = File(workspace, "dest.txt").apply { writeText("original-content", Charsets.UTF_8) }

        try {
            WorkspaceFileOps.moveNoReplace(source, existing)
            fail("Expected IOException when destination already exists")
        } catch (_: IOException) {
            // Expected.
        }
        assertTrue("Source must remain intact after rejected move", source.exists())
        assertEquals("original-content", existing.readText(Charsets.UTF_8))
    }

    @Test
    fun copyFileVerifiedCopiesAndVerifiesExactContent() {
        val workspace = tempFolder.newFolder("workspace_verified_copy").canonicalFile
        val payload = ByteArray(128 * 1024) { idx -> (idx * 13 and 0xFF).toByte() }
        val source = File(workspace, "source.bin").apply { writeBytes(payload) }
        val dest = File(workspace, "dest.bin")

        WorkspaceFileOps.copyFileVerified(source, dest)

        assertTrue(dest.exists())
        assertEquals(payload.size.toLong(), dest.length())
        assertTrue(dest.readBytes().contentEquals(payload))
    }

    @Test(expected = CancellationException::class)
    fun checksumEngineHonorsExternalCancellationPredicate() {
        val payload = ByteArray(64 * 1024)
        val checks = AtomicInteger(0)
        FileChecksumEngine.computeSha256(ByteArrayInputStream(payload)) {
            checks.incrementAndGet() >= 2
        }
    }

    @Test
    fun defaultFilesUiStateEnforcesOpenFilesOnlyInArcaAndStartsNotInstalled() {
        val state = FilesUiState()
        assertTrue(state.openFilesOnlyInArca)
        assertEquals(ArcaInstallStatus.NotInstalled, state.arcaStatus)
    }

    @Test
    fun boundedMemoryPreviewOutputStream_boundsCaptureAndZeroesBuffersOnResizeAndWipe() {
        val maxBytes = 20 * 1024
        val stream = BoundedMemoryPreviewOutputStream(maxBytes)
        val initialBuf = stream.bufferRefForTest()

        val firstChunk = ByteArray(16 * 1024) { idx -> ((idx % 251) + 1).toByte() }
        stream.write(firstChunk)
        assertFalse(stream.wasTruncated)
        assertTrue("Initial buffer should contain decrypted preview bytes", initialBuf.any { it != 0.toByte() })

        val secondChunk = ByteArray(4 * 1024 + 512) { 0x5A }
        stream.write(secondChunk)
        val grownBuf = stream.bufferRefForTest()
        assertTrue("Expected buffer growth past 16 KiB initial capacity", grownBuf !== initialBuf)
        assertTrue("Abandoned buffer must be zeroed on resize", initialBuf.all { it == 0.toByte() })
        assertTrue("Overflow beyond maxCaptureBytes must set wasTruncated", stream.wasTruncated)
        assertEquals(maxBytes, stream.toByteArray().size)

        stream.wipe()
        assertEquals(0, stream.toByteArray().size)
        assertTrue("Active buffer must be zeroed on wipe()", grownBuf.all { it == 0.toByte() })
    }

    @Test
    fun externalHandoffSweep_cleansExpiredEntriesPreservesFreshSkipsSymlinksAndRunsOnRefresh() {
        val cacheDir = tempFolder.newFolder("sweep_cache")
        val outsideDir = tempFolder.newFolder("sweep_outside")
        val outsideSecret = File(outsideDir, "keep_outside.txt").apply {
            writeText("do-not-delete", StandardCharsets.UTF_8)
        }

        val now = 1_750_000_000_000L
        val ttl = FilesRepository.EXT_HANDOFF_TTL_MILLIS
        val handoffRoot = File(cacheDir, "shared/ext_handoff").apply { mkdirs() }

        val staleSlot = File(handoffRoot, "stale-slot").apply { mkdirs() }
        val staleFile = File(staleSlot, "expired.pdf").apply {
            writeText("expired", StandardCharsets.UTF_8)
            setLastModified(now - ttl - 1_000L)
        }
        staleSlot.setLastModified(now - ttl - 1_000L)

        val freshSlot = File(handoffRoot, "fresh-slot").apply { mkdirs() }
        val freshFile = File(freshSlot, "recent.pdf").apply {
            writeText("recent", StandardCharsets.UTF_8)
            setLastModified(now - 60_000L)
        }
        freshSlot.setLastModified(now - 60_000L)

        val linkInHandoff = File(handoffRoot, "escape_link")
        tryCreateSymlink(linkInHandoff, outsideDir)

        val deleted = FilesRepository.sweepExternalHandoffCache(
            cacheDir = cacheDir,
            maxAgeMillis = ttl,
            nowMillis = now
        )
        assertTrue("Expected expired handoff file and empty slot directory to be swept", deleted >= 1)
        assertFalse("Expired handoff file must be deleted", staleFile.exists())
        assertFalse("Empty expired handoff slot must be removed", staleSlot.exists())
        assertTrue("Fresh handoff file within TTL must remain intact", freshFile.isFile)
        assertTrue("Outside symlink target must never be deleted", outsideSecret.isFile)
        assertEquals("do-not-delete", outsideSecret.readText(StandardCharsets.UTF_8))

        val viewModelSource = resolveAppFilesFile(
            "src/main/java/team/pharos/files/ui/FilesViewModel.kt",
            "app-files/src/main/java/team/pharos/files/ui/FilesViewModel.kt"
        ).readText(StandardCharsets.UTF_8)
        val refreshBody = extractFunctionBody(viewModelSource, "fun refreshStorageAccess(")
        assertTrue(
            "FilesViewModel.refreshStorageAccess must sweep expired external handoff cache",
            refreshBody.contains("FilesRepository.sweepExternalHandoffCache(")
        )
    }

    @Test
    fun vaultDocumentsProvider_failsClosedOnUnexposedRootAndClearsCancelListeners() {
        val providerSource = resolveAppFilesFile(
            "src/main/java/team/pharos/files/vault/PharosVaultDocumentsProvider.kt",
            "app-files/src/main/java/team/pharos/files/vault/PharosVaultDocumentsProvider.kt"
        ).readText(StandardCharsets.UTF_8)

        val queryChildrenBody = extractFunctionBody(providerSource, "override fun queryChildDocuments(")
        val rootBranchIdx = queryChildrenBody.indexOf("is VaultDocumentRef.Root ->")
        val findExposedIdx = queryChildrenBody.indexOf("findExposedVault(ctx, ref.vaultId)", startIndex = rootBranchIdx)
        val tryUnlockedIdx = queryChildrenBody.indexOf("tryGetUnlockedVault(ctx, ref.vaultId)", startIndex = rootBranchIdx)
        assertTrue("queryChildDocuments must handle VaultDocumentRef.Root", rootBranchIdx >= 0)
        assertTrue(
            "queryChildDocuments must call findExposedVault before tryGetUnlockedVault on Root",
            findExposedIdx in rootBranchIdx until tryUnlockedIdx
        )

        val readPipeBody = extractFunctionBody(providerSource, "private fun openFileForRead(")
        val writePipeBody = extractFunctionBody(providerSource, "private fun openFileForWrite(")
        assertEquals(
            "openFileForRead must clear CancellationSignal listener in finally and on rejected submit",
            2,
            Regex("""signal\?\.setOnCancelListener\(null\)""").findAll(readPipeBody).count()
        )
        assertEquals(
            "openFileForWrite must clear CancellationSignal listener in finally and on rejected submit",
            2,
            Regex("""signal\?\.setOnCancelListener\(null\)""").findAll(writePipeBody).count()
        )
        assertFalse("PharosVaultDocumentsProvider must remain free of !! assertions", providerSource.contains("!!"))
    }

    @Test
    fun sensitiveDialogsAndDataExtractionRules_enforcePrivacyShieldAndDeviceTransferExclusions() {
        val liveVaultSource = resolveAppFilesFile(
            "src/main/java/team/pharos/files/ui/LiveVaultBrowserScreen.kt",
            "app-files/src/main/java/team/pharos/files/ui/LiveVaultBrowserScreen.kt"
        ).readText(StandardCharsets.UTF_8)
        assertTrue(
            "VaultChangePasswordDialog must enforce PharosPrivacyShield",
            extractFunctionBody(liveVaultSource, "private fun VaultChangePasswordDialog(")
                .contains("PharosPrivacyShield(enabled = true)")
        )

        val vaultArchivesSource = resolveAppFilesFile(
            "src/main/java/team/pharos/files/ui/VaultArchivesScreen.kt",
            "app-files/src/main/java/team/pharos/files/ui/VaultArchivesScreen.kt"
        ).readText(StandardCharsets.UTF_8)
        assertTrue(
            "VaultContentsDialog must enforce PharosPrivacyShield",
            extractFunctionBody(vaultArchivesSource, "private fun VaultContentsDialog(")
                .contains("PharosPrivacyShield(enabled = true)")
        )

        val browserDialogsSource = resolveAppFilesFile(
            "src/main/java/team/pharos/files/ui/FilesBrowserDialogs.kt",
            "app-files/src/main/java/team/pharos/files/ui/FilesBrowserDialogs.kt"
        ).readText(StandardCharsets.UTF_8)
        assertTrue(
            "CreateArchiveDialog must enforce PharosPrivacyShield for encrypted archives",
            extractFunctionBody(browserDialogsSource, "internal fun CreateArchiveDialog(")
                .contains("PharosPrivacyShield(enabled = needsPassphrase)")
        )
        assertTrue(
            "ExtractVaultPassphraseDialog must enforce PharosPrivacyShield",
            extractFunctionBody(browserDialogsSource, "internal fun ExtractVaultPassphraseDialog(")
                .contains("PharosPrivacyShield(enabled = true)")
        )

        val editorSheetSource = resolveAppFilesFile(
            "src/standard/java/team/pharos/files/remote/ui/RemoteConnectionEditorSheet.kt",
            "app-files/src/standard/java/team/pharos/files/remote/ui/RemoteConnectionEditorSheet.kt"
        ).readText(StandardCharsets.UTF_8)
        assertTrue(
            "RemoteConnectionEditorSheet must enforce PharosPrivacyShield",
            extractFunctionBody(editorSheetSource, "fun RemoteConnectionEditorSheet(")
                .contains("PharosPrivacyShield(enabled = true)")
        )

        val sshSheetSource = resolveAppFilesFile(
            "src/standard/java/team/pharos/files/remote/ui/SshKeyManagerSheet.kt",
            "app-files/src/standard/java/team/pharos/files/remote/ui/SshKeyManagerSheet.kt"
        ).readText(StandardCharsets.UTF_8)
        assertTrue(
            "ImportSshKeyDialog must enforce PharosPrivacyShield",
            extractFunctionBody(sshSheetSource, "private fun ImportSshKeyDialog(")
                .contains("PharosPrivacyShield(enabled = true)")
        )

        val rulesFile = resolveAppFilesFile(
            "src/main/res/xml/data_extraction_rules.xml",
            "app-files/src/main/res/xml/data_extraction_rules.xml"
        )
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val doc = factory.newDocumentBuilder().parse(rulesFile)
        val expectedDomains = setOf("root", "database", "sharedpref", "file", "external")
        for (section in listOf("cloud-backup", "device-transfer")) {
            val sectionNodes = doc.getElementsByTagName(section)
            assertEquals("Expected single <$section> element", 1, sectionNodes.length)
            val sectionEl = sectionNodes.item(0) as Element
            val excludes = sectionEl.getElementsByTagName("exclude")
            val excludedDomains = mutableSetOf<String>()
            for (i in 0 until excludes.length) {
                val ex = excludes.item(i) as? Element ?: continue
                if (ex.getAttribute("path") == ".") {
                    excludedDomains.add(ex.getAttribute("domain"))
                }
            }
            assertEquals("All sensitive domains must be excluded in <$section>", expectedDomains, excludedDomains)
        }
    }

    private fun resolveAppFilesFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private fun extractFunctionBody(source: String, signaturePrefix: String): String {
        val start = source.indexOf(signaturePrefix)
        assertTrue("Expected function signature '$signaturePrefix' not found", start >= 0)
        val openBrace = source.indexOf('{', start)
        assertTrue("Expected opening brace for '$signaturePrefix'", openBrace >= 0)
        var depth = 0
        var i = openBrace
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(openBrace, i + 1)
                }
            }
            i++
        }
        error("Unbalanced braces while extracting '$signaturePrefix'")
    }

    private fun tryCreateSymlink(link: File, target: File): Boolean {
        return try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
            true
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
