package team.pharos.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/**
 * Pure-JVM unit tests for [SafFileHelper] additions.
 *
 * `openTruncatedOutputStream`, `writeBytesAfterPrepare`, and `readBoundedBytes` depend on
 * Android `ContentResolver` and `Uri` and are covered by instrumentation tests.
 */
class SafFileHelperTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    // -------------------------------------------------------------------------
    // validateEntryName / isValidEntryName
    // -------------------------------------------------------------------------

    @Test
    fun validateEntryNameAcceptsSafeNames() {
        val validNames = listOf(
            "contacts.vcf",
            "my backup 2026.csv",
            ".hidden",
            "a.b.c.vcf",
            "CON1.txt",
            "COM10.txt",
            "a".repeat(SafFileHelper.MAX_FILE_NAME_LENGTH)
        )
        for (name in validNames) {
            assertEquals(name, SafFileHelper.validateEntryName(name))
            assertTrue("Expected valid: '$name'", SafFileHelper.isValidEntryName(name))
        }
    }

    @Test
    fun validateEntryNameRejectsBlankDotDotAndPathOrReservedChars() {
        val invalidNames = listOf(
            "",
            "   ",
            "\t",
            ".",
            "..",
            "dir/file.vcf",
            "dir\\file.vcf",
            "a<b.vcf",
            "a>b.vcf",
            "a:b.vcf",
            "a\"b.vcf",
            "a|b.vcf",
            "a?b.vcf",
            "a*b.vcf"
        )
        for (name in invalidNames) {
            assertFalse("Expected invalid: '$name'", SafFileHelper.isValidEntryName(name))
            assertIllegalArgument { SafFileHelper.validateEntryName(name) }
        }
    }

    @Test
    fun validateEntryNameRejectsControlAndBidiChars() {
        val invalidNames = listOf(
            "a\u0000b.vcf",
            "a\nb.vcf",
            "a\rb.vcf",
            "a\tb.vcf",
            "a\u001Fb.vcf",
            "a\u007Fb.vcf",
            "a\u0080b.vcf",
            "a\u0085b.vcf",
            "a\u009Fb.vcf",
            "a\u202Ab.vcf",
            "invoice\u202Efdp.vcf",
            "a\u2066b.vcf",
            "a\u2069b.vcf",
            "a\u200Eb.vcf",
            "a\u200Fb.vcf"
        )
        for (name in invalidNames) {
            assertFalse("Expected invalid: '$name'", SafFileHelper.isValidEntryName(name))
            assertIllegalArgument { SafFileHelper.validateEntryName(name) }
        }
    }

    @Test
    fun validateEntryNameRejectsWindowsReservedNamesAndTrailingChars() {
        val invalidNames = listOf(
            "CON",
            "con.vcf",
            "PRN.txt",
            "aux",
            "NUL.tar.gz",
            "COM1",
            "com9.csv",
            "LPT1",
            "lpt9.vcf",
            " CON.txt",
            "trailing ",
            "trailing."
        )
        for (name in invalidNames) {
            assertFalse("Expected invalid: '$name'", SafFileHelper.isValidEntryName(name))
            assertIllegalArgument { SafFileHelper.validateEntryName(name) }
        }
    }

    @Test
    fun validateEntryNameEnforcesMaxLength() {
        assertTrue(SafFileHelper.isValidEntryName("abc.vcf", maxLength = 7))
        assertFalse(SafFileHelper.isValidEntryName("abcd.vcf", maxLength = 7))
        assertIllegalArgument { SafFileHelper.validateEntryName("abcd.vcf", maxLength = 7) }

        assertFalse(SafFileHelper.isValidEntryName("a", maxLength = 0))
        assertIllegalArgument { SafFileHelper.validateEntryName("a", maxLength = 0) }
        assertFalse(SafFileHelper.isValidEntryName("a", maxLength = -5))
        assertIllegalArgument { SafFileHelper.validateEntryName("a", maxLength = -5) }
    }

    // -------------------------------------------------------------------------
    // sanitizeFileName hardening (C1 controls & bidi overrides)
    // -------------------------------------------------------------------------

    @Test
    fun sanitizeFileNameStripsC1ControlsAndBidiOverrides() {
        assertEquals(
            "invoicefdp.vcf",
            SafFileHelper.sanitizeFileName("invoice\u202Efdp.vcf")
        )
        assertEquals(
            "ab.vcf",
            SafFileHelper.sanitizeFileName("a\u0080\u0085\u009F\u202A\u202B\u202C\u202D\u2066\u2067\u2068\u2069\u200E\u200Fb.vcf")
        )
        assertEquals(
            "pharos_export",
            SafFileHelper.sanitizeFileName("\u0085\u202E\u2066\u200F")
        )
    }

    // -------------------------------------------------------------------------
    // cleanupSharedCache
    // -------------------------------------------------------------------------

    @Test
    fun cleanupSharedCacheHandlesMissingNonDirectoryAndNegativeAge() {
        val missing = File(tempFolder.root, "does-not-exist")
        assertEquals(0, SafFileHelper.cleanupSharedCache(missing, maxAgeMs = 1_000L, nowMillis = 5_000L))

        val regularFile = tempFolder.newFile("single.tmp")
        assertEquals(0, SafFileHelper.cleanupSharedCache(regularFile, maxAgeMs = 0L, nowMillis = 5_000L))
        assertTrue(regularFile.exists())

        assertIllegalArgument {
            SafFileHelper.cleanupSharedCache(tempFolder.root, maxAgeMs = -1L, nowMillis = 5_000L)
        }
    }

    @Test
    fun cleanupSharedCacheRemovesStaleFilesAndEmptySubdirsAndPreservesFresh() {
        val cacheDir = tempFolder.newFolder("shared_cache")
        val now = 10_000_000L
        val maxAge = 60_000L

        val staleExact = File(cacheDir, "stale_exact.vcf").apply {
            writeText("old")
            setLastModified(now - maxAge)
        }
        val freshBoundary = File(cacheDir, "fresh_boundary.vcf").apply {
            writeText("fresh")
            setLastModified(now - maxAge + 1_000L)
        }
        val futureFile = File(cacheDir, "future.vcf").apply {
            writeText("future")
            setLastModified(now + 60_000L)
        }

        val staleSubdir = File(cacheDir, "stale_dir").apply { mkdirs() }
        val nestedStale = File(staleSubdir, "nested.vcf").apply {
            writeText("nested old")
            setLastModified(now - maxAge - 10_000L)
        }

        val mixedSubdir = File(cacheDir, "mixed_dir").apply { mkdirs() }
        val mixedStale = File(mixedSubdir, "old.vcf").apply {
            writeText("old")
            setLastModified(now - maxAge - 5_000L)
        }
        val mixedFresh = File(mixedSubdir, "new.vcf").apply {
            writeText("new")
            setLastModified(now - 1_000L)
        }

        val emptySubdir = File(cacheDir, "empty_dir").apply { mkdirs() }

        val deletedCount = SafFileHelper.cleanupSharedCache(cacheDir, maxAgeMs = maxAge, nowMillis = now)

        assertTrue(cacheDir.exists())
        assertFalse(staleExact.exists())
        assertFalse(nestedStale.exists())
        assertFalse(staleSubdir.exists())
        assertFalse(mixedStale.exists())
        assertFalse(emptySubdir.exists())

        assertTrue(freshBoundary.exists())
        assertTrue(futureFile.exists())
        assertTrue(mixedSubdir.exists())
        assertTrue(mixedFresh.exists())

        // Deleted: staleExact, nestedStale, staleSubdir, mixedStale, emptySubdir
        assertEquals(5, deletedCount)
    }

    @Test
    fun cleanupSharedCacheSkipsSymlinkEscapingRoot() {
        val cacheDir = tempFolder.newFolder("cache")
        val outsideDir = tempFolder.newFolder("outside")
        val outsideFile = File(outsideDir, "secret.vcf").apply {
            writeText("keep")
            setLastModified(1_000L)
        }
        val linkFile = File(cacheDir, "escape.vcf")
        val linkCreated = try {
            Files.createSymbolicLink(linkFile.toPath(), outsideFile.toPath())
            true
        } catch (_: Exception) {
            false
        }
        assumeTrue("OS does not permit creating symbolic links in unit tests", linkCreated)

        val deletedCount = SafFileHelper.cleanupSharedCache(cacheDir, maxAgeMs = 0L, nowMillis = 10_000_000L)

        assertEquals(0, deletedCount)
        assertTrue(outsideFile.exists())
        assertTrue(Files.isSymbolicLink(linkFile.toPath()))
    }

    private fun assertIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException to be thrown")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
