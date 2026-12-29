package team.pharos.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.model.SyncErrorCode
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.providers.GoogleDriveNotConfiguredException
import team.pharos.sync.providers.GoogleDriveSyncProvider
import team.pharos.sync.providers.GoogleDriveUnauthorizedException
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class GoogleDriveProviderTest {

    private class FakeDriveServer {
        data class StoredFile(
            val id: String,
            val name: String,
            var modifiedTime: String,
            var bytes: ByteArray
        )

        val files = LinkedHashMap<String, StoredFile>()
        val recordedRequests = mutableListOf<HttpRequest>()
        var nextId = 1
        var forcedStatusCode: Int? = null
        var clockTick = 10

        fun handle(request: HttpRequest): HttpResponse {
            recordedRequests.add(request)
            assertEquals("GOOGLE_DRIVE", request.providerType)
            assertEquals("Bearer $TEST_ACCESS_TOKEN", request.headers["Authorization"])

            forcedStatusCode?.let { status ->
                return HttpResponse(
                    statusCode = status,
                    headers = emptyMap(),
                    body = """{"error":"simulated-$status"}""".toByteArray(StandardCharsets.UTF_8)
                )
            }

            val uri = URI(request.url)
            val path = uri.path
            val queryParams = parseQuery(uri.rawQuery)

            return when {
                request.method == "GET" && path == "/drive/v3/files" -> {
                    assertEquals("appDataFolder", queryParams["spaces"])
                    assertEquals("files(id,name,modifiedTime,size)", queryParams["fields"])
                    val q = queryParams["q"].orEmpty()
                    val matched = if (q.contains("name = '")) {
                        val targetName = q.substringAfter("name = '").substringBefore("'")
                        files.values.filter { it.name == targetName }
                    } else {
                        files.values.toList()
                    }
                    val entries = matched.joinToString(",") { file ->
                        "{\"id\":\"${file.id}\",\"name\":\"${file.name}\"," +
                            "\"modifiedTime\":\"${file.modifiedTime}\"," +
                            "\"size\":\"${file.bytes.size}\",\"extra\":{\"ignored\":true}}"
                    }
                    HttpResponse(
                        statusCode = 200,
                        headers = mapOf("Content-Type" to listOf("application/json")),
                        body = "{\"kind\":\"drive#fileList\",\"files\":[$entries]}"
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                }

                request.method == "GET" && path.startsWith("/drive/v3/files/") &&
                    queryParams["alt"] == "media" -> {
                    val fileId = path.removePrefix("/drive/v3/files/")
                    val file = files[fileId] ?: return HttpResponse(404, emptyMap(), ByteArray(0))
                    HttpResponse(200, emptyMap(), file.bytes.copyOf())
                }

                request.method == "POST" && path == "/upload/drive/v3/files" &&
                    queryParams["uploadType"] == "multipart" -> {
                    val body = request.body ?: return HttpResponse(400, emptyMap(), ByteArray(0))
                    val contentType = request.contentType.orEmpty()
                    assertTrue(contentType.startsWith("multipart/related; boundary="))
                    val boundary = contentType.substringAfter("boundary=")
                    val (metadataJson, payloadBytes) = parseMultipart(body, boundary)
                    assertTrue(metadataJson.contains("\"parents\":[\"appDataFolder\"]"))
                    val fileName = metadataJson.substringAfter("\"name\":\"").substringBefore("\"")
                    val id = "file-${nextId++}"
                    val modified = "2026-12-25T21:00:${clockTick++}.000Z"
                    files[id] = StoredFile(id, fileName, modified, payloadBytes)
                    HttpResponse(
                        statusCode = 200,
                        headers = mapOf("Content-Type" to listOf("application/json")),
                        body = """{"id":"$id","name":"$fileName"}""".toByteArray(StandardCharsets.UTF_8)
                    )
                }

                request.method == "PATCH" && path.startsWith("/upload/drive/v3/files/") &&
                    queryParams["uploadType"] == "media" -> {
                    val fileId = path.removePrefix("/upload/drive/v3/files/")
                    val file = files[fileId] ?: return HttpResponse(404, emptyMap(), ByteArray(0))
                    val body = request.body ?: return HttpResponse(400, emptyMap(), ByteArray(0))
                    assertEquals("application/octet-stream", request.contentType)
                    file.bytes = body.copyOf()
                    file.modifiedTime = "2026-12-25T21:00:${clockTick++}.000Z"
                    HttpResponse(
                        statusCode = 200,
                        headers = mapOf("Content-Type" to listOf("application/json")),
                        body = """{"id":"$fileId","name":"${file.name}"}""".toByteArray(StandardCharsets.UTF_8)
                    )
                }

                request.method == "DELETE" && path.startsWith("/drive/v3/files/") -> {
                    val fileId = path.removePrefix("/drive/v3/files/")
                    val removed = files.remove(fileId)
                    if (removed != null) {
                        HttpResponse(204, emptyMap(), ByteArray(0))
                    } else {
                        HttpResponse(404, emptyMap(), ByteArray(0))
                    }
                }

                else -> HttpResponse(404, emptyMap(), ByteArray(0))
            }
        }
    }

    @Test
    fun fullLifecycleListDownloadMissingCreatePatchRoundTripAndDelete() = runTest {
        val server = FakeDriveServer()
        val auditLogger = NetworkAuditLogger()
        val httpClient = PharosHttpClient(
            allowlist = HostAllowlist(),
            auditLogger = auditLogger,
            consentProvider = { true },
            transport = server::handle
        )
        val provider = GoogleDriveSyncProvider(
            httpClient = httpClient,
            clientId = "test-client-id.apps.googleusercontent.com",
            accessTokenProvider = { TEST_ACCESS_TOKEN },
            boundaryGenerator = { "test-boundary-1" }
        )

        val remoteKey = "pharos-sync/pharos-contacts/snapshot.phvault"
        val initialCiphertext = byteArrayOf(0x50, 0x48, 0x41, 0x52, 0x30, 0x32, 0x01, 0x7F, -0x01, 0x00)
        val updatedCiphertext = byteArrayOf(0x50, 0x48, 0x41, 0x52, 0x30, 0x32, 0x02, 0x44, -0x10, 0x09)

        assertTrue(provider.isConfigured())

        // 1. List empty appDataFolder.
        assertTrue(provider.listAppDataFiles().isEmpty())

        // 2. Download missing returns null.
        assertNull(provider.downloadLatest(remoteKey))

        // 3. First upload creates file via POST multipart/related.
        assertTrue(provider.upload(remoteKey, initialCiphertext))
        val createdRequest = server.recordedRequests.last()
        assertEquals("POST", createdRequest.method)
        assertEquals(
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",
            createdRequest.url
        )

        val listedAfterCreate = provider.listAppDataFiles()
        assertEquals(1, listedAfterCreate.size)
        val createdFile = listedAfterCreate.single()
        assertEquals(remoteKey, createdFile.name)
        assertEquals(initialCiphertext.size.toLong(), createdFile.sizeBytes)

        // 4. Download round-trip matches initial ciphertext.
        val downloadedInitial = provider.downloadLatest(remoteKey)
        assertArrayEquals(initialCiphertext, downloadedInitial)

        // 5. Second upload updates existing file via PATCH uploadType=media.
        assertTrue(provider.upload(remoteKey, updatedCiphertext))
        val patchRequest = server.recordedRequests.last()
        assertEquals("PATCH", patchRequest.method)
        assertEquals(
            "https://www.googleapis.com/upload/drive/v3/files/${createdFile.id}?uploadType=media",
            patchRequest.url
        )
        assertEquals(1, provider.listAppDataFiles().size)

        // 6. Download round-trip matches updated ciphertext.
        val downloadedUpdated = provider.downloadLatest(remoteKey)
        assertArrayEquals(updatedCiphertext, downloadedUpdated)

        // 7. Delete removes the file.
        assertTrue(provider.deleteFile(createdFile.id))
        assertTrue(provider.listAppDataFiles().isEmpty())
        assertNull(provider.downloadLatest(remoteKey))
        assertFalse(provider.deleteFile(createdFile.id))

        // Verify zero access token leakage in network audit log.
        val auditDump = auditLogger.entries().joinToString("\n")
        assertFalse(auditDump.contains(TEST_ACCESS_TOKEN))
        assertFalse(auditDump.contains("Bearer"))
    }

    @Test
    fun malformedRemoteKeyAndFileIdAreRejectedBeforeNetworkCall() = runTest {
        var transportCalled = false
        val httpClient = PharosHttpClient(
            allowlist = HostAllowlist(),
            consentProvider = { true },
            transport = {
                transportCalled = true
                HttpResponse(200, emptyMap(), ByteArray(0))
            }
        )
        val provider = GoogleDriveSyncProvider(
            httpClient = httpClient,
            clientId = "test-client-id",
            accessTokenProvider = { TEST_ACCESS_TOKEN }
        )

        val badKeys = listOf(
            "",
            "   ",
            "/leading/slash",
            "trailing/slash/",
            "double//slash",
            "../escape",
            "pharos-sync/../escape",
            "./current",
            "a' or '1'='1",
            "a\"b",
            "back\\slash",
            "ctrl\nchar",
            "ctrl\rchar",
            "null\u0000byte",
            "query?param=1",
            "frag#section",
            "a".repeat(257)
        )

        for (badKey in badKeys) {
            try {
                provider.downloadLatest(badKey)
                fail("Expected IllegalArgumentException for downloadLatest('$badKey')")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
            try {
                provider.upload(badKey, byteArrayOf(1, 2, 3))
                fail("Expected IllegalArgumentException for upload('$badKey')")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }

        val badIds = listOf("", "..", ".", "id/with/slash", "id?alt=media", "id'quote")
        for (badId in badIds) {
            try {
                provider.deleteFile(badId)
                fail("Expected IllegalArgumentException for deleteFile('$badId')")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }

        assertFalse(transportCalled)
    }

    @Test
    fun unauthorizedResponsesAndMissingTokenThrowUnauthorizedException() = runTest {
        val server = FakeDriveServer().apply { forcedStatusCode = 401 }
        val httpClient = PharosHttpClient(
            allowlist = HostAllowlist(),
            consentProvider = { true },
            transport = server::handle
        )
        val provider = GoogleDriveSyncProvider(
            httpClient = httpClient,
            clientId = "test-client-id",
            accessTokenProvider = { TEST_ACCESS_TOKEN }
        )

        try {
            provider.listAppDataFiles()
            fail("Expected GoogleDriveUnauthorizedException on list")
        } catch (e: GoogleDriveUnauthorizedException) {
            assertEquals(401, e.statusCode)
            assertEquals(SyncErrorCode.TOKEN_EXPIRED, e.userError.code)
            assertFalse(e.message.orEmpty().contains(TEST_ACCESS_TOKEN))
            assertFalse(e.message.orEmpty().contains("HTTP 401", ignoreCase = true))
        }

        try {
            provider.downloadLatest("pharos-sync/app/snapshot.phvault")
            fail("Expected GoogleDriveUnauthorizedException on download")
        } catch (e: GoogleDriveUnauthorizedException) {
            assertEquals(401, e.statusCode)
        }

        try {
            provider.upload("pharos-sync/app/snapshot.phvault", byteArrayOf(1, 2, 3))
            fail("Expected GoogleDriveUnauthorizedException on upload")
        } catch (e: GoogleDriveUnauthorizedException) {
            assertEquals(401, e.statusCode)
        }

        try {
            provider.deleteFile("file-1")
            fail("Expected GoogleDriveUnauthorizedException on delete")
        } catch (e: GoogleDriveUnauthorizedException) {
            assertEquals(401, e.statusCode)
        }

        val missingTokenProvider = GoogleDriveSyncProvider(
            httpClient = httpClient,
            clientId = "test-client-id",
            accessTokenProvider = { null }
        )
        try {
            missingTokenProvider.listAppDataFiles()
            fail("Expected GoogleDriveUnauthorizedException for missing token")
        } catch (e: GoogleDriveUnauthorizedException) {
            assertEquals(401, e.statusCode)
            assertEquals(SyncErrorCode.NOT_SIGNED_IN, e.userError.code)
            assertFalse(e.message.orEmpty().contains("OAuth", ignoreCase = true))
            assertFalse(e.message.orEmpty().contains("HTTP", ignoreCase = true))
        }
    }

    @Test
    fun blankClientIdReportsUnconfiguredWithHumanGuidance() = runTest {
        var transportCalled = false
        val httpClient = PharosHttpClient(
            allowlist = HostAllowlist(),
            consentProvider = { true },
            transport = {
                transportCalled = true
                HttpResponse(200, emptyMap(), ByteArray(0))
            }
        )
        val provider = GoogleDriveSyncProvider(
            httpClient = httpClient,
            clientId = "   ",
            accessTokenProvider = { TEST_ACCESS_TOKEN }
        )

        assertFalse(provider.isConfigured())
        try {
            provider.listAppDataFiles()
            fail("Expected GoogleDriveNotConfiguredException")
        } catch (e: GoogleDriveNotConfiguredException) {
            assertEquals(SyncErrorCode.CLOUD_NOT_CONFIGURED, e.userError.code)
            val msg = e.message.orEmpty()
            assertEquals(SyncErrorFormatter.format(SyncErrorCode.CLOUD_NOT_CONFIGURED), msg)
            assertTrue(msg.isNotBlank())
            assertFalse(msg.contains("PHAROS_GDRIVE_CLIENT_ID", ignoreCase = true))
            assertFalse(msg.contains("SAF", ignoreCase = true))
            assertFalse(msg.contains("OAuth", ignoreCase = true))
        }
        assertFalse(transportCalled)
    }

    @Test
    fun downloadLatestSelectsMostRecentModifiedTimeWhenDuplicatesExist() = runTest {
        val server = FakeDriveServer()
        val older = byteArrayOf(1, 1, 1)
        val newer = byteArrayOf(9, 9, 9)
        val key = "pharos-sync/app/snapshot.phvault"
        server.files["old-id"] = FakeDriveServer.StoredFile("old-id", key, "2026-12-25T10:00:00.000Z", older)
        server.files["new-id"] = FakeDriveServer.StoredFile("new-id", key, "2026-12-25T12:30:00.000Z", newer)

        val httpClient = PharosHttpClient(
            allowlist = HostAllowlist(),
            consentProvider = { true },
            transport = server::handle
        )
        val provider = GoogleDriveSyncProvider(
            httpClient = httpClient,
            clientId = "test-client-id",
            accessTokenProvider = { TEST_ACCESS_TOKEN }
        )

        assertArrayEquals(newer, provider.downloadLatest(key))
    }

    private companion object {
        const val TEST_ACCESS_TOKEN = "ya29.super-secret-test-token"

        fun parseQuery(rawQuery: String?): Map<String, String> {
            if (rawQuery.isNullOrEmpty()) return emptyMap()
            return rawQuery.split('&').associate { pair ->
                val idx = pair.indexOf('=')
                if (idx < 0) {
                    URLDecoder.decode(pair, StandardCharsets.UTF_8.name()) to ""
                } else {
                    val key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8.name())
                    val value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
                    key to value
                }
            }
        }

        fun parseMultipart(body: ByteArray, boundary: String): Pair<String, ByteArray> {
            val delimiter = "--$boundary".toByteArray(StandardCharsets.UTF_8)
            val headerEnd = "\r\n\r\n".toByteArray(StandardCharsets.UTF_8)

            val firstDelim = indexOf(body, delimiter, 0)
            assertTrue("Missing first multipart boundary", firstDelim >= 0)
            val firstHeadersEnd = indexOf(body, headerEnd, firstDelim)
            assertTrue("Missing metadata header terminator", firstHeadersEnd >= 0)
            val secondDelim = indexOf(body, delimiter, firstHeadersEnd + headerEnd.size)
            assertTrue("Missing second multipart boundary", secondDelim >= 0)
            val metadataBytes = body.copyOfRange(firstHeadersEnd + headerEnd.size, secondDelim - 2)

            val secondHeadersEnd = indexOf(body, headerEnd, secondDelim)
            assertTrue("Missing payload header terminator", secondHeadersEnd >= 0)
            val endDelim = "--$boundary--".toByteArray(StandardCharsets.UTF_8)
            val closingIdx = indexOf(body, endDelim, secondHeadersEnd + headerEnd.size)
            assertTrue("Missing closing multipart boundary", closingIdx >= 0)
            val payloadBytes = body.copyOfRange(secondHeadersEnd + headerEnd.size, closingIdx - 2)

            return String(metadataBytes, StandardCharsets.UTF_8) to payloadBytes
        }

        fun indexOf(data: ByteArray, pattern: ByteArray, start: Int): Int {
            val limit = data.size - pattern.size
            for (i in start..limit) {
                var match = true
                for (j in pattern.indices) {
                    if (data[i + j] != pattern[j]) {
                        match = false
                        break
                    }
                }
                if (match) return i
            }
            return -1
        }
    }
}
