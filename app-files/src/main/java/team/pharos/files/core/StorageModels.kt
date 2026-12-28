package team.pharos.files.core

enum class StorageRootType {
    INTERNAL,
    SD_CARD,
    OTG,
    SANDBOX,
    SAF,
    VAULT,
    REMOTE
}

enum class StorageAccessStatus {
    ALL_FILES_GRANTED,
    LEGACY_STORAGE_GRANTED,
    SAF_OR_SANDBOX_ONLY
}

data class StorageRoot(
    val id: String,
    val label: String,
    val rootPath: String,
    val type: StorageRootType,
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val isRemovable: Boolean = false,
    val isPrimary: Boolean = false
) {
    val usedBytes: Long
        get() = if (totalBytes <= 0L) {
            0L
        } else {
            (totalBytes - freeBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
        }

    val usedFraction: Float
        get() = if (totalBytes <= 0L) {
            0f
        } else {
            (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        }
}

enum class RecentMediaFilter {
    ALL,
    IMAGES,
    VIDEOS,
    AUDIO,
    DOCUMENTS,
    ARCHIVES,
    APK
}
