package team.pharos.files

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import team.pharos.files.core.FileChecksumEngine
import team.pharos.files.data.WorkspaceFileOps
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
