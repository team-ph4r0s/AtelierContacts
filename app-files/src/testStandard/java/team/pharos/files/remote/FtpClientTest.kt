package team.pharos.files.remote

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.network.NetworkAuditLogger

class FtpClientTest {

    @Test
    fun plaintextFtpIsBlockedAndAuditedWhenOptInIsFalse() {
        val logger = NetworkAuditLogger()
        val adapter = RemoteAuditAdapter(logger, clock = { 1_700_000_000_000L })
        val profile = RemoteProfile(
            id = "ftp-plain-1",
            label = "Legacy FTP",
            protocol = RemoteProtocol.FTP,
            host = "files.example.org",
            port = 21,
            basePath = "/public",
            username = "alice",
            allowPlaintextFtp = false
        )
        val secret = RemoteSecret(password = "s3cr3t".toCharArray())
        val client = FtpClient(profile, secret, adapter)

        val testResult = client.testConnection()
        val listResult = client.list("/")
        val downloadResult = client.download("/secret.txt", ByteArrayOutputStream())
        val uploadResult = client.upload("/out.txt", ByteArrayInputStream(byteArrayOf(1, 2)), 2L)
        val mkdirResult = client.mkdir("/dir")
        val renameResult = client.rename("/a", "/b")
        val deleteResult = client.delete("/a", isDirectory = false)

        val results = listOf(testResult, listResult, downloadResult, uploadResult, mkdirResult, renameResult, deleteResult)
        for (result in results) {
            assertTrue(result is RemoteOpResult.Failure)
            assertEquals(RemoteErrorCode.PLAINTEXT_BLOCKED, (result as RemoteOpResult.Failure).code)
        }

        val entries = logger.entries()
        assertEquals(7, entries.size)
        for (entry in entries) {
            assertTrue(entry.blocked)
            assertEquals("PLAINTEXT_BLOCKED", entry.errorNote)
            assertEquals("FTP", entry.providerType)
            assertEquals("files.example.org", entry.host)
            assertEquals("/", entry.sanitizedPath)
            assertEquals(0, entry.statusCode)
            assertFalse(entry.toString().contains("secret.txt"))
            assertFalse(entry.toString().contains("s3cr3t"))
        }

        secret.wipe()
    }

    @Test
    fun sanitizeFtpArgRejectsCrlfNullAndControlCharacters() {
        assertEquals("/docs/report 2026.pdf", FtpClient.sanitizeFtpArg("/docs/report 2026.pdf"))
        assertEquals("alice", FtpClient.sanitizeFtpArg("alice"))

        val payloads = listOf(
            "foo\r\nDELE /secret",
            "user\nPASS x",
            "file\rname",
            "bad\u0000name",
            "tab\there",
            "esc\u001B[31m",
            "del\u007Fname"
        )
        for (payload in payloads) {
            try {
                FtpClient.sanitizeFtpArg(payload)
                fail("Expected IllegalArgumentException for control character payload")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }

    @Test
    fun pasvParserExtractsEndpointAndEnforcesPeerIpMatch() {
        val reply = "227 Entering Passive Mode (192,168,1,42,195,149)."
        val endpoint = FtpClient.parsePasvEndpoint(reply)
        assertEquals("192.168.1.42", endpoint.address.hostAddress)
        assertEquals(195 * 256 + 149, endpoint.port)

        val matchingPeer = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 42))
        val verified = FtpClient.parseAndVerifyPasvReply(reply, matchingPeer)
        assertEquals("192.168.1.42", verified.address.hostAddress)
        assertEquals(50069, verified.port)

        val mismatchedPeer = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1))
        try {
            FtpClient.parseAndVerifyPasvReply(reply, mismatchedPeer)
            fail("Expected SecurityException for mismatched PASV peer IP")
        } catch (_: SecurityException) {
            // Expected.
        }

        val ssrfReply = "227 Entering Passive Mode (169,254,169,254,0,80)."
        try {
            FtpClient.parseAndVerifyPasvReply(ssrfReply, matchingPeer)
            fail("Expected SecurityException for SSRF PASV bounce target")
        } catch (_: SecurityException) {
            // Expected.
        }
    }

    @Test
    fun pasvParserRejectsMalformedOrOutOfRangeReplies() {
        val badReplies = listOf(
            "227 Missing tuple",
            "227 Entering Passive Mode (999,1,1,1,10,10).",
            "227 Entering Passive Mode (192,168,1,1,300,10).",
            "227 Entering Passive Mode (192,168,1,1,0,0)."
        )
        for (bad in badReplies) {
            try {
                FtpClient.parsePasvEndpoint(bad)
                fail("Expected IOException for malformed PASV reply: $bad")
            } catch (_: IOException) {
                // Expected.
            }
        }
    }

    @Test
    fun parseMlsdLineHandlesFilesDirectoriesSizesAndIgnoresTraversalEntries() {
        assertNull(FtpClient.parseMlsdLine("type=cdir;modify=20260101120000; .", "/data"))
        assertNull(FtpClient.parseMlsdLine("type=pdir;modify=20260101120000; ..", "/data"))
        assertNull(FtpClient.parseMlsdLine("type=file;size=5; .", "/data"))
        assertNull(FtpClient.parseMlsdLine("type=file;size=5; ..", "/data"))
        assertNull(FtpClient.parseMlsdLine("type=file;size=5; ../escape.txt", "/data"))

        val dirEntry = FtpClient.parseMlsdLine(
            "type=dir;modify=20260315083045;perm=flcdmpe; Projects 2026",
            "/data"
        )
        assertNotNull(dirEntry)
        assertEquals("Projects 2026", dirEntry!!.name)
        assertEquals("/data/Projects 2026", dirEntry.path)
        assertTrue(dirEntry.isDirectory)
        assertEquals(0L, dirEntry.sizeBytes)
        assertTrue(dirEntry.modifiedAtMillis > 0L)

        val fileEntry = FtpClient.parseMlsdLine(
            "Type=File;Size=123456;Modify=20260315083045.500; budget report.xlsx",
            "/"
        )
        assertNotNull(fileEntry)
        assertEquals("budget report.xlsx", fileEntry!!.name)
        assertEquals("/budget report.xlsx", fileEntry.path)
        assertFalse(fileEntry.isDirectory)
        assertEquals(123456L, fileEntry.sizeBytes)
        assertTrue(fileEntry.modifiedAtMillis > 0L)
    }

    @Test
    fun parseUnixListLineHandlesFilesDirectoriesSpacesAndIgnoresDotEntries() {
        assertNull(FtpClient.parseUnixListLine("total 42", "/share"))
        assertNull(FtpClient.parseUnixListLine("drwxr-xr-x 2 root root 4096 Jan 10 2025 .", "/share"))
        assertNull(FtpClient.parseUnixListLine("drwxr-xr-x 5 root root 4096 Jan 10 2025 ..", "/share"))

        val dir = FtpClient.parseUnixListLine(
            "drwxr-xr-x   2 alice staff     4096 Feb 04 14:30 Archive Docs",
            "/share"
        )
        assertNotNull(dir)
        assertEquals("Archive Docs", dir!!.name)
        assertEquals("/share/Archive Docs", dir.path)
        assertTrue(dir.isDirectory)
        assertEquals(0L, dir.sizeBytes)
        assertTrue(dir.modifiedAtMillis > 0L)

        val file = FtpClient.parseUnixListLine(
            "-rw-r--r--   1 alice staff    98765 Dec 20 2024 backup file.tar.gz",
            "/"
        )
        assertNotNull(file)
        assertEquals("backup file.tar.gz", file!!.name)
        assertEquals("/backup file.tar.gz", file.path)
        assertFalse(file.isDirectory)
        assertEquals(98765L, file.sizeBytes)
        assertTrue(file.modifiedAtMillis > 0L)
    }

    @Test
    fun readFtpReplyEnforcesBoundedLineLengthAndLineCount() {
        val multiLine = "220-Line one\r\n220-Line two\r\n220 Ready\r\n"
        val reply = FtpClient.readFtpReply(ByteArrayInputStream(multiLine.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(220, reply.code)
        assertEquals(3, reply.lines.size)

        val oversizedLine = "220 " + "A".repeat(FtpClient.MAX_REPLY_LINE_CHARS + 16) + "\r\n"
        try {
            FtpClient.readFtpReply(ByteArrayInputStream(oversizedLine.toByteArray(StandardCharsets.UTF_8)))
            fail("Expected IOException for oversized reply line")
        } catch (_: IOException) {
            // Expected.
        }

        val tooManyLines = buildString {
            repeat(FtpClient.MAX_REPLY_LINES + 5) {
                append("220-banner line\r\n")
            }
            append("220 Done\r\n")
        }
        try {
            FtpClient.readFtpReply(ByteArrayInputStream(tooManyLines.toByteArray(StandardCharsets.UTF_8)))
            fail("Expected IOException for too many multi-line reply lines")
        } catch (_: IOException) {
            // Expected.
        }
    }
}
