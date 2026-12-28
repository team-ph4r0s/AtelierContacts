package team.pharos.files.core

import team.pharos.crypto.VaultCipherSuite

enum class FileSortBy {
    NAME,
    SIZE,
    MODIFIED,
    TYPE
}

enum class FileSortDir {
    ASC,
    DESC
}

enum class ArchiveFormat {
    ZIP,
    TAR,
    PHVAULT
}

data class FileEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val mimeType: String,
    val childCount: Int = 0,
    val isHidden: Boolean = false,
    val cipherSuite: VaultCipherSuite? = null
)

data class FileTab(
    val id: String,
    val title: String,
    val directoryPath: String,
    val rootId: String = "sandbox"
)

data class SafRootBookmark(
    val uriString: String,
    val displayName: String,
    val canRead: Boolean = true,
    val canWrite: Boolean = false
)

data class ArchiveEntryInfo(
    val name: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

data class VaultInspectionResult(
    val entries: List<ArchiveEntryInfo>,
    val ownerAppIds: List<String> = emptyList(),
    val cipherSuite: VaultCipherSuite? = null
)

data class ChecksumResult(
    val sha256: String,
    val sha512: String,
    val bytesProcessed: Long
)
