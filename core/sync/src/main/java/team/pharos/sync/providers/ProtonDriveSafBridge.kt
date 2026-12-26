package team.pharos.sync.providers

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.sync.engine.SyncRemoteStorage
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException

data class SafDocumentEntry(
    val documentId: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val uri: Uri
)

/**
 * Android Storage Access Framework (SAF) bridge for syncing encrypted `PHAR02` `.phvault`
 * snapshots via user-selected document providers.
 *
 * Works directly with the official **Proton Drive**, **Google Drive**, **Yandex Disk**,
 * **Nextcloud**, or **Local Storage** apps installed on the device using API 26+
 * [DocumentsContract] with zero extra dependencies.
 *
 * Honest design note: Proton Drive offers no public third-party OAuth REST API, so this
 * bridge syncs client-side `PHAR02` encrypted `.phvault` blobs through the official Proton
 * Drive [android.provider.DocumentsProvider]. Only opaque ciphertext leaves the app.
 */
class ProtonDriveSafBridge(
    private val context: Context,
    private val treeUri: Uri,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SyncRemoteStorage {

    override suspend fun downloadLatest(remoteKey: String): ByteArray? = withContext(ioDispatcher) {
        val safeFileName = mapRemoteKeyToSafFileName(remoteKey)
        requirePersistedPermission()

        val resolver = context.contentResolver
        val existing = findChildByName(resolver, safeFileName) ?: return@withContext null
        if (existing.mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
            throw IOException("Expected encrypted vault file but found a directory")
        }

        try {
            resolver.openInputStream(existing.uri)?.use(::readBoundedBytes)
        } catch (_: FileNotFoundException) {
            null
        }
    }

    override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean =
        withContext(ioDispatcher) {
            val safeFileName = mapRemoteKeyToSafFileName(remoteKey)
            requirePersistedPermission()
            if (encryptedBytes.size.toLong() > MAX_SNAPSHOT_BYTES) {
                throw IOException("Encrypted snapshot exceeds maximum allowed size")
            }

            val resolver = context.contentResolver
            val existing = findChildByName(resolver, safeFileName)
            if (existing != null && existing.mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                return@withContext false
            }

            val isNewDocument = existing == null
            val targetUri = existing?.uri ?: run {
                val parentDocUri = buildRootDocumentUri()
                DocumentsContract.createDocument(
                    resolver,
                    parentDocUri,
                    VAULT_MIME_TYPE,
                    safeFileName
                ) ?: return@withContext false
            }

            val writeSucceeded = try {
                writeBytesSafely(
                    resolver = resolver,
                    targetUri = targetUri,
                    bytes = encryptedBytes,
                    isOverwrite = !isNewDocument
                )
            } catch (e: Exception) {
                if (isNewDocument) {
                    runCatching { DocumentsContract.deleteDocument(resolver, targetUri) }
                }
                throw e
            }

            if (!writeSucceeded && isNewDocument) {
                runCatching { DocumentsContract.deleteDocument(resolver, targetUri) }
            }
            writeSucceeded
        }

    suspend fun listVaultFiles(): List<SafDocumentEntry> = withContext(ioDispatcher) {
        requirePersistedPermission()
        queryChildren(context.contentResolver)
            .filter { it.mimeType != DocumentsContract.Document.MIME_TYPE_DIR }
    }

    suspend fun delete(remoteKey: String): Boolean = withContext(ioDispatcher) {
        val safeFileName = mapRemoteKeyToSafFileName(remoteKey)
        requirePersistedPermission()
        val resolver = context.contentResolver
        val existing = findChildByName(resolver, safeFileName) ?: return@withContext false
        if (existing.mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
            return@withContext false
        }
        DocumentsContract.deleteDocument(resolver, existing.uri)
    }

    private fun requirePersistedPermission() {
        if (!hasPersistedPermission(context, treeUri)) {
            throw SecurityException("Persisted SAF folder permission is missing")
        }
    }

    private fun buildRootDocumentUri(): Uri {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
    }

    private fun findChildByName(resolver: ContentResolver, displayName: String): SafDocumentEntry? {
        return selectNewestMatching(
            entries = queryChildren(resolver),
            displayName = displayName,
            nameOf = SafDocumentEntry::displayName,
            lastModifiedOf = SafDocumentEntry::lastModifiedMillis
        )
    }

    private fun queryChildren(resolver: ContentResolver): List<SafDocumentEntry> {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val results = ArrayList<SafDocumentEntry>()

        resolver.query(childrenUri, CHILD_PROJECTION, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val docId = if (idIndex >= 0) cursor.getString(idIndex) else null
                val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                if (docId.isNullOrEmpty() || name.isNullOrEmpty()) continue

                val mimeType = if (mimeIndex >= 0 && !cursor.isNull(mimeIndex)) {
                    cursor.getString(mimeIndex)
                } else {
                    VAULT_MIME_TYPE
                }
                val sizeBytes = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    cursor.getLong(sizeIndex)
                } else {
                    0L
                }
                val lastModified = if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) {
                    cursor.getLong(modifiedIndex)
                } else {
                    0L
                }
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                results.add(
                    SafDocumentEntry(
                        documentId = docId,
                        displayName = name,
                        mimeType = mimeType,
                        sizeBytes = sizeBytes,
                        lastModifiedMillis = lastModified,
                        uri = docUri
                    )
                )
            }
        }
        return results
    }

    private fun writeBytesSafely(
        resolver: ContentResolver,
        targetUri: Uri,
        bytes: ByteArray,
        isOverwrite: Boolean
    ): Boolean {
        val outputStream = try {
            resolver.openOutputStream(targetUri, "wt")
        } catch (e: IllegalArgumentException) {
            if (isOverwrite) {
                throw IOException(
                    "SAF provider does not support truncating write mode ('wt'); " +
                        "refusing non-truncating overwrite",
                    e
                )
            }
            resolver.openOutputStream(targetUri, "w")
        } catch (e: UnsupportedOperationException) {
            if (isOverwrite) {
                throw IOException(
                    "SAF provider does not support truncating write mode ('wt'); " +
                        "refusing non-truncating overwrite",
                    e
                )
            }
            resolver.openOutputStream(targetUri, "w")
        } ?: return false

        return outputStream.use { stream ->
            stream.write(bytes)
            stream.flush()
            true
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_SNAPSHOT_BYTES) {
                throw IOException("Remote SAF snapshot exceeded maximum allowed size")
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    companion object {
        const val VAULT_MIME_TYPE = "application/octet-stream"
        const val MAX_SNAPSHOT_BYTES = 64L * 1024L * 1024L

        private const val READ_BUFFER_BYTES = 8 * 1024
        private const val SAF_SEGMENT_SEPARATOR = "__"
        private const val MAX_SAF_FILENAME_LENGTH = 255

        internal fun mapRemoteKeyToSafFileName(remoteKey: String): String {
            val segments = WebDavSyncProvider.validateNestedRemoteKey(remoteKey)
            for (segment in segments) {
                require(SAF_SEGMENT_SEPARATOR !in segment) {
                    "Remote key segment must not contain '$SAF_SEGMENT_SEPARATOR'"
                }
            }
            val mapped = segments.joinToString(separator = SAF_SEGMENT_SEPARATOR)
            require(mapped.length <= MAX_SAF_FILENAME_LENGTH) {
                "Mapped SAF filename must be at most $MAX_SAF_FILENAME_LENGTH characters"
            }
            return mapped
        }

        internal fun <T> selectNewestMatching(
            entries: List<T>,
            displayName: String,
            nameOf: (T) -> String,
            lastModifiedOf: (T) -> Long
        ): T? {
            return entries
                .asSequence()
                .filter { nameOf(it) == displayName }
                .maxByOrNull(lastModifiedOf)
        }

        private val CHILD_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        fun buildOpenFolderIntent(): Intent {
            return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                )
            }
        }

        fun persistFolderPermission(context: Context, uri: Uri) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }

        fun releaseFolderPermission(context: Context, uri: Uri) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.releasePersistableUriPermission(uri, flags)
        }

        fun hasPersistedPermission(context: Context, uri: Uri): Boolean {
            return context.contentResolver.persistedUriPermissions.any { permission ->
                permission.uri == uri &&
                    permission.isReadPermission &&
                    permission.isWritePermission
            }
        }
    }
}
