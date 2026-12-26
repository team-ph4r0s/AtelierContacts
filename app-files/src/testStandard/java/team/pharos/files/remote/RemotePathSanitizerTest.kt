package team.pharos.files.remote

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RemotePathSanitizerTest {

    @Test
    fun constantsMatchContract() {
        assertEquals(512L * 1024L * 1024L, RemotePathSanitizer.MAX_TRANSFER_BYTES)
        assertEquals(15_000, RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS)
        assertEquals(30_000, RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS)
        assertEquals(16 * 1024, RemotePathSanitizer.IO_BUFFER_BYTES)
    }

    @Test
    fun normalizeEnsuresLeadingSlashAndCollapsesRepeats() {
        assertEquals("/", RemotePathSanitizer.normalize(""))
        assertEquals("/", RemotePathSanitizer.normalize("/"))
        assertEquals("/", RemotePathSanitizer.normalize("///"))
        assertEquals("/", RemotePathSanitizer.normalize("."))
        assertEquals("/", RemotePathSanitizer.normalize("/././"))
        assertEquals("/docs/file.txt", RemotePathSanitizer.normalize("docs/file.txt"))
        assertEquals("/a/b/c", RemotePathSanitizer.normalize("///a///b//c/"))
        assertEquals("/a/b", RemotePathSanitizer.normalize("/a/./b/."))
        assertEquals("/docs/report..v2.pdf", RemotePathSanitizer.normalize("/docs/report..v2.pdf"))
        assertEquals("/My Files/a%20b.txt", RemotePathSanitizer.normalize("/My Files/a%20b.txt"))
    }

    @Test
    fun normalizeAcceptsMaxPathLengthWithLeadingSlash() {
        val exact = "/" + "a".repeat(MAX_PATH_LENGTH - 1)
        assertEquals(exact, RemotePathSanitizer.normalize(exact))
    }

    @Test
    fun normalizeRejectsTraversalAndControlCharacters() {
        val invalidPaths = listOf(
            "..",
            "/..",
            "/a/../b",
            "a/..",
            "../etc/passwd",
            "/%2e%2e",
            "/a/%2e%2e/b",
            "/a/%2E%2E/b",
            "/a/.%2e/b",
            "/a/%2e./b",
            "foo%2e%2ebar",
            "a\\b",
            "/dir\\file",
            "/a\u0000b",
            "/a\rb",
            "/a\nb",
            "/a\tb",
            "/a\u007Fb",
            "/a\u001Fb",
            "/" + "a".repeat(MAX_PATH_LENGTH),
            "a".repeat(MAX_PATH_LENGTH)
        )
        for (path in invalidPaths) {
            assertThrowsIllegalArgument { RemotePathSanitizer.normalize(path) }
        }
    }

    @Test
    fun joinAppendsValidChildSegments() {
        assertEquals("/file.txt", RemotePathSanitizer.join("/", "file.txt"))
        assertEquals("/docs/notes.md", RemotePathSanitizer.join("/docs", "notes.md"))
        assertEquals("/docs/notes.md", RemotePathSanitizer.join("///docs/", "notes.md"))
        assertEquals("/docs/report..v2.pdf", RemotePathSanitizer.join("/docs", "report..v2.pdf"))
        assertEquals("/docs/my file.txt", RemotePathSanitizer.join("/docs", "my file.txt"))
    }

    @Test
    fun joinRejectsInvalidChildSegmentsAndOverflow() {
        val invalidChildren = listOf(
            "",
            ".",
            "..",
            "a/b",
            "/abs",
            "a\\b",
            "%2e%2e",
            "%2E%2E",
            ".%2e",
            "%2e.",
            "file\u0000name",
            "file\r\nname",
            "a".repeat(MAX_PATH_LENGTH + 1)
        )
        for (child in invalidChildren) {
            assertThrowsIllegalArgument { RemotePathSanitizer.join("/docs", child) }
        }

        val longBase = "/" + "d".repeat(MAX_PATH_LENGTH - 5)
        assertThrowsIllegalArgument { RemotePathSanitizer.join(longBase, "toolong") }
    }

    @Test
    fun parentReturnsContainingDirectory() {
        assertEquals("/", RemotePathSanitizer.parent("/"))
        assertEquals("/", RemotePathSanitizer.parent("/file.txt"))
        assertEquals("/a/b", RemotePathSanitizer.parent("/a/b/c.txt"))
        assertEquals("/a", RemotePathSanitizer.parent("///a//b/"))
    }

    @Test
    fun fileNameReturnsLastSegment() {
        assertEquals("", RemotePathSanitizer.fileName("/"))
        assertEquals("file.txt", RemotePathSanitizer.fileName("/file.txt"))
        assertEquals("c.txt", RemotePathSanitizer.fileName("/a/b/c.txt"))
        assertEquals("b", RemotePathSanitizer.fileName("///a//b/"))
    }

    @Test
    fun copyBoundedCopiesEmptyAndSmallPayloads() {
        val emptyOut = ByteArrayOutputStream()
        val emptyProgress = mutableListOf<Long>()
        val emptyCount = RemotePathSanitizer.copyBounded(
            input = ByteArrayInputStream(ByteArray(0)),
            output = emptyOut,
            maxBytes = 0L,
            onProgress = { emptyProgress.add(it) }
        )
        assertEquals(0L, emptyCount)
        assertEquals(0, emptyOut.size())
        assertTrue(emptyProgress.isEmpty())

        val payload = "hello remote storage".toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Long>()
        val count = RemotePathSanitizer.copyBounded(
            input = ByteArrayInputStream(payload),
            output = out,
            maxBytes = payload.size.toLong(),
            onProgress = { progress.add(it) }
        )
        assertEquals(payload.size.toLong(), count)
        assertArrayEquals(payload, out.toByteArray())
        assertEquals(payload.size.toLong(), progress.last())
    }

    @Test
    fun copyBoundedCopiesMultipleBuffersWithMonotonicProgress() {
        val size = RemotePathSanitizer.IO_BUFFER_BYTES * 2 + 123
        val payload = ByteArray(size) { index -> (index % 251).toByte() }
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Long>()

        val count = RemotePathSanitizer.copyBounded(
            input = ByteArrayInputStream(payload),
            output = out,
            maxBytes = size.toLong(),
            onProgress = { progress.add(it) }
        )
        assertEquals(size.toLong(), count)
        assertArrayEquals(payload, out.toByteArray())
        assertTrue(progress.size >= 3)
        for (i in 1 until progress.size) {
            assertTrue(progress[i] > progress[i - 1])
        }
        assertEquals(size.toLong(), progress.last())
    }

    @Test
    fun copyBoundedEnforcesLimitWithoutExceedingMaxBytes() {
        val maxBytes = 10L
        val payload = ByteArray(11) { 1 }
        val out = ByteArrayOutputStream()
        try {
            RemotePathSanitizer.copyBounded(
                input = ByteArrayInputStream(payload),
                output = out,
                maxBytes = maxBytes
            )
            fail("Expected RemoteSizeLimitExceededException")
        } catch (_: RemoteSizeLimitExceededException) {
            assertTrue(out.size().toLong() <= maxBytes)
        }

        assertThrowsIllegalArgument {
            RemotePathSanitizer.copyBounded(
                input = ByteArrayInputStream(ByteArray(0)),
                output = ByteArrayOutputStream(),
                maxBytes = -1L
            )
        }
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
